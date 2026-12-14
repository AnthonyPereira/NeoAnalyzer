package com.neosoft.neoanalyzer.quality;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.neosoft.neoanalyzer.javaai.TestData;
import com.neosoft.neoanalyzer.llm.ChatMessage;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.llm.LlmException;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;

@SpringBootTest
@AutoConfigureMockMvc
class QualityTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired QualityStep step;
    @MockitoBean LlmClient llm;
    @TempDir Path dir;
    AnalysisContext ctx;
    long id;

    @BeforeEach
    void setUp() throws Exception {
        ctx = TestData.newAnalysis(jdbc, dir);
        id = ctx.analysisId();
        List<String> lines = new ArrayList<>();
        for (int i = 1; i <= 700; i++) {
            lines.add(i == 5 ? "    String password=\"hunter2secret99\";" : "    int v" + i + " = " + i + ";");
        }
        Files.createDirectories(dir.resolve("src"));
        Files.write(dir.resolve("src/God.java"), lines);
        TestData.type(jdbc, id, "com.acme.a.God", "SERVICE", "src/God.java", 1, 700, 700, 40, 100, 12, 5);
        TestData.type(jdbc, id, "com.acme.a.Coupled", "SERVICE", "src/Coupled.java", 1, 100, 100, 5, 40, 5, 20);
        TestData.type(jdbc, id, "com.acme.b.Small", "SERVICE", "src/Small.java", 1, 120, 120, 3, 10, 2, 1);
        TestData.type(jdbc, id, "com.acme.web.Ctl", "CONTROLLER", "src/Ctl.java", 3, 40, 40, 2, 5, 1, 1);
        TestData.type(jdbc, id, "com.acme.repo.Repo", "REPOSITORY", "src/Repo.java", 1, 10, 10, 1, 1, 1, 0);
        long small = jdbc.queryForObject("SELECT id FROM java_types WHERE analysis_id = ? AND fqn = 'com.acme.b.Small'", Long.class, id);
        long ctl = jdbc.queryForObject("SELECT id FROM java_types WHERE analysis_id = ? AND fqn = 'com.acme.web.Ctl'", Long.class, id);
        jdbc.update("INSERT INTO java_members(analysis_id, type_id, kind, name, signature, start_line, end_line, complexity) "
                + "VALUES (?,?,'METHOD','longOne','void longOne()',10,80,20)", id, small);
        jdbc.update("INSERT INTO java_members(analysis_id, type_id, kind, name, signature, start_line, end_line, complexity) "
                + "VALUES (?,?,'METHOD','shortOne','void shortOne()',90,100,3)", id, small);
        jdbc.update("INSERT INTO java_members(analysis_id, type_id, kind, name, signature, type_name, start_line, end_line) "
                + "VALUES (?,?,'FIELD','repo','Repo repo','Repo',12,12)", id, ctl);
        jdbc.update("INSERT INTO java_deps(analysis_id, from_fqn, to_fqn, kind) VALUES (?, 'com.acme.web.Ctl', 'com.acme.repo.Repo', 'FIELD')", id);
        jdbc.update("INSERT INTO java_cycles(analysis_id, level, path) VALUES (?, 'PACKAGE', '[\"com.acme.a\",\"com.acme.b\",\"com.acme.a\"]')", id);
        jdbc.update("INSERT INTO java_cycles(analysis_id, level, path) VALUES (?, 'CLASS', '[\"com.acme.a.God\",\"com.acme.a.Coupled\"]')", id);
        // I16 : dépendance réelle entre les packages com.acme.a et com.acme.b du cycle
        jdbc.update("INSERT INTO java_deps(analysis_id, from_fqn, to_fqn, kind) VALUES (?, 'com.acme.a.God', 'com.acme.b.Small', 'FIELD')", id);
        jdbc.update("INSERT INTO java_members(analysis_id, type_id, kind, name, signature, type_name, start_line, end_line) "
                + "VALUES (?,?,'FIELD','small','Small small','Small',13,13)", id, jdbc.queryForObject(
                "SELECT id FROM java_types WHERE analysis_id = ? AND fqn = 'com.acme.a.God'", Long.class, id));
        jdbc.update("INSERT INTO duplicates(analysis_id, file_a, start_a, end_a, file_b, start_b, end_b, lines) "
                + "VALUES (?, 'src/God.java', 10, 39, 'src/Coupled.java', 20, 49, 30)", id);
        jdbc.update("INSERT INTO duplicates(analysis_id, file_a, start_a, end_a, file_b, start_b, end_b, lines) "
                + "VALUES (?, 'src/God.java', 100, 109, 'src/Coupled.java', 20, 29, 10)", id);
    }

    private List<Map<String, Object>> findings(String rule) {
        return jdbc.queryForList("SELECT * FROM findings WHERE analysis_id = ? AND category = 'QUALITY' AND rule = ?", id, rule);
    }

    @Test
    void deterministicRulesWorkWithoutLlm() {
        when(llm.isConfigured()).thenReturn(false);
        step.run(ctx);
        step.run(ctx); // idempotent : les constats QUALITY sont remplacés
        assertEquals(450, step.order());
        assertEquals(1, findings("GOD_CLASS").size());
        Map<String, Object> god = findings("GOD_CLASS").get(0);
        assertEquals("HIGH", god.get("severity"));
        assertEquals("SRP", god.get("principle"));
        assertEquals("L", god.get("ai_effort"));
        assertEquals("src/God.java", god.get("file_path"));
        assertEquals(1, findings("HIGH_COUPLING").size());
        assertEquals("M", findings("HIGH_COUPLING").get(0).get("ai_effort"));
        assertEquals(1, findings("LONG_METHOD").size());
        assertEquals("S", findings("LONG_METHOD").get(0).get("ai_effort"));
        assertEquals(1, findings("COMPLEX_METHOD").size());
        assertEquals("KISS", findings("COMPLEX_METHOD").get(0).get("principle"));
        assertEquals(2, findings("CYCLE").size());
        Map<String, Object> pc = findings("CYCLE").stream().filter(f -> ((String) f.get("title")).contains("PACKAGE")).findFirst().get();
        assertEquals("HIGH", pc.get("severity"));
        assertTrue(((String) pc.get("title")).contains("com.acme.a → com.acme.b → com.acme.a"));
        // I16 : le constat cite la dépendance réelle, pas le premier type par ordre alphabétique
        assertEquals("src/God.java", pc.get("file_path"));
        assertEquals(13, ((Number) pc.get("start_line")).intValue());
        assertEquals(1, findings("DUPLICATION").size());
        assertEquals("LOW", findings("DUPLICATION").get(0).get("severity"));
        List<Map<String, Object>> lv = findings("LAYER_VIOLATION");
        assertEquals(1, lv.size());
        assertEquals(12, ((Number) lv.get(0).get("start_line")).intValue());
        assertEquals("src/Ctl.java", lv.get(0).get("file_path"));
        assertNull(god.get("ai_explanation"));
    }

    @Test
    void aiExplanationIsStoredMaskedAndErrorsDoNotStopTheStep() {
        when(llm.isConfigured()).thenReturn(true);
        List<String> prompts = new ArrayList<>();
        AtomicInteger n = new AtomicInteger();
        when(llm.chatJson(any(), eq(QualityExplanation.class), any())).thenAnswer(inv -> {
            List<ChatMessage> msgs = inv.getArgument(0);
            prompts.add(msgs.get(msgs.size() - 1).content());
            if (n.incrementAndGet() == 1) {
                throw new LlmException("réponse invalide");
            }
            return new QualityExplanation("Trop de responsabilités", "Évolutions risquées", "SRP",
                    List.of(new RefactoringStep(1, "Extraire", "Extraire un service")));
        });
        step.run(ctx);
        assertTrue(n.get() >= 3, "appels : " + n.get()); // seuls les constats dont le fichier existe
        assertNull(findings("HIGH_COUPLING").get(0).get("ai_explanation"), "constat sans code : ignoré");
        long withAi = jdbc.queryForObject("SELECT count(*) FROM findings WHERE analysis_id = ? AND ai_explanation IS NOT NULL", Long.class, id);
        assertEquals(n.get() - 1, withAi);
        Map<String, Object> any = jdbc.queryForList("SELECT * FROM findings WHERE analysis_id = ? AND ai_explanation IS NOT NULL", id).get(0);
        assertTrue(((String) any.get("ai_explanation")).contains("Conséquence : Évolutions risquées"));
        assertTrue(((String) any.get("ai_refactoring")).contains("\"action\":\"Extraire\""));
        assertTrue(prompts.stream().anyMatch(p -> p.contains("int v4 = 4;")), "extrait de code attendu");
        assertTrue(prompts.stream().noneMatch(p -> p.contains("hunter2secret99")), "secret non masqué");
    }

    @Test
    void qualityEndpointListsFindingsAndTopComplex() throws Exception {
        when(llm.isConfigured()).thenReturn(true);
        when(llm.chatJson(any(), eq(QualityExplanation.class), any())).thenReturn(new QualityExplanation("e", "c", "SRP",
                List.of(new RefactoringStep(1, "a", "d"))));
        step.run(ctx);
        mvc.perform(get("/api/analyses/" + id + "/quality")).andExpect(status().isOk())
                .andExpect(jsonPath("$.findings[0].rule").exists())
                .andExpect(jsonPath("$.findings[0].severity").value("HIGH"))
                .andExpect(jsonPath("$.findings[?(@.rule=='GOD_CLASS')].aiRefactoring[0].order", org.hamcrest.Matchers.hasItem(1)))
                .andExpect(jsonPath("$.topComplex[0].fqn").value("com.acme.a.God"))
                .andExpect(jsonPath("$.topComplex[0].complexity").value(100));
    }

    @Test
    void refactoringProposalValidatedStoredAndNeverApplied() throws Exception {
        when(llm.isConfigured()).thenReturn(true);
        when(llm.chatJson(any(), eq(QualityExplanation.class), any())).thenReturn(new QualityExplanation("e", "c", "SRP",
                List.of(new RefactoringStep(1, "Extraire", "d"))));
        step.run(ctx);
        long fid = ((Number) findings("GOD_CLASS").get(0).get("id")).longValue();
        String before = Files.readString(dir.resolve("src/God.java"));
        when(llm.chatJson(any(), eq(RefactoringDiff.class), any())).thenReturn(new RefactoringDiff(
                "--- a/src/God.java\n+++ b/src/God.java\n@@ -1,1 +1,1 @@\n-    int v1 = 1;\n+    int v1 = 2;\n", "à relire"));
        mvc.perform(post("/api/findings/" + fid + "/refactoring")).andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(false))
                .andExpect(jsonPath("$.effort").value("L"))
                .andExpect(jsonPath("$.steps[0].action").value("Extraire"))
                .andExpect(jsonPath("$.notes").value("à relire\nDiff généré sur un extrait : numéros de ligne à vérifier."));
        assertNotNull(jdbc.queryForObject("SELECT ai_diff FROM findings WHERE id = ?", String.class, fid));
        assertEquals(before, Files.readString(dir.resolve("src/God.java")));

        when(llm.chatJson(any(), eq(RefactoringDiff.class), any())).thenReturn(new RefactoringDiff("pas un diff", "n"));
        mvc.perform(post("/api/findings/" + fid + "/refactoring")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").exists());
        mvc.perform(post("/api/findings/987654321/refactoring")).andExpect(status().isNotFound());
        long noCode = ((Number) findings("HIGH_COUPLING").get(0).get("id")).longValue(); // fichier absent du clone
        mvc.perform(post("/api/findings/" + noCode + "/refactoring")).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("Code source indisponible pour ce constat"));
        when(llm.isConfigured()).thenReturn(false);
        mvc.perform(post("/api/findings/" + fid + "/refactoring")).andExpect(status().isServiceUnavailable());
        assertFalse(QualityController.looksLikeDiff("+++ seulement"));
    }

    @Test
    void detectReturnsIdsMatchingInsertedRows() {
        // B4 : INSERT ... RETURNING id, plus de SELECT last_insert_rowid() hors transaction
        when(llm.isConfigured()).thenReturn(false);
        var cands = step.detect(id);
        List<Long> dbIds = jdbc.queryForList(
                "SELECT id FROM findings WHERE analysis_id = ? AND category = 'QUALITY'", Long.class, id);
        assertEquals(dbIds.size(), cands.size());
        assertTrue(cands.stream().allMatch(c -> dbIds.contains(c.id())),
                "ids retournés " + cands.stream().map(c -> String.valueOf(c.id())).toList() + " vs " + dbIds);
    }

    @Test
    void accessorsAreExcludedFromGodClassThreshold() {
        // I15 : 45 méthodes stockées dont 32 accesseurs -> 13 méthodes réelles, pas de GOD_CLASS
        TestData.type(jdbc, id, "com.acme.c.Accessors", "SERVICE", "src/Accessors.java", 1, 100, 100, 45, 12, 1, 0);
        long tid = jdbc.queryForObject(
                "SELECT id FROM java_types WHERE analysis_id = ? AND fqn = 'com.acme.c.Accessors'", Long.class, id);
        for (int i = 0; i < 32; i++) {
            jdbc.update("INSERT INTO java_members(analysis_id, type_id, kind, name, signature, start_line, end_line, "
                    + "complexity) VALUES (?,?,'METHOD',?,?,?,1,1)", id, tid, "getProp" + i, "getProp" + i + "()");
        }
        when(llm.isConfigured()).thenReturn(false);
        step.run(ctx);
        assertTrue(findings("GOD_CLASS").stream()
                .noneMatch(f -> ((String) f.get("file_path")).equals("src/Accessors.java")));
        assertEquals(1, findings("GOD_CLASS").size()); // God reste le seul constat GOD_CLASS
    }

    @Test
    void aiExplanationStopsAfterThreeConsecutiveLlmFailures() {
        // I29 : trois LlmException consécutives -> l'étape échoue avec le motif
        when(llm.isConfigured()).thenReturn(true);
        AtomicInteger n = new AtomicInteger();
        when(llm.chatJson(any(), eq(QualityExplanation.class), any())).thenAnswer(inv -> {
            n.incrementAndGet();
            throw new LlmException("quota dépassé");
        });
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> step.run(ctx));
        assertTrue(ex.getMessage().contains("3 échecs consécutifs"));
        assertEquals(3, n.get());
    }
}
