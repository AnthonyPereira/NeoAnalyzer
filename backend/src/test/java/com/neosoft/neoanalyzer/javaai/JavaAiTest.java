package com.neosoft.neoanalyzer.javaai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.neosoft.neoanalyzer.javaai.ArchitectureSummary.AttentionPoint;
import com.neosoft.neoanalyzer.javaai.ArchitectureSummary.Flow;
import com.neosoft.neoanalyzer.javaai.ArchitectureSummary.Module;
import com.neosoft.neoanalyzer.javaai.ArchitectureSummary.SourceRef;
import com.neosoft.neoanalyzer.llm.ChatMessage;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import com.neosoft.neoanalyzer.pipeline.StepSkippedException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {"LLM_CONTEXT_TOKENS=2500", "LLM_OUTPUT_RESERVE=100"})
@AutoConfigureMockMvc
class JavaAiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired ArchitectureSummaryStep archStep;
    @Autowired ImportantClassesStep importantStep;
    @MockitoBean LlmClient llm;
    @TempDir Path dir;
    AnalysisContext ctx;
    long id;

    @BeforeEach
    void setUp() {
        ctx = TestData.newAnalysis(jdbc, dir);
        id = ctx.analysisId();
        when(llm.isConfigured()).thenReturn(true);
        for (String p : List.of("alpha", "beta", "gamma")) {
            String f = "src/main/java/com/acme/" + p + "/";
            for (int i = 0; i < 25; i++) {
                TestData.file(jdbc, id, f + "Type" + i + ".java", 100);
                TestData.type(jdbc, id, "com.acme." + p + ".Type" + i, "SERVICE", f + "Type" + i + ".java", 3, 90, 80,
                        5, 10, i, 2);
            }
        }
    }

    /** Réponse « map » : un résumé par bloc « ## Package X » présent dans le prompt. */
    private void mockMap(AtomicInteger calls, int bigAfter) {
        when(llm.chatJson(any(), eq(PackageBatchSummary.class), any())).thenAnswer(inv -> {
            List<ChatMessage> msgs = inv.getArgument(0);
            String user = msgs.get(msgs.size() - 1).content();
            int n = calls.incrementAndGet();
            Matcher m = Pattern.compile("(?m)^## Package (\\S+)").matcher(user);
            List<PackageSummary> out = new ArrayList<>();
            while (m.find()) {
                String pkg = m.group(1);
                String path = "src/main/java/com/acme/" + pkg.substring(pkg.lastIndexOf('.') + 1) + "/Type1.java";
                out.add(new PackageSummary(pkg, n <= bigAfter ? "x".repeat(4000) : "Responsabilité de " + pkg,
                        List.of("Type1"), List.of(new SourceRef(path, 3))));
            }
            return new PackageBatchSummary(out);
        });
    }

    private void mockReduce() {
        when(llm.chatJson(any(), eq(ArchitectureSummary.class), any())).thenReturn(new ArchitectureSummary("Couches",
                "Vue d'ensemble",
                List.of(new Module("Alpha", "Fait alpha", List.of(new SourceRef("src/main/java/com/acme/alpha/Type1.java", 3),
                        new SourceRef("nope/Ghost.java", 1), new SourceRef("Type2", 400)))),
                List.of(new Flow("Flux", "Description", List.of(new SourceRef("Type3", null)))),
                List.of("inventée"),
                List.of(new AttentionPoint("Point sans source", List.of(new SourceRef("nope/Other.java", 2))))));
    }

    @Test
    void mapReduceUsesSeveralBatchesAndVerifiesSources() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        mockMap(calls, 0);
        mockReduce();
        jdbc.update("INSERT INTO repo_stack(analysis_id, kind, name, version) VALUES (?, 'FRAMEWORK', 'Spring Boot', '3.2')", id);
        assertEquals(400, archStep.order());
        archStep.run(ctx);
        assertTrue(calls.get() >= 3, "plusieurs lots attendus : " + calls.get());
        verify(llm, times(1)).chatJson(any(), eq(ArchitectureSummary.class), any());

        mvc.perform(get("/api/analyses/" + id + "/architecture")).andExpect(status().isOk())
                .andExpect(jsonPath("$.style").value("Couches"))
                .andExpect(jsonPath("$.aiGenerated").value(true))
                .andExpect(jsonPath("$.technologies[0]").value("Spring Boot 3.2"))
                .andExpect(jsonPath("$.modules[0].sources.length()").value(1))
                // « Type2 » est ambigu (plusieurs Type2.java) : la source est rejetée, sans repli sur java_types
                .andExpect(jsonPath("$.modules[0].unsourced").value(false))
                // « Type3 » est ambigu (plusieurs Type3.java) : la source est rejetée, sans repli sur java_types
                .andExpect(jsonPath("$.flows[0].sources.length()").value(0))
                .andExpect(jsonPath("$.flows[0].unsourced").value(true))
                .andExpect(jsonPath("$.attentionPoints[0].sources.length()").value(0))
                .andExpect(jsonPath("$.attentionPoints[0].unsourced").value(true));
    }

    @Test
    void oversizedReduceTriggersIntermediateReduce() {
        AtomicInteger calls = new AtomicInteger();
        mockMap(calls, 3);
        mockReduce();
        archStep.run(ctx);
        // 3 lots (map) + au moins un lot de consolidation intermédiaire
        assertTrue(calls.get() > 3, "reduce intermédiaire attendu : " + calls.get());
        verify(llm, times(1)).chatJson(any(), eq(ArchitectureSummary.class), any());
    }

    @Test
    void architectureNotAvailableGives404() throws Exception {
        mvc.perform(get("/api/analyses/" + (id + 100000) + "/architecture")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Résumé d'architecture non disponible (IA non configurée ou analyse en cours)"));
    }

    @Test
    void stepsAreSkippedWithoutLlm() {
        when(llm.isConfigured()).thenReturn(false);
        assertThrows(StepSkippedException.class, () -> archStep.run(ctx));
        assertThrows(StepSkippedException.class, () -> importantStep.run(ctx));
    }

    @Test
    void importantClassesAreFilteredToExistingFqns() {
        when(llm.chatJson(any(), eq(ImportantClasses.class), any())).thenReturn(new ImportantClasses(
                List.of("com.acme.alpha.Type24", "ghost.Fake", "com.acme.beta.Type3", "com.acme.alpha.Type24"), "Cœur"));
        importantStep.run(ctx);
        assertEquals(420, importantStep.order());
        String raw = jdbc.queryForObject("SELECT json FROM ai_results WHERE analysis_id = ? AND kind = 'IMPORTANT_CLASSES'",
                String.class, id);
        JsonNode n = json.readTree(raw);
        assertEquals(2, n.get("fqns").size());
        assertEquals("com.acme.alpha.Type24", n.get("fqns").get(0).asString());
        assertEquals("Cœur", n.get("rationale").asString());
    }

    // ------------------------------------------------------------------ SourceVerifier

    @Test
    void sourceVerifierResolvesUniqueSimpleFileNameWithoutLine() {
        TestData.file(jdbc, id, "src/other/java/Solo.java", 10);
        SourceVerifier v = new SourceVerifier(jdbc, id);
        var ok = v.verify(new SourceRef("Solo.java", 7));
        assertTrue(ok.isPresent());
        assertEquals("src/other/java/Solo.java", ok.get().filePath());
        assertNull(ok.get().line(), "le numéro de ligne est supprimé pour un repli par nom simple");
    }

    @Test
    void sourceVerifierRejectsAmbiguousSimpleFileName() {
        TestData.file(jdbc, id, "src/a/Dup.java", 10);
        TestData.file(jdbc, id, "src/b/Dup.java", 10);
        // même si java_types connaît « Dup », le nom simple ambigu est rejeté (pas de repli)
        TestData.type(jdbc, id, "app.Dup", "domaine", "src/c/Dup.java", 1, 10, 10, 1, 1, 0, 0);
        SourceVerifier v = new SourceVerifier(jdbc, id);
        assertTrue(v.verify(new SourceRef("Dup.java", 1)).isEmpty());
        var exact = v.verify(new SourceRef("src/b/Dup.java", 2));
        assertTrue(exact.isPresent());
        assertEquals("src/b/Dup.java", exact.get().filePath());
        assertEquals(2, exact.get().line());
    }

    // ------------------------------------------------------------------ séquence IA

    private long endpoint() {
        jdbc.update("INSERT INTO endpoints(analysis_id, http_method, path, controller_fqn, method_name, file_path, line) "
                + "VALUES (?, 'GET', '/orders', 'com.acme.web.OrderCtl', 'list', 'OrderCtl.java', 10)", id);
        jdbc.update("INSERT INTO java_calls(analysis_id, caller_fqn, caller_method, callee_fqn, callee_method, file_path, line, resolved) "
                + "VALUES (?, 'com.acme.web.OrderCtl', 'list', 'com.acme.svc.OrderSvc', 'findAll', 'OrderCtl.java', 11, 1)", id);
        jdbc.update("INSERT INTO java_calls(analysis_id, caller_fqn, caller_method, callee_fqn, callee_method, file_path, line, resolved) "
                + "VALUES (?, 'com.acme.svc.OrderSvc', 'findAll', 'com.acme.repo.OrderRepo', 'load', 'OrderSvc.java', 20, 0)", id);
        return jdbc.queryForObject("SELECT max(id) FROM endpoints WHERE analysis_id = ?", Long.class, id);
    }

    @Test
    void aiSequenceDropsInventedParticipantsAndCaches() throws Exception {
        long ep = endpoint();
        when(llm.chatJson(any(), eq(SequenceSteps.class), any())).thenReturn(new SequenceSteps("Liste des commandes",
                List.of(new SequenceSteps.SeqStep("OrderCtl", "OrderSvc", "récupère les commandes", false),
                        new SequenceSteps.SeqStep("OrderSvc", "OrderRepo", "charge en base", false),
                        new SequenceSteps.SeqStep("OrderSvc", "GhostMailer", "envoie un mail", false))));
        String url = "/api/analyses/" + id + "/uml/sequence/" + ep + "?ai=true";
        String body = mvc.perform(get(url)).andExpect(status().isOk())
                .andExpect(jsonPath("$.aiFormatted").value(true))
                .andExpect(jsonPath("$.title").value("Liste des commandes"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        JsonNode n = json.readTree(body);
        String mermaid = n.get("mermaid").asString();
        assertTrue(mermaid.startsWith("sequenceDiagram"));
        assertFalse(mermaid.contains("Ghost"));
        assertTrue(mermaid.contains("récupère les commandes"));
        assertTrue(mermaid.contains("Note over c_com_acme_repo_OrderRepo: incertain"), mermaid);
        assertTrue(n.get("uncertain").size() >= 1);
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.aiFormatted").value(true));
        verify(llm, times(1)).chatJson(any(), eq(SequenceSteps.class), any());
        // la version déterministe reste servie sans ai=true
        mvc.perform(get("/api/analyses/" + id + "/uml/sequence/" + ep)).andExpect(status().isOk())
                .andExpect(jsonPath("$.aiFormatted").value(false));
    }

    @Test
    void aiSequenceWithoutLlmGives503() throws Exception {
        long ep = endpoint();
        when(llm.isConfigured()).thenReturn(false);
        mvc.perform(get("/api/analyses/" + id + "/uml/sequence/" + ep + "?ai=true")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void aiSequenceRejectsPairsOutsideTheChainAndFallsBackWithoutCaching() throws Exception {
        long ep = endpoint();
        when(llm.chatJson(any(), eq(SequenceSteps.class), any())).thenReturn(new SequenceSteps("Titre",
                List.of(new SequenceSteps.SeqStep("OrderCtl", "OrderRepo", "saute une couche", false),
                        new SequenceSteps.SeqStep("OrderRepo", "OrderCtl", "inverse non appelé", false))));
        String url = "/api/analyses/" + id + "/uml/sequence/" + ep + "?ai=true";
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.aiFormatted").value(false));
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.aiFormatted").value(false));
        verify(llm, times(2)).chatJson(any(), eq(SequenceSteps.class), any()); // rien en cache
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM ai_results WHERE analysis_id = ? AND kind = 'SEQUENCE'",
                Integer.class, id));
        // le retour inverse d'un appel existant est accepté
        when(llm.chatJson(any(), eq(SequenceSteps.class), any())).thenReturn(new SequenceSteps("Titre",
                List.of(new SequenceSteps.SeqStep("OrderSvc", "OrderCtl", "retourne la liste", false))));
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.aiFormatted").value(true));
    }

    @Test
    void aiSequenceNeverAttachesAmbiguousSimpleNames() throws Exception {
        jdbc.update("INSERT INTO endpoints(analysis_id, http_method, path, controller_fqn, method_name, file_path, line) "
                + "VALUES (?, 'GET', '/dup', 'com.acme.web.DupCtl', 'go', 'DupCtl.java', 5)", id);
        for (String pkg : List.of("com.a", "com.b")) {
            jdbc.update("INSERT INTO java_calls(analysis_id, caller_fqn, caller_method, callee_fqn, callee_method, file_path, line, resolved) "
                    + "VALUES (?, 'com.acme.web.DupCtl', 'go', ?, 'run', 'DupCtl.java', 6, 1)", id, pkg + ".Util");
        }
        long ep = jdbc.queryForObject("SELECT max(id) FROM endpoints WHERE analysis_id = ?", Long.class, id);
        when(llm.chatJson(any(), eq(SequenceSteps.class), any())).thenReturn(new SequenceSteps("Dup",
                List.of(new SequenceSteps.SeqStep("DupCtl", "Util", "ambigu", false),
                        new SequenceSteps.SeqStep("DupCtl", "com.b.Util", "précis", false))));
        String body = mvc.perform(get("/api/analyses/" + id + "/uml/sequence/" + ep + "?ai=true")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String mermaid = json.readTree(body).get("mermaid").asString();
        assertFalse(mermaid.contains("ambigu"));
        assertTrue(mermaid.contains("précis"));
    }

    @Test
    void mermaidMessagesAreSanitized() {
        assertEquals("appel", ArchitectureController.clean(" ;#<> "));
        assertEquals("ab", ArchitectureController.clean("a;b#\n<>"));
        assertEquals(120, ArchitectureController.clean("x".repeat(500)).length());
    }

    @Test
    void partialSynthesisIsFlaggedWhenReduceStillDoesNotFit() throws Exception {
        mockMap(new AtomicInteger(), 1000);
        mockReduce();
        archStep.run(ctx);
        mvc.perform(get("/api/analyses/" + id + "/architecture")).andExpect(status().isOk())
                .andExpect(jsonPath("$.attentionPoints[1].text").value(org.hamcrest.Matchers.startsWith("Synthèse partielle : ")))
                .andExpect(jsonPath("$.attentionPoints[1].text").value(org.hamcrest.Matchers.endsWith("packages non pris en compte (budget)")));
    }
}
