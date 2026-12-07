package com.neosoft.poc.security;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.neosoft.poc.llm.LlmCallContext;
import com.neosoft.poc.llm.LlmClient;
import com.neosoft.poc.llm.LlmException;
import com.neosoft.poc.pipeline.AnalysisContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class SecurityReportTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SecurityQualificationStep qualification;
    @Autowired SecuritySummaryStep summary;
    @MockitoBean LlmClient llm;
    @TempDir Path dir;
    long analysisId;
    long critical;
    long low;

    @BeforeEach
    void setUp() throws Exception {
        Files.writeString(dir.resolve("Cmd.java"), "class Cmd {\n  void f(String x) throws Exception {\n    Runtime.getRuntime().exec(\"sh \" + x);\n  }\n}\n");
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES (?, ?, 'LOCAL')", "t/rep-" + System.nanoTime(), "rep");
        Long repoId = jdbc.queryForObject("SELECT max(id) FROM repos", Long.class);
        jdbc.update("INSERT INTO analyses(repo_id, status, local_path) VALUES (?, 'DONE', ?)", repoId, dir.toString());
        analysisId = jdbc.queryForObject("SELECT max(id) FROM analyses", Long.class);
        String now = "2026-01-01T00:00:00Z";
        String sql = "INSERT INTO findings(analysis_id, category, rule, title, severity, file_path, start_line, end_line, evidence, principle, status, created_at)"
                + " VALUES (?,?,?,?,?,?,?,?,?,?,'TODO',?)";
        jdbc.update(sql, analysisId, "SECURITY", "SHOW_SQL", "SQL journalisé", "LOW", "a.properties", 1, 1, "show-sql=true", "CWE-532", now);
        jdbc.update(sql, analysisId, "SECURITY", "COMMAND_INJECTION", "Commande dynamique", "CRITICAL", "Cmd.java", 3, 3, "exec", "CWE-78", now);
        critical = jdbc.queryForObject("SELECT id FROM findings WHERE analysis_id=? AND severity='CRITICAL'", Long.class, analysisId);
        low = jdbc.queryForObject("SELECT id FROM findings WHERE analysis_id=? AND severity='LOW'", Long.class, analysisId);
        jdbc.update("INSERT INTO vulnerabilities(analysis_id, name, version, vuln_id, severity) VALUES (?,?,?,?,?)", analysisId, "x", "1", "V-LOW", "LOW");
        jdbc.update("INSERT INTO vulnerabilities(analysis_id, name, version, vuln_id, severity) VALUES (?,?,?,?,?)", analysisId, "y", "1", "V-HIGH", "HIGH");
    }

    @Test
    void qualificationAnnotatesWithoutDeletingOrChangingSeverity() {
        when(llm.isConfigured()).thenReturn(true);
        when(llm.chatJson(any(), eq(SecurityQualificationStep.Qualification.class), any(LlmCallContext.class)))
                .thenReturn(new SecurityQualificationStep.Qualification("FALSE_POSITIVE", "Entrée contrôlée", "", "Valider l'entrée"))
                .thenThrow(new LlmException("erreur de modèle"));
        qualification.run(new AnalysisContext(analysisId, 1, "t/t", "t", dir, "sha", List.of()));
        // tri par sévérité : le CRITICAL est qualifié en premier, l'erreur sur le suivant est ignorée
        Map<String, Object> c = jdbc.queryForMap("SELECT * FROM findings WHERE id=?", critical);
        assertThat(c.get("ai_verdict")).isEqualTo("FALSE_POSITIVE");
        assertThat(c.get("ai_fix")).isEqualTo("Valider l'entrée");
        assertThat(c.get("severity")).isEqualTo("CRITICAL");
        assertThat(jdbc.queryForObject("SELECT ai_verdict FROM findings WHERE id=?", String.class, low)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM findings WHERE analysis_id=?", Integer.class, analysisId)).isEqualTo(2);
    }

    @Test
    void qualificationIsSkippedWhenAiNotConfigured() {
        when(llm.isConfigured()).thenReturn(false);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> qualification.run(new AnalysisContext(analysisId, 1, "t/t", "t", dir, "sha", List.of())))
                .isInstanceOf(com.neosoft.poc.pipeline.StepSkippedException.class);
    }

    @Test
    void deterministicSummaryThenReport() throws Exception {
        when(llm.isConfigured()).thenReturn(false);
        summary.run(new AnalysisContext(analysisId, 1, "t/t", "t", dir, "sha", List.of()));
        mvc.perform(get("/api/analyses/{id}/security/report", analysisId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disclaimer").value("Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel."))
                .andExpect(jsonPath("$.summary.aiGenerated").value(false))
                .andExpect(jsonPath("$.summary.priorities[0]").value(org.hamcrest.Matchers.containsString("Commande dynamique")))
                .andExpect(jsonPath("$.counts.CRITICAL").value(1))
                .andExpect(jsonPath("$.counts.LOW").value(1))
                .andExpect(jsonPath("$.findings[0].severity").value("CRITICAL"))
                .andExpect(jsonPath("$.findings[0].source").value("DETERMINISTIC"))
                .andExpect(jsonPath("$.findings[0].aiQualified").value(false))
                .andExpect(jsonPath("$.vulnerabilities[0].vulnId").value("V-HIGH"));
    }

    @Test
    void aiSummaryIsStored() throws Exception {
        when(llm.isConfigured()).thenReturn(true);
        when(llm.chatJson(any(), eq(SecuritySummaryStep.SecuritySummary.class), any(LlmCallContext.class)))
                .thenReturn(new SecuritySummaryStep.SecuritySummary("Synthèse IA", List.of("Corriger l'injection")));
        summary.run(new AnalysisContext(analysisId, 1, "t/t", "t", dir, "sha", List.of()));
        mvc.perform(get("/api/analyses/{id}/security/report", analysisId))
                .andExpect(jsonPath("$.summary.text").value("Synthèse IA"))
                .andExpect(jsonPath("$.summary.aiGenerated").value(true));
    }

    @Test
    void markdownReportHasBanner() throws Exception {
        mvc.perform(get("/api/analyses/{id}/security/report.md", analysisId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/markdown"))
                .andExpect(content().string(org.hamcrest.Matchers.startsWith("> **Pré-audit assisté par IA")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Commande dynamique")));
    }

    @Test
    void patchUpdatesStatusAndValidates() throws Exception {
        mvc.perform(patch("/api/findings/{id}", critical).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CONFIRMED\",\"comment\":\"vu\"}"))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM findings WHERE id=?", String.class, critical)).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT status_comment FROM findings WHERE id=?", String.class, critical)).isEqualTo("vu");
        mvc.perform(patch("/api/findings/{id}", critical).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"NOPE\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/findings/{id}", 987654321L).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"FIXED\"}"))
                .andExpect(status().isNotFound());
        // constat QUALITY
        jdbc.update("INSERT INTO findings(analysis_id, category, rule, title, severity, status, created_at) VALUES (?,'QUALITY','GOD_CLASS','x','LOW','TODO','t')", analysisId);
        long q = jdbc.queryForObject("SELECT max(id) FROM findings", Long.class);
        mvc.perform(patch("/api/findings/{id}", q).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"FALSE_POSITIVE\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void unknownAnalysisIs404() throws Exception {
        mvc.perform(get("/api/analyses/{id}/security/report", 987654321L)).andExpect(status().isNotFound());
    }
}
