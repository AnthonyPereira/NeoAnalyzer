package com.neosoft.poc.javaanalysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.neosoft.poc.pipeline.AnalysisContext;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Vérification réelle : compare le parsing aux vérités terrain (ecommerce strict, bankflow en rapport seulement). */
@SpringBootTest
@EnabledIf("available")
class JavaGroundTruthTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired JavaParseStep parseStep;
    @Autowired JavaMetricsStep metricsStep;
    @Autowired JsonMapper json;

    static Path gtRoot() {
        String env = System.getenv("POC_GT_DIR");
        for (String c : new String[] {env, "../workspace/gt", "../../../POC-neosoft/workspace/gt"}) {
            if (c != null && Files.isDirectory(Path.of(c).resolve("ecommerce"))) {
                return Path.of(c).toAbsolutePath().normalize();
            }
        }
        return null;
    }

    static Path truthDir() {
        for (String c : new String[] {"../eval/ground_truth", "eval/ground_truth"}) {
            if (Files.isDirectory(Path.of(c))) {
                return Path.of(c);
            }
        }
        return null;
    }

    static boolean available() {
        return gtRoot() != null && truthDir() != null;
    }

    record Result(String repo, int gtClasses, int foundClasses, int invented, int nested, int types, int gtEndpoints,
                  int foundEndpoints, int totalEndpoints, int gtRel, int foundRel, int parseErrors, long parseMs,
                  long metricsMs, int calls, int resolvedCalls, int cycles, int duplicates, Set<String> missing,
                  Set<String> inventedList, Set<String> missingEndpoints) {
    }

    Result evaluate(String repo) throws Exception {
        Path dir = gtRoot().resolve(repo);
        JsonNode gt = json.readTree(Files.readString(truthDir().resolve(repo + ".json"), StandardCharsets.UTF_8));
        AnalysisContext ctx = JavaTestSupport.newAnalysis(jdbc, dir);
        long t0 = System.currentTimeMillis();
        parseStep.run(ctx);
        long t1 = System.currentTimeMillis();
        metricsStep.run(ctx);
        long t2 = System.currentTimeMillis();
        long id = ctx.analysisId();

        Set<String> gtFqn = new TreeSet<>();
        gt.get("classes").forEach(c -> gtFqn.add(c.get("fqn").asString()));
        Set<String> found = new TreeSet<>();
        Set<String> inventedSet = new TreeSet<>();
        int[] nested = {0};
        jdbc.query("SELECT fqn, package, name, kind FROM java_types WHERE analysis_id = ?", rs -> {
            String fqn = rs.getString(1);
            String pkg = rs.getString(2);
            boolean isNested = !fqn.equals(pkg == null || pkg.isEmpty() ? rs.getString(3) : pkg + "." + rs.getString(3));
            if (isNested) {
                nested[0]++;
                return;
            }
            found.add(fqn);
            if (!gtFqn.contains(fqn) && !"ANNOTATION".equals(rs.getString(4))) {
                inventedSet.add(fqn);
            }
        }, id);
        Set<String> missing = new TreeSet<>(gtFqn);
        missing.removeAll(found);

        Set<String> eps = new HashSet<>();
        jdbc.query("SELECT http_method, path, controller_fqn, method_name FROM endpoints WHERE analysis_id = ?",
                rs -> {
                    eps.add(rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getString(3) + "|" + rs.getString(4));
                }, id);
        Set<String> missingEp = new TreeSet<>();
        int[] foundEp = {0};
        gt.get("endpoints").forEach(e -> {
            String k = e.get("method").asString() + "|" + e.get("path").asString() + "|" + e.get("controller").asString()
                    + "|" + e.get("handler").asString();
            if (eps.contains(k)) {
                foundEp[0]++;
            } else {
                missingEp.add(k);
            }
        });

        Set<String> deps = new HashSet<>();
        jdbc.query("SELECT from_fqn, to_fqn, kind FROM java_deps WHERE analysis_id = ?", rs -> {
            deps.add(rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getString(3));
        }, id);
        int[] foundRel = {0};
        gt.get("relations").forEach(r -> {
            if (deps.contains(r.get("from").asString() + "|" + r.get("to").asString() + "|" + r.get("kind").asString())) {
                foundRel[0]++;
            }
        });
        return new Result(repo, gtFqn.size(), gtFqn.size() - missing.size(), inventedSet.size(), nested[0],
                count("java_types", id), gt.get("endpoints").size(), foundEp[0], eps.size(),
                gt.get("relations").size(), foundRel[0], count("parse_errors", id), t1 - t0, t2 - t1,
                count("java_calls", id),
                jdbc.queryForObject("SELECT count(*) FROM java_calls WHERE analysis_id = ? AND resolved = 1", Integer.class, id),
                count("java_cycles", id), count("duplicates", id), missing, inventedSet, missingEp);
    }

    int count(String table, long id) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE analysis_id = ?", Integer.class, id);
    }

    static String pct(int a, int b) {
        return b == 0 ? "n/a" : String.format("%.1f %%", 100.0 * a / b);
    }

    @Test
    void compareWithGroundTruth() throws Exception {
        Result eco = evaluate("ecommerce");
        Result bank = Files.isDirectory(gtRoot().resolve("bankflow")) ? evaluate("bankflow") : null;

        StringBuilder md = new StringBuilder("# Parsing Java : comparaison avec la vérité terrain\n\n");
        md.append("Généré par `JavaGroundTruthTest` (analyse déterministe, aucun appel au modèle).\n\n");
        md.append("| Mesure | ecommerce | bankflow |\n|---|---|---|\n");
        row(md, "Classes de la vérité terrain", eco.gtClasses(), bank == null ? null : bank.gtClasses());
        md.append("| Classes retrouvées | ").append(eco.foundClasses()).append(" (").append(pct(eco.foundClasses(), eco.gtClasses()))
                .append(") | ").append(bank == null ? "-" : bank.foundClasses() + " (" + pct(bank.foundClasses(), bank.gtClasses()) + ")")
                .append(" |\n");
        row(md, "Classes inventées (hors vérité terrain, niveau supérieur, hors annotations)", eco.invented(),
                bank == null ? null : bank.invented());
        row(md, "Types imbriqués trouvés (hors comparaison)", eco.nested(), bank == null ? null : bank.nested());
        row(md, "Types enregistrés au total", eco.types(), bank == null ? null : bank.types());
        md.append("| Endpoints retrouvés | ").append(eco.foundEndpoints()).append(" / ").append(eco.gtEndpoints())
                .append(" | ").append(bank == null ? "-" : bank.foundEndpoints() + " / " + bank.gtEndpoints()).append(" |\n");
        row(md, "Endpoints enregistrés au total", eco.totalEndpoints(), bank == null ? null : bank.totalEndpoints());
        md.append("| Relations EXTENDS/IMPLEMENTS/FIELD retrouvées | ").append(eco.foundRel()).append(" / ").append(eco.gtRel())
                .append(" (").append(pct(eco.foundRel(), eco.gtRel())).append(") | ")
                .append(bank == null ? "-" : bank.foundRel() + " / " + bank.gtRel() + " (" + pct(bank.foundRel(), bank.gtRel()) + ")")
                .append(" |\n");
        row(md, "Erreurs de parsing", eco.parseErrors(), bank == null ? null : bank.parseErrors());
        row(md, "Appels enregistrés", eco.calls(), bank == null ? null : bank.calls());
        row(md, "dont résolus par le symbol solver", eco.resolvedCalls(), bank == null ? null : bank.resolvedCalls());
        row(md, "Cycles (package + classe)", eco.cycles(), bank == null ? null : bank.cycles());
        row(md, "Blocs dupliqués", eco.duplicates(), bank == null ? null : bank.duplicates());
        row(md, "Durée du parsing (ms)", (int) eco.parseMs(), bank == null ? null : (int) bank.parseMs());
        row(md, "Durée métriques/cycles/duplication (ms)", (int) eco.metricsMs(), bank == null ? null : (int) bank.metricsMs());
        md.append("\nBankflow : vérité terrain établie sur `develop`, clone sur `poc-security-demo` (écarts attendus). ")
                .append("Rapport seulement, sans assertion.\n");
        for (Result r : new Result[] {eco, bank}) {
            if (r != null && (!r.missing().isEmpty() || !r.inventedList().isEmpty() || !r.missingEndpoints().isEmpty())) {
                md.append("\n## ").append(r.repo()).append(" : écarts\n");
                if (!r.missing().isEmpty()) {
                    md.append("- Classes manquantes : ").append(r.missing()).append('\n');
                }
                if (!r.inventedList().isEmpty()) {
                    md.append("- Classes absentes de la vérité terrain : ").append(r.inventedList()).append('\n');
                }
                if (!r.missingEndpoints().isEmpty()) {
                    md.append("- Endpoints manquants : ").append(r.missingEndpoints()).append('\n');
                }
            }
        }
        Path out = Path.of("../eval/results");
        if (Boolean.getBoolean("eval.write") && Files.isDirectory(Path.of("../eval"))) {
            Files.createDirectories(out);
            Files.writeString(out.resolve("java-parsing.md"), md.toString(), StandardCharsets.UTF_8);
        }
        System.out.println(md);

        assertTrue(eco.foundClasses() >= 0.95 * eco.gtClasses(), "classes ecommerce retrouvées : " + eco.missing());
        assertEquals(0, eco.invented(), "classes inventées : " + eco.inventedList());
        assertEquals(eco.gtEndpoints(), eco.foundEndpoints(), "endpoints manquants : " + eco.missingEndpoints());
    }

    private static void row(StringBuilder md, String label, Integer eco, Integer bank) {
        md.append("| ").append(label).append(" | ").append(eco).append(" | ").append(bank == null ? "-" : bank).append(" |\n");
    }
}
