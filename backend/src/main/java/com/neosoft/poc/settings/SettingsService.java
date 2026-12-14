package com.neosoft.poc.settings;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import com.neosoft.poc.github.GithubClient;
import com.neosoft.poc.gitlab.GitlabClient;
import com.neosoft.poc.ingest.Cloner;
import com.neosoft.poc.ingest.RepoRepository;
import com.neosoft.poc.ingest.RepoSyncService;
import com.neosoft.poc.llm.LlmClient;
import com.neosoft.poc.llm.TokenBudget;
import com.neosoft.poc.pipeline.PipelineService;

/** Lecture et modification des paramètres (fichier .env + reconfiguration à chaud des clients). */
@Service
public class SettingsService {

    public record Settings(String githubUser, boolean githubTokenSet, String gitlabUrl, boolean gitlabTokenSet,
            String llmBaseUrl, boolean llmApiKeySet, String llmModel, int llmContextTokens, int llmOutputReserve,
            boolean llmJsonMode, int llmTimeoutSeconds, String embeddingsModel) {
    }

    public record UpdateRequest(String githubUser, String gitlabUrl, String llmBaseUrl, String llmModel,
            Integer llmContextTokens, Integer llmOutputReserve, Boolean llmJsonMode, Integer llmTimeoutSeconds,
            String embeddingsModel, String githubToken, String gitlabToken, String llmApiKey,
            Boolean clearGithubToken, Boolean clearGitlabToken, Boolean clearLlmApiKey, Boolean startAnalyses) {
    }

    public record UpdateResult(Settings settings, int analysesStarted, List<String> warnings) {
    }

    /** Configuration courante (y compris secrets, jamais renvoyés), mise à jour par apply. */
    private record Current(String githubUser, String githubToken, String gitlabUrl, String gitlabToken,
            String llmBaseUrl, String llmApiKey, String llmModel, int llmContextTokens, int llmOutputReserve,
            boolean llmJsonMode, int llmTimeoutSeconds, String embeddingsModel) {
    }

    private final GithubClient github;
    private final GitlabClient gitlab;
    private final Cloner cloner;
    private final LlmClient llm;
    private final TokenBudget budget;
    private final EnvFile envFile;
    private final RepoSyncService syncService;
    private final RepoRepository repos;
    private final PipelineService pipeline;
    private volatile Current current;

    public SettingsService(Environment env, GithubClient github, GitlabClient gitlab, Cloner cloner, LlmClient llm,
            TokenBudget budget, EnvFile envFile, RepoSyncService syncService, RepoRepository repos,
            PipelineService pipeline) {
        this.github = github;
        this.gitlab = gitlab;
        this.cloner = cloner;
        this.llm = llm;
        this.budget = budget;
        this.envFile = envFile;
        this.syncService = syncService;
        this.repos = repos;
        this.pipeline = pipeline;
        this.current = new Current(
                or(env.getProperty("GITHUB_USER"), "AnthonyPereira"),
                or(env.getProperty("GITHUB_TOKEN"), ""),
                or(env.getProperty("GITLAB_URL"), "https://gitlab.com"),
                or(env.getProperty("GITLAB_TOKEN"), ""),
                or(env.getProperty("LLM_BASE_URL"), ""),
                or(env.getProperty("LLM_API_KEY"), ""),
                or(env.getProperty("LLM_MODEL"), ""),
                parseInt(env.getProperty("LLM_CONTEXT_TOKENS"), 32000),
                parseInt(env.getProperty("LLM_OUTPUT_RESERVE"), 4000),
                parseBool(env.getProperty("LLM_JSON_MODE"), true),
                parseInt(env.getProperty("LLM_TIMEOUT_SECONDS"), 60),
                or(env.getProperty("EMBEDDINGS_MODEL"), ""));
    }

    public Settings current() {
        Current c = current;
        return new Settings(c.githubUser(), !c.githubToken().isBlank(), c.gitlabUrl(), !c.gitlabToken().isBlank(),
                c.llmBaseUrl(), !c.llmApiKey().isBlank(), c.llmModel(), c.llmContextTokens(), c.llmOutputReserve(),
                c.llmJsonMode(), c.llmTimeoutSeconds(), c.embeddingsModel());
    }

    /** Valide toutes les règles puis applique : .env, reconfiguration, synchronisation, analyses. */
    public UpdateResult apply(UpdateRequest req) {
        Current cur = current;
        List<String> warnings = new ArrayList<>();

        String githubUser = blank(req.githubUser()) ? cur.githubUser() : req.githubUser().trim();
        if (!"AnthonyPereira".equalsIgnoreCase(githubUser)) {
            throw new IllegalArgumentException(
                    "Seul le compte GitHub AnthonyPereira est autorisé (règle du projet).");
        }
        String githubToken = resolveSecret(req.githubToken(), req.clearGithubToken(), cur.githubToken());
        if (given(req.githubToken())) {
            checkGithubToken(req.githubToken().trim());
        }

        String gitlabUrl = blank(req.gitlabUrl()) ? cur.gitlabUrl() : req.gitlabUrl().trim();
        validateGitlabUrl(gitlabUrl);
        boolean gitlabUrlChanged = !gitlabUrl.equals(cur.gitlabUrl());
        if (gitlabUrlChanged && !cur.gitlabToken().isBlank() && !Boolean.TRUE.equals(req.clearGitlabToken())
                && !given(req.gitlabToken())) {
            throw new IllegalArgumentException(
                    "L'URL GitLab change : fournir un nouveau gitlabToken ou clearGitlabToken.");
        }
        String gitlabToken = resolveSecret(req.gitlabToken(), req.clearGitlabToken(), cur.gitlabToken());
        if (given(req.gitlabToken())) {
            checkGitlabToken(gitlabUrl, gitlabToken);
        }

        String llmBaseUrl = blank(req.llmBaseUrl()) ? cur.llmBaseUrl() : req.llmBaseUrl().trim();
        if (!llmBaseUrl.isBlank() && !llmBaseUrl.matches("https?://.*")) {
            throw new IllegalArgumentException("L'URL du modèle doit commencer par http:// ou https://.");
        }
        boolean llmBaseUrlChanged = !llmBaseUrl.equals(cur.llmBaseUrl());
        if (llmBaseUrlChanged && !cur.llmApiKey().isBlank() && !Boolean.TRUE.equals(req.clearLlmApiKey())
                && !given(req.llmApiKey())) {
            throw new IllegalArgumentException(
                    "L'URL du modèle change : fournir une nouvelle llmApiKey ou clearLlmApiKey.");
        }
        String llmApiKey = resolveSecret(req.llmApiKey(), req.clearLlmApiKey(), cur.llmApiKey());

        String llmModel = blank(req.llmModel()) ? cur.llmModel() : req.llmModel().trim();
        String embeddingsModel = req.embeddingsModel() == null ? cur.embeddingsModel() : req.embeddingsModel().trim();
        boolean llmJsonMode = req.llmJsonMode() == null ? cur.llmJsonMode() : req.llmJsonMode();
        int llmContextTokens = req.llmContextTokens() == null ? cur.llmContextTokens() : req.llmContextTokens();
        int llmOutputReserve = req.llmOutputReserve() == null ? cur.llmOutputReserve() : req.llmOutputReserve();
        int llmTimeoutSeconds = req.llmTimeoutSeconds() == null ? cur.llmTimeoutSeconds() : req.llmTimeoutSeconds();
        if (llmContextTokens < 1000) {
            throw new IllegalArgumentException("llmContextTokens doit être au moins 1000.");
        }
        if (llmOutputReserve < 0 || llmOutputReserve >= llmContextTokens * 0.9) {
            throw new IllegalArgumentException(
                    "llmOutputReserve doit être positif et inférieur à 90 % du contexte.");
        }
        if (llmTimeoutSeconds < 1 || llmTimeoutSeconds > 600) {
            throw new IllegalArgumentException("llmTimeoutSeconds doit être entre 1 et 600.");
        }

        // Rien n'est modifié si une règle a échoué : à partir d'ici, toutes les validations sont passées.
        envFile.update(envValues(githubUser, githubToken, gitlabUrl, gitlabToken, llmBaseUrl, llmApiKey, llmModel,
                llmContextTokens, llmOutputReserve, llmJsonMode, llmTimeoutSeconds, embeddingsModel));

        boolean githubChanged = !githubToken.equals(cur.githubToken())
                || !githubUser.equalsIgnoreCase(cur.githubUser());
        boolean gitlabChanged = gitlabUrlChanged || !gitlabToken.equals(cur.gitlabToken());
        boolean llmChanged = !llmBaseUrl.equals(cur.llmBaseUrl()) || !llmApiKey.equals(cur.llmApiKey())
                || !llmModel.equals(cur.llmModel()) || !embeddingsModel.equals(cur.embeddingsModel())
                || llmJsonMode != cur.llmJsonMode() || llmContextTokens != cur.llmContextTokens()
                || llmOutputReserve != cur.llmOutputReserve() || llmTimeoutSeconds != cur.llmTimeoutSeconds();

        github.reconfigure(githubToken, githubUser);
        gitlab.reconfigure(gitlabUrl, gitlabToken);
        cloner.reconfigure(githubToken, gitlabUrl, gitlabToken);
        llm.reconfigure(llmBaseUrl, llmApiKey, llmModel, embeddingsModel, llmJsonMode, llmTimeoutSeconds);
        budget.reconfigure(llmContextTokens, llmOutputReserve);
        current = new Current(githubUser, githubToken, gitlabUrl, gitlabToken, llmBaseUrl, llmApiKey, llmModel,
                llmContextTokens, llmOutputReserve, llmJsonMode, llmTimeoutSeconds, embeddingsModel);

        if (githubChanged || gitlabChanged) {
            syncService.reset();
            try {
                syncService.sync(true);
            } catch (RuntimeException e) {
                warnings.add("Synchronisation : " + message(e));
            }
        }

        int analysesStarted = 0;
        if (Boolean.TRUE.equals(req.startAnalyses()) && (llmChanged || githubChanged || gitlabChanged)) {
            boolean force = llmChanged;
            for (Map<String, Object> repo : repos.findAll()) {
                long id = ((Number) repo.get("id")).longValue();
                boolean remote = !"LOCAL".equals(repo.get("source"));
                if (!force && (!remote || !(githubChanged || gitlabChanged))) {
                    continue;
                }
                try {
                    if (!pipeline.startAnalysis(id, force).reused()) {
                        analysesStarted++;
                    }
                } catch (RuntimeException e) {
                    warnings.add("Analyse de " + repo.get("full_name") + " : " + message(e));
                }
            }
        }
        return new UpdateResult(current(), analysesStarted, warnings);
    }

    private Map<String, String> envValues(String githubUser, String githubToken, String gitlabUrl, String gitlabToken,
            String llmBaseUrl, String llmApiKey, String llmModel, int llmContextTokens, int llmOutputReserve,
            boolean llmJsonMode, int llmTimeoutSeconds, String embeddingsModel) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("GITHUB_TOKEN", githubToken);
        values.put("GITHUB_USER", githubUser);
        values.put("GITLAB_URL", gitlabUrl);
        values.put("GITLAB_TOKEN", gitlabToken);
        values.put("LLM_BASE_URL", llmBaseUrl);
        values.put("LLM_API_KEY", llmApiKey);
        values.put("LLM_MODEL", llmModel);
        values.put("LLM_CONTEXT_TOKENS", String.valueOf(llmContextTokens));
        values.put("LLM_OUTPUT_RESERVE", String.valueOf(llmOutputReserve));
        values.put("LLM_JSON_MODE", String.valueOf(llmJsonMode));
        values.put("LLM_TIMEOUT_SECONDS", String.valueOf(llmTimeoutSeconds));
        values.put("EMBEDDINGS_MODEL", embeddingsModel);
        return values;
    }

    /** secret vide ou absent = inchangé ; clear* = vidé. */
    private static String resolveSecret(String newValue, Boolean clear, String current) {
        if (Boolean.TRUE.equals(clear)) {
            return "";
        }
        return given(newValue) ? newValue.trim() : current;
    }

    private static boolean given(String s) {
        return s != null && !s.isBlank();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private void checkGithubToken(String token) {
        try {
            String login = github.loginOf(token);
            if (!"AnthonyPereira".equalsIgnoreCase(login)) {
                throw new IllegalArgumentException(
                        "Le jeton GitHub fourni n'appartient pas au compte AnthonyPereira (règle du projet).");
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Vérification du jeton GitHub impossible : " + message(e));
        }
    }

    private void checkGitlabToken(String url, String token) {
        try {
            gitlab.loginOf(url, token);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Vérification du jeton GitLab impossible : " + message(e));
        }
    }

    private static void validateGitlabUrl(String url) {
        if (!url.startsWith("https://")) {
            throw new IllegalArgumentException("L'URL GitLab doit commencer par https://.");
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("URL GitLab invalide.");
        }
        if (uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException(
                    "L'URL GitLab ne doit pas contenir d'identifiants, de requête ni de fragment.");
        }
    }

    private static String message(RuntimeException e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    private static String or(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static int parseInt(String value, int fallback) {
        try {
            return value == null ? fallback : Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static boolean parseBool(String value, boolean fallback) {
        return value == null ? fallback : Boolean.parseBoolean(value.trim().toLowerCase(Locale.ROOT));
    }
}
