package com.neosoft.neoanalyzer.quality;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.neosoft.neoanalyzer.llm.ChatMessage;
import com.neosoft.neoanalyzer.llm.LlmCallContext;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.llm.LlmException;
import com.neosoft.neoanalyzer.llm.TokenBudget;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import com.neosoft.neoanalyzer.pipeline.AnalysisStep;

import tools.jackson.databind.json.JsonMapper;

/**
 * E5-01 à E5-04 : constats de conception déterministes (seuils sur les métriques du parsing, effort calculé depuis le
 * graphe), puis explication et plan de refactorisation par l'IA pour les constats les plus graves.
 */
@Component
public class QualityStep implements AnalysisStep {

    private static final Logger log = LoggerFactory.getLogger(QualityStep.class);

    static final int GOD_LOC = 500;
    static final int GOD_METHODS = 30;
    static final int GOD_COMPLEXITY = 80;
    static final int LONG_METHOD_LINES = 60;
    static final int COMPLEX_METHOD = 15;
    static final int HIGH_FAN_OUT = 15;
    static final int DUP_MIN_LINES = 20;

    private static final Pattern ACCESSOR = Pattern.compile("^(get|set|is)[A-Z].*");

    private static final String SYSTEM = """
            Tu es un expert en conception logicielle Java. On te donne un constat détecté automatiquement par analyse \
            statique (règle, fichier, lignes, métriques) avec le contexte de la classe. Explique en français pourquoi \
            c'est un problème de conception, la conséquence concrète, le principe violé (SRP, OCP, DIP, DRY, KISS, ADP…) \
            et propose des étapes de refactorisation ordonnées et concrètes. Ne propose que des changements cohérents \
            avec le code fourni. Format : {"explanation":"...","consequence":"...","principle":"...","steps":[{"order":1,\
            "action":"titre court","detail":"détail"}]}.""";

    record TypeInfo(long id, String fqn, String file, int start, int end, String layer, int loc, int methods,
            int complexity, int fanIn, int fanOut) {
    }

    record Cand(long id, String rule, String severity, String title, String file, Integer start, Integer end,
            TypeInfo type, double score) {
    }

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final LlmClient llm;
    private final TokenBudget budget;
    private final int maxAi;

    public QualityStep(JdbcTemplate jdbc, JsonMapper json, LlmClient llm, TokenBudget budget,
            @Value("${NEOANALYZER_MAX_QUALITY_AI:20}") int maxAi) {
        this.jdbc = jdbc;
        this.json = json;
        this.llm = llm;
        this.budget = budget;
        this.maxAi = maxAi;
    }

    @Override
    public String name() {
        return "Problèmes de conception";
    }

    @Override
    public int order() {
        return 450;
    }

    @Override
    public void run(AnalysisContext ctx) {
        long id = ctx.analysisId();
        List<Cand> cands = detect(id);
        log.info("Analyse {} : {} constats de conception", id, cands.size());
        if (!llm.isConfigured() || maxAi <= 0) {
            return;
        }
        List<Cand> top = cands.stream().sorted(Comparator.comparingInt((Cand c) -> rank(c.severity())).reversed()
                .thenComparing(Comparator.comparingDouble(Cand::score).reversed()).thenComparingLong(Cand::id))
                .limit(maxAi).toList();
        int consecutiveFailures = 0;
        for (Cand c : top) {
            try {
                explain(ctx, c);
                consecutiveFailures = 0;
            } catch (LlmException e) {
                consecutiveFailures++;
                // I29 : après 3 échecs consécutifs, arrêter les explications et faire échouer l'étape
                if (consecutiveFailures >= 3) {
                    throw new IllegalStateException(
                            "Explications IA arrêtées après 3 échecs consécutifs : " + e.getMessage(), e);
                }
                log.warn("Explication IA impossible pour le constat {} : {}", c.id(), e.getMessage());
            } catch (RuntimeException e) {
                consecutiveFailures = 0;
                log.warn("Explication IA impossible pour le constat {} : {}", c.id(), e.getMessage());
            }
        }
    }

    private static int rank(String sev) {
        return switch (sev) {
            case "CRITICAL" -> 4;
            case "HIGH" -> 3;
            case "MEDIUM" -> 2;
            default -> 1;
        };
    }

    // ------------------------------------------------------------------ détection déterministe

    List<Cand> detect(long id) {
        jdbc.update("DELETE FROM findings WHERE analysis_id = ? AND category = 'QUALITY'", id);
        Map<String, TypeInfo> byFqn = new LinkedHashMap<>();
        Map<Long, TypeInfo> byId = new HashMap<>();
        Map<String, TypeInfo> byFile = new HashMap<>();
        jdbc.query("""
                SELECT id, fqn, file_path, coalesce(start_line, 1), coalesce(end_line, coalesce(start_line, 1)), layer,
                  coalesce(loc, 0), coalesce(method_count, 0), coalesce(complexity, 0), coalesce(fan_in, 0),
                  coalesce(fan_out, 0) FROM java_types WHERE analysis_id = ? ORDER BY fqn""", rs -> {
            TypeInfo t = new TypeInfo(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getInt(5),
                    rs.getString(6), rs.getInt(7), rs.getInt(8), rs.getInt(9), rs.getInt(10), rs.getInt(11));
            byFqn.put(t.fqn(), t);
            byId.put(t.id(), t);
            byFile.putIfAbsent(t.file(), t);
        }, id);
        List<Cand> out = new ArrayList<>();

        // I15 : les accesseurs (get/set/is) sont exclus du nombre de méthodes et de la complexité du seuil GOD_CLASS
        Map<Long, int[]> accessors = new HashMap<>();
        jdbc.query("SELECT type_id, name, complexity FROM java_members WHERE analysis_id = ? AND kind = 'METHOD'",
                rs -> {
                    if (ACCESSOR.matcher(rs.getString(2)).matches()) {
                        int[] a = accessors.computeIfAbsent(rs.getLong(1), k -> new int[2]);
                        a[0]++;
                        a[1] += rs.getInt(3);
                    }
                }, id);

        for (TypeInfo t : byFqn.values()) {
            int[] acc = accessors.getOrDefault(t.id(), new int[2]);
            int methods = Math.max(0, t.methods() - acc[0]);
            int complexity = Math.max(0, t.complexity() - acc[1]);
            if (t.loc() > GOD_LOC || methods > GOD_METHODS || complexity > GOD_COMPLEXITY) {
                out.add(add(id, "GOD_CLASS", "Classe trop grosse : " + shortenName(t.fqn()) + " (" + t.loc() + " lignes, "
                        + methods + " méthodes, complexité " + complexity + ")", "HIGH", t.file(), t.start(),
                        t.end(), "loc=" + t.loc() + ", méthodes=" + methods + ", complexité=" + complexity,
                        "SRP", t, Map.of("loc", t.loc(), "methods", methods, "complexity", complexity)));
            }
            if (t.fanOut() > HIGH_FAN_OUT) {
                out.add(add(id, "HIGH_COUPLING", "Couplage élevé : " + shortenName(t.fqn()) + " dépend de " + t.fanOut()
                        + " classes", "MEDIUM", t.file(), t.start(), t.end(), "fan-out=" + t.fanOut(), "DIP", t,
                        Map.of("fanOut", t.fanOut())));
            }
        }

        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT m.type_id AS tid, m.name AS name, coalesce(m.start_line, 0) AS s, coalesce(m.end_line, 0) AS e,
                  coalesce(m.complexity, 0) AS cx FROM java_members m
                WHERE m.analysis_id = ? AND m.kind IN ('METHOD','CONSTRUCTOR') ORDER BY m.type_id, m.start_line""", id)) {
            TypeInfo t = byId.get(num(r.get("tid")).longValue());
            if (t == null) {
                continue;
            }
            String name = (String) r.get("name");
            int s = num(r.get("s")).intValue();
            int e = num(r.get("e")).intValue();
            int cx = num(r.get("cx")).intValue();
            int len = e - s + 1;
            if (s > 0 && len > LONG_METHOD_LINES) {
                out.add(add(id, "LONG_METHOD", "Méthode trop longue : " + shortenName(t.fqn()) + "." + name + " (" + len
                        + " lignes)", "MEDIUM", t.file(), s, e, "lignes=" + len, "SRP", t,
                        Map.of("method", name, "lines", len)));
            }
            if (s > 0 && cx > COMPLEX_METHOD) {
                out.add(add(id, "COMPLEX_METHOD", "Méthode trop complexe : " + shortenName(t.fqn()) + "." + name
                        + " (complexité " + cx + ")", "MEDIUM", t.file(), s, e, "complexité=" + cx, "KISS", t,
                        Map.of("method", name, "complexity", cx)));
            }
        }

        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT level, path FROM java_cycles WHERE analysis_id = ? ORDER BY id", id)) {
            String level = (String) r.get("level");
            List<String> path = readList((String) r.get("path"));
            if (path.isEmpty()) {
                continue;
            }
            List<String> shown = new ArrayList<>(path);
            if (shown.size() > 1 && !shown.get(0).equals(shown.get(shown.size() - 1))) {
                shown.add(shown.get(0));
            }
            TypeInfo t = byFqn.get(path.get(0));
            if (t == null) {
                String first = path.get(0);
                t = byFqn.values().stream().filter(x -> first.equals(pkgOf(x.fqn()))).findFirst().orElse(null);
            }
            if (t == null) {
                continue;
            }
            String chain = String.join(" → ", shown);
            String file = t.file();
            int start = t.start();
            int end = t.end();
            if ("PACKAGE".equals(level) && path.size() > 1) {
                // I16 : citer une dépendance réelle entre les deux premiers packages du cycle
                TypeInfo from = findPackageDep(byFqn, id, path.get(0), path.get(1));
                if (from != null) {
                    file = from.file();
                    start = from.start();
                    end = from.end();
                }
            }
            out.add(add(id, "CYCLE", "Cycle de dépendances (" + level + ") : " + chain,
                    "PACKAGE".equals(level) ? "HIGH" : "MEDIUM", file, start, end, chain, "ADP", t,
                    Map.of("level", level, "path", shown)));
        }

        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT file_a AS a, coalesce(start_a, 1) AS sa, coalesce(end_a, 1) AS ea, file_b AS b,
                  coalesce(start_b, 1) AS sb, coalesce(end_b, 1) AS eb, lines AS n
                FROM duplicates WHERE analysis_id = ? AND lines >= ? ORDER BY lines DESC, id""", id, DUP_MIN_LINES)) {
            String a = (String) r.get("a");
            int lines = num(r.get("n")).intValue();
            out.add(add(id, "DUPLICATION", "Bloc dupliqué de " + lines + " lignes entre " + a + ":" + r.get("sa")
                    + " et " + r.get("b") + ":" + r.get("sb"), "LOW", a, num(r.get("sa")).intValue(),
                    num(r.get("ea")).intValue(), "doublon dans " + r.get("b") + ":" + r.get("sb") + "-" + r.get("eb"),
                    "DRY", byFile.get(a), Map.of("lines", lines, "otherFile", r.get("b"), "otherStart", r.get("sb"),
                            "otherEnd", r.get("eb"))));
        }

        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT DISTINCT d.from_fqn AS f, d.to_fqn AS t FROM java_deps d
                JOIN java_types c ON c.analysis_id = d.analysis_id AND c.fqn = d.from_fqn AND c.layer = 'CONTROLLER'
                JOIN java_types r ON r.analysis_id = d.analysis_id AND r.fqn = d.to_fqn AND r.layer = 'REPOSITORY'
                WHERE d.analysis_id = ? AND d.kind IN ('FIELD','USES') ORDER BY d.from_fqn, d.to_fqn""", id)) {
            TypeInfo c = byFqn.get((String) r.get("f"));
            String to = (String) r.get("t");
            if (c == null) {
                continue;
            }
            Integer line = firstOrNull(jdbc.queryForList("""
                    SELECT start_line FROM java_members WHERE analysis_id = ? AND type_id = ? AND kind = 'FIELD'
                    AND (type_name = ? OR type_name = ?) ORDER BY start_line LIMIT 1""", Integer.class, id, c.id(),
                    to, shortenName(to)));
            int l = line == null ? c.start() : line;
            out.add(add(id, "LAYER_VIOLATION", "Violation de couche : " + shortenName(c.fqn()) + " (contrôleur) dépend "
                    + "directement de " + shortenName(to) + " (dépôt)", "MEDIUM", c.file(), l, l,
                    c.fqn() + " → " + to, "Séparation des couches", c, Map.of("from", c.fqn(), "to", to)));
        }
        return out;
    }

    /** I16 : première dépendance réelle entre deux packages, avec sa ligne d'origine. */
    private TypeInfo findPackageDep(Map<String, TypeInfo> byFqn, long id, String fromPkg, String toPkg) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT d.from_fqn AS f, d.to_fqn AS t FROM java_deps d
                JOIN java_types a ON a.analysis_id = d.analysis_id AND a.fqn = d.from_fqn
                JOIN java_types b ON b.analysis_id = d.analysis_id AND b.fqn = d.to_fqn
                WHERE d.analysis_id = ? AND a.package = ? AND b.package = ?
                ORDER BY d.from_fqn, d.to_fqn LIMIT 1""", id, fromPkg, toPkg);
        if (rows.isEmpty()) {
            return null;
        }
        TypeInfo from = byFqn.get((String) rows.get(0).get("f"));
        if (from == null) {
            return null;
        }
        String to = (String) rows.get(0).get("t");
        Integer line = firstOrNull(jdbc.queryForList("""
                SELECT start_line FROM java_members WHERE analysis_id = ? AND type_id = ? AND kind = 'FIELD'
                AND (type_name = ? OR type_name = ?) ORDER BY start_line LIMIT 1""", Integer.class, id, from.id(), to,
                shortenName(to)));
        return line == null ? from
                : new TypeInfo(from.id(), from.fqn(), from.file(), line, Math.max(line, from.end()), from.layer(),
                        from.loc(), from.methods(), from.complexity(), from.fanIn(), from.fanOut());
    }

    private static Number num(Object o) {
        return o == null ? 0 : (Number) o;
    }

    private static <T> T firstOrNull(List<T> l) {
        return l.isEmpty() ? null : l.get(0);
    }

    /** E5-04 : effort déterministe depuis le graphe (fan-in = nombre de classes impactées). */
    static String estimateEffort(TypeInfo t) {
        if (t == null) {
            return "M";
        }
        if (t.fanIn() <= 3 && t.complexity() < 30) {
            return "S";
        }
        if (t.fanIn() > 10 || t.complexity() > 80) {
            return "L";
        }
        return "M";
    }

    private Cand add(long analysisId, String rule, String title, String severity, String file, Integer start,
            Integer end, String evidence, String principle, TypeInfo type, Map<String, Object> extra) {
        Map<String, Object> ex = new LinkedHashMap<>(extra);
        ex.put("impactedClasses", type == null ? 0 : type.fanIn());
        if (type != null) {
            ex.put("type", type.fqn());
        }
        // B4 : RETURNING id, un SELECT last_insert_rowid() hors transaction peut rendre l'id d'une autre table
        Long fid = jdbc.queryForObject("""
                INSERT INTO findings(analysis_id, category, rule, title, severity, file_path, start_line, end_line,
                  evidence, principle, ai_effort, extra, created_at) VALUES (?, 'QUALITY', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id""", Long.class, analysisId, rule, title, severity, file, start, end, evidence, principle,
                estimateEffort(type), json.writeValueAsString(ex), java.time.Instant.now().toString());
        double score = type == null ? 0 : type.complexity() + type.fanIn();
        return new Cand(fid == null ? -1 : fid, rule, severity, title, file, start, end, type, score);
    }

    private List<String> readList(String raw) {
        try {
            return json.readValue(raw, new tools.jackson.core.type.TypeReference<List<String>>() {
            });
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static String shortenName(String fqn) {
        int i = fqn.lastIndexOf('.');
        return i < 0 ? fqn : fqn.substring(i + 1);
    }

    private static String pkgOf(String fqn) {
        int i = fqn.lastIndexOf('.');
        return i < 0 ? "" : fqn.substring(0, i);
    }

    // ------------------------------------------------------------------ explication IA (E5-02 / E5-03)

    private static String cap(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private static String capLines(List<String> lines, int maxEach, int maxTotal) {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            String x = "- " + cap(l, maxEach) + "\n";
            if (sb.length() + x.length() > maxTotal) {
                sb.append("- …\n");
                break;
            }
            sb.append(x);
        }
        return sb.toString();
    }

    private void explain(AnalysisContext ctx, Cand c) {
        StringBuilder head = new StringBuilder();
        head.append("Constat : ").append(c.rule()).append(" — ").append(cap(c.title(), 400)).append("\nFichier : ")
                .append(c.file()).append(':').append(c.start()).append('-').append(c.end()).append('\n');
        TypeInfo t = c.type();
        if (t != null) {
            head.append("Classe : ").append(t.fqn()).append(" (couche ").append(t.layer()).append(", ").append(t.loc())
                    .append(" lignes, ").append(t.methods()).append(" méthodes, complexité ").append(t.complexity())
                    .append(", fan-in ").append(t.fanIn()).append(", fan-out ").append(t.fanOut()).append(")\n");
            List<String> sigs = jdbc.queryForList("""
                    SELECT kind || ' ' || coalesce(signature, name) FROM java_members WHERE analysis_id = ? AND type_id = ?
                    ORDER BY start_line LIMIT 40""", String.class, ctx.analysisId(), t.id());
            if (!sigs.isEmpty()) {
                head.append("Membres :\n").append(capLines(sigs, 150, 3000));
            }
            List<String> deps = jdbc.queryForList("SELECT kind || ' ' || to_fqn FROM java_deps WHERE analysis_id = ? "
                    + "AND from_fqn = ? ORDER BY to_fqn LIMIT 20", String.class, ctx.analysisId(), t.fqn());
            if (!deps.isEmpty()) {
                head.append("Dépendances :\n").append(capLines(deps, 150, 1500));
            }
        }
        int inputBudget = budget.inputBudget();
        int free = inputBudget - 900 - TokenBudget.estimate(head.toString());
        int maxChars = Math.min(12000, free * 3);
        String repo = ctx.repoDir() == null ? null : ctx.repoDir().toString();
        for (int attempt = 0; attempt < 4 && maxChars >= 200; attempt++, maxChars /= 2) {
            String code = CodeExcerpt.read(repo, c.file(), c.start(), c.end(), maxChars, 2);
            if (code.isBlank()) {
                break;
            }
            List<ChatMessage> msgs = List.of(ChatMessage.system(SYSTEM),
                    ChatMessage.user(head + "Extrait de code :\n" + code));
            if (TokenBudget.estimate(msgs) > inputBudget) {
                continue;
            }
            QualityExplanation r = llm.chatJson(msgs, QualityExplanation.class,
                    new LlmCallContext(ctx.analysisId(), "qualite-" + c.rule()));
            jdbc.update("UPDATE findings SET ai_explanation = ?, ai_refactoring = ? WHERE id = ?",
                    r.explanation() + "\nConséquence : " + r.consequence(), json.writeValueAsString(r.steps()), c.id());
            return;
        }
        throw new IllegalStateException("Code source indisponible ou trop volumineux pour le constat " + c.id());
    }
}
