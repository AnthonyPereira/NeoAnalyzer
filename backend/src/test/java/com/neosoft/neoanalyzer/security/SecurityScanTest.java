package com.neosoft.neoanalyzer.security;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class SecurityScanTest {

    @Autowired SecurityScanStep step;
    @Autowired JdbcTemplate jdbc;
    @TempDir Path dir;

    List<Map<String, Object>> scan(Map<String, String> files) throws Exception {
        long id = 7_000_000_000L + System.nanoTime() % 1_000_000_000L;
        return scan(id, files);
    }

    List<Map<String, Object>> scan(long id, Map<String, String> files) throws Exception {
        for (var e : files.entrySet()) {
            Path p = dir.resolve(e.getKey());
            Files.createDirectories(p.getParent());
            Files.writeString(p, e.getValue());
        }
        step.run(new AnalysisContext(id, 1, "t/t", "t", dir, "sha", new ArrayList<>(files.keySet())));
        return jdbc.queryForList("SELECT * FROM findings WHERE analysis_id=? AND category='SECURITY'", id);
    }

    static Map<String, String> files(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    boolean has(List<Map<String, Object>> f, String rule, String severity) {
        return f.stream().anyMatch(r -> rule.equals(r.get("rule")) && (severity == null || severity.equals(r.get("severity"))));
    }

    @Test
    void secretsAreDetectedAndNeverStoredInClear() throws Exception {
        String aws = "AKIA" + "IOSFODNN7EXAMPLE";
        String pwd = "Sup3r-Secret-Value-42";
        String pem = "-----BEGIN RSA " + "PRIVATE KEY-----";
        var f = scan(files(
                "src/main/resources/application.properties", "spring.datasource.password=" + pwd + "\nother=${DB_PASS}\nx.secret=changeme\n",
                "src/main/resources/app.yml", "aws:\n  key: " + aws + "\ndb: jdbc:postgresql://user:Hunter2Pass99@host/db\n",
                "key.pem", pem + "\nabc\n",
                "src/test/resources/test.properties", "jwt.secret=" + pwd + "\n",
                "package-lock.json", "{\"token\": \"" + pwd + "\"}"));
        assertThat(has(f, "SECRET_HARDCODED", "HIGH")).isTrue();
        assertThat(has(f, "SECRET_AWS_KEY", "CRITICAL")).isTrue();
        assertThat(has(f, "SECRET_PRIVATE_KEY", "CRITICAL")).isTrue();
        assertThat(has(f, "SECRET_URL_CREDENTIALS", "HIGH")).isTrue();
        assertThat(f.stream().filter(r -> "src/test/resources/test.properties".equals(r.get("file_path")))
                .allMatch(r -> "MEDIUM".equals(r.get("severity")))).isTrue();
        assertThat(f.stream().noneMatch(r -> "package-lock.json".equals(r.get("file_path")))).isTrue();
        assertThat(f.stream().noneMatch(r -> r.get("title").toString().contains("DB_PASS"))).isTrue();
        // aucune valeur en clair, ni dans la preuve ni dans le titre
        for (var r : f) {
            String all = r.get("evidence") + " " + r.get("title");
            assertThat(all.contains(pwd) || all.contains(aws) || all.contains("Hunter2Pass99")).isFalse();
        }
        assertThat(f.stream().filter(r -> "SECRET_HARDCODED".equals(r.get("rule"))).map(r -> r.get("evidence").toString())
                .anyMatch(e -> e.contains("****"))).isTrue();
    }

    @Test
    void detectsAdminKeysDespiteMinSuffix() {
        for (String key : new String[] {"adminPassword", "admin_password", "ADMIN_TOKEN"}) {
            assertThat(SecretRules.scanLine("a.properties", 1, key + "=Fake-Value-42", false, false)).isNotEmpty();
        }
        assertThat(SecretRules.scanLine("a.properties", 1, "password.min=Fake-Value-42", false, false)).isEmpty();
    }

    @Test
    void detectsValuesWithDelimitersWithoutLeaking() {
        for (String value : new String[] {"Fa ke9pass", "Fa,ke9pass", "Fa;ke9pass", "Fa*ke9pass"}) {
            for (var found : List.of(SecretRules.scanLine("a.properties", 1, "db.password=" + value, false, false),
                    SecretRules.scanLine("A.java", 1, "String password = \"" + value + "\";", false, true))) {
                assertThat(found).hasSize(1);
                assertThat(found.get(0).evidence()).contains("****").doesNotContain("ke9pa");
            }
        }
    }

    @Test
    void injectionsAreDetected() throws Exception {
        String java = """
                package a;
                class Repo {
                    void f(javax.persistence.EntityManager em, org.springframework.jdbc.core.JdbcTemplate jdbc, String name, String cmd) throws Exception {
                        em.createQuery("select u from User u where u.name = '" + name + "'");
                        String sql = "SELECT * FROM t WHERE n = '" + name + "'";
                        em.createNativeQuery(sql);
                        jdbc.query(String.format("select * from t where a = %s", name), null);
                        jdbc.query("select * from t where a = ?", null, name);
                        Runtime.getRuntime().exec("sh -c " + cmd);
                        Runtime.getRuntime().exec("ls");
                        new ProcessBuilder("ls", cmd);
                        new java.io.ObjectInputStream(null).readObject();
                    }
                }
                """;
        String ctrl = """
                package a;
                @org.springframework.web.bind.annotation.RestController
                class C {
                    void post(@org.springframework.web.bind.annotation.RequestBody Dto d, @jakarta.validation.Valid @org.springframework.web.bind.annotation.RequestBody Dto ok) {}
                }
                """;
        String repo = """
                package a;
                interface R {
                    @Query(value = "select * from t where n = :#{#p.name}", nativeQuery = true)
                    java.util.List<Object> a(P p);
                    @Query(value = "select * from t where n = :n", nativeQuery = true)
                    java.util.List<Object> b(String n);
                }
                """;
        var f = scan(files("src/main/java/a/Repo.java", java, "src/main/java/a/C.java", ctrl, "src/main/java/a/R.java", repo,
                "src/test/java/a/T.java", java));
        assertThat(f.stream().filter(r -> "SQL_INJECTION".equals(r.get("rule")) && "src/main/java/a/Repo.java".equals(r.get("file_path"))).count())
                .isEqualTo(3);
        assertThat(has(f, "SQL_INJECTION", "HIGH")).isTrue();
        assertThat(f.stream().filter(r -> "COMMAND_INJECTION".equals(r.get("rule"))).count()).isEqualTo(2);
        assertThat(has(f, "COMMAND_INJECTION", "CRITICAL")).isTrue();
        assertThat(has(f, "UNSAFE_DESERIALIZATION", "HIGH")).isTrue();
        assertThat(f.stream().filter(r -> "MISSING_VALIDATION".equals(r.get("rule"))).count()).isEqualTo(1);
        assertThat(f.stream().filter(r -> "src/main/java/a/R.java".equals(r.get("file_path"))).count()).isEqualTo(1);
        assertThat(f.stream().noneMatch(r -> "src/test/java/a/T.java".equals(r.get("file_path")))).isTrue();
    }

    @Test
    void springSecurityAndEndpointCrossReference() throws Exception {
        long id = 7_100_000_000L + System.nanoTime() % 1_000_000_000L;
        jdbc.update("INSERT INTO endpoints(analysis_id, http_method, path, controller_fqn, method_name, file_path, line) VALUES (?,?,?,?,?,?,?)",
                id, "GET", "/accounts/summary", "a.AC", "summary", "src/main/java/a/AC.java", 10);
        String cfg = """
                package a;
                @EnableWebSecurity
                class Sec {
                    SecurityFilterChain chain(HttpSecurity http) throws Exception {
                        http.csrf(AbstractHttpConfigurer::disable);
                        http.authorizeHttpRequests(a -> a
                            .requestMatchers(HttpMethod.GET, "/accounts/summary").permitAll()
                            .requestMatchers("/swagger-ui/**").permitAll()
                            .anyRequest().permitAll());
                        return http.build();
                    }
                    CorsConfigurationSource cors() {
                        var c = new CorsConfiguration();
                        c.setAllowedOriginPatterns(List.of("*"));
                        c.setAllowCredentials(true);
                        return null;
                    }
                }
                """;
        var f = scan(id, files("src/main/java/a/Sec.java", cfg, "src/main/java/a/Web.java",
                "package a;\n@CrossOrigin\n@RestController\nclass W { void m(@RequestBody D d) {} }\n"));
        var permit = f.stream().filter(r -> "PERMIT_ALL".equals(r.get("rule"))).toList();
        assertThat(permit).hasSize(2);
        assertThat(permit.stream().anyMatch(r -> "HIGH".equals(r.get("severity")) && r.get("extra").toString().contains("/accounts/summary")
                && r.get("extra").toString().contains("AC.java"))).isTrue();
        assertThat(permit.stream().anyMatch(r -> "LOW".equals(r.get("severity")))).isTrue();
        assertThat(has(f, "PERMIT_ALL_ANY", "HIGH")).isTrue();
        assertThat(has(f, "CSRF_DISABLED", "MEDIUM")).isTrue();
        assertThat(has(f, "CORS_PERMISSIVE", "HIGH")).isTrue();
        assertThat(has(f, "CROSS_ORIGIN_OPEN", "MEDIUM")).isTrue();
        assertThat(has(f, "NO_SECURITY_CONFIG", null)).isFalse();
    }

    @Test
    void missingSecurityConfigurationIsReportedAtRepositoryLevel() throws Exception {
        var f = scan(files("src/main/java/a/C.java", "package a;\n@RestController\nclass C {}\n"));
        var r = f.stream().filter(x -> "NO_SECURITY_CONFIG".equals(x.get("rule"))).findFirst().orElseThrow();
        assertThat(r.get("severity")).isEqualTo("MEDIUM");
        assertThat(r.get("file_path")).isNull();
    }

    @Test
    void cryptoAndConfigurationRules() throws Exception {
        String java = """
                package a;
                class TokenService {
                    java.util.Random r = new java.util.Random();
                    void f(String password, org.slf4j.Logger log) throws Exception {
                        java.security.MessageDigest.getInstance("MD5");
                        java.security.MessageDigest.getInstance("SHA-256");
                        javax.crypto.Cipher.getInstance("AES/ECB/PKCS5Padding");
                        javax.crypto.Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
                        javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
                        Object e = NoOpPasswordEncoder.getInstance();
                        double d = Math.random();
                        log.info("login {}", password);
                        log.info("started");
                    }
                }
                """;
        var f = scan(files("src/main/java/a/TokenService.java", java,
                "src/main/resources/application.yml", "server:\n  error:\n    include-stacktrace: always\nmanagement:\n  endpoints:\n    web:\n      exposure:\n        include: \"*\"\nspring:\n  jpa:\n    show-sql: true\n",
                "src/main/resources/application.properties", "debug=true\n"));
        assertThat(f.stream().filter(r -> "WEAK_HASH".equals(r.get("rule"))).count()).isEqualTo(1);
        assertThat(has(f, "WEAK_CIPHER", "HIGH")).isTrue();
        assertThat(f.stream().filter(r -> "WEAK_CIPHER".equals(r.get("rule"))).count()).isEqualTo(1);
        assertThat(has(f, "WEAK_PASSWORD_ENCODER", "HIGH")).isTrue();
        assertThat(f.stream().filter(r -> "INSECURE_RANDOM".equals(r.get("rule"))).count()).isEqualTo(2);
        assertThat(f.stream().filter(r -> "SENSITIVE_LOGGING".equals(r.get("rule"))).count()).isEqualTo(1);
        assertThat(has(f, "STACKTRACE_EXPOSED", "MEDIUM")).isTrue();
        assertThat(has(f, "ACTUATOR_EXPOSED", "MEDIUM")).isTrue();
        assertThat(has(f, "SHOW_SQL", "LOW")).isTrue();
        assertThat(has(f, "DEBUG_ENABLED", "MEDIUM")).isTrue();
    }

    @Test
    void permitAllSeverityAccountsForCoveredEndpoints() throws Exception {
        String cfg = """
                package a;
                @EnableWebSecurity
                class Sec {
                    SecurityFilterChain chain(HttpSecurity http) throws Exception {
                        http.authorizeHttpRequests(a -> a.requestMatchers("/api/**").permitAll());
                        return http.build();
                    }
                }
                """;
        long withEndpoint = 7_150_000_000L + System.nanoTime() % 1_000_000_000L;
        jdbc.update("INSERT INTO endpoints(analysis_id, http_method, path, controller_fqn, method_name, file_path, line) VALUES (?,?,?,?,?,?,?)",
                withEndpoint, "GET", "/api/accounts/summary", "a.AC", "summary", "src/main/java/a/AC.java", 10);
        var with = scan(withEndpoint, files("src/main/java/a/Sec.java", cfg));
        assertThat(with.stream().filter(r -> "PERMIT_ALL".equals(r.get("rule")))
                .allMatch(r -> "HIGH".equals(r.get("severity")))).isTrue();
        var without = scan(files("src/main/java/a/Sec.java", cfg));
        assertThat(without.stream().filter(r -> "PERMIT_ALL".equals(r.get("rule")))
                .allMatch(r -> "LOW".equals(r.get("severity")))).isTrue();
    }

    @Test
    void rescanReplacesPreviousFindingsWithoutDuplicates() throws Exception {
        long id = 7_200_000_000L + System.nanoTime() % 1_000_000_000L;
        var files = files("a.properties", "api.password=Zz9-Long-Value-123\n");
        int first = scan(id, files).size();
        assertThat(scan(id, files)).hasSize(first);
    }
}
