package com.neosoft.neoanalyzer.inventory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.neosoft.neoanalyzer.llm.ChatMessage;
import com.neosoft.neoanalyzer.llm.LlmCallContext;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import com.neosoft.neoanalyzer.pipeline.StepSkippedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class InventoryDbTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryStep inventoryStep;
    @Autowired DomainStep domainStep;
    @Autowired InventoryQueries queries;
    @MockitoBean LlmClient llm;
    @MockitoBean EolChecker eol;
    @TempDir Path dir;

    long repoId;
    long analysisId;
    String repoName;

    @BeforeEach
    void setUp() throws Exception {
        repoName = "inv-" + System.nanoTime();
        jdbc.update("INSERT INTO repos(full_name, name, languages, pushed_at, source) VALUES (?, ?, ?, '2026-01-01T00:00:00Z', 'LOCAL')",
                "test/" + repoName, repoName, "{\"Java\": 9000, \"TypeScript\": 3000}");
        repoId = jdbc.queryForObject("SELECT max(id) FROM repos", Long.class);
        jdbc.update("INSERT INTO analyses(repo_id, status, commit_sha) VALUES (?, 'DONE', 'abc')", repoId);
        analysisId = jdbc.queryForObject("SELECT max(id) FROM analyses", Long.class);
        Files.writeString(dir.resolve("pom.xml"), """
                <project>
                  <parent><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-parent</artifactId><version>3.3.0</version></parent>
                  <dependencies>
                    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-web</artifactId></dependency>
                  </dependencies>
                </project>""");
        Files.writeString(dir.resolve("README.md"), "# Banque\nGestion de comptes. password=SuperSecretValue123\n");
        Files.createDirectories(dir.resolve("src/main/java/app"));
        Files.writeString(dir.resolve("src/main/java/app/A.java"), "class A {}");
        jdbc.update("INSERT INTO files(analysis_id, path, language, lines) VALUES (?, 'src/main/java/app/A.java', 'Java', 10)", analysisId);
    }

    private AnalysisContext ctx() {
        return new AnalysisContext(analysisId, repoId, "test/" + repoName, repoName, dir, "abc",
                List.of("pom.xml", "README.md", "src/main/java/app/A.java"));
    }

    @Test
    void inventoryStepWritesStackAndDependencies() {
        when(eol.check(any())).thenReturn(List.of(new EolChecker.EolCheck("Spring Boot", "3.3.0", "2025-05-01", "EOL",
                "https://endoflife.date/api/spring-boot.json", "2026-01-01T00:00:00Z")));
        inventoryStep.run(ctx());
        inventoryStep.run(ctx());  // idempotent

        assertEquals("Inventaire", inventoryStep.name());
        assertEquals(100, inventoryStep.order());
        List<String> langs = jdbc.queryForList("SELECT name FROM repo_stack WHERE analysis_id = ? AND kind = 'LANGUAGE' ORDER BY id", String.class, analysisId);
        assertEquals(List.of("Java", "TypeScript"), langs);
        assertEquals("3.3.0", jdbc.queryForObject("SELECT version FROM repo_stack WHERE analysis_id = ? AND name = 'Spring Boot'", String.class, analysisId));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM dependencies WHERE analysis_id = ?", Integer.class, analysisId));
        assertEquals("EOL", jdbc.queryForObject("SELECT status FROM eol_checks WHERE analysis_id = ?", String.class, analysisId));
    }

    @Test
    void languagesFallBackToFileLines() {
        jdbc.update("UPDATE repos SET languages = NULL WHERE id = ?", repoId);
        jdbc.update("INSERT INTO files(analysis_id, path, language, lines) VALUES (?, 'x.ts', 'TypeScript', 50)", analysisId);
        jdbc.update("INSERT INTO files(analysis_id, path, language, lines) VALUES (?, 'package-lock.json', 'lockfile', 5000)", analysisId);
        inventoryStep.run(ctx());
        List<String> langs = jdbc.queryForList("SELECT name FROM repo_stack WHERE analysis_id = ? AND kind = 'LANGUAGE' ORDER BY id", String.class, analysisId);
        assertEquals(List.of("TypeScript", "Java"), langs);
    }

    @Test
    void domainStepSkippedWhenLlmNotConfigured() throws Exception {
        when(llm.isConfigured()).thenReturn(false);
        assertThrows(StepSkippedException.class, () -> domainStep.run(ctx()));
        verify(llm, never()).chatJson(any(), any(), any());
        assertEquals(250, domainStep.order());
    }

    @Test
    @SuppressWarnings("unchecked")
    void domainStepStoresProfileAndMasksSecrets() throws Exception {
        inventoryStep.run(ctx());
        when(llm.isConfigured()).thenReturn(true);
        RepoProfile profile = new RepoProfile("Application bancaire.", "Application bancaire pour les clients particuliers.",
                "Banque", List.of("Comptes"), "HIGH", List.of("README.md"));
        when(llm.chatJson(any(), eq(RepoProfile.class), any(LlmCallContext.class))).thenReturn(profile);

        domainStep.run(ctx());
        domainStep.run(ctx());  // upsert

        ArgumentCaptor<List<ChatMessage>> captor = ArgumentCaptor.forClass(List.class);
        verify(llm, org.mockito.Mockito.atLeastOnce()).chatJson(captor.capture(), eq(RepoProfile.class), any());
        String prompt = captor.getValue().get(1).content();
        assertTrue(prompt.contains("Gestion de comptes"));
        assertFalse(prompt.contains("SuperSecretValue123"));
        assertTrue(prompt.contains("src/main/java/"));
        assertTrue(prompt.contains("Spring Boot"));
        assertTrue(captor.getValue().get(0).content().contains("detailedSummary"));
        assertTrue(captor.getValue().get(0).content().contains("indéterminé"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM ai_results WHERE analysis_id = ? AND kind = 'REPO_PROFILE'", Integer.class, analysisId));
        assertEquals("Application bancaire pour les clients particuliers.", queries.profile(analysisId).get("detailedSummary"));
    }

    @Test
    void detailedSummaryIsRequiredAndBounded() {
        jakarta.validation.Validator v = jakarta.validation.Validation.buildDefaultValidatorFactory().getValidator();
        assertFalse(v.validate(new RepoProfile("s", null, "d", List.of(), "LOW", List.of())).isEmpty());
        assertFalse(v.validate(new RepoProfile("s", "x".repeat(3001), "d", List.of(), "LOW", List.of())).isEmpty());
        assertTrue(v.validate(new RepoProfile("s", "indéterminé", "d", List.of(), "LOW", List.of())).isEmpty());
    }

    @Test
    void undeterminedIsNormalizedAndCatalogFallsBackToShortSummary() {
        for (String s : List.of("indéterminé", "Indéterminé.", " « INDETERMINE » ")) {
            assertTrue(RepoProfile.isUndetermined(s), s);
        }
        assertFalse(RepoProfile.isUndetermined("Application indéterminée dans son usage."));
        assertEquals("court", InventoryQueries.buildCatalogPreview(new RepoProfile("court", "Indéterminé.", "d", List.of(), "LOW", List.of())));
        assertEquals("long", InventoryQueries.buildCatalogPreview(new RepoProfile("court", "long", "d", List.of(), "LOW", List.of())));
        String preview = InventoryQueries.buildCatalogPreview(new RepoProfile("court", "x".repeat(500), "d", List.of(), "LOW", List.of()));
        assertEquals(200, preview.length());
        assertTrue(preview.endsWith("…"));
    }

    @Test
    void profileExposesUndeterminedShaAndArchitectureLink() {
        jdbc.update("INSERT INTO ai_results(analysis_id, kind, item_key, json, created_at) VALUES (?, 'REPO_PROFILE', '', ?, 'now')", analysisId,
                "{\"summary\":\"s\",\"detailedSummary\":\"Indéterminé\",\"domain\":\"d\",\"keyFeatures\":[],\"confidence\":\"LOW\",\"evidence\":[]}");
        jdbc.update("INSERT INTO ai_results(analysis_id, kind, item_key, json, created_at) VALUES (?, 'ARCHITECTURE_SUMMARY', '', '{}', 'now')", analysisId);
        jdbc.update("UPDATE analyses SET commit_sha = 'abc123' WHERE id = ?", analysisId);
        Map<String, Object> p = queries.profile(analysisId);
        assertEquals(true, p.get("undetermined"));
        assertEquals(null, p.get("detailedSummary"));
        assertEquals("abc123", p.get("commitSha"));
        assertEquals(true, p.get("hasArchitectureSummary"));
    }

    @Test
    void inventoryEndpointCatalogMapAndRisk() throws Exception {
        jdbc.update("INSERT INTO repo_stack(analysis_id, kind, name, version, source_file, source_line) VALUES (?, 'LANGUAGE', 'Java', NULL, NULL, NULL)", analysisId);
        jdbc.update("INSERT INTO repo_stack(analysis_id, kind, name, version, source_file, source_line) VALUES (?, 'FRAMEWORK', 'Spring Boot', '3.3.0', 'pom.xml', 3)", analysisId);
        jdbc.update("INSERT INTO repo_stack(analysis_id, kind, name, version, source_file, source_line) VALUES (?, 'CICD', 'Docker', NULL, 'Dockerfile', 1)", analysisId);
        jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version, scope, source_file, source_line) VALUES (?, 'Maven', 'a:b', '1.0', 'compile', 'pom.xml', 9)", analysisId);
        jdbc.update("INSERT INTO eol_checks(analysis_id, product, version, status) VALUES (?, 'Spring Boot', '3.3.0', 'EOL')", analysisId);
        jdbc.update("INSERT INTO ai_results(analysis_id, kind, item_key, json, created_at) VALUES (?, 'REPO_PROFILE', '', ?, 'now')", analysisId,
                "{\"summary\":\"s\",\"domain\":\"Banque\",\"keyFeatures\":[\"f\"],\"confidence\":\"LOW\",\"evidence\":[\"e\"]}");
        for (String[] f : new String[][] {{"CRITICAL", "TODO"}, {"HIGH", "CONFIRMED"}, {"MEDIUM", "FALSE_POSITIVE"}}) {
            jdbc.update("INSERT INTO findings(analysis_id, category, rule, title, severity, status, created_at) VALUES (?, 'SECURITY', 'R', 't', ?, ?, 'now')",
                    analysisId, f[0], f[1]);
        }
        for (int i = 0; i < 300; i++) {  // score très élevé : reste dans le top 5 malgré une base partagée
            jdbc.update("INSERT INTO findings(analysis_id, category, rule, title, severity, status, created_at) VALUES (?, 'SECURITY', 'R', 't', 'CRITICAL', 'TODO', 'now')", analysisId);
        }
        jdbc.update("INSERT INTO findings(analysis_id, category, rule, title, severity, status, created_at) VALUES (?, 'QUALITY', 'R', 't', 'CRITICAL', 'TODO', 'now')", analysisId);
        jdbc.update("INSERT INTO vulnerabilities(analysis_id, ecosystem, name, version, vuln_id, severity) VALUES (?, 'Maven', 'a:b', '1.0', 'CVE-1', 'LOW')", analysisId);

        mvc.perform(get("/api/analyses/{id}/inventory", analysisId))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.stack", hasSize(2)))
           .andExpect(jsonPath("$.cicd[0].name").value("Docker"))
           .andExpect(jsonPath("$.dependencies[0].name").value("a:b"))
           .andExpect(jsonPath("$.dependencies[0].direct").value(true))
           .andExpect(jsonPath("$.profile.aiGenerated").value(true))
           .andExpect(jsonPath("$.profile.domain").value("Banque"))
           .andExpect(jsonPath("$.profile.hasArchitectureSummary").value(false))
           .andExpect(jsonPath("$.eol[0].status").value("EOL"));

        mvc.perform(get("/api/analyses/{id}/inventory", 99999999)).andExpect(status().isNotFound());

        mvc.perform(get("/api/inventory/catalog")).andExpect(status().isOk());
        Map<String, Object> entry = queries.listCatalog().stream().filter(m -> repoName.equals(m.get("name"))).findFirst().orElseThrow();
        assertEquals(3016, entry.get("riskScore"));   // 10*301 + 5 + 1 (faux positif et QUALITY exclus)
        assertEquals("Banque", entry.get("domain"));
        assertEquals("s", entry.get("summary"));   // ancienne fiche sans résumé détaillé : repli sur le résumé court
        assertEquals(1, ((Number) entry.get("fileCount")).intValue());
        assertEquals(analysisId, ((Number) entry.get("analysisId")).longValue());

        mvc.perform(get("/api/inventory/map"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.nodes[?(@.id=='app:" + repoId + "')].type", hasItem("APP")))
           .andExpect(jsonPath("$.nodes[?(@.id=='tech:FRAMEWORK:Spring Boot')].type", hasItem("TECH")))
           .andExpect(jsonPath("$.edges[?(@.from=='app:" + repoId + "')].to", hasItem("tech:FRAMEWORK:Spring Boot")))
           .andExpect(jsonPath("$.edges[?(@.from=='app:" + repoId + "')].to", hasItem("tech:LANGUAGE:Java")));

        mvc.perform(get("/api/dashboard"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.repoCount").isNumber())
           .andExpect(jsonPath("$.analyzedCount").isNumber())
           .andExpect(jsonPath("$.frameworks['Spring Boot']").isNumber())
           .andExpect(jsonPath("$.byDomain.Banque").isNumber())
           .andExpect(jsonPath("$.criticalFindings").isNumber())
           .andExpect(jsonPath("$.vulnerableDependencies").isNumber())
           .andExpect(jsonPath("$.topRisks[?(@.analysisId==" + analysisId + ")].riskScore", hasItem(3016)));

        List<InventoryQueries.TechUsage> usage = queries.reposUsing("spring boot");
        assertTrue(usage.stream().anyMatch(u -> u.repoName().equals(repoName) && "3.3.0".equals(u.version())
                && "pom.xml".equals(u.sourceFile()) && u.analysisId() == analysisId));
        assertTrue(queries.reposUsing("a:b").stream().anyMatch(u -> u.repoName().equals(repoName)));
        assertTrue(queries.reposUsing("   ").isEmpty());
    }

    @Test
    void techSearchMatchesWholeNamesOrSegmentsOnly() {
        // I10 : « Java » ne doit pas remonter JavaScript, « react » ne doit pas remonter reactor-core
        jdbc.update("INSERT INTO repo_stack(analysis_id, kind, name, source_file) VALUES (?, 'LANGUAGE', 'JavaScript', 'package.json')", analysisId);
        jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version, scope, source_file) VALUES (?, 'Maven', 'reactor-core', '3.5.0', 'compile', 'pom.xml')", analysisId);

        // « JavaScript » (nom entier) est trouvé
        assertTrue(queries.reposUsing("JavaScript").stream().anyMatch(u -> u.analysisId() == analysisId));
        // mais « Java » ne remonte pas JavaScript, et « react » ne remonte pas reactor-core
        assertTrue(queries.reposUsing("Java").stream().noneMatch(u -> u.analysisId() == analysisId));
        assertTrue(queries.reposUsing("react").stream().noneMatch(u -> u.analysisId() == analysisId));

        jdbc.update("INSERT INTO repo_stack(analysis_id, kind, name, source_file) VALUES (?, 'FRAMEWORK', 'React', 'package.json')", analysisId);
        // un segment entier correspond : « React » est trouvé par « react »
        assertTrue(queries.reposUsing("react").stream().anyMatch(u -> u.analysisId() == analysisId));
        // alias : « js » retrouve « JavaScript »
        assertTrue(queries.reposUsing("js").stream().anyMatch(u -> u.analysisId() == analysisId));
    }

    @Test
    void techSearchMatchesConsecutiveSegments() {
        // I : « spring-boot » retrouve spring-boot-starter-web, « jackson-databind » retrouve jackson-databind
        jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version, scope, source_file) "
                + "VALUES (?, 'Maven', 'org.springframework.boot:spring-boot-starter-web', '3.3.0', 'compile', 'pom.xml')", analysisId);
        jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version, scope, source_file) "
                + "VALUES (?, 'Maven', 'com.fasterxml.jackson.core:jackson-databind', '2.17.0', 'compile', 'pom.xml')", analysisId);

        assertTrue(queries.reposUsing("spring-boot").stream().anyMatch(u -> u.analysisId() == analysisId));
        assertTrue(queries.reposUsing("jackson-databind").stream().anyMatch(u -> u.analysisId() == analysisId));
        assertTrue(queries.reposUsing("boot-starter").stream().anyMatch(u -> u.analysisId() == analysisId));
        // un terme sans rapport ne remonte rien
        assertTrue(queries.reposUsing("spring-boot-inexistant").stream().noneMatch(u -> u.analysisId() == analysisId));
    }

    @Test
    void evidenceIsFilteredAgainstFilesAndJavaTypes() {
        // I14 : les evidence du modèle sont filtrées contre files et java_types
        jdbc.update("INSERT INTO java_types(analysis_id, fqn, package, name, kind, file_path) VALUES (?, 'app.Pay', 'app', 'Pay', 'CLASS', 'src/main/java/app/Pay.java')", analysisId);
        RepoProfile before = new RepoProfile("s", "détail", "Banque",
                List.of("f1"), "HIGH",
                List.of("src/main/java/app/A.java", "app.Pay", "Pay.java", "invente.txt", "./src/main/java/app/A.java"));
        RepoProfile after = domainStep.filterEvidence(before, analysisId);
        assertEquals(List.of("src/main/java/app/A.java", "app.Pay", "Pay.java", "./src/main/java/app/A.java"), after.evidence());
        // les autres champs sont conservés
        assertEquals("Banque", after.domain());
        assertEquals("HIGH", after.confidence());
    }

    @Test
    void repoWithoutAnalysisHasNullFields() throws Exception {
        String name = "inv-none-" + System.nanoTime();
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES (?, ?, 'LOCAL')", "test/" + name, name);
        mvc.perform(get("/api/inventory/catalog"))
           .andExpect(status().isOk());
        Map<String, Object> entry = queries.listCatalog().stream().filter(m -> name.equals(m.get("name"))).findFirst().orElseThrow();
        assertEquals(null, entry.get("analysisId"));
        assertEquals(null, entry.get("riskScore"));
        assertEquals(null, entry.get("stack"));
        assertEquals(null, entry.get("fileCount"));
    }
}
