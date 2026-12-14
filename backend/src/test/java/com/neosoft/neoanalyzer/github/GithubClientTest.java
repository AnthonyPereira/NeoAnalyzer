package com.neosoft.neoanalyzer.github;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GithubClientTest {
    @Test
    void withoutTokenUsesPublicUserRepos() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GithubClient client = new GithubClient(builder, "", "AnthonyPereira");
        server.expect(requestTo("https://api.github.com/users/AnthonyPereira/repos?per_page=100&page=1"))
                .andRespond(withSuccess("[{\"full_name\":\"AnthonyPereira/ecommerce\",\"name\":\"ecommerce\","
                        + "\"private\":false,\"default_branch\":\"master\",\"size\":267}]", MediaType.APPLICATION_JSON));
        var repos = client.listRepos();
        assertEquals(1, repos.size());
        assertEquals("master", repos.get(0).defaultBranch());
        assertNull(client.me());
        assertEquals(false, client.tokenConfigured());
        server.verify();
    }

    @Test
    void unauthorizedGivesClearMessage() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GithubClient client = new GithubClient(builder, "bad-token", "AnthonyPereira");
        server.expect(requestTo("https://api.github.com/user")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        GithubException e = assertThrows(GithubException.class, client::me);
        assertEquals(401, e.status());
        assertTrue(e.getMessage().contains("Jeton GitHub invalide"));
        assertTrue(!e.getMessage().contains("bad-token"));
    }
}
