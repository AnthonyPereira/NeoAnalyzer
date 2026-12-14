package com.neosoft.neoanalyzer.ingest;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class FileEndpointTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @TempDir Path dir;
    long analysisId;

    @BeforeEach
    void setUp() throws Exception {
        Files.createDirectories(dir.resolve("src"));
        Files.writeString(dir.resolve("src/App.java"), "class App {}\n");
        Files.writeString(dir.resolve("app.properties"), "db.password=SuperSecretValue123\n");
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES (?, ?, 'LOCAL')", "test/file-" + System.nanoTime(), "file-test");
        Long repoId = jdbc.queryForObject("SELECT max(id) FROM repos", Long.class);
        jdbc.update("INSERT INTO analyses(repo_id, status, local_path) VALUES (?, 'DONE', ?)", repoId, dir.toString());
        analysisId = jdbc.queryForObject("SELECT max(id) FROM analyses", Long.class);
        jdbc.update("INSERT INTO files(analysis_id, path, language) VALUES (?, 'src/App.java', 'Java')", analysisId);
        jdbc.update("INSERT INTO files(analysis_id, path, language) VALUES (?, 'app.properties', 'Properties')", analysisId);
    }

    @Test
    void readsFileOfAnalysis() throws Exception {
        mvc.perform(get("/api/analyses/{id}/file", analysisId).param("path", "src/App.java"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.content").value("class App {}\n"));
    }

    @Test
    void masksSecrets() throws Exception {
        mvc.perform(get("/api/analyses/{id}/file", analysisId).param("path", "app.properties"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.content", not(containsString("SuperSecretValue123"))));
    }

    @Test
    void rejectsTraversal() throws Exception {
        mvc.perform(get("/api/analyses/{id}/file", analysisId).param("path", "../secret.txt"))
           .andExpect(status().isBadRequest());
        mvc.perform(get("/api/analyses/{id}/file", analysisId).param("path", "src/../../x"))
           .andExpect(status().isBadRequest());
    }

    @Test
    void unknownFileIs404() throws Exception {
        mvc.perform(get("/api/analyses/{id}/file", analysisId).param("path", "nope.txt"))
           .andExpect(status().isNotFound());
    }

    @Test
    void purgedCloneGivesClearMessage() throws Exception {
        // S1 : un clone purgé (local_path vidé) renvoie un message clair, pas « analyse introuvable »
        jdbc.update("UPDATE analyses SET local_path = NULL WHERE id = ?", analysisId);
        mvc.perform(get("/api/analyses/{id}/file", analysisId).param("path", "src/App.java"))
           .andExpect(status().isNotFound())
           .andExpect(jsonPath("$.error", containsString("purgé")));
    }

    @Test
    void invalidParameterTypeIs400() throws Exception {
        // S4 : un paramètre de chemin non convertible renvoie 400, pas 500
        mvc.perform(get("/api/analyses/{id}/files", "abc"))
           .andExpect(status().isBadRequest());
    }
}
