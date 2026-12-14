package com.neosoft.neoanalyzer.demo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.neosoft.neoanalyzer.chat.ChatResponse;
import com.neosoft.neoanalyzer.chat.ChatService;
import com.neosoft.neoanalyzer.chat.ChatSource;
import com.neosoft.neoanalyzer.github.GithubClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** E9-03 : {@code --neoanalyzer.task=bench} calcule les indicateurs de succès S1 à S6 sur les dernières analyses DONE. */
@Component
@ConditionalOnProperty(name = "neoanalyzer.task", havingValue = "bench")
public class BenchTask implements CommandLineRunner {

    static final int TOLERANCE = 10;

    /** Un constat correspond à une faille plantée s'il est à moins de TOLERANCE lignes. */
    static boolean near(int plantedLine, int findingLine) {
        return Math.abs(plantedLine - findingLine) <= TOLERANCE;
    }

    /** Vrai si la règle du constat (ou son CWE) correspond au type planté ; l'ordre des mots de la règle est ignoré. */
    static boolean matchesPlanted(String plantedType, String plantedCwe, String rule, String principle) {
        if (rule != null && hasSameWords(rule, plantedType)) {
            return true;
        }
        return plantedCwe != null && !plantedCwe.isBlank() && principle != null && principle.toUpperCase(Locale.ROOT).contains(plantedCwe);
    }

    private static boolean hasSameWords(String a, String b) {
        List<String> wa = new ArrayList<>(List.of(a.toUpperCase(Locale.ROOT).split("[^A-Z0-9]+")));
        List<String> wb = new ArrayList<>(List.of(b.toUpperCase(Locale.ROOT).split("[^A-Z0-9]+")));
        wa.sort(null);
        wb.sort(null);
        return wa.equals(wb);
    }

    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;
    private final ChatService chat;
    private final GithubClient github;
    private final ApplicationContext ctx;
    private final Path evalDir;

    public BenchTask(JdbcTemplate jdbc, JsonMapper mapper, ChatService chat, GithubClient github, ApplicationContext ctx,
                     @Value("${NEOANALYZER_EVAL_DIR:../eval}") String evalDir) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.chat = chat;
        this.github = github;
        this.ctx = ctx;
        this.evalDir = Path.of(evalDir);
    }

    @Override
    public void run(String... args) {
        int code = 0;
        try {
            Path out = evalDir.resolve("results").resolve("bench-" + LocalDate.now() + ".md");
            String md = bench();
            Files.createDirectories(out.getParent());
            Files.writeString(out, md, StandardCharsets.UTF_8);
            System.out.println(md);
            System.out.println("Écrit : " + out.toAbsolutePath().normalize());
        } catch (Exception e) {
            System.out.println("Échec du banc d'évaluation : " + e);
            code = 1;
        }
        final int exit = code;
        System.exit(SpringApplication.exit(ctx, () -> exit));
    }

    Long latestDone(String repoName) {
        List<Long> l = jdbc.queryForList("SELECT a.id FROM analyses a JOIN repos r ON r.id = a.repo_id"
                + " WHERE r.name = ? AND a.status = 'DONE' ORDER BY a.id DESC LIMIT 1", Long.class, repoName);
        return l.isEmpty() ? null : l.get(0);
    }

    String bench() throws IOException {
        StringBuilder md = new StringBuilder("# Banc d'évaluation de NeoAnalyzer (" + LocalDate.now() + ")\n\n");
        md.append("Généré par `--neoanalyzer.task=bench` sur les dernières analyses DONE de chaque dépôt.\n\n");
        s1(md);
        s2(md);
        s3(md);
        s4(md);
        s5s6(md);
        return md.toString();
    }

    // ------------------------------------------------------------------ S1

    private void s1(StringBuilder md) {
        md.append("## S1 : inventaire\n\n");
        int inDb = jdbc.queryForObject("SELECT count(*) FROM repos", Integer.class);
        String known;
        try {
            known = String.valueOf(github.listRepos().size());
        } catch (RuntimeException e) {
            known = "inconnu (API GitHub indisponible)";
        }
        md.append("- Dépôts en base : ").append(inDb).append(" ; dépôts du compte AnthonyPereira côté GitHub : ").append(known).append('\n');
        int ok = 0;
        int total = 0;
        List<String> lines = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList("SELECT name, main_language FROM repos WHERE main_language IS NOT NULL")) {
            Long a = latestDone((String) r.get("name"));
            if (a == null) {
                continue;
            }
            List<String> det = jdbc.queryForList(
                    "SELECT name FROM repo_stack WHERE analysis_id = ? AND kind = 'LANGUAGE' ORDER BY id LIMIT 1", String.class, a);
            total++;
            boolean same = !det.isEmpty() && det.get(0).equalsIgnoreCase((String) r.get("main_language"));
            ok += same ? 1 : 0;
            lines.add("  - " + r.get("name") + " : GitHub " + r.get("main_language") + " / détecté " + (det.isEmpty() ? "aucun" : det.get(0)));
        }
        md.append("- Langage principal détecté = langage GitHub : ").append(total == 0 ? "non mesurable (aucun dépôt GitHub analysé)"
                : ok + " / " + total + " (" + pct(ok, total) + ")").append('\n');
        lines.forEach(l -> md.append(l).append('\n'));
        md.append('\n');
    }

    // ------------------------------------------------------------------ S2

    private void s2(StringBuilder md) throws IOException {
        md.append("## S2 : parsing Java (ecommerce)\n\n");
        Long id = latestDone("ecommerce");
        Path gtFile = evalDir.resolve("ground_truth/ecommerce.json");
        if (id == null || !Files.isRegularFile(gtFile)) {
            md.append("Non mesurable : analyse ecommerce DONE ou vérité terrain absente.\n\n");
            return;
        }
        JsonNode gt = mapper.readTree(Files.readString(gtFile, StandardCharsets.UTF_8));
        Set<String> gtFqn = new TreeSet<>();
        gt.get("classes").forEach(c -> gtFqn.add(c.get("fqn").asString()));
        Set<String> found = new TreeSet<>();
        Set<String> invented = new TreeSet<>();
        jdbc.query("SELECT fqn, package, name, kind FROM java_types WHERE analysis_id = ?", rs -> {
            String fqn = rs.getString(1);
            String pkg = rs.getString(2);
            if (!fqn.equals(pkg == null || pkg.isEmpty() ? rs.getString(3) : pkg + "." + rs.getString(3))) {
                return; // type imbriqué
            }
            found.add(fqn);
            if (!gtFqn.contains(fqn) && !"ANNOTATION".equals(rs.getString(4))) {
                invented.add(fqn);
            }
        }, id);
        int foundGt = (int) gtFqn.stream().filter(found::contains).count();
        Set<String> deps = new HashSet<>();
        jdbc.query("SELECT from_fqn, to_fqn, kind FROM java_deps WHERE analysis_id = ?",
                rs -> { deps.add(rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getString(3)); }, id);
        int rel = 0;
        for (JsonNode r : gt.get("relations")) {
            rel += deps.contains(r.get("from").asString() + "|" + r.get("to").asString() + "|" + r.get("kind").asString()) ? 1 : 0;
        }
        md.append("- Analyse : ").append(id).append('\n');
        md.append("- Classes trouvées / attendues : ").append(foundGt).append(" / ").append(gtFqn.size())
                .append(" (").append(pct(foundGt, gtFqn.size())).append(")\n");
        md.append("- Classes inventées : ").append(invented.size()).append(invented.isEmpty() ? "" : " " + invented).append('\n');
        md.append("- Relations EXTENDS/IMPLEMENTS/FIELD retrouvées : ").append(rel).append(" / ").append(gt.get("relations").size())
                .append(" (").append(pct(rel, gt.get("relations").size())).append(")\n\n");
    }

    // ------------------------------------------------------------------ S3

    private void s3(StringBuilder md) throws IOException {
        md.append("## S3 : sécurité (bankflow-security-demo)\n\n");
        Long id = latestDone("bankflow-security-demo");
        Path gtFile = evalDir.resolve("ground_truth/bankflow-planted.json");
        if (id == null || !Files.isRegularFile(gtFile)) {
            md.append("Non mesurable : analyse bankflow-security-demo DONE ou vérité terrain absente.\n\n");
            return;
        }
        JsonNode gt = mapper.readTree(Files.readString(gtFile, StandardCharsets.UTF_8));
        int detected = 0;
        int total = 0;
        StringBuilder rows = new StringBuilder();
        for (JsonNode v : gt.get("vulnerabilities")) {
            total++;
            int line = v.get("line").asInt();
            List<Object[]> rows2 = jdbc.query("""
                    SELECT rule, principle FROM findings WHERE analysis_id = ? AND category = 'SECURITY' AND file_path = ?
                    AND start_line BETWEEN ? AND ?""", (rs, i) -> new Object[] {rs.getString(1), rs.getString(2)},
                    id, v.get("file").asString(), line - TOLERANCE, line + TOLERANCE);
            String type = v.get("type").asString();
            String cwe = v.path("cwe").asString("");
            boolean hit = rows2.stream().anyMatch(r -> matchesPlanted(type, cwe, (String) r[0], (String) r[1]));
            detected += hit ? 1 : 0;
            rows.append("| ").append(v.get("id").asString()).append(" | ").append(v.get("type").asString()).append(" | `")
                    .append(v.get("file").asString()).append(':').append(line).append("` | ").append(hit ? "détectée" : "manquée").append(" |\n");
        }
        md.append("- Analyse : ").append(id).append('\n');
        md.append("- Failles plantées détectées (même fichier, ±").append(TOLERANCE)
                .append(" lignes, règle ou CWE correspondant) : ").append(detected).append(" / ").append(total).append("\n\n");
        md.append("| ID | Type | Emplacement | Résultat |\n|---|---|---|---|\n").append(rows).append('\n');
        md.append("Constats par sévérité :");
        for (String s : List.of("CRITICAL", "HIGH", "MEDIUM", "LOW")) {
            md.append(' ').append(s).append(" = ").append(jdbc.queryForObject(
                    "SELECT count(*) FROM findings WHERE analysis_id = ? AND category = 'SECURITY' AND severity = ?", Integer.class, id, s));
        }
        int all = jdbc.queryForObject("SELECT count(*) FROM findings WHERE analysis_id = ? AND category = 'SECURITY'", Integer.class, id);
        int qualified = jdbc.queryForObject(
                "SELECT count(*) FROM findings WHERE analysis_id = ? AND category = 'SECURITY' AND ai_verdict IS NOT NULL", Integer.class, id);
        int tp = jdbc.queryForObject(
                "SELECT count(*) FROM findings WHERE analysis_id = ? AND category = 'SECURITY' AND ai_verdict = 'TRUE_POSITIVE'", Integer.class, id);
        md.append(" (total ").append(all).append(")\n\n");
        md.append("- Taux de vrais positifs : ").append(qualified == 0 ? "non mesurable sans IA (aucun constat qualifié)"
                : tp + " / " + qualified + " (" + pct(tp, qualified) + ")").append("\n\n");
    }

    // ------------------------------------------------------------------ S4

    private void s4(StringBuilder md) throws IOException {
        md.append("## S4 : chat sourcé (20 questions)\n\n");
        Path qFile = evalDir.resolve("ground_truth/questions.json");
        if (!Files.isRegularFile(qFile)) {
            md.append("Non mesurable : questions.json absent.\n\n");
            return;
        }
        Long eco = latestDone("ecommerce");
        Long bank = latestDone("bankflow-security-demo") != null ? latestDone("bankflow-security-demo") : latestDone("bankflow");
        int n = 0;
        int withSource = 0;
        int expectedHit = 0;
        int hits = 0;
        int nfExpected = 0;
        int nfOk = 0;
        int errors = 0;
        StringBuilder rows = new StringBuilder("| ID | Dépôt | Kind | Sources | Résultat |\n|---|---|---|---|---|\n");
        for (JsonNode q : mapper.readTree(Files.readString(qFile, StandardCharsets.UTF_8))) {
            n++;
            String repo = q.get("repo").asString();
            Long an = "ecommerce".equals(repo) ? eco : "bankflow".equals(repo) ? bank : null;
            List<String> expected = new ArrayList<>();
            q.get("expectedSources").forEach(s -> expected.add(s.get("file").asString()));
            String result;
            ChatResponse r = null;
            try {
                if (!"*".equals(repo) && an == null) {
                    throw new IllegalStateException("analyse absente");
                }
                r = chat.ask(q.get("question").asString(), an);
            } catch (RuntimeException e) {
                errors++;
                result = "erreur : " + e.getMessage();
                rows.append("| ").append(q.get("id").asString()).append(" | ").append(repo).append(" | - | 0 | ").append(result).append(" |\n");
                if (expected.isEmpty()) {
                    nfExpected++;
                } else {
                    expectedHit++;
                }
                continue;
            }
            boolean hasSource = !r.sources().isEmpty();
            withSource += hasSource ? 1 : 0;
            if (expected.isEmpty()) {
                nfExpected++;
                boolean ok = "NOT_FOUND".equals(r.kind());
                nfOk += ok ? 1 : 0;
                result = ok ? "NOT_FOUND correct" : "NOT_FOUND attendu";
            } else {
                expectedHit++;
                boolean hit = r.sources().stream().anyMatch(s -> matches(s, expected));
                hits += hit ? 1 : 0;
                result = hit ? "hit" : "manqué";
            }
            rows.append("| ").append(q.get("id").asString()).append(" | ").append(repo).append(" | ").append(r.kind()).append(" | ")
                    .append(r.sources().size()).append(" | ").append(result).append(" |\n");
        }
        md.append("- Réponses avec au moins une source : ").append(withSource).append(" / ").append(n).append(" (").append(pct(withSource, n)).append(")\n");
        md.append("- Hit (un fichier attendu parmi les sources) : ").append(hits).append(" / ").append(expectedHit).append(" (").append(pct(hits, expectedHit)).append(")\n");
        md.append("- NOT_FOUND corrects : ").append(nfOk).append(" / ").append(nfExpected).append('\n');
        md.append("- Erreurs : ").append(errors).append('\n');
        md.append("- Exactitude des réponses : nécessite le modèle et une relecture humaine (non mesurée ici).\n\n").append(rows).append('\n');
    }

    static boolean matches(ChatSource s, List<String> expected) {
        String fp = s.filePath();
        if (fp == null) {
            return false;
        }
        for (String e : expected) {
            if (e.equals(fp) || e.endsWith("/" + fp) || fp.endsWith("/" + e)) {
                return true;
            }
            int slash = e.indexOf('/');
            if (slash > 0 && (fp.equals(e.substring(slash + 1)) || fp.endsWith("/" + e.substring(slash + 1)))) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ S5 / S6

    private void s5s6(StringBuilder md) {
        md.append("## S5 : durée des analyses\n\n");
        List<Map<String, Object>> latest = jdbc.queryForList("""
                SELECT a.id, r.full_name, a.started_at, a.finished_at FROM analyses a JOIN repos r ON r.id = a.repo_id
                WHERE a.status = 'DONE' AND a.id = (SELECT max(b.id) FROM analyses b WHERE b.repo_id = a.repo_id AND b.status = 'DONE')
                ORDER BY a.id""");
        for (Map<String, Object> a : latest) {
            md.append("- **").append(a.get("full_name")).append("** (analyse ").append(a.get("id")).append(") : ")
                    .append(seconds((String) a.get("started_at"), (String) a.get("finished_at"))).append('\n');
            for (Map<String, Object> s : jdbc.queryForList(
                    "SELECT step, status, started_at, finished_at FROM analysis_steps WHERE analysis_id = ? ORDER BY step_order", a.get("id"))) {
                md.append("  - ").append(s.get("step")).append(" [").append(s.get("status")).append("] : ")
                        .append(seconds((String) s.get("started_at"), (String) s.get("finished_at"))).append('\n');
            }
        }
        if (latest.isEmpty()) {
            md.append("Aucune analyse DONE.\n");
        }
        md.append("\n## S6 : coût IA par analyse\n\n| Analyse | Dépôt | Appels | Tokens (entrée + sortie) | Durée cumulée |\n|---|---|---|---|---|\n");
        for (Map<String, Object> a : latest) {
            Map<String, Object> c = jdbc.queryForMap("""
                    SELECT count(*) AS n, coalesce(sum(prompt_tokens),0) AS p, coalesce(sum(completion_tokens),0) AS c,
                    coalesce(sum(duration_ms),0) AS d FROM llm_calls WHERE analysis_id = ?""", a.get("id"));
            md.append("| ").append(a.get("id")).append(" | ").append(a.get("full_name")).append(" | ").append(c.get("n")).append(" | ")
                    .append(c.get("p")).append(" + ").append(c.get("c")).append(" | ").append(c.get("d")).append(" ms |\n");
        }
        md.append('\n');
    }

    private static String seconds(String start, String end) {
        if (start == null || end == null) {
            return "n/a";
        }
        try {
            return String.format("%.1f s", Duration.between(Instant.parse(start), Instant.parse(end)).toMillis() / 1000.0);
        } catch (RuntimeException e) {
            return "n/a";
        }
    }

    private static String pct(int a, int b) {
        return b == 0 ? "n/a" : String.format("%.1f %%", 100.0 * a / b);
    }
}
