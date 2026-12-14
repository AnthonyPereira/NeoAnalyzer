package com.neosoft.neoanalyzer.javaanalysis;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import com.neosoft.neoanalyzer.pipeline.AnalysisStep;

import tools.jackson.databind.json.JsonMapper;

/** E3-02 à E3-05 : métriques, graphe de packages, cycles, duplication. Tout vient du parsing, jamais de l'IA. */
@Component
public class JavaMetricsStep implements AnalysisStep {

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final TransactionTemplate tx;
    private final int dupMinLines;

    public JavaMetricsStep(JdbcTemplate jdbc, JsonMapper json, TransactionTemplate tx,
                           @Value("${NEOANALYZER_DUP_MIN_LINES:8}") int dupMinLines) {
        this.jdbc = jdbc;
        this.json = json;
        this.tx = tx;
        this.dupMinLines = dupMinLines;
    }

    @Override
    public String name() {
        return "Graphe, métriques, cycles, duplication";
    }

    @Override
    public int order() {
        return 220;
    }

    private record TypeRow(long id, String fqn, String pkg, String file, int start, int end) {
    }

    @Override
    public void run(AnalysisContext ctx) {
        long id = ctx.analysisId();
        Map<String, String> sources = new LinkedHashMap<>();
        for (String f : ctx.files()) {
            if (JavaSourceParser.isMainJava(f)) {
                try {
                    sources.put(f, Files.readString(ctx.repoDir().resolve(f), StandardCharsets.UTF_8));
                } catch (IOException | RuntimeException e) {
                    // fichier illisible : déjà signalé par le parsing
                }
            }
        }
        List<DuplicationDetector.Duplicate> dups = DuplicationDetector.detect(sources, dupMinLines);
        tx.executeWithoutResult(s -> compute(id, sources, dups));
    }

    void compute(long id, Map<String, String> sources, List<DuplicationDetector.Duplicate> dups) {
        List<TypeRow> types = jdbc.query(
                "SELECT id, fqn, package, file_path, start_line, end_line FROM java_types WHERE analysis_id = ?",
                (rs, i) -> new TypeRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5),
                        rs.getInt(6)), id);
        Map<String, String> pkgOf = new HashMap<>();
        types.forEach(t -> pkgOf.put(t.fqn(), t.pkg() == null ? "" : t.pkg()));

        // S14 : les types imbriqués sont rattachés à leur type englobant avant la recherche de cycles
        Map<String, String> topLevel = new HashMap<>();
        for (TypeRow t : types) {
            int i = t.fqn().lastIndexOf('.');
            while (i > 0) {
                String p = t.fqn().substring(0, i);
                if (pkgOf.containsKey(p)) {
                    topLevel.put(t.fqn(), p);
                    break;
                }
                i = p.lastIndexOf('.');
            }
        }

        // membres : nombre de méthodes et complexité par type
        Map<Long, int[]> perType = new HashMap<>();
        jdbc.query("SELECT type_id, kind, complexity FROM java_members WHERE analysis_id = ?", rs -> {
            int[] a = perType.computeIfAbsent(rs.getLong(1), k -> new int[2]);
            String kind = rs.getString(2);
            if ("METHOD".equals(kind)) {
                a[0]++;
            }
            if (!"FIELD".equals(kind)) {
                a[1] += rs.getInt(3);
            }
        }, id);

        // graphe de classes (types du dépôt uniquement)
        Map<String, Set<String>> out = new TreeMap<>();
        Map<String, Set<String>> in = new HashMap<>();
        Map<String, Integer> pkgWeights = new TreeMap<>();
        jdbc.query("SELECT from_fqn, to_fqn FROM java_deps WHERE analysis_id = ?", rs -> {
            String rawF = rs.getString(1);
            String rawT = rs.getString(2);
            String f = topLevel.getOrDefault(rawF, rawF);
            String t = topLevel.getOrDefault(rawT, rawT);
            if (!pkgOf.containsKey(f) || !pkgOf.containsKey(t) || f.equals(t)) {
                return;
            }
            if (out.computeIfAbsent(f, k -> new LinkedHashSet<>()).add(t)) {
                in.computeIfAbsent(t, k -> new LinkedHashSet<>()).add(f);
                String pf = pkgOf.get(f);
                String pt = pkgOf.get(t);
                if (!pf.equals(pt)) {
                    pkgWeights.merge(pf + "\u0000" + pt, 1, Integer::sum);
                }
            }
        }, id);

        // E3-03 : métriques par type
        List<Object[]> upd = new ArrayList<>();
        Map<String, String[]> fileLines = new HashMap<>();
        for (TypeRow t : types) {
            String src = sources.get(t.file());
            int loc = 0;
            if (src != null) {
                String[] lines = fileLines.computeIfAbsent(t.file(), k -> src.split("\r?\n", -1));
                for (int i = Math.max(1, t.start()); i <= Math.min(lines.length, t.end()); i++) {
                    if (!lines[i - 1].isBlank()) {
                        loc++;
                    }
                }
            }
            int[] a = perType.getOrDefault(t.id(), new int[2]);
            upd.add(new Object[] {loc, a[0], a[1], in.getOrDefault(t.fqn(), Set.of()).size(),
                    out.getOrDefault(t.fqn(), Set.of()).size(), t.id()});
        }
        jdbc.batchUpdate("UPDATE java_types SET loc=?, method_count=?, complexity=?, fan_in=?, fan_out=? WHERE id=?", upd);

        // E3-02 : graphe de packages pondéré
        jdbc.update("DELETE FROM java_package_deps WHERE analysis_id = ?", id);
        List<Object[]> pk = new ArrayList<>();
        Map<String, Set<String>> pkgAdj = new TreeMap<>();
        pkgWeights.forEach((k, w) -> {
            String[] ft = k.split("\u0000", -1);
            pk.add(new Object[] {id, ft[0], ft[1], w});
            pkgAdj.computeIfAbsent(ft[0], x -> new LinkedHashSet<>()).add(ft[1]);
        });
        jdbc.batchUpdate("INSERT INTO java_package_deps(analysis_id, from_pkg, to_pkg, weight) VALUES (?,?,?,?)", pk);

        // E3-04 : cycles
        jdbc.update("DELETE FROM java_cycles WHERE analysis_id = ?", id);
        List<Object[]> cyc = new ArrayList<>();
        for (List<String> scc : GraphAlgorithms.sccs(pkgAdj)) {
            cyc.add(new Object[] {id, "PACKAGE", json.writeValueAsString(GraphAlgorithms.cycleIn(pkgAdj, scc))});
        }
        for (List<String> scc : GraphAlgorithms.sccs(out)) {
            cyc.add(new Object[] {id, "CLASS", json.writeValueAsString(GraphAlgorithms.cycleIn(out, scc))});
        }
        jdbc.batchUpdate("INSERT INTO java_cycles(analysis_id, level, path) VALUES (?,?,?)", cyc);

        // E3-05 : duplication
        jdbc.update("DELETE FROM duplicates WHERE analysis_id = ?", id);
        List<Object[]> dup = new ArrayList<>();
        for (DuplicationDetector.Duplicate d : dups) {
            dup.add(new Object[] {id, d.a().file(), d.a().start(), d.a().end(), d.b().file(), d.b().start(),
                    d.b().end(), d.lines()});
        }
        jdbc.batchUpdate("""
                INSERT INTO duplicates(analysis_id, file_a, start_a, end_a, file_b, start_b, end_b, lines)
                VALUES (?,?,?,?,?,?,?,?)""", dup);
    }
}
