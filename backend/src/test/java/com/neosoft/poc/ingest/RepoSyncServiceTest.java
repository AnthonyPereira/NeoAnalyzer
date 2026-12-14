package com.neosoft.poc.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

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

import com.neosoft.poc.github.GithubClient;
import com.neosoft.poc.gitlab.GitlabClient;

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
            return Files.createTempDirectory("poc-repo-sync-test-");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("POC_DATA_DIR", () -> dataDir.toString());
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
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES ('test/old', 'old', 'GITHUB')");
        MockRestServiceServer server = mockServer();
        server.expect(requestTo("https://api.github.com/users/AnthonyPereira/repos?per_page=100&page=1"))
                .andRespond(withServerError());

        sync.sync(true);

        assertThat(sync.status().errors()).isNotEmpty();
        assertThat(sync.status().errors().get(0)).contains("GitHub");
        // erreur GitHub : le dépôt n'est PAS archivé
        assertThat(repos.findByFullName("test/old")).isNotNull();
        server.verify();
    }

    @Test
    void archivesAndUpsertsOnSuccess() {
        MockRestServiceServer server = mockServer();
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES ('test/old', 'old', 'GITHUB')");
        server.expect(requestTo("https://api.github.com/users/AnthonyPereira/repos?per_page=100&page=1"))
                .andRespond(withSuccess("""
                        [{"full_name":"test/new","name":"new","private":false,"default_branch":"main",\
                        "language":"Java","size":10,"pushed_at":"2026-02-02T00:00:00Z"}]
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.github.com/repos/test/new/languages"))
                .andRespond(withSuccess("{\"Java\": 100}", MediaType.APPLICATION_JSON));

        sync.sync(true);

        assertThat(sync.status().errors()).isEmpty();
        assertThat(repos.findByFullName("test/old")).isNull();   // absent de la liste : archivé
        assertThat(repos.findByFullName("test/new")).isNotNull(); // présent : créé
        assertThat(sync.status().lastSyncAt()).isNotNull();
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
        assertThat(sync.status().errors()).isEmpty();
    }

    @Test
    void throttlesWhenNotForced() {
        MockRestServiceServer server = mockServer();
        server.expect(requestTo("https://api.github.com/users/AnthonyPereira/repos?per_page=100&page=1"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        sync.sync(true);
        // deuxième appel sans force dans les 30 s : aucune nouvelle requête
        sync.sync(false);
        assertThat(sync.status().lastSyncAt()).isNotNull();
        server.verify();
    }
}
