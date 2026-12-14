package com.neosoft.neoanalyzer.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.neosoft.neoanalyzer.github.GithubRepo;

/**
 * Archivage et restauration des dépôts distants (base SQLite isolée dans un dossier temporaire).
 */
@SpringBootTest
class RepoRepositoryTest {

    @Autowired RepoRepository repos;
    @Autowired AnalysisRepository analyses;
    @Autowired JdbcTemplate jdbc;

    static final Path dataDir = createDataDir();

    static Path createDataDir() {
        try {
            return Files.createTempDirectory("neoanalyzer-repo-repo-test-");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("NEOANALYZER_DATA_DIR", () -> dataDir.toString());
    }

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM analyses");
        jdbc.update("DELETE FROM analysis_steps");
        jdbc.update("DELETE FROM files");
        jdbc.update("DELETE FROM repos");
        jdbc.update("DELETE FROM removed_repos");
    }

    private GithubRepo repo(String fullName) {
        return new GithubRepo(fullName, "r", false, "main", "Java", 12, "2026-01-01T00:00:00Z",
                "https://github.com/" + fullName, "https://github.com/" + fullName + ".git", null);
    }

    @Test
    void archivesMissingRepoAndRestoresSameId() {
        long id = RepoRepository.insertReturningId(jdbc,
                "INSERT INTO repos(full_name, name, source) VALUES (?, ?, 'GITHUB')", "test/old", "old");
        long analysisId = analyses.create(id, "main");

        repos.archiveMissing("GITHUB", List.of());

        assertThat(repos.findById(id)).isNull();
        assertThat(jdbc.queryForList("SELECT full_name FROM removed_repos")).hasSize(1);
        // l'analyse n'est plus visible tant que le dépôt est archivé
        assertThat(analyses.latestIdPerRepo()).isEmpty();

        repos.upsert(repo("test/old"), "{}", "GITHUB");

        Map<String, Object> restored = jdbc.queryForMap("SELECT id, full_name FROM repos");
        assertThat(((Number) restored.get("id")).longValue()).isEqualTo(id);
        assertThat(jdbc.queryForList("SELECT full_name FROM removed_repos")).isEmpty();
        // ses analyses sont toujours rattachées au même id
        assertThat(analyses.latestIdPerRepo()).containsExactly(analysisId);
    }

    @Test
    void neverArchivesLocalRepos() {
        long id = repos.upsertLocal("demo", "chemin/inexistant", "main");
        repos.archiveMissing("LOCAL", List.of());
        repos.archiveMissing("GITHUB", List.of());
        assertThat(repos.findById(id)).isNotNull();
        assertThat(jdbc.queryForList("SELECT * FROM removed_repos")).isEmpty();
    }

    @Test
    void keepsRepositoriesListedInSource() {
        repos.upsert(repo("test/kept"), "{}", "GITHUB");
        repos.upsert(repo("test/dropped"), "{}", "GITHUB");
        repos.archiveMissing("GITHUB", List.of("test/kept"));
        assertThat(repos.findByFullName("test/kept")).isNotNull();
        assertThat(repos.findByFullName("test/dropped")).isNull();
    }
}
