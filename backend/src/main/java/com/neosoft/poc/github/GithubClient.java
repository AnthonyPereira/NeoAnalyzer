package com.neosoft.poc.github;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class GithubClient {
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };

    private final RestClient client;
    private final boolean tokenConfigured;
    private final String user;

    public GithubClient(RestClient.Builder builder,
                        @Value("${GITHUB_TOKEN:}") String token,
                        @Value("${GITHUB_USER:AnthonyPereira}") String user) {
        this.tokenConfigured = token != null && !token.isBlank();
        this.user = user == null || user.isBlank() ? "AnthonyPereira" : user;
        builder.baseUrl("https://api.github.com")
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader(HttpHeaders.USER_AGENT, "poc-code-intelligence");
        if (tokenConfigured) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token.trim());
        }
        this.client = builder.build();
    }

    public boolean tokenConfigured() {
        return tokenConfigured;
    }

    /** Login du propriétaire du jeton, ou null si aucun jeton. */
    public String me() {
        if (!tokenConfigured) {
            return null;
        }
        Map<String, Object> body = get("/user", MAP);
        return body == null ? null : (String) body.get("login");
    }

    public List<GithubRepo> listRepos() {
        List<GithubRepo> result = new ArrayList<>();
        for (int page = 1; page <= 20; page++) {
            List<Map<String, Object>> items = tokenConfigured
                    ? get("/user/repos?affiliation=owner&per_page=100&page=" + page, LIST)
                    : get("/users/" + user + "/repos?per_page=100&page=" + page, LIST);
            if (items == null || items.isEmpty()) {
                break;
            }
            for (Map<String, Object> m : items) {
                result.add(new GithubRepo((String) m.get("full_name"), (String) m.get("name"),
                        Boolean.TRUE.equals(m.get("private")), (String) m.get("default_branch"),
                        (String) m.get("language"), m.get("size") instanceof Number n ? n.intValue() : null,
                        (String) m.get("pushed_at"), (String) m.get("html_url"), (String) m.get("clone_url"),
                        (String) m.get("description")));
            }
            if (items.size() < 100) {
                break;
            }
        }
        return result;
    }

    public Map<String, Object> languages(String fullName) {
        Map<String, Object> body = get("/repos/" + fullName + "/languages", MAP);
        return body == null ? Map.of() : body;
    }

    private <T> T get(String uri, ParameterizedTypeReference<T> type) {
        try {
            return client.get().uri(uri).retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        String remaining = res.getHeaders().getFirst("X-RateLimit-Remaining");
                        throw toException(res.getStatusCode().value(), remaining);
                    })
                    .body(type);
        } catch (GithubException e) {
            throw e;
        } catch (RestClientException e) {
            throw new GithubException(502, "GitHub injoignable : vérifiez la connexion réseau.");
        }
    }

    static GithubException toException(int status, String rateRemaining) {
        return switch (status) {
            case 401 -> new GithubException(401, "Jeton GitHub invalide ou expiré (401). Vérifiez GITHUB_TOKEN.");
            case 403 -> "0".equals(rateRemaining)
                    ? new GithubException(429, "Limite de débit GitHub atteinte (403). Renseignez GITHUB_TOKEN ou réessayez plus tard.")
                    : new GithubException(403, "Droits insuffisants du jeton GitHub (403).");
            case 404 -> new GithubException(404, "Ressource GitHub introuvable (404).");
            default -> new GithubException(502, "Erreur GitHub (HTTP " + status + ").");
        };
    }
}
