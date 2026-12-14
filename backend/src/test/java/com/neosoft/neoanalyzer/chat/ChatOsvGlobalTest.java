package com.neosoft.neoanalyzer.chat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.neosoft.neoanalyzer.llm.LlmClient;

/**
 * Chat en question globale (analysisId null) : le statut OSV est agrégé sur les dernières analyses
 * (vérifié / non vérifié / partiellement vérifié), jamais réduit à un « oui » par défaut.
 */
@SpringBootTest
@org.junit.jupiter.api.TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation.class)
class ChatOsvGlobalTest {

    static final Path dir = createDir();

    static Path createDir() {
        try {
            return Files.createTempDirectory("neoanalyzer-chat-osv-test-");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("NEOANALYZER_DATA_DIR", () -> dir.toString());
    }

    @Autowired ChatService chat;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean LlmClient llm;

    private long newAnalysis(String name) {
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES (?, ?, 'LOCAL')", "test/" + name, name);
        long repoId = jdbc.queryForObject("SELECT max(id) FROM repos", Long.class);
        jdbc.update("INSERT INTO analyses(repo_id, status, commit_sha) VALUES (?, 'DONE', 'abc')", repoId);
        return jdbc.queryForObject("SELECT max(id) FROM analyses", Long.class);
    }

    private void osvStatus(long an, String json) {
        jdbc.update("INSERT INTO ai_results(analysis_id, kind, item_key, json, created_at) VALUES (?, 'OSV_STATUS', '', ?, 'now')",
                an, json);
    }

    @Test
    @org.junit.jupiter.api.Order(1)
    void globalAnswerAggregatesOsvStatuses() {
        long ok1 = newAnalysis("osvg-ok1-" + System.nanoTime());
        long ok2 = newAnalysis("osvg-ok2-" + System.nanoTime());
        osvStatus(ok1, "{\"checked\":true}");
        osvStatus(ok2, "{\"checked\":true}");
        String answer = chat.ask("Quelles applications ont une dépendance vulnérable ?", null).answer();
        assertTrue(answer.contains("Aucune application analysée"), answer);
        assertTrue(answer.contains("aboutie pour 2 analyse(s)"), answer);
    }

    @Test
    @org.junit.jupiter.api.Order(2)
    void globalAnswerReportsNotVerifiedRepos() {
        long ok = newAnalysis("osvg-nv1-" + System.nanoTime());
        long missing = newAnalysis("osvg-nv2-" + System.nanoTime());
        osvStatus(ok, "{\"checked\":true}");
        // « missing » n'a pas d'OSV_STATUS : non vérifié
        String answer = chat.ask("Quelles applications ont une dépendance vulnérable ?", null).answer();
        assertFalse(answer.contains("Aucune application analysée"), answer);
        assertTrue(answer.contains("partiellement aboutie"), answer);
        assertTrue(answer.contains("Non vérifié pour :") && answer.contains("osvg-nv2-"), answer);
    }

    @Test
    @org.junit.jupiter.api.Order(3)
    void globalAnswerReportsUncheckedDependencies() {
        long partial = newAnalysis("osvg-part-" + System.nanoTime());
        osvStatus(partial, "{\"checked\":true,\"uncheckedDependencies\":3}");
        long missing = newAnalysis("osvg-part2-" + System.nanoTime());
        String answer = chat.ask("Quelles applications ont une dépendance vulnérable ?", null).answer();
        assertTrue(answer.contains("non vérifiées (versions en plage)") && answer.contains("osvg-part-"), answer);
        assertTrue(answer.contains("Non vérifié pour :") && answer.contains("osvg-part2-"), answer);
    }
}
