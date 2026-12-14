package com.neosoft.neoanalyzer.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClient;

import com.neosoft.neoanalyzer.github.GithubClient;
import com.neosoft.neoanalyzer.gitlab.GitlabClient;

/**
 * API des paramètres : secrets absents du GET, règles de validation, écriture du .env temporaire de test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SettingsControllerTest {

    @Autowired MockMvc mvc;
    @Autowired GithubClient github;
    @Autowired GitlabClient gitlab;

    static final Path dir = createDir();

    static Path createDir() {
        try {
            return Files.createTempDirectory("neoanalyzer-settings-test-");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("NEOANALYZER_DATA_DIR", () -> dir.resolve("data").toString());
        registry.add("NEOANALYZER_ENV_FILE", () -> dir.resolve("test.env").toString());
        // valeurs de départ des paramètres, sans lire le vrai .env
        registry.add("GITHUB_TOKEN", () -> "github-token-de-test");
        registry.add("GITLAB_TOKEN", () -> "gitlab-token-de-test");
        registry.add("LLM_BASE_URL", () -> "");
        registry.add("LLM_API_KEY", () -> "");
        registry.add("LLM_MODEL", () -> "");
    }

    private String envContent() throws Exception {
        Path env = dir.resolve("test.env");
        return Files.exists(env) ? Files.readString(env) : "";
    }

    /** HTTP simulé pour les PUT qui déclenchent une synchronisation GitHub / GitLab. */
    private void mockHttp(String... expectations) {
        MockRestServiceServer server = MockRestServiceServer.bindTo(TestConfig.builder).build();
        github.reconfigure("github-token-de-test", "AnthonyPereira");
        gitlab.reconfigure("https://gitlab.com", "gitlab-token-de-test");
        for (String url : expectations) {
            server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(url))
                    .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators
                            .withSuccess("[]", MediaType.APPLICATION_JSON));
        }
    }

    /** Clients GitHub / GitLab de test, construits sur un builder conservé pour y brancher le serveur simulé. */
    @org.springframework.boot.test.context.TestConfiguration
    static class TestConfig {
        static RestClient.Builder builder;
        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        RestClient.Builder testBuilder() {
            builder = RestClient.builder();
            return builder;
        }
        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        GithubClient githubClient(RestClient.Builder b) {
            return new GithubClient(b, "github-token-de-test", "AnthonyPereira");
        }
        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        GitlabClient gitlabClient(RestClient.Builder b) {
            return new GitlabClient(b, "https://gitlab.com", "gitlab-token-de-test");
        }
    }

    @Test
    @Order(1)
    void getNeverReturnsSecrets() throws Exception {
        mvc.perform(get("/api/settings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.githubTokenSet").value(true))
                .andExpect(jsonPath("$.gitlabTokenSet").value(true))
                .andExpect(jsonPath("$.llmApiKeySet").value(false))
                .andExpect(jsonPath("$.githubToken").doesNotExist())
                .andExpect(jsonPath("$.gitlabToken").doesNotExist())
                .andExpect(jsonPath("$.llmApiKey").doesNotExist());
    }

    @Test
    @Order(2)
    void refusesAnotherGithubAccount() throws Exception {
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON).content("""
                {"githubUser": "AutreCompte"}
                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Seul le compte GitHub AnthonyPereira est autorisé (règle du projet)."));
        // rien n'a été modifié
        assertThat(envContent()).doesNotContain("AutreCompte");
    }

    @Test
    @Order(3)
    void refusesGitlabUrlChangeWithoutNewToken() throws Exception {
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON).content("""
                {"gitlabUrl": "https://gitlab.example.com"}
                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(
                        "L'URL GitLab change : fournir un nouveau gitlabToken ou clearGitlabToken."));
        assertThat(envContent()).isEmpty();
    }

    @Test
    @Order(4)
    void refusesInvalidNumbers() throws Exception {
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON).content("""
                {"llmContextTokens": 100}
                """))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON).content("""
                {"llmTimeoutSeconds": 0}
                """))
                .andExpect(status().isBadRequest());
        assertThat(envContent()).isEmpty();
    }

    @Test
    @Order(5)
    void updatesSettingsAndWritesEnvFile() throws Exception {
        mockHttp(); // aucune synchronisation attendue : ni GitHub ni GitLab ne changent
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON).content("""
                {"llmModel": "standard", "llmContextTokens": 32000, "startAnalyses": false}
                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.llmModel").value("standard"))
                .andExpect(jsonPath("$.analysesStarted").value(0))
                .andExpect(jsonPath("$.warnings").isArray());
        String env = envContent();
        assertThat(env).contains("LLM_MODEL=standard");
        // S3 : seules les clés réellement modifiées sont écrites, les secrets inchangés ne sont pas réécrits
        assertThat(env).doesNotContain("GITHUB_TOKEN");
        assertThat(env).doesNotContain("GITHUB_USER");
    }

    @Test
    @Order(6)
    void clearGithubTokenEmptiesIt() throws Exception {
        mockHttp("https://api.github.com/users/AnthonyPereira/repos?per_page=100&page=1",
                "https://gitlab.com/api/v4/projects?owned=true&statistics=true&per_page=100&page=1");
        mvc.perform(put("/api/settings").contentType(MediaType.APPLICATION_JSON).content("""
                {"clearGithubToken": true}
                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.githubTokenSet").value(false));
        assertThat(envContent()).contains("GITHUB_TOKEN=\n");
    }
}
