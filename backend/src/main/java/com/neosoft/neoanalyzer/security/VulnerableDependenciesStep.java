package com.neosoft.neoanalyzer.security;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import com.neosoft.neoanalyzer.pipeline.AnalysisStep;
import com.neosoft.neoanalyzer.pipeline.StepSkippedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * E6-02 : vulnérabilités connues des dépendances via OSV.dev. Seuls nom, écosystème et version quittent la machine.
 */
@Component
public class VulnerableDependenciesStep implements AnalysisStep {

    private static final Logger log = LoggerFactory.getLogger(VulnerableDependenciesStep.class);
    private static final int BATCH = 500;
    private static final Pattern CONCRETE = Pattern.compile("^[\\^~=v]*(\\d[\\w.\\-+]*)$");

    private final RestClient client;
    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;
    private final Map<String, JsonNode> cache = new ConcurrentHashMap<>();
    private int fetchFailures;

    /** Constructeur de production : délais de connexion 10 s et de lecture 30 s. */
    @Autowired
    public VulnerableDependenciesStep(RestClient.Builder builder, JdbcTemplate jdbc, JsonMapper mapper,
                                      @Value("${OSV_BASE_URL:https://api.osv.dev}") String baseUrl) {
        this(builder.requestFactory(timeoutFactory()), jdbc, mapper, baseUrl, false);
    }

    /** Pour les tests : conserve la fabrique de requêtes déjà liée au builder (MockRestServiceServer). */
    VulnerableDependenciesStep(RestClient.Builder builder, JdbcTemplate jdbc, JsonMapper mapper, String baseUrl,
                               boolean keepFactory) {
        this.client = builder.baseUrl(baseUrl).build();
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    private static JdkClientHttpRequestFactory timeoutFactory() {
        JdkClientHttpRequestFactory f = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        f.setReadTimeout(Duration.ofSeconds(30));
        return f;
    }

    private void saveStatus(long analysisId, boolean checked, String error, int uncheckedDeps, int rangeVersions) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("checked", checked);
        m.put("checkedAt", Instant.now().toString());
        m.put("error", error);
        m.put("uncheckedDependencies", uncheckedDeps);
        m.put("rangeVersions", rangeVersions);
        jdbc.update("INSERT INTO ai_results(analysis_id, kind, item_key, json, created_at) VALUES (?, 'OSV_STATUS', '', ?, ?)"
                + " ON CONFLICT(analysis_id, kind, item_key) DO UPDATE SET json=excluded.json, created_at=excluded.created_at",
                analysisId, mapper.writeValueAsString(m), Instant.now().toString());
    }

    @Override
    public String name() {
        return "Dépendances vulnérables (OSV.dev)";
    }

    @Override
    public int order() {
        return 320;
    }

    private record Dep(long id, String ecosystem, String name, String version) {
        String key() {
            return ecosystem + "|" + name + "|" + version;
        }
    }

    @Override
    public void run(AnalysisContext ctx) {
        Integer table = jdbc.queryForObject("SELECT count(*) FROM sqlite_master WHERE type='table' AND name='dependencies'",
                Integer.class);
        if (table == null || table == 0) {
            jdbc.update("DELETE FROM vulnerabilities WHERE analysis_id=?", ctx.analysisId());
            saveStatus(ctx.analysisId(), false, "Inventaire des dépendances indisponible", 0, 0);
            throw new StepSkippedException("Inventaire des dépendances indisponible");
        }
        List<Dep> deps = new ArrayList<>();
        int[] unchecked = {0};
        int[] rangeVersions = {0};
        jdbc.query("SELECT id, ecosystem, name, version FROM dependencies WHERE analysis_id=?",
                rs -> {
                    String v = rs.getString(4);
                    if (v == null) {
                        unchecked[0]++;
                        return;
                    }
                    v = v.strip();
                    if (v.isEmpty() || v.contains("${")) {
                        unchecked[0]++;
                        return;
                    }
                    Matcher m = CONCRETE.matcher(v);
                    if (!m.matches() || v.matches("(?i)\\d+(\\.\\d+)*\\.?[x*]")) {
                        unchecked[0]++; // plage non exploitable (1.x, >=2.0, …)
                        return;
                    }
                    if (!m.group(1).equals(v)) {
                        rangeVersions[0]++; // version déduite d'une plage (^1.2.3, ~2.0, v3.1)
                    }
                    deps.add(new Dep(rs.getLong(1), rs.getString(2), rs.getString(3), m.group(1)));
                }, ctx.analysisId());
        jdbc.update("DELETE FROM vulnerabilities WHERE analysis_id=?", ctx.analysisId());
        if (deps.isEmpty()) {
            saveStatus(ctx.analysisId(), true, null, unchecked[0], rangeVersions[0]);
            throw new StepSkippedException("Aucune dépendance avec version concrète");
        }
        try {
            int count = check(ctx.analysisId(), deps);
            String error = fetchFailures > 0
                    ? fetchFailures + " détail(s) de vulnérabilité non récupéré(s) auprès d'OSV.dev"
                    : null;
            saveStatus(ctx.analysisId(), true, error, unchecked[0], rangeVersions[0]);
            log.info("OSV : {} vulnérabilités pour l'analyse {}", count, ctx.analysisId());
        } catch (RuntimeException e) {
            // pas de résultat partiel : on retire les lignes déjà insérées et on mémorise l'échec
            jdbc.update("DELETE FROM vulnerabilities WHERE analysis_id=?", ctx.analysisId());
            String msg = "OSV.dev injoignable ou réponse invalide (" + e.getClass().getSimpleName() + ")";
            saveStatus(ctx.analysisId(), false, msg, unchecked[0], rangeVersions[0]);
            throw new StepSkippedException(msg + " : vérification des dépendances non effectuée");
        }
    }

    /** Interroge OSV pour les dépendances données et remplit la table vulnerabilities. Renvoie le nombre de lignes. */
    int check(long analysisId, List<Dep> deps) {
        fetchFailures = 0;
        Map<String, List<Dep>> byKey = new LinkedHashMap<>();
        for (Dep d : deps) {
            byKey.computeIfAbsent(d.key(), k -> new ArrayList<>()).add(d);
        }
        List<List<Dep>> distinct = new ArrayList<>(byKey.values());
        String now = Instant.now().toString();
        int inserted = 0;
        for (int from = 0; from < distinct.size(); from += BATCH) {
            List<List<Dep>> chunk = distinct.subList(from, Math.min(from + BATCH, distinct.size()));
            List<Object> queries = new ArrayList<>();
            for (List<Dep> g : chunk) {
                Dep d = g.get(0);
                queries.add(Map.of("package", Map.of("name", d.name(), "ecosystem", d.ecosystem()), "version", d.version()));
            }
            String response = client.post().uri("/v1/querybatch").contentType(MediaType.APPLICATION_JSON)
                    .body(mapper.writeValueAsString(Map.of("queries", queries))).retrieve().body(String.class);
            JsonNode results = mapper.readTree(response).path("results");
            for (int i = 0; i < chunk.size() && i < results.size(); i++) {
                Set<String> ids = new LinkedHashSet<>();
                for (JsonNode v : results.get(i).path("vulns")) {
                    ids.add(v.path("id").asString());
                }
                for (String id : ids) {
                    JsonNode vuln = fetch(id);
                    for (Dep d : chunk.get(i)) {
                        insert(analysisId, d, vuln, id, now);
                        inserted++;
                    }
                }
            }
        }
        return inserted;
    }

    private JsonNode fetch(String id) {
        JsonNode cached = cache.get(id);
        if (cached != null) {
            return cached;
        }
        try {
            JsonNode node = mapper.readTree(client.get().uri("/v1/vulns/{id}", id).retrieve().body(String.class));
            cache.put(id, node);
            return node;
        } catch (RuntimeException e) {
            fetchFailures++; // échec du GET /v1/vulns/{id} : détail inconnu (UNKNOWN), jamais mis en cache
            return mapper.createObjectNode();
        }
    }

    private void insert(long analysisId, Dep d, JsonNode v, String id, String now) {
        List<String> aliases = new ArrayList<>();
        for (JsonNode a : v.path("aliases")) {
            aliases.add(a.asString());
        }
        String summary = v.path("summary").asString("");
        if (summary.isBlank()) {
            summary = v.path("details").asString("").lines().findFirst().orElse("");
        }
        Double score = null;
        String fromScore = null;
        for (JsonNode s : v.path("severity")) {
            Double c = Cvss.baseScore(s.path("score").asString(""));
            if (c == null) {
                try {
                    c = Double.valueOf(s.path("score").asString(""));
                } catch (NumberFormatException ignored) {
                    // vecteur non pris en charge (CVSS v4)
                }
            }
            if (c != null && score == null) {
                score = c;
                fromScore = Cvss.severityOf(c);
            }
        }
        String severity = normalizeSeverity(v.path("database_specific").path("severity").asString(""));
        if (severity == null) {
            severity = fromScore != null ? fromScore : "UNKNOWN";
        }
        jdbc.update("INSERT INTO vulnerabilities(analysis_id, dependency_id, ecosystem, name, version, vuln_id, aliases,"
                + " summary, severity, cvss_score, fixed_version, source_url, checked_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                analysisId, d.id(), d.ecosystem(), d.name(), d.version(), id, mapper.writeValueAsString(aliases),
                summary, severity, score, fixedVersion(v, d), "https://osv.dev/vulnerability/" + id, now);
    }

    static String normalizeSeverity(String s) {
        return switch (s.toUpperCase(Locale.ROOT)) {
            case "CRITICAL" -> "CRITICAL";
            case "HIGH" -> "HIGH";
            case "MODERATE", "MEDIUM" -> "MEDIUM";
            case "LOW" -> "LOW";
            default -> null;
        };
    }

    /** Premier correctif des plages de l'affected correspondant au paquet, en privilégiant la plage contenant la version. */
    static String fixedVersion(JsonNode v, Dep d) {
        String firstFixed = null;
        for (JsonNode aff : v.path("affected")) {
            JsonNode pkg = aff.path("package");
            if (!pkg.path("name").asString("").equalsIgnoreCase(d.name())
                    || !pkg.path("ecosystem").asString("").equalsIgnoreCase(d.ecosystem())) {
                continue;
            }
            for (JsonNode range : aff.path("ranges")) {
                String introduced = null;
                for (JsonNode ev : range.path("events")) {
                    if (ev.has("introduced")) {
                        introduced = ev.path("introduced").asString("0");
                    }
                    if (ev.has("fixed")) {
                        String fixed = ev.path("fixed").asString();
                        if (firstFixed == null) {
                            firstFixed = fixed;
                        }
                        if ((introduced == null || compare(introduced, d.version()) <= 0) && compare(d.version(), fixed) < 0) {
                            return fixed;
                        }
                    }
                }
            }
        }
        return firstFixed;
    }

    /** Comparaison de versions tolérante (segments numériques, sinon texte). */
    static int compare(String a, String b) {
        String[] x = a.split("[.\\-+]");
        String[] y = b.split("[.\\-+]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            String p = i < x.length ? x[i] : "0";
            String q = i < y.length ? y[i] : "0";
            int c;
            if (p.matches("\\d+") && q.matches("\\d+")) {
                String pp = p.replaceFirst("^0+(?=.)", "");
                String qq = q.replaceFirst("^0+(?=.)", "");
                c = pp.length() != qq.length() ? Integer.compare(pp.length(), qq.length()) : pp.compareTo(qq);
            } else {
                c = p.compareTo(q);
            }
            if (c != 0) {
                return c;
            }
        }
        return 0;
    }

    /** Pour les tests et la vérification réelle : interroge OSV pour des dépendances libres. */
    public int checkDirect(long analysisId, List<String[]> ecosystemNameVersion) {
        List<Dep> deps = new ArrayList<>();
        long n = 0;
        for (String[] t : ecosystemNameVersion) {
            deps.add(new Dep(--n, t[0], t[1], t[2]));
        }
        return check(analysisId, deps);
    }
}
