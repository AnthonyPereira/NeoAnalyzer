package com.neosoft.neoanalyzer.inventory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import com.neosoft.neoanalyzer.web.NotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Requêtes d'inventaire (E2-05, E8-01) : réutilisées par le controller et par le chat pour les questions factuelles
 * (réponses issues de la base, jamais du modèle).
 */
@Service
public class InventoryQueries {

    /** Un dépôt qui utilise une technologie. */
    public record TechUsage(String repoName, long analysisId, String version, String sourceFile) {
    }

    private static final Set<String> SECONDARY_FRAMEWORKS = Set.of("Spring Security", "Spring Data JPA");
    private static final String LATEST_DONE = "SELECT repo_id, MAX(id) AS analysis_id FROM analyses WHERE status = 'DONE' GROUP BY repo_id";

    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;

    public InventoryQueries(JdbcTemplate jdbc, JsonMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    // ---------------------------------------------------------------- fiche d'une analyse

    public Map<String, Object> inventory(long analysisId) {
        Integer exists = jdbc.queryForObject("SELECT count(*) FROM analyses WHERE id = ?", Integer.class, analysisId);
        if (exists == null || exists == 0) {
            throw new NotFoundException("Analyse introuvable : " + analysisId);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("stack", jdbc.query("""
                SELECT kind, name, version, source_file, source_line FROM repo_stack
                WHERE analysis_id = ? AND kind <> 'CICD' ORDER BY id""",
                (rs, i) -> stackRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), (Integer) rs.getObject(5)),
                analysisId));
        out.put("dependencies", jdbc.query("""
                SELECT ecosystem, name, version, scope, direct, source_file, source_line FROM dependencies
                WHERE analysis_id = ? ORDER BY ecosystem, name, id""", (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ecosystem", rs.getString(1));
            m.put("name", rs.getString(2));
            m.put("version", rs.getString(3));
            m.put("scope", rs.getString(4));
            m.put("direct", rs.getInt(5) == 1);
            m.put("sourceFile", rs.getString(6));
            m.put("sourceLine", rs.getObject(7));
            return m;
        }, analysisId));
        out.put("cicd", jdbc.query("""
                SELECT name, source_file, source_line FROM repo_stack WHERE analysis_id = ? AND kind = 'CICD' ORDER BY id""",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", rs.getString(1));
                    m.put("sourceFile", rs.getString(2));
                    m.put("sourceLine", rs.getObject(3));
                    return m;
                }, analysisId));
        out.put("profile", profile(analysisId));
        out.put("eol", jdbc.query("""
                SELECT product, version, eol_date, status, source_url, checked_at FROM eol_checks
                WHERE analysis_id = ? ORDER BY id""", (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("product", rs.getString(1));
            m.put("version", rs.getString(2));
            m.put("eolDate", rs.getString(3));
            m.put("status", rs.getString(4));
            m.put("sourceUrl", rs.getString(5));
            m.put("checkedAt", rs.getString(6));
            return m;
        }, analysisId));
        return out;
    }

    private static Map<String, Object> stackRow(String kind, String name, String version, String file, Integer line) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", kind);
        m.put("name", name);
        m.put("version", version);
        m.put("sourceFile", file);
        m.put("sourceLine", line);
        return m;
    }

    /** Profil IA (marqué « déduit par l'IA ») ou null. */
    Map<String, Object> profile(long analysisId) {
        RepoProfile p = readProfile(analysisId);
        if (p == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("summary", p.summary());
        m.put("detailedSummary", p.usableDetailedSummary()); // null : analyse antérieure à E2-10 ou indéterminé
        m.put("undetermined", RepoProfile.isUndetermined(p.detailedSummary()));
        m.put("domain", p.domain());
        m.put("keyFeatures", p.keyFeatures());
        m.put("confidence", p.confidence());
        m.put("evidence", p.evidence());
        m.put("aiGenerated", true);
        m.put("note", "Déduit par l'IA");
        m.put("commitSha", jdbc.queryForObject("SELECT commit_sha FROM analyses WHERE id = ?", String.class, analysisId));
        m.put("hasArchitectureSummary", jdbc.queryForObject(
                "SELECT count(*) FROM ai_results WHERE analysis_id = ? AND kind = 'ARCHITECTURE_SUMMARY' AND item_key = ''",
                Integer.class, analysisId) > 0);
        return m;
    }

    /** Fiche REPO_PROFILE brute, ou null si absente ou illisible. */
    private RepoProfile readProfile(long analysisId) {
        List<String> rows = jdbc.queryForList(
                "SELECT json FROM ai_results WHERE analysis_id = ? AND kind = 'REPO_PROFILE' AND item_key = ''",
                String.class, analysisId);
        if (rows.isEmpty()) {
            return null;
        }
        try {
            return mapper.readValue(rows.get(0), RepoProfile.class);
        } catch (Exception e) {
            return null;
        }
    }

    /** Aperçu du catalogue : résumé détaillé exploitable, sinon résumé court, tronqué à 200 caractères. */
    static String buildCatalogPreview(RepoProfile p) {
        String s = p.usableDetailedSummary() != null ? p.usableDetailedSummary() : p.summary();
        return s == null || s.length() <= 200 ? s : s.substring(0, 199).stripTrailing() + "…";
    }

    // ---------------------------------------------------------------- risque

    /** [critique, élevé, moyen, faible] par analyse : constats SECURITY non faux positifs + vulnérabilités des dépendances. */
    private Map<Long, int[]> severityCounts() {
        Map<Long, int[]> out = new HashMap<>();
        RowCollector add = (rs) -> {
            int[] c = out.computeIfAbsent(rs.getLong(1), k -> new int[4]);
            int idx = switch (String.valueOf(rs.getString(2)).toUpperCase(Locale.ROOT)) {
                case "CRITICAL" -> 0;
                case "HIGH" -> 1;
                case "MEDIUM", "MODERATE" -> 2;
                case "LOW" -> 3;
                default -> -1;
            };
            if (idx >= 0) {
                c[idx] += rs.getInt(3);
            }
        };
        jdbc.query("""
                SELECT analysis_id, severity, count(*) FROM findings
                WHERE category = 'SECURITY' AND status <> 'FALSE_POSITIVE' GROUP BY analysis_id, severity""",
                rs -> {
                    add.accept(rs);
                });
        jdbc.query("SELECT analysis_id, severity, count(*) FROM vulnerabilities GROUP BY analysis_id, severity", rs -> {
            add.accept(rs);
        });
        return out;
    }

    private interface RowCollector {
        void accept(java.sql.ResultSet rs) throws java.sql.SQLException;
    }

    static int score(int[] c) {
        return c == null ? 0 : 10 * c[0] + 5 * c[1] + 2 * c[2] + c[3];
    }

    // ---------------------------------------------------------------- catalogue

    public List<Map<String, Object>> listCatalog() {
        Map<Long, int[]> counts = severityCounts();
        List<Map<String, Object>> out = new ArrayList<>();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT r.id AS repo_id, r.name, r.private, r.pushed_at, l.analysis_id,
                       (SELECT count(*) FROM files f WHERE f.analysis_id = l.analysis_id) AS file_count
                FROM repos r LEFT JOIN (""" + LATEST_DONE + ") l ON l.repo_id = r.id ORDER BY r.name");
        for (Map<String, Object> r : rows) {
            Number aid = (Number) r.get("analysis_id");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("repoId", ((Number) r.get("repo_id")).longValue());
            m.put("analysisId", aid == null ? null : aid.longValue());
            m.put("name", r.get("name"));
            m.put("private", ((Number) r.get("private")).intValue() == 1);
            RepoProfile profile = aid == null ? null : readProfile(aid.longValue());
            m.put("domain", profile == null ? null : profile.domain());
            m.put("summary", profile == null ? null : buildCatalogPreview(profile));
            m.put("stack", aid == null ? null : jdbc.query("""
                    SELECT kind, name, version FROM repo_stack WHERE analysis_id = ? AND kind <> 'CICD' ORDER BY id""",
                    (rs, i) -> {
                        Map<String, Object> s = new LinkedHashMap<>();
                        s.put("kind", rs.getString(1));
                        s.put("name", rs.getString(2));
                        s.put("version", rs.getString(3));
                        return s;
                    }, aid.longValue()));
            m.put("fileCount", aid == null ? null : r.get("file_count"));
            m.put("pushedAt", r.get("pushed_at"));
            m.put("riskScore", aid == null ? null : score(counts.get(aid.longValue())));
            out.add(m);
        }
        return out;
    }

    private String domainOf(long analysisId) {
        RepoProfile p = readProfile(analysisId);
        return p == null ? null : p.domain();
    }

    // ---------------------------------------------------------------- carte

    public Map<String, Object> map() {
        List<Map<String, Object>> nodes = new ArrayList<>();
        List<Map<String, String>> edges = new ArrayList<>();
        Set<String> techIds = new LinkedHashSet<>();
        for (Map<String, Object> app : listCatalog()) {
            String appId = "app:" + app.get("repoId");
            Map<String, Object> n = new LinkedHashMap<>();
            n.put("id", appId);
            n.put("type", "APP");
            n.put("label", app.get("name"));
            n.put("domain", app.get("domain"));
            n.put("analysisId", app.get("analysisId"));
            nodes.add(n);
            if (app.get("analysisId") == null) {
                continue;
            }
            boolean mainLanguageDone = false;
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> stack = (List<Map<String, Object>>) app.get("stack");
            for (Map<String, Object> s : stack) {
                String kind = (String) s.get("kind");
                boolean keep = kind.equals("FRAMEWORK") || kind.equals("DATABASE")
                        || (kind.equals("LANGUAGE") && !mainLanguageDone);
                if (!keep) {
                    continue;
                }
                mainLanguageDone |= kind.equals("LANGUAGE");
                String techId = "tech:" + kind + ":" + s.get("name");
                if (techIds.add(techId)) {
                    Map<String, Object> t = new LinkedHashMap<>();
                    t.put("id", techId);
                    t.put("type", "TECH");
                    t.put("label", s.get("name"));
                    t.put("domain", null);
                    t.put("analysisId", null);
                    nodes.add(t);
                }
                edges.add(Map.of("from", appId, "to", techId));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("nodes", nodes);
        out.put("edges", edges);
        return out;
    }

    // ---------------------------------------------------------------- tableau de bord

    public Map<String, Object> dashboard() {
        Map<Long, int[]> counts = severityCounts();
        Integer repoCount = jdbc.queryForObject("SELECT count(*) FROM repos", Integer.class);
        List<Map<String, Object>> latest = jdbc.queryForList(
                "SELECT l.analysis_id, r.name FROM (" + LATEST_DONE + ") l JOIN repos r ON r.id = l.repo_id");
        Map<String, Integer> languages = new TreeMap<>();
        Map<String, Integer> frameworks = new TreeMap<>();
        Map<String, Integer> byDomain = new TreeMap<>();
        Map<String, Integer> byStack = new TreeMap<>();
        int vulnerable = 0;
        int critical = 0;
        List<Map<String, Object>> risks = new ArrayList<>();
        for (Map<String, Object> a : latest) {
            long aid = ((Number) a.get("analysis_id")).longValue();
            List<Map<String, Object>> stack = jdbc.queryForList(
                    "SELECT kind, name FROM repo_stack WHERE analysis_id = ? ORDER BY id", aid);
            Set<String> mainFrameworks = new TreeSet<>();
            String mainLang = null;
            for (Map<String, Object> s : stack) {
                String kind = (String) s.get("kind");
                String name = (String) s.get("name");
                if (kind.equals("LANGUAGE")) {
                    languages.merge(name, 1, Integer::sum);
                    mainLang = mainLang == null ? name : mainLang;
                } else if (kind.equals("FRAMEWORK")) {
                    frameworks.merge(name, 1, Integer::sum);
                    if (!SECONDARY_FRAMEWORKS.contains(name)) {
                        mainFrameworks.add(name);
                    }
                }
            }
            byStack.merge(!mainFrameworks.isEmpty() ? String.join(" + ", mainFrameworks)
                    : mainLang != null ? mainLang : "Non déterminé", 1, Integer::sum);
            String domain = domainOf(aid);
            byDomain.merge(domain == null ? "Non classé" : domain, 1, Integer::sum);
            Integer v = jdbc.queryForObject(
                    "SELECT count(DISTINCT ecosystem || ':' || name || '@' || COALESCE(version,'')) FROM vulnerabilities WHERE analysis_id = ?",
                    Integer.class, aid);
            vulnerable += v == null ? 0 : v;
            int[] c = counts.get(aid);
            critical += c == null ? 0 : c[0];
            Map<String, Object> risk = new LinkedHashMap<>();
            risk.put("analysisId", aid);
            risk.put("repoName", a.get("name"));
            risk.put("riskScore", score(c));
            risk.put("critical", c == null ? 0 : c[0]);
            risk.put("high", c == null ? 0 : c[1]);
            risks.add(risk);
        }
        risks.removeIf(r -> ((Integer) r.get("riskScore")) <= 0);
        risks.sort(Comparator.comparing((Map<String, Object> r) -> (Integer) r.get("riskScore")).reversed());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("repoCount", repoCount == null ? 0 : repoCount);
        out.put("analyzedCount", latest.size());
        out.put("languages", languages);
        out.put("frameworks", frameworks);
        out.put("vulnerableDependencies", vulnerable);
        out.put("criticalFindings", critical);
        out.put("byDomain", byDomain);
        out.put("byStack", byStack);
        out.put("topRisks", risks.subList(0, Math.min(5, risks.size())));
        return out;
    }

    // ---------------------------------------------------------------- « quels projets utilisent X ? »

    /** Alias de technologies : la requête (en minuscules) correspond aussi à ces noms ou segments. */
    private static final Map<String, Set<String>> TECH_ALIASES = Map.ofEntries(
            Map.entry("java", Set.of("java")),
            Map.entry("javascript", Set.of("javascript", "js")),
            Map.entry("typescript", Set.of("typescript", "ts")),
            Map.entry("js", Set.of("javascript", "js")),
            Map.entry("ts", Set.of("typescript", "ts")),
            Map.entry("react", Set.of("react", "reactjs")),
            Map.entry("reactjs", Set.of("react", "reactjs")),
            Map.entry("spring", Set.of("spring", "springframework")),
            Map.entry("springframework", Set.of("spring", "springframework")),
            Map.entry("angular", Set.of("angular", "angularjs")),
            Map.entry("node", Set.of("node", "nodejs")),
            Map.entry("nodejs", Set.of("node", "nodejs")),
            Map.entry("csharp", Set.of("c#", "csharp", "c sharp")));

    /** Dépôts (dernière analyse terminée) dont la stack ou les dépendances directes contiennent la technologie. */
    public List<TechUsage> reposUsing(String technology) {
        if (technology == null || technology.isBlank()) {
            return List.of();
        }
        String tech = technology.trim().toLowerCase(Locale.ROOT);
        Set<String> accepted = listAcceptedNames(tech);
        List<String> likes = new ArrayList<>();
        List<Object> likeArgs = new ArrayList<>();
        for (String name : accepted) {
            likes.add("lower(x.name) LIKE ? ESCAPE '\\'");
            likeArgs.add("%" + name.replace("%", "").replace("_", "\\_") + "%");
        }
        String likeClause = String.join(" OR ", likes);
        Map<Long, TechUsage> found = new LinkedHashMap<>();
        String base = "SELECT r.name, l.analysis_id, x.name AS tech_name, x.version, x.source_file FROM (" + LATEST_DONE
                + ") l JOIN repos r ON r.id = l.repo_id JOIN ";
        Object[] args = likeArgs.toArray();
        jdbc.query(base + "repo_stack x ON x.analysis_id = l.analysis_id WHERE x.kind <> 'CICD' AND (" + likeClause
                + ") ORDER BY r.name, x.id", rs -> {
                    if (matchesTechnology(accepted, rs.getString("tech_name"), tech)) {
                        found.putIfAbsent(rs.getLong(2), new TechUsage(rs.getString(1), rs.getLong(2),
                                rs.getString("version"), rs.getString("source_file")));
                    }
                }, args);
        jdbc.query(base + "dependencies x ON x.analysis_id = l.analysis_id WHERE (" + likeClause + ") "
                + "ORDER BY r.name, x.id", rs -> {
                    if (matchesTechnology(accepted, rs.getString("tech_name"), tech)) {
                        found.putIfAbsent(rs.getLong(2), new TechUsage(rs.getString(1), rs.getLong(2),
                                rs.getString("version"), rs.getString("source_file")));
                    }
                }, args);
        return new ArrayList<>(found.values());
    }

    /** Noms (en minuscules) qui valident la technologie demandée : elle-même, ses alias, et les alias inverses. */
    private static Set<String> listAcceptedNames(String tech) {
        Set<String> accepted = new LinkedHashSet<>();
        accepted.add(tech);
        Set<String> direct = TECH_ALIASES.get(tech);
        if (direct != null) {
            accepted.addAll(direct);
        }
        for (Map.Entry<String, Set<String>> e : TECH_ALIASES.entrySet()) {
            if (e.getValue().contains(tech)) {
                accepted.add(e.getKey());
                accepted.addAll(e.getValue());
            }
        }
        return accepted;
    }

    /** Segments d'un nom en minuscules, séparés par - _ . / : et espaces. */
    private static List<String> splitSegments(String s) {
        List<String> out = new ArrayList<>();
        for (String segment : s.split("[^a-z0-9#+]+")) {
            if (!segment.isEmpty()) {
                out.add(segment);
            }
        }
        return out;
    }

    /** Le nom vaut s'il est entier, si un de ses segments est accepté, ou si les segments du terme cherché
     *  apparaissent comme suite consécutive (ex. « spring-boot » dans « spring-boot-starter-web »). */
    private static boolean matchesTechnology(Set<String> accepted, String name, String tech) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (accepted.contains(lower)) {
            return true;
        }
        List<String> segments = splitSegments(lower);
        for (String segment : segments) {
            if (accepted.contains(segment)) {
                return true;
            }
        }
        List<String> wanted = splitSegments(tech);
        if (wanted.size() > 1) {
            for (int i = 0; i + wanted.size() <= segments.size(); i++) {
                if (segments.subList(i, i + wanted.size()).equals(wanted)) {
                    return true;
                }
            }
        }
        return false;
    }
}
