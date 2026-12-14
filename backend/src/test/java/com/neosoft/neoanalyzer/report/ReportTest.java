package com.neosoft.neoanalyzer.report;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ReportTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void reportContainsAllSections() throws Exception {
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES (?, ?, 'LOCAL')", "t/report-" + System.nanoTime(), "report-app");
        long repoId = jdbc.queryForObject("SELECT max(id) FROM repos", Long.class);
        jdbc.update("INSERT INTO analyses(repo_id, status, commit_sha, branch, started_at) VALUES (?, 'DONE', 'abc123', 'main', '2026-01-01T00:00:00Z')", repoId);
        long id = jdbc.queryForObject("SELECT max(id) FROM analyses", Long.class);
        jdbc.update("INSERT INTO repo_stack(analysis_id, kind, name, version, source_file) VALUES (?, 'FRAMEWORK', 'Spring Boot', '3.2', 'pom.xml')", id);
        jdbc.update("INSERT INTO findings(analysis_id, category, rule, title, severity, file_path, start_line, created_at) VALUES (?, 'SECURITY', 'SQL_INJECTION', 'Injection SQL', 'CRITICAL', 'A.java', 3, '2026-01-01')", id);
        jdbc.update("INSERT INTO findings(analysis_id, category, rule, title, severity, file_path, start_line, created_at) VALUES (?, 'QUALITY', 'GOD_CLASS', 'Classe trop grosse', 'MEDIUM', 'B.java', 1, '2026-01-01')", id);
        mvc.perform(get("/api/analyses/" + id + "/report.md"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("text/markdown")))
                .andExpect(header().string("Content-Type", containsString("charset=UTF-8")))
                .andExpect(content().string(containsString("# Rapport d'analyse : report-app")))
                .andExpect(content().string(containsString("abc123")))
                .andExpect(content().string(containsString("Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel.")))
                .andExpect(content().string(containsString("Spring Boot")))
                .andExpect(content().string(containsString("non disponible")))
                .andExpect(content().string(containsString("```mermaid")))
                .andExpect(content().string(containsString("## Classes les plus complexes")))
                .andExpect(content().string(containsString("Classe trop grosse")))
                .andExpect(content().string(containsString("Injection SQL")));
    }

    @Test
    void unknownAnalysisIs404() throws Exception {
        mvc.perform(get("/api/analyses/987654321/report.md")).andExpect(status().isNotFound());
    }
}
