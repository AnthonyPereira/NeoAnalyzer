package com.neosoft.poc.security;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.neosoft.poc.pipeline.AnalysisContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Vérification réelle : scan de bankflow (branche poc-security-demo) comparé aux 8 failles plantées, et de ecommerce.
 * Écrit eval/results/security-scan.md (aucune valeur de secret).
 */
@SpringBootTest
@EnabledIf("reposPresent")
class RealReposScanTest {

    static final Path WORKSPACE = Path.of("../../POC-neosoft/workspace/gt").toAbsolutePath().normalize();
    static final Path FALLBACK = Path.of("C:/Users/antho/Desktop/projet/POC-neosoft/workspace/gt");
    static final Map<String, String[]> RULES = Map.of(
            "SQL_INJECTION", new String[] {"SQL_INJECTION"},
            "HARDCODED_SECRET", new String[] {"SECRET_"},
            "UNPROTECTED_ENDPOINT", new String[] {"PERMIT_ALL"},
            "WEAK_PASSWORD_HASH", new String[] {"WEAK_HASH", "WEAK_PASSWORD_ENCODER"},
            "INSECURE_RANDOM", new String[] {"INSECURE_RANDOM"},
            "CORS_PERMISSIVE", new String[] {"CORS_PERMISSIVE"},
            "COMMAND_INJECTION", new String[] {"COMMAND_INJECTION"},
            "SENSITIVE_LOGGING", new String[] {"SENSITIVE_LOGGING"});

    @Autowired SecurityScanStep step;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;

    static Path root() {
        return Files.isDirectory(WORKSPACE) ? WORKSPACE : FALLBACK;
    }

    static boolean reposPresent() {
        return Files.isDirectory(root().resolve("bankflow")) && Files.isDirectory(root().resolve("ecommerce"));
    }

    long scan(Path repo, String name) throws IOException {
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES (?, ?, 'LOCAL')", "real/" + name + System.nanoTime(), name);
        Long repoId = jdbc.queryForObject("SELECT max(id) FROM repos", Long.class);
        jdbc.update("INSERT INTO analyses(repo_id, status, local_path) VALUES (?, 'DONE', ?)", repoId, repo.toString());
        long analysisId = jdbc.queryForObject("SELECT max(id) FROM analyses", Long.class);
        List<String> files;
        try (Stream<Path> s = Files.walk(repo)) {
            files = s.filter(Files::isRegularFile).map(p -> repo.relativize(p).toString().replace('\\', '/'))
                    .filter(p -> !p.startsWith(".git/") && !p.contains("/node_modules/") && !p.startsWith("node_modules/")
                            && !p.contains("/target/") && !p.startsWith("target/") && !p.contains("/.git/"))
                    .toList();
        }
        step.run(new AnalysisContext(analysisId, repoId, "real/" + name, name, repo, "test", files));
        return analysisId;
    }

    Map<String, Integer> counts(long analysisId) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (String s : List.of("CRITICAL", "HIGH", "MEDIUM", "LOW")) {
            m.put(s, jdbc.queryForObject("SELECT count(*) FROM findings WHERE analysis_id=? AND severity=?", Integer.class,
                    analysisId, s));
        }
        return m;
    }

    @Test
    void scansBankflowAndEcommerce() throws Exception {
        Path bank = root().resolve("bankflow");
        long bankId = scan(bank, "bankflow");
        JsonNode planted = mapper.readTree(Files.readString(Path.of("../eval/ground_truth/bankflow-planted.json")));
        StringBuilder detail = new StringBuilder();
        int detected = 0;
        int total = 0;
        for (JsonNode v : planted.path("vulnerabilities")) {
            total++;
            String file = v.path("file").asString();
            int line = v.path("line").asInt();
            String[] prefixes = RULES.get(v.path("type").asString());
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT rule, start_line, end_line, severity FROM findings WHERE analysis_id=? AND file_path=?", bankId, file);
            Map<String, Object> hit = null;
            for (Map<String, Object> r : rows) {
                int s = ((Number) r.get("start_line")).intValue();
                int e = ((Number) r.get("end_line")).intValue();
                boolean near = s <= line + 3 && e >= line - 3;
                boolean rule = false;
                for (String p : prefixes) {
                    rule |= r.get("rule").toString().startsWith(p);
                }
                if (near && rule) {
                    hit = r;
                    break;
                }
            }
            if (hit != null) {
                detected++;
            }
            detail.append("| ").append(v.path("id").asString()).append(" | ").append(v.path("type").asString()).append(" | `")
                    .append(file.substring(file.lastIndexOf('/') + 1)).append(":").append(line).append("` | ")
                    .append(hit != null ? "oui (" + hit.get("rule") + ", " + hit.get("severity") + ")" : "NON").append(" |\n");
        }
        Map<String, Integer> bankCounts = counts(bankId);
        long ecoId = scan(root().resolve("ecommerce"), "ecommerce");
        Map<String, Integer> ecoCounts = counts(ecoId);

        StringBuilder md = new StringBuilder("# Scan de sécurité déterministe : vérification réelle\n\n");
        md.append("Pré-audit automatique (règles E6-01, E6-03, E6-04, E6-05). Aucune valeur de secret n'apparaît dans ce fichier.\n\n");
        md.append("## bankflow (branche poc-security-demo) : failles plantées\n\nTaux de détection : **").append(detected)
                .append("/").append(total).append("**\n\n| Id | Type | Emplacement | Détectée |\n|---|---|---|---|\n").append(detail);
        md.append("\nConstats par sévérité : ").append(bankCounts).append("\n\n## ecommerce (rapport seulement)\n\nConstats par sévérité : ")
                .append(ecoCounts).append("\n\nSecrets détectés (fichier:ligne, valeur masquée) :\n\n");
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT file_path, start_line, rule, severity FROM findings WHERE analysis_id=? AND rule LIKE 'SECRET_%'"
                        + " ORDER BY file_path, start_line", ecoId)) {
            md.append("- `").append(r.get("file_path")).append(":").append(r.get("start_line")).append("` ")
                    .append(r.get("rule")).append(" ").append(r.get("severity")).append('\n');
        }
        md.append("\nRépartition par règle (bankflow) : ").append(ruleCounts(bankId)).append("\n\nRépartition par règle (ecommerce) : ")
                .append(ruleCounts(ecoId)).append("\n");
        Path out = Path.of("../eval/results/security-scan.md");
        if (Boolean.getBoolean("eval.write")) {
            Files.createDirectories(out.getParent());
            Files.writeString(out, md.toString());
        } else {
            System.out.println(md);
        }

        // aucun secret en clair dans les preuves enregistrées
        for (String evidence : jdbc.queryForList("SELECT evidence FROM findings WHERE analysis_id IN (?,?) AND evidence IS NOT NULL",
                String.class, bankId, ecoId)) {
            assertThat(evidence).doesNotContain("sk-demo-9f2c41e7a05b48d1b6c3e8a2");
        }
        // ecommerce : aucune valeur de propriété sensible lue dans le fichier ne doit survivre dans les preuves (sans l'afficher)
        Path props = root().resolve("ecommerce/src/main/resources/application.properties");
        if (Files.exists(props)) {
            boolean leaked = false;
            for (String l : Files.readAllLines(props)) {
                int eq = l.indexOf('=');
                if (eq > 0 && l.substring(0, eq).toLowerCase().matches(".*(password|secret|token|key).*")) {
                    String value = l.substring(eq + 1).strip();
                    if (value.length() >= 6) {
                        for (String evidence : jdbc.queryForList("SELECT evidence FROM findings WHERE analysis_id=? AND evidence IS NOT NULL",
                                String.class, ecoId)) {
                            leaked |= evidence.contains(value);
                        }
                    }
                }
            }
            assertThat(leaked).as("valeur de secret ecommerce présente en clair dans les preuves").isFalse();
        }
        assertThat(detected).as("failles plantées détectées").isGreaterThanOrEqualTo(7);
    }

    Map<String, Integer> ruleCounts(long id) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT rule, count(*) n FROM findings WHERE analysis_id=? GROUP BY rule ORDER BY n DESC", id)) {
            m.put((String) r.get("rule"), ((Number) r.get("n")).intValue());
        }
        return m;
    }
}
