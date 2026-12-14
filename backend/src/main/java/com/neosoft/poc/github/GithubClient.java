package com.neosoft.poc.github;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class GithubClient {
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };

    /** Configuration courante, remplacée atomiquement par reconfigure. */
    private record Config(boolean tokenConfigured, String user, RestClient client) {
    }

    private final RestClient.Builder builder;
    private volatile Config config;

    public GithubClient(RestClient.Builder builder,
                        @Value("${GITHUB_TOKEN:}") String token,
                        @Value("${GITHUB_USER:AnthonyPereira}") String user) {
        this.builder = builder;
        this.config = build(token, user);
    }

    /** Reconstruit le RestClient à partir d'un clone propre du builder (fabrique de requêtes conservée). */
    private Config build(String token, String user) {
        boolean tokenConfigured = token != null && !token.isBlank();
        String owner = user == null || user.isBlank() ? "AnthonyPereira" : user;
        RestClient.Builder b = builder.clone();
        b.baseUrl("https://api.github.com")
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader(HttpHeaders.USER_AGENT, "poc-code-intelligence");
        if (tokenConfigured) {
            b.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token.trim());
        }
        return new Config(tokenConfigured, owner, b.build());
    }

    /** Change le jeton et l'utilisateur sans redémarrer l'application. */
    public void reconfigure(String token, String user) {
        config = build(token, user);
    }

    public boolean tokenConfigured() {
        return config.tokenConfigured();
    }

    /** Login du propriétaire du jeton, ou null si aucun jeton. */
    public String me() {
        Config c = config;
        if (!c.tokenConfigured()) {
            return null;
        }
        Map<String, Object> body = get(c.client(), "/user", MAP);
        return (String) body.get("login");
    }

    /** Login associé à un jeton donné, sans modifier la configuration courante. */
    public String loginOf(String token) {
        RestClient.Builder b = builder.clone();
        b.baseUrl("https://api.github.com")
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader(HttpHeaders.USER_AGENT, "poc-code-intelligence")
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token.trim());
        Map<String, Object> body = get(b.build(), "/user", MAP);
        String login = (String) body.get("login");
        if (login == null || login.isBlank()) {
            throw new GithubException(400, "Login GitHub indisponible : vérifiez le jeton fourni.");
        }
        return login;
    }

    public List<GithubRepo> listRepos() {
        Config c = config;
        List<GithubRepo> result = new ArrayList<>();
        for (int page = 1; page <= 20; page++) {
            List<Map<String, Object>> items = c.tokenConfigured()
                    ? get(c.client(), "/user/repos?affiliation=owner&per_page=100&page=" + page, LIST)
                    : get(c.client(), "/users/" + c.user() + "/repos?per_page=100&page=" + page, LIST);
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
        Config c = config;
        Map<String, Object> body = get(c.client(), "/repos/" + fullName + "/languages", MAP);
        return body == null ? Map.of() : body;
    }

    private <T> T get(RestClient client, String uri, ParameterizedTypeReference<T> type) {
        try {
            T body = client.get().uri(uri).retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), (req, res) -> {
                        String remaining = res.getHeaders().getFirst("X-RateLimit-Remaining");
                        throw toException(res.getStatusCode().value(), remaining);
                    })
                    .body(type);
            if (body == null) {
                throw new GithubException(502, "Réponse GitHub invalide.");
            }
            return body;
        } catch (GithubException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            // Ne jamais recopier le message : il peut contenir le jeton ou l'URL configurée.
            throw new GithubException(400, "Requête GitHub invalide : configuration incorrecte.");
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
