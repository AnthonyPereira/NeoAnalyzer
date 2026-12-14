package com.neosoft.neoanalyzer.gitlab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.neosoft.neoanalyzer.github.GithubException;
import com.neosoft.neoanalyzer.github.GithubRepo;

class GitlabClientTest {

    @Test
    void listReposMapsProjectsAndStopsOnShortPage() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GitlabClient client = new GitlabClient(builder, "https://gitlab.example.com/", "gl-token");
        server.expect(requestTo("https://gitlab.example.com/api/v4/projects?owned=true&statistics=true&per_page=100&page=1"))
                .andExpect(header("PRIVATE-TOKEN", "gl-token"))
                .andRespond(withSuccess("""
                        [{"path_with_namespace":"team/app","path":"app","visibility":"private",
                          "namespace":{"kind":"user"},
                          "default_branch":"main","statistics":{"repository_size":2621440},
                          "last_activity_at":"2026-12-01T10:00:00Z","web_url":"https://gitlab.example.com/team/app",
                          "http_url_to_repo":"https://gitlab.example.com/team/app.git","description":"Démo"},
                         {"path_with_namespace":"team/site","path":"site","visibility":"public",
                          "namespace":{"kind":"user"},
                          "default_branch":"master","last_activity_at":"2026-11-30T08:00:00Z",
                          "web_url":"https://gitlab.example.com/team/site",
                          "http_url_to_repo":"https://gitlab.example.com/team/site.git","description":null},
                         {"path_with_namespace":"group/shared","path":"shared","visibility":"private",
                          "namespace":{"kind":"group"},
                          "default_branch":"main","last_activity_at":"2026-11-29T08:00:00Z",
                          "web_url":"https://gitlab.example.com/group/shared",
                          "http_url_to_repo":"https://gitlab.example.com/group/shared.git","description":null}]
                        """, MediaType.APPLICATION_JSON));
        List<GithubRepo> repos = client.listRepos();
        server.verify();
        assertThat(repos).hasSize(2);
        GithubRepo first = repos.get(0);
        assertThat(first.fullName()).isEqualTo("gitlab:team/app");
        assertThat(first.name()).isEqualTo("app");
        assertThat(first.isPrivate()).isTrue();
        assertThat(first.defaultBranch()).isEqualTo("main");
        assertThat(first.language()).isNull();
        assertThat(first.sizeKb()).isEqualTo(2560);
        assertThat(first.pushedAt()).isEqualTo("2026-12-01T10:00:00Z");
        assertThat(first.htmlUrl()).isEqualTo("https://gitlab.example.com/team/app");
        assertThat(first.cloneUrl()).isEqualTo("https://gitlab.example.com/team/app.git");
        assertThat(first.description()).isEqualTo("Démo");
        assertThat(repos.get(1).isPrivate()).isFalse();
        assertThat(repos.get(1).sizeKb()).isNull();
        assertThat(client.getUrl()).isEqualTo("https://gitlab.example.com");
    }

    @Test
    void languagesConvertsPercentagesToBytesWithEncodedPath() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GitlabClient client = new GitlabClient(builder, "https://gitlab.example.com", "gl-token");
        // URI demandé avec %2F encodé une seule fois
        server.expect(requestTo("https://gitlab.example.com/api/v4/projects/team%2Fapp/languages"))
                .andExpect(header("PRIVATE-TOKEN", "gl-token"))
                .andRespond(withSuccess("{\"Java\":80.0,\"Kotlin\":20.0}", MediaType.APPLICATION_JSON));
        Map<String, Object> bytes = client.fetchLanguages("gitlab:team/app", 100);
        server.verify();
        assertThat(bytes).containsEntry("Java", 81920L).containsEntry("Kotlin", 20480L);
    }

    @Test
    void languagesWithoutSizeUsesPercentTimes100() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GitlabClient client = new GitlabClient(builder, "https://gitlab.example.com", "gl-token");
        server.expect(requestTo("https://gitlab.example.com/api/v4/projects/team%2Fapp/languages"))
                .andRespond(withSuccess("{\"Java\":12.5}", MediaType.APPLICATION_JSON));
        Map<String, Object> bytes = client.fetchLanguages("gitlab:team/app", null);
        server.verify();
        assertThat(bytes).containsEntry("Java", 1250L);
    }

    @Test
    void getLoginUsesGivenCredentialsWithoutChangingConfiguration() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GitlabClient client = new GitlabClient(builder, "https://gitlab.example.com", "gl-token");
        server.expect(requestTo("https://other.example.com/api/v4/user"))
                .andExpect(header("PRIVATE-TOKEN", "other-token"))
                .andRespond(withSuccess("{\"username\":\"alice\"}", MediaType.APPLICATION_JSON));
        assertThat(client.getLogin("https://other.example.com/", "other-token")).isEqualTo("alice");
        server.verify();
        assertThat(client.getUrl()).isEqualTo("https://gitlab.example.com");
    }

    @Test
    void rejectsNonHttpsUrl() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer.bindTo(builder).build();
        GitlabClient client = new GitlabClient(builder, "http://gitlab.example.com", "gl-token");
        assertThatThrownBy(client::listRepos)
                .isInstanceOf(GithubException.class)
                .hasMessageContaining("L'URL GitLab doit commencer par https://")
                .extracting(e -> ((GithubException) e).status())
                .isEqualTo(400);
        assertThatThrownBy(() -> client.getLogin("http://gitlab.example.com", "t"))
                .isInstanceOf(GithubException.class)
                .hasMessageContaining("https://");
    }

    @Test
    void unauthorizedGivesClearMessage() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GitlabClient client = new GitlabClient(builder, "https://gitlab.example.com", "bad-token");
        server.expect(requestTo("https://gitlab.example.com/api/v4/projects?owned=true&statistics=true&per_page=100&page=1"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        GithubException e = org.assertj.core.api.Assertions.catchThrowableOfType(client::listRepos,
                GithubException.class);
        assertThat(e.status()).isEqualTo(401);
        assertThat(e.getMessage()).contains("Jeton GitLab invalide").doesNotContain("bad-token");
        server.verify();
    }

    @Test
    void reconfigureChangesUrlAndToken() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GitlabClient client = new GitlabClient(builder, "https://gitlab.example.com", "gl-token");
        client.reconfigure("https://gitlab2.example.com/", "gl2");
        assertThat(client.getUrl()).isEqualTo("https://gitlab2.example.com");
        server.expect(requestTo("https://gitlab2.example.com/api/v4/user"))
                .andExpect(header("PRIVATE-TOKEN", "gl2"))
                .andRespond(withSuccess("{\"username\":\"bob\"}", MediaType.APPLICATION_JSON));
        assertThat(client.getLogin("https://gitlab2.example.com", "gl2")).isEqualTo("bob");
        server.verify();
    }
}
