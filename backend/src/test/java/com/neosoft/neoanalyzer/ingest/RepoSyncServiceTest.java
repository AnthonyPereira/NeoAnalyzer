package com.neosoft.neoanalyzer.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.neosoft.neoanalyzer.github.GithubClient;
import com.neosoft.neoanalyzer.gitlab.GitlabClient;

import tools.jackson.databind.json.JsonMapper;

/**
 * Synchronisation avec serveur GitHub simulé : pas d'appel réseau réel, pas d'archivage en cas d'erreur.
 */
@SpringBootTest
class RepoSyncServiceTest {

    @Autowired RepoRepository repos;
    @Autowired JdbcTemplate jdbc;
    @Autowired RestClient.Builder builder;
    @Autowired JsonMapper mapper;

    RepoSyncService sync;

    static final Path dataDir = createDataDir();

    static Path createDataDir() {
        try {
            return Files.createTempDirectory("neoanalyzer-repo-sync-test-");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("NEOANALYZER_DATA_DIR", () -> dataDir.toString());
    }

    @BeforeEach
    void setUp() {
        mockServer(); // pas de jeton GitLab : les dépôts GITLAB sont archivés
        jdbc.update("DELETE FROM analyses");
        jdbc.update("DELETE FROM repos");
        jdbc.update("DELETE FROM removed_repos");
        sync.reset();
    }

    /** Serveur HTTP simulé branché sur le builder partagé ; le client GitHub est reconfiguré dessus. */
    private MockRestServiceServer mockServer() {
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        // clients construits sur ce même builder : aucune requête réseau réelle
        GithubClient github = new GithubClient(builder, "", "AnthonyPereira");
        GitlabClient gitlab = new GitlabClient(builder, "https://gitlab.com", "");
        sync = new RepoSyncService(github, gitlab, repos, mapper);
        return server;
    }

    @Test
    void noArchiveWhenSourceFails() {
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES ('AnthonyPereira/old', 'old', 'GITHUB')");
        MockRestServiceServer server = mockServer();
        server.expect(requestTo("https://api.github.com/users/AnthonyPereira/repos?per_page=100&page=1"))
                .andRespond(withServerError());

        sync.sync(true);

        assertThat(sync.getStatus().errors()).isNotEmpty();
        assertThat(sync.getStatus().errors().get(0)).contains("GitHub");
        // erreur GitHub : le dépôt n'est PAS archivé
        assertThat(repos.findByFullName("AnthonyPereira/old")).isNotNull();
        server.verify();
    }

    @Test
    void archivesAndUpsertsOnSuccess() {
        MockRestServiceServer server = mockServer();
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES ('AnthonyPereira/old', 'old', 'GITHUB')");
        server.expect(requestTo("https://api.github.com/users/AnthonyPereira/repos?per_page=100&page=1"))
                .andRespond(withSuccess("""
                        [{"full_name":"AnthonyPereira/new","name":"new","private":false,"default_branch":"main",\
                        "language":"Java","size":10,"pushed_at":"2026-02-02T00:00:00Z"},\
                         {"full_name":"other/repo","name":"repo","private":false}]
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.github.com/repos/AnthonyPereira/new/languages"))
                .andRespond(withSuccess("{\"Java\": 100}", MediaType.APPLICATION_JSON));

        sync.sync(true);

        assertThat(sync.getStatus().errors()).isEmpty();
        assertThat(repos.findByFullName("AnthonyPereira/old")).isNull();   // absent de la liste : archivé
        assertThat(repos.findByFullName("AnthonyPereira/new")).isNotNull(); // présent : créé
        // règle du projet : les dépôts hors compte AnthonyPereira sont ignorés
        assertThat(repos.findByFullName("other/repo")).isNull();
        assertThat(sync.getStatus().lastSyncAt()).isNotNull();
        server.verify();
    }

    @Test
    void keepsOldLanguagesAndPushedAtWhenLanguagesFail() {
        // S2 : échec de lecture des langages -> ancienne valeur de languages et ancien pushed_at conservés
        MockRestServiceServer server = mockServer();
        jdbc.update(
                "INSERT INTO repos(full_name, name, source, languages, pushed_at) VALUES ('AnthonyPereira/keep', 'keep', 'GITHUB', '{\"Java\": 42}', '2026-01-01T00:00:00Z')");
        server.expect(requestTo("https://api.github.com/users/AnthonyPereira/repos?per_page=100&page=1"))
                .andRespond(withSuccess("""
                        [{"full_name":"AnthonyPereira/keep","name":"keep","private":false,"default_branch":"main",\
                        "language":"Java","size":10,"pushed_at":"2026-03-03T00:00:00Z"}]
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.github.com/repos/AnthonyPereira/keep/languages"))
                .andRespond(withServerError());

        sync.sync(true);

        Map<String, Object> repo = repos.findByFullName("AnthonyPereira/keep");
        assertThat(repo).isNotNull();
        assertThat((String) repo.get("languages")).isEqualTo("{\"Java\": 42}");
        assertThat((String) repo.get("pushed_at")).isEqualTo("2026-01-01T00:00:00Z");
        server.verify();
    }

    @Test
    void gitlabReposArchivedWithoutToken() {
        MockRestServiceServer server = mockServer();
        server.expect(requestTo("https://api.github.com/users/AnthonyPereira/repos?per_page=100&page=1"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES ('gitlab:me/proj', 'proj', 'GITLAB')");

        sync.sync(true);

        assertThat(repos.findByFullName("gitlab:me/proj")).isNull();
        assertThat(sync.getStatus().errors()).isEmpty();
    }

    @Test
    void throttlesWhenNotForced() {
        MockRestServiceServer server = mockServer();
        server.expect(requestTo("https://api.github.com/users/AnthonyPereira/repos?per_page=100&page=1"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        sync.sync(true);
        // deuxième appel sans force dans les 30 s : aucune nouvelle requête
        sync.sync(false);
        assertThat(sync.getStatus().lastSyncAt()).isNotNull();
        server.verify();
    }

    @Test
    void minIntervalIsThirtySecondsWithGithubToken() {
        sync = new RepoSyncService(new GithubClient(builder, "un-jeton", "AnthonyPereira"),
                new GitlabClient(builder, "https://gitlab.com", ""), repos, mapper);
        assertThat(sync.minIntervalSeconds()).isEqualTo(30);
    }

    @Test
    void minIntervalIsTenMinutesWithoutGithubToken() {
        sync = new RepoSyncService(new GithubClient(builder, "", "AnthonyPereira"),
                new GitlabClient(builder, "https://gitlab.com", ""), repos, mapper);
        assertThat(sync.minIntervalSeconds()).isEqualTo(600);
    }
}
