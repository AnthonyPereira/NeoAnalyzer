package com.neosoft.neoanalyzer.chat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ChatTest {

    @Autowired ChatService chat;
    @Autowired ChatIndexStep indexStep;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean LlmClient llm;
    @TempDir Path dir;

    private long newAnalysis(String name) {
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES (?, ?, 'LOCAL')", "test/" + name, name);
        long repoId = jdbc.queryForObject("SELECT max(id) FROM repos", Long.class);
        jdbc.update("INSERT INTO analyses(repo_id, status, commit_sha) VALUES (?, 'DONE', 'abc')", repoId);
        return jdbc.queryForObject("SELECT max(id) FROM analyses", Long.class);
    }

    private void chunk(long an, String kind, String label, String file, int start, String content) {
        indexStep.store(an, List.of(new ChatIndexStep.Chunk(kind, label, file, start, start + 5, content)));
    }

    @Test
    void factualRouterAnswersFromDatabaseWithoutModel() {
        String n = "fact" + System.nanoTime();
        long an = newAnalysis(n);
        jdbc.update("INSERT INTO repo_stack(analysis_id, kind, name, version, source_file) VALUES (?, 'FRAMEWORK', 'Zorglub Engine', '9.1', 'pom.xml')", an);
        jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version, source_file) VALUES (?, 'Maven', 'org.x:quuxlib', '1.0', 'pom.xml')", an);
        jdbc.update("INSERT INTO vulnerabilities(analysis_id, ecosystem, name, version, vuln_id, severity, cvss_score) VALUES (?, 'Maven', 'org.x:quuxlib', '1.0', 'CVE-1', 'CRITICAL', 9.8)", an);
        jdbc.update("INSERT INTO endpoints(analysis_id, http_method, path, controller_fqn, method_name, file_path, line) VALUES (?, 'GET', '/things', 'a.ThingController', 'list', 'a/ThingController.java', 12)", an);
        jdbc.update("INSERT INTO java_types(analysis_id, fqn, package, name, kind, file_path, start_line, end_line) VALUES (?, 'a.Payment', 'a', 'Payment', 'CLASS', 'a/Payment.java', 3, 30)", an);
        jdbc.update("INSERT INTO java_types(analysis_id, fqn, package, name, kind, file_path, start_line, end_line) VALUES (?, 'a.Thing', 'a', 'Thing', 'INTERFACE', 'a/Thing.java', 3, 30)", an);
        jdbc.update("INSERT INTO findings(analysis_id, category, rule, title, severity, file_path, start_line, created_at) VALUES (?, 'SECURITY', 'SECRET_HARDCODED', 'Secret en dur', 'CRITICAL', 'a/Conf.java', 7, 'now')", an);
        jdbc.update("INSERT INTO ai_results(analysis_id, kind, json, created_at) VALUES (?, 'REPO_PROFILE', ?, 'now')", an,
                "{\"summary\":\"Gère les paiements par carte.\",\"domain\":\"Finance\",\"keyFeatures\":[\"paiements\"],\"confidence\":\"HIGH\",\"evidence\":[]}");

        ChatResponse r = chat.ask("Quels projets utilisent Zorglub Engine ?", null);
        assertEquals("FACT", r.kind());
        assertTrue(r.answer().contains(n) && r.answer().contains("9.1"));
        assertEquals("FICHE", r.sources().get(0).type());
        assertEquals(an, r.sources().get(0).analysisId());

        r = chat.ask("Quelles applications utilisent quuxlib ?", null);
        assertTrue(r.answer().contains(n));
        r = chat.ask("Quels projets utilisent Cobol-Inexistant ?", null);
        assertEquals("NOT_FOUND", r.kind());

        r = chat.ask("Combien de dépôts sont analysés ?", null);
        int total = jdbc.queryForObject("SELECT count(*) FROM repos", Integer.class);
        assertEquals("FACT", r.kind());
        assertTrue(r.answer().startsWith(total + " dépôt"));

        r = chat.ask("Quelles applis ont une dépendance vulnérable critique ?", null);
        assertTrue(r.answer().contains(n) && r.answer().contains("CVE-1"));
        r = chat.ask("Quelles applis ont une dépendance vulnérable ?", null);
        assertTrue(r.answer().contains(n));

        r = chat.ask("Quelle application gère les paiements ?", null);
        assertEquals("DEDUCTION", r.kind());
        assertTrue(r.answer().contains(n) && r.answer().contains("a.Payment"));

        r = chat.ask("Quels sont les endpoints ?", an);
        assertEquals("FACT", r.kind());
        assertTrue(r.answer().contains("GET /things"));
        assertEquals(12, r.sources().get(0).line());
        r = chat.ask("Quels endpoints expose l'API " + n + " ?", an);
        assertTrue(r.answer().contains("GET /things"));

        r = chat.ask("Combien de classes ?", an);
        assertTrue(r.answer().startsWith("1 classe"), r.answer());

        r = chat.ask("Quelles failles critiques ont été détectées ?", an);
        assertTrue(r.answer().contains("Secret en dur"));
        assertEquals("FINDING", r.sources().get(0).type());
        assertEquals(7, r.sources().get(0).line());

        verifyNoInteractions(llm);
    }

    @Test
    void ftsFindsAccentedAndCamelCaseTerms() {
        long an = newAnalysis("fts" + System.nanoTime());
        chunk(an, "CODE", "svc.LoginAttemptService#checkAttempts", "svc/LoginAttemptService.java", 30,
                "Limite les tentatives de connexion échouées par email");
        List<?> res = chat.search("Comment est limité le nombre de tentatives de connexion échouées ?", an);
        assertFalse(res.isEmpty());
        assertFalse(chat.search("tentatives de connexion echouees", an).isEmpty());

        long an2 = newAnalysis("fts2" + System.nanoTime());
        chunk(an2, "CODE", "p.PriceUseCase#calculatePriceTtc", "p/PriceUseCase.java", 40, "BigDecimal calculatePriceTtc(Product p) { return p.ht(); }");
        assertFalse(chat.search("Où est calculé le prix TTC d'un produit ?", an2).isEmpty());
        assertFalse(chat.search("calculatePriceTtc", an2).isEmpty());
        // filtre par analyse
        assertTrue(chat.search("tentatives de connexion", an2).isEmpty());
    }

    @Test
    void notFoundWithoutModelCall() {
        long an = newAnalysis("nf" + System.nanoTime());
        chunk(an, "CODE", "x.Y", "x/Y.java", 1, "class Y {}");
        ChatResponse r = chat.ask("Comment fonctionne le zzxqvkjw ?", an);
        assertEquals("NOT_FOUND", r.kind());
        assertEquals(ChatService.NOT_FOUND_TEXT, r.answer());
        assertTrue(r.sources().isEmpty());
        verifyNoInteractions(llm);
    }

    @Test
    void withoutLlmReturnsPassages() {
        long an = newAnalysis("nollm" + System.nanoTime());
        chunk(an, "CODE", "x.Billing#invoiceTotal", "x/Billing.java", 10, "double invoiceTotal() { return 1; }");
        when(llm.isConfigured()).thenReturn(false);
        ChatResponse r = chat.ask("Où est calculé invoiceTotal ?", an);
        assertEquals("FACT", r.kind());
        assertEquals(ChatService.NO_LLM_TEXT, r.answer());
        assertEquals("x/Billing.java", r.sources().get(0).filePath());
        assertEquals(10, r.sources().get(0).line());
    }

    @Test
    void aiAnswerKeepsOnlyValidSourcesAndMasksSecrets() {
        long an = newAnalysis("ai" + System.nanoTime());
        chunk(an, "CODE", "x.Billing#invoiceTotal", "x/Billing.java", 10, "double invoiceTotal() { return 1; }");
        when(llm.isConfigured()).thenReturn(true);
        when(llm.chatJson(any(), any(), any())).thenReturn(new ChatAnswer("Dans invoiceTotal [1] [99] password=Abcdef123456", "FACT", List.of(1, 99, 0)));
        ChatResponse r = chat.ask("Où est calculé invoiceTotal ?", an);
        assertEquals("DEDUCTION", r.kind());
        assertEquals(1, r.sources().size());
        assertEquals("x/Billing.java", r.sources().get(0).filePath());
        assertEquals(1, r.sources().get(0).excerptNumber());
        assertFalse(r.answer().contains("Abcdef123456"));

        when(llm.chatJson(any(), any(), any())).thenReturn(new ChatAnswer("Peut-être.", "DEDUCTION", List.of(42)));
        r = chat.ask("Où est calculé invoiceTotal ?", an);
        assertEquals("NOT_FOUND", r.kind());
        assertEquals(ChatService.NOT_FOUND_TEXT, r.answer());

        when(llm.chatJson(any(), any(), any())).thenReturn(new ChatAnswer("Rien.", "NOT_FOUND", List.of()));
        assertEquals("NOT_FOUND", chat.ask("Où est calculé invoiceTotal ?", an).kind());
    }

    @Test
    void indexStepIndexesMethodsFilesFicheFindingsAndMasksSecrets() throws Exception {
        long an = newAnalysis("idx" + System.nanoTime());
        long repoId = jdbc.queryForObject("SELECT repo_id FROM analyses WHERE id = ?", Long.class, an);
        Files.createDirectories(dir.resolve("src"));
        StringBuilder java = new StringBuilder("package a;\npublic class Svc {\n  int rate;\n  public int compute() {\n");
        for (int i = 0; i < 200; i++) {
            java.append("    int v").append(i).append(" = ").append(i).append(";\n");
        }
        java.append("    return 1;\n  }\n}\n");
        Files.writeString(dir.resolve("src/Svc.java"), java);
        StringBuilder props = new StringBuilder();
        for (int i = 0; i < 130; i++) {
            props.append("key").append(i).append("=v\n");
        }
        props.append("db.password=SuperSecretValue123\n");
        Files.writeString(dir.resolve("application.properties"), props);
        jdbc.update("INSERT INTO java_types(analysis_id, fqn, package, name, kind, file_path, start_line, end_line, annotations) VALUES (?, 'a.Svc', 'a', 'Svc', 'CLASS', 'src/Svc.java', 2, 210, '[\"Service\"]')", an);
        long typeId = jdbc.queryForObject("SELECT max(id) FROM java_types", Long.class);
        jdbc.update("INSERT INTO java_members(analysis_id, type_id, kind, name, signature, start_line, end_line) VALUES (?, ?, 'METHOD', 'compute', 'int compute()', 4, 208)", an, typeId);
        jdbc.update("INSERT INTO java_members(analysis_id, type_id, kind, name, signature) VALUES (?, ?, 'FIELD', 'rate', 'int rate')", an, typeId);
        jdbc.update("INSERT INTO findings(analysis_id, category, rule, title, severity, file_path, start_line, ai_explanation, created_at) VALUES (?, 'SECURITY', 'R', 'Titre constat', 'HIGH', 'src/Svc.java', 5, 'Explication IA', 'now')", an);
        jdbc.update("INSERT INTO endpoints(analysis_id, http_method, path, controller_fqn, method_name, file_path, line) VALUES (?, 'GET', '/svc', 'a.Svc', 'compute', 'src/Svc.java', 4)", an);

        AnalysisContext ctx = new AnalysisContext(an, repoId, "test/x", "idxrepo", dir, "abc", List.of("src/Svc.java", "application.properties"));
        assertEquals(900, indexStep.order());
        assertEquals("Indexation pour le chat", indexStep.name());
        indexStep.run(ctx);
        indexStep.run(ctx);  // idempotent

        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM chat_chunks WHERE analysis_id = ? AND label = 'a.Svc#compute'", Integer.class, an));
        String method = jdbc.queryForObject("SELECT content FROM chat_chunks WHERE analysis_id = ? AND label = 'a.Svc#compute'", String.class, an);
        assertTrue(method.startsWith("a.Svc#compute") && method.length() <= ChatIndexStep.MAX_METHOD_CHARS);
        assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM chat_chunks WHERE analysis_id = ? AND file_path = 'application.properties'", Integer.class, an));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM chat_chunks WHERE analysis_id = ? AND kind = 'FICHE'", Integer.class, an));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM chat_chunks WHERE analysis_id = ? AND kind = 'FINDING' AND content LIKE '%Explication IA%'", Integer.class, an));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM chat_chunks WHERE analysis_id = ? AND content LIKE '%SuperSecretValue123%'", Integer.class, an));
        int chunks = jdbc.queryForObject("SELECT count(*) FROM chat_chunks WHERE analysis_id = ?", Integer.class, an);
        assertEquals(chunks, jdbc.queryForObject("SELECT count(*) FROM chat_fts WHERE analysis_id = ?", Integer.class, an));

        // embeddings quand disponibles
        when(llm.embeddingsAvailable()).thenReturn(true);
        when(llm.embed(anyString(), any())).thenReturn(new float[] {1f, 0f});
        indexStep.run(ctx);
        assertEquals(chunks, jdbc.queryForObject("SELECT count(*) FROM chat_embeddings WHERE chunk_id IN (SELECT id FROM chat_chunks WHERE analysis_id = ?)", Integer.class, an));
        assertFalse(chat.search("compute", an).isEmpty());
        verify(llm, org.mockito.Mockito.atLeastOnce()).embed(anyString(), any());
    }

    @Test
    void chatRoutes() throws Exception {
        long an = newAnalysis("mvc" + System.nanoTime());
        chunk(an, "CODE", "x.Billing#invoiceTotal", "x/Billing.java", 10, "double invoiceTotal() { return 1; }");
        jdbc.update("INSERT INTO java_types(analysis_id, fqn, package, name, kind, file_path, start_line, end_line, annotations, fan_in) VALUES (?, 'a.Order', 'a', 'Order', 'CLASS', 'a/Order.java', 1, 9, '[\"Entity\"]', 3)", an);
        jdbc.update("INSERT INTO java_types(analysis_id, fqn, package, name, kind, file_path, start_line, end_line, fan_in) VALUES (?, 'a.Util', 'a', 'Util', 'CLASS', 'a/Util.java', 1, 9, 9)", an);
        long tid = jdbc.queryForObject("SELECT max(id) FROM java_types", Long.class);
        jdbc.update("INSERT INTO java_members(analysis_id, type_id, kind, name, signature) VALUES (?, ?, 'METHOD', 'computeTotal', 'int computeTotal()')", an, tid);
        when(llm.isConfigured()).thenReturn(false);

        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Où est calculé invoiceTotal ?\",\"analysisId\":" + an + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("FACT"))
                .andExpect(jsonPath("$.sources[0].filePath").value("x/Billing.java")).andExpect(jsonPath("$.durationMs").isNumber());
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"  \"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").exists());
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"" + "a".repeat(1001) + "\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/api/chat/suggestions")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0]").value("Quels projets utilisent Spring Boot ?"));
        mvc.perform(get("/api/chat/suggestions").param("analysisId", String.valueOf(an))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value("Où est géré(e) Order ?"))
                .andExpect(jsonPath("$[4]").value("Où est calculé computeTotal ?"))
                .andExpect(jsonPath("$.length()").value(5));
    }

    @Test
    void findingsSayNotVerifiedWhenSecurityScanDidNotRun() {
        long an = newAnalysis("scan" + System.nanoTime());
        ChatResponse r = chat.ask("Quelles failles ont été détectées ?", an);
        assertTrue(r.answer().contains("non vérifié"), r.answer());

        jdbc.update("INSERT INTO analysis_steps(analysis_id, step, step_order, status) VALUES (?, 'Scan sécurité', 300, 'DONE')", an);
        r = chat.ask("Quelles failles ont été détectées ?", an);
        assertTrue(r.answer().contains("Aucune faille"), r.answer());

        // count(*) séparé : 32 constats, 30 affichés
        for (int i = 1; i <= 32; i++) {
            jdbc.update("INSERT INTO findings(analysis_id, category, rule, title, severity, file_path, start_line, created_at) "
                            + "VALUES (?, 'SECURITY', 'R" + i + "', 'Constat " + i + "', 'LOW', 'a/R.java', ?, 'now')", an, i);
        }
        r = chat.ask("Quelles failles ont été détectées ?", an);
        assertTrue(r.answer().contains("30 affichées sur 32"), r.answer());
        assertEquals(30, r.sources().size());
    }

    @Test
    void vulnerableAppsSayNotVerifiedWhenOsvDidNotRun() {
        String name = "osv" + System.nanoTime();
        long an = newAnalysis(name);
        ChatResponse r = chat.ask("Quelles applications ont une dépendance vulnérable ?", an);
        assertTrue(r.answer().contains("non vérifié"), r.answer());

        jdbc.update("INSERT INTO ai_results(analysis_id, kind, item_key, json, created_at) VALUES (?, 'OSV_STATUS', '', '{\"checked\":true}', 'now')", an);
        r = chat.ask("Quelles applications ont une dépendance vulnérable ?", an);
        // cette analyse n'est plus citée comme non vérifiée ; les autres peuvent encore l'être
        assertFalse(r.answer().contains(name), r.answer());
    }

    @Test
    void countReposQuestionWithFilterFallsBackToSearch() {
        String n = "cr" + System.nanoTime();
        long an = newAnalysis(n);
        // « Combien de projets sont en Java ? » est une question factuelle répondue depuis la base
        jdbc.update("INSERT INTO repo_stack(analysis_id, kind, name, source_file) VALUES (?, 'LANGUAGE', 'Java', 'pom.xml')", an);
        ChatResponse r = chat.ask("Combien de projets sont en Java ?", null);
        assertEquals("FACT", r.kind());
        assertTrue(r.answer().contains("projet(s) utilisent") && r.answer().contains(n), r.answer());
        verifyNoInteractions(llm);

        r = chat.ask("Combien de projets gèrent les paiements ?", null);
        assertFalse(r.answer().contains("dépôt(s) connu(s)"), r.answer());

        r = chat.ask("Combien de dépôts y a-t-il ?", null);
        assertEquals("FACT", r.kind());
        assertTrue(r.answer().contains("dépôt(s) connu(s)"), r.answer());

        r = chat.ask("Combien de dépôts sont analysés ?", null);
        assertTrue(r.answer().contains("dépôt(s) connu(s)"), r.answer());
    }

    @Test
    void countUsingAndUnknownTechFallBackToSearch() {
        String n = "cu" + System.nanoTime();
        long an = newAnalysis(n);
        jdbc.update("INSERT INTO repo_stack(analysis_id, kind, name, version, source_file) VALUES (?, 'FRAMEWORK', 'Blorptech', '2', 'pom.xml')", an);
        ChatResponse r = chat.ask("Combien de projets utilisent Blorptech ?", null);
        assertEquals("FACT", r.kind());
        assertTrue(r.answer().startsWith("1 projet(s) utilisent") && r.answer().contains(n), r.answer());
        r = chat.ask("Quels projets ont des tests ?", null);
        assertFalse(r.answer().startsWith("Aucun projet"));
        assertEquals("NOT_FOUND", r.kind());
        verifyNoInteractions(llm);
    }

    @Test
    void globalSearchUsesLatestDoneAnalysisOnly() {
        long an = newAnalysis("lt" + System.nanoTime());
        long repoId = jdbc.queryForObject("SELECT repo_id FROM analyses WHERE id = ?", Long.class, an);
        chunk(an, "CODE", "x.Old", "x/Old.java", 1, "class Quasarbeam {}");
        jdbc.update("INSERT INTO analyses(repo_id, status, commit_sha) VALUES (?, 'FAILED', 'z')", repoId);
        long failed = jdbc.queryForObject("SELECT max(id) FROM analyses", Long.class);
        chunk(failed, "CODE", "x.New", "x/New.java", 1, "class Quasarbeam {}");
        List<ChatService.Candidate> res = chat.search("Quasarbeam", null);
        assertEquals(1, res.size());
        assertEquals(an, res.get(0).analysisId());
    }

    @Test
    void specialCharactersEmptyIndexAndLlmFailure() {
        long empty = newAnalysis("em" + System.nanoTime());
        assertEquals("NOT_FOUND", chat.ask("Où est le login ?", empty).kind());
        long an = newAnalysis("sp" + System.nanoTime());
        chunk(an, "CODE", "x.Billing#invoiceTotal", "x/Billing.java", 10, "double invoiceTotal() { return 1; }");
        for (String q : List.of("\"invoiceTotal\" *", "NEAR(invoiceTotal, x) AND OR", "col:invoiceTotal \"", "invoiceTotal* -x ^y (")) {
            ChatResponse r = chat.ask(q, an);
            assertFalse(r.answer().startsWith("Erreur de recherche"), q);
        }
        when(llm.isConfigured()).thenReturn(true);
        when(llm.chatJson(any(), any(), any())).thenThrow(new com.neosoft.neoanalyzer.llm.LlmException("boom"));
        ChatResponse r = chat.ask("Où est calculé invoiceTotal ?", an);
        assertEquals("NOT_FOUND", r.kind());
        assertTrue(r.answer().startsWith("Le modèle n'a pas pu répondre : boom"));
        assertFalse(r.sources().isEmpty());
    }

    @Test
    void embeddingSelectionMixesNonJavaOneInThree() {
        List<Object[]> all = new java.util.ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            all.add(new Object[] {(long) i, "c", "CODE", i % 2 == 0 ? "a/B.java" : "a/b.ts"});
        }
        List<Object[]> picked = ChatIndexStep.pickForEmbedding(all);
        assertEquals(800, picked.size());
        assertEquals("a/b.ts", picked.get(2)[3].toString().endsWith(".ts") ? "a/b.ts" : "x");
    }
}
