package com.neosoft.poc.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import com.neosoft.poc.pipeline.AnalysisContext;
import com.neosoft.poc.pipeline.AnalysisStep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** E6-01, E6-03, E6-04, E6-05 : scan déterministe de sécurité (secrets, injections, Spring Security, crypto, config). */
@Component
public class SecurityScanStep implements AnalysisStep {

    private static final Logger log = LoggerFactory.getLogger(SecurityScanStep.class);
    private static final long MAX_BYTES = 2_000_000;
    private static final Pattern BINARY_EXT = Pattern.compile(
            "(?i).*\\.(png|jpe?g|gif|bmp|ico|svg|webp|pdf|zip|jar|war|class|gz|tgz|7z|rar|exe|dll|so|dylib|woff2?|ttf|eot|otf|mp[34]|mov|avi|bin|dat|db|sqlite|map|min\\.js|min\\.css|lock|docx?|xlsx?|pptx?|keystore|jks|p12|pfx)$");
    private static final Pattern LOCKFILE = Pattern.compile(
            "(?i)(^|.*/)(package-lock\\.json|yarn\\.lock|pnpm-lock\\.yaml|npm-shrinkwrap\\.json|composer\\.lock|Gemfile\\.lock|poetry\\.lock|Pipfile\\.lock|go\\.sum|gradle\\.lockfile|packages\\.lock\\.json|Cargo\\.lock)$");
    private static final Pattern TEST_PATH = Pattern
            .compile("(^|.*/)(src/test/|__tests__/|e2e/).*|.*\\.(spec|test)\\.(ts|js|tsx)$");
    private static final Pattern CODE_EXT = Pattern.compile(
            "(?i).*\\.(java|kt|ts|tsx|js|jsx|json|py|cs|php|go|rb|c|cpp|h|hpp|scala|groovy|vue|html)$");

    private final JdbcTemplate jdbc;
    private final FindingStore store;
    private final JavaRules javaRules;

    public SecurityScanStep(JdbcTemplate jdbc, FindingStore store, JsonMapper mapper) {
        this.jdbc = jdbc;
        this.store = store;
        this.javaRules = new JavaRules(mapper);
    }

    @Override
    public String name() {
        return "Scan sécurité";
    }

    @Override
    public int order() {
        return 300;
    }

    @Override
    public void run(AnalysisContext ctx) {
        List<JavaRules.Endpoint> endpoints = loadEndpoints(ctx.analysisId());
        JavaRules.RepoFlags flags = new JavaRules.RepoFlags();
        Map<String, ScanFinding> unique = new LinkedHashMap<>();
        StringBuilder buildFiles = new StringBuilder();

        for (String path : ctx.files()) {
            if (BINARY_EXT.matcher(path).matches() || LOCKFILE.matcher(path).matches()) {
                continue;
            }
            String content = read(ctx.repoDir().resolve(path));
            if (content == null) {
                continue;
            }
            String lower = path.toLowerCase(Locale.ROOT);
            if (lower.endsWith("pom.xml") || lower.contains("build.gradle")) {
                buildFiles.append(content);
            }
            List<String> lines = content.lines().toList();
            boolean test = TEST_PATH.matcher(path).matches();
            boolean code = CODE_EXT.matcher(path).matches();
            List<ScanFinding> found = new ArrayList<>();
            for (int i = 0; i < lines.size(); i++) {
                found.addAll(SecretRules.scanLine(path, i + 1, lines.get(i), test, code));
            }
            if (!test) {
                if (lower.endsWith(".java")) {
                    try {
                        found.addAll(javaRules.scan(path, content, lines, endpoints, flags));
                    } catch (RuntimeException e) {
                        log.warn("Analyse AST impossible pour {} : {}", path, e.getClass().getSimpleName());
                    }
                } else if (lower.endsWith(".properties") || lower.endsWith(".yml") || lower.endsWith(".yaml")) {
                    found.addAll(ConfigRules.scan(path, lines));
                }
            }
            for (ScanFinding f : found) {
                unique.putIfAbsent(f.rule() + "|" + f.filePath() + "|" + f.startLine(), f);
            }
        }

        boolean endpointsExist = !endpoints.isEmpty() || flags.controllerSeen;
        if (endpointsExist && !flags.securityConfigSeen && !hasSecurityDependency(ctx.analysisId(), buildFiles.toString())) {
            unique.putIfAbsent("NO_SECURITY_CONFIG|null|null", new ScanFinding("NO_SECURITY_CONFIG",
                    "Aucune configuration Spring Security alors que des endpoints sont exposés", "MEDIUM", null, null, null,
                    "Aucune classe de configuration de sécurité ni dépendance spring-boot-starter-security détectée.",
                    "CWE-306", null));
        }
        store.replaceSecurityFindings(ctx.analysisId(), new ArrayList<>(unique.values()));
        log.info("Scan sécurité de l'analyse {} : {} constats", ctx.analysisId(), unique.size());
    }

    private boolean hasSecurityDependency(long analysisId, String buildText) {
        if (buildText.contains("spring-boot-starter-security") || buildText.contains("spring-security")) {
            return true;
        }
        if (!tableExists("dependencies")) {
            return false;
        }
        Integer n = jdbc.queryForObject(
                "SELECT count(*) FROM dependencies WHERE analysis_id=? AND (name LIKE '%spring-boot-starter-security%' OR name LIKE '%spring-security%')",
                Integer.class, analysisId);
        return n != null && n > 0;
    }

    private List<JavaRules.Endpoint> loadEndpoints(long analysisId) {
        if (!tableExists("endpoints")) {
            return List.of();
        }
        return jdbc.query("SELECT http_method, path, file_path, line FROM endpoints WHERE analysis_id=?",
                (rs, i) -> new JavaRules.Endpoint(rs.getString(1), rs.getString(2), rs.getString(3),
                        (Integer) rs.getObject(4)),
                analysisId);
    }

    private boolean tableExists(String table) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM sqlite_master WHERE type='table' AND name=?", Integer.class, table);
        return n != null && n > 0;
    }

    private static String read(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_BYTES) {
                return null;
            }
            byte[] bytes = Files.readAllBytes(file);
            int probe = Math.min(bytes.length, 8000);
            for (int i = 0; i < probe; i++) {
                if (bytes[i] == 0) {
                    return null;
                }
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Insère les constats dans la table findings. */
    @Component
    public static class FindingStore {
        private final JdbcTemplate jdbc;

        public FindingStore(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        void replaceSecurityFindings(long analysisId, List<ScanFinding> findings) {
            jdbc.update("DELETE FROM findings WHERE analysis_id=? AND category='SECURITY'", analysisId);
            String now = Instant.now().toString();
            for (ScanFinding f : findings) {
                jdbc.update("INSERT INTO findings(analysis_id, category, rule, title, severity, file_path, start_line, end_line,"
                        + " evidence, principle, status, extra, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,'TODO',?,?)",
                        analysisId, "SECURITY", f.rule(), f.title(), f.severity(), f.filePath(), f.startLine(), f.endLine(),
                        f.evidence(), f.cwe(), f.extra(), now);
            }
        }
    }
}
