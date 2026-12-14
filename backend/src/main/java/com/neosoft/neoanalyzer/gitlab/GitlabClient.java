package com.neosoft.neoanalyzer.gitlab;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.neosoft.neoanalyzer.github.GithubException;
import com.neosoft.neoanalyzer.github.GithubRepo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Client GitLab (API v4). Réutilise GithubRepo et GithubException pour l'intégration à l'existant. */
@Component
public class GitlabClient {
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };

    /** Configuration courante, remplacée atomiquement par reconfigure. */
    private record Config(String url, String token, boolean tokenConfigured, RestClient client) {
    }

    private final RestClient.Builder builder;
    private volatile Config config;

    public GitlabClient(RestClient.Builder builder,
                        @Value("${GITLAB_URL:https://gitlab.com}") String url,
                        @Value("${GITLAB_TOKEN:}") String token) {
        this.builder = builder;
        this.config = build(url, token);
    }

    private Config build(String url, String token) {
        String trimmed = url == null || url.isBlank() ? "https://gitlab.com" : url.trim().replaceAll("/+$", "");
        boolean tokenConfigured = token != null && !token.isBlank();
        RestClient.Builder b = builder.clone();
        b.baseUrl(trimmed);
        if (tokenConfigured) {
            b.defaultHeader("PRIVATE-TOKEN", token.trim());
        }
        return new Config(trimmed, tokenConfigured ? token.trim() : "", tokenConfigured, b.build());
    }

    /** Change l'URL et le jeton GitLab sans redémarrer l'application. */
    public void reconfigure(String url, String token) {
        config = build(url, token);
    }

    public boolean isTokenConfigured() {
        return config.tokenConfigured();
    }

    /** URL GitLab courante, sans "/" final. */
    public String getUrl() {
        return config.url();
    }

    /** Nom d'utilisateur associé à une URL et un jeton donnés, sans modifier la configuration courante. */
    public String getLogin(String url, String token) {
        String trimmed = url == null ? "" : url.trim().replaceAll("/+$", "");
        if (!trimmed.startsWith("https://")) {
            throw new GithubException(400, "L'URL GitLab doit commencer par https://.");
        }
        RestClient.Builder b = builder.clone();
        b.baseUrl(trimmed);
        if (token != null && !token.isBlank()) {
            b.defaultHeader("PRIVATE-TOKEN", token.trim());
        }
        Map<String, Object> body = get(b.build(), "/api/v4/user", MAP);
        String username = body == null ? null : (String) body.get("username");
        if (username == null || username.isBlank()) {
            throw new GithubException(400, "Nom d'utilisateur GitLab indisponible : vérifiez le jeton fourni.");
        }
        return username;
    }

    /** Projets possédés par le jeton (20 pages maximum), limités aux projets personnels (namespace de type user). */
    public List<GithubRepo> listRepos() {
        Config c = config;
        requireHttps(c.url());
        List<GithubRepo> result = new ArrayList<>();
        for (int page = 1; page <= 20; page++) {
            List<Map<String, Object>> items = get(c.client(),
                    "/api/v4/projects?owned=true&statistics=true&per_page=100&page=" + page, LIST);
            if (items == null || items.isEmpty()) {
                break;
            }
            for (Map<String, Object> m : items) {
                if (!isUserProject(m)) {
                    continue;
                }
                Map<String, Object> stats = m.get("statistics") instanceof Map<?, ?> s
                        ? castMap(s)
                        : Map.of();
                Integer sizeKb = stats.get("repository_size") instanceof Number n
                        ? (int) (n.longValue() / 1024)
                        : null;
                String visibility = (String) m.get("visibility");
                result.add(new GithubRepo("gitlab:" + m.get("path_with_namespace"), (String) m.get("path"),
                        !"public".equals(visibility), (String) m.get("default_branch"),
                        null, sizeKb, (String) m.get("last_activity_at"), (String) m.get("web_url"),
                        (String) m.get("http_url_to_repo"), (String) m.get("description")));
            }
            if (items.size() < 100) {
                break;
            }
        }
        return result;
    }

    /** Seuls les projets dont le namespace est de type « user » (propriété personnelle) sont retenus. */
    private static boolean isUserProject(Map<String, Object> project) {
        return project.get("namespace") instanceof Map<?, ?> namespace && "user".equals(namespace.get("kind"));
    }

    /** Répartition des langages en octets, à partir des pourcentages de l'API GitLab. */
    public Map<String, Object> fetchLanguages(String fullName, Integer sizeKb) {
        Config c = config;
        requireHttps(c.url());
        String path = fullName.startsWith("gitlab:") ? fullName.substring("gitlab:".length()) : fullName;
        // URI construit explicitement pour éviter le double encodage de %2F
        URI uri = URI.create(c.url() + "/api/v4/projects/" + path.replace("/", "%2F") + "/languages");
        Map<String, Object> body = get(c.client(), uri, MAP);
        Map<String, Object> result = new LinkedHashMap<>();
        if (body != null) {
            for (Map.Entry<String, Object> e : body.entrySet()) {
                double pct = e.getValue() instanceof Number n ? n.doubleValue() : 0;
                double bytes = sizeKb == null || sizeKb == 0
                        ? Math.round(pct * 100)
                        : Math.round(sizeKb * 1024.0 * pct / 100);
                result.put(e.getKey(), (long) bytes);
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }

    private static void requireHttps(String url) {
        if (!url.startsWith("https://")) {
            throw new GithubException(400, "L'URL GitLab doit commencer par https://.");
        }
    }

    private <T> T get(RestClient client, String uri, ParameterizedTypeReference<T> type) {
        try {
            T body = client.get().uri(uri).retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), (req, res) -> {
                        throw createException(res.getStatusCode().value());
                    })
                    .body(type);
            if (body == null) {
                throw new GithubException(502, "Réponse GitLab invalide.");
            }
            return body;
        } catch (GithubException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            // Ne jamais recopier le message : il peut contenir le jeton ou l'URL configurée.
            throw new GithubException(400, "Requête GitLab invalide : configuration incorrecte.");
        } catch (RestClientException e) {
            throw new GithubException(502, "GitLab injoignable : vérifiez la connexion réseau.");
        }
    }

    private <T> T get(RestClient client, URI uri, ParameterizedTypeReference<T> type) {
        try {
            T body = client.get().uri(uri).retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), (req, res) -> {
                        throw createException(res.getStatusCode().value());
                    })
                    .body(type);
            if (body == null) {
                throw new GithubException(502, "Réponse GitLab invalide.");
            }
            return body;
        } catch (GithubException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            // Ne jamais recopier le message : il peut contenir le jeton ou l'URL configurée.
            throw new GithubException(400, "Requête GitLab invalide : configuration incorrecte.");
        } catch (RestClientException e) {
            throw new GithubException(502, "GitLab injoignable : vérifiez la connexion réseau.");
        }
    }

    static GithubException createException(int status) {
        return switch (status) {
            case 401 -> new GithubException(401, "Jeton GitLab invalide ou expiré (401). Vérifiez GITLAB_TOKEN.");
            case 403 -> new GithubException(403, "Droits insuffisants du jeton GitLab (403).");
            case 404 -> new GithubException(404, "Ressource GitLab introuvable (404).");
            case 429 -> new GithubException(429, "Limite de débit GitLab atteinte (429). Réessayez plus tard.");
            default -> new GithubException(502, "Erreur GitLab (HTTP " + status + ").");
        };
    }
}
