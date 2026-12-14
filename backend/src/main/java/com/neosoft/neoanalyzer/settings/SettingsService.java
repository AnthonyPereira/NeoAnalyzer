package com.neosoft.neoanalyzer.settings;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import com.neosoft.neoanalyzer.github.GithubClient;
import com.neosoft.neoanalyzer.gitlab.GitlabClient;
import com.neosoft.neoanalyzer.ingest.AnalysisRepository;
import com.neosoft.neoanalyzer.ingest.Cloner;
import com.neosoft.neoanalyzer.ingest.RepoRepository;
import com.neosoft.neoanalyzer.ingest.RepoSyncService;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.llm.TokenBudget;
import com.neosoft.neoanalyzer.pipeline.PipelineService;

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
    private final AnalysisRepository analyses;
    private final RepoSyncService syncService;
    private final RepoRepository repos;
    private final PipelineService pipeline;
    private volatile Current current;

    public SettingsService(Environment env, GithubClient github, GitlabClient gitlab, Cloner cloner, LlmClient llm,
            TokenBudget budget, EnvFile envFile, AnalysisRepository analyses, RepoSyncService syncService,
            RepoRepository repos, PipelineService pipeline) {
        this.github = github;
        this.gitlab = gitlab;
        this.cloner = cloner;
        this.llm = llm;
        this.budget = budget;
        this.envFile = envFile;
        this.analyses = analyses;
        this.syncService = syncService;
        this.repos = repos;
        this.pipeline = pipeline;
        this.current = new Current(
                getOrDefault(env.getProperty("GITHUB_USER"), "AnthonyPereira"),
                getOrDefault(env.getProperty("GITHUB_TOKEN"), ""),
                getOrDefault(env.getProperty("GITLAB_URL"), "https://gitlab.com"),
                getOrDefault(env.getProperty("GITLAB_TOKEN"), ""),
                getOrDefault(env.getProperty("LLM_BASE_URL"), ""),
                getOrDefault(env.getProperty("LLM_API_KEY"), ""),
                getOrDefault(env.getProperty("LLM_MODEL"), ""),
                parseInt(env.getProperty("LLM_CONTEXT_TOKENS"), 32000),
                parseInt(env.getProperty("LLM_OUTPUT_RESERVE"), 4000),
                parseBool(env.getProperty("LLM_JSON_MODE"), true),
                parseInt(env.getProperty("LLM_TIMEOUT_SECONDS"), 60),
                getOrDefault(env.getProperty("EMBEDDINGS_MODEL"), ""));
    }

    public Settings getSettings() {
        Current c = current;
        return new Settings(c.githubUser(), !c.githubToken().isBlank(), c.gitlabUrl(), !c.gitlabToken().isBlank(),
                c.llmBaseUrl(), !c.llmApiKey().isBlank(), c.llmModel(), c.llmContextTokens(), c.llmOutputReserve(),
                c.llmJsonMode(), c.llmTimeoutSeconds(), c.embeddingsModel());
    }

    /** Valide toutes les règles puis applique : .env, reconfiguration, synchronisation, analyses. */
    public synchronized UpdateResult apply(UpdateRequest req) {
        Current cur = current;
        List<String> warnings = new ArrayList<>();

        checkSecret("githubToken", req.githubToken());
        checkSecret("gitlabToken", req.gitlabToken());
        checkSecret("llmApiKey", req.llmApiKey());

        String githubUser = isBlank(req.githubUser()) ? cur.githubUser() : req.githubUser().trim();
        if (!"AnthonyPereira".equalsIgnoreCase(githubUser)) {
            throw new IllegalArgumentException(
                    "Seul le compte GitHub AnthonyPereira est autorisé (règle du projet).");
        }
        String githubToken = resolveSecret(req.githubToken(), req.clearGithubToken(), cur.githubToken());
        if (hasText(req.githubToken())) {
            checkGithubToken(req.githubToken().trim());
        }

        String gitlabUrl = isBlank(req.gitlabUrl()) ? cur.gitlabUrl() : req.gitlabUrl().trim();
        validateGitlabUrl(gitlabUrl);
        boolean gitlabUrlChanged = !gitlabUrl.equals(cur.gitlabUrl());
        if (gitlabUrlChanged && !cur.gitlabToken().isBlank() && !Boolean.TRUE.equals(req.clearGitlabToken())
                && !hasText(req.gitlabToken())) {
            throw new IllegalArgumentException(
                    "L'URL GitLab change : fournir un nouveau gitlabToken ou clearGitlabToken.");
        }
        String gitlabToken = resolveSecret(req.gitlabToken(), req.clearGitlabToken(), cur.gitlabToken());
        if (hasText(req.gitlabToken())) {
            checkGitlabToken(gitlabUrl, gitlabToken);
        }

        String llmBaseUrl = isBlank(req.llmBaseUrl()) ? cur.llmBaseUrl() : req.llmBaseUrl().trim();
        if (!llmBaseUrl.isBlank() && !llmBaseUrl.matches("https?://.*")) {
            throw new IllegalArgumentException("L'URL du modèle doit commencer par http:// ou https://.");
        }
        boolean llmBaseUrlChanged = !llmBaseUrl.equals(cur.llmBaseUrl());
        if (llmBaseUrlChanged && !cur.llmApiKey().isBlank() && !Boolean.TRUE.equals(req.clearLlmApiKey())
                && !hasText(req.llmApiKey())) {
            throw new IllegalArgumentException(
                    "L'URL du modèle change : fournir une nouvelle llmApiKey ou clearLlmApiKey.");
        }
        String llmApiKey = resolveSecret(req.llmApiKey(), req.clearLlmApiKey(), cur.llmApiKey());

        String llmModel = isBlank(req.llmModel()) ? cur.llmModel() : req.llmModel().trim();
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
        // S3 : seules les clés réellement modifiées sont écrites dans .env.
        envFile.update(buildChangedEnvValues(cur, githubUser, githubToken, gitlabUrl, gitlabToken, llmBaseUrl, llmApiKey,
                llmModel, llmContextTokens, llmOutputReserve, llmJsonMode, llmTimeoutSeconds, embeddingsModel));

        boolean githubChanged = !githubToken.equals(cur.githubToken())
                || !githubUser.equalsIgnoreCase(cur.githubUser());
        boolean gitlabChanged = gitlabUrlChanged || !gitlabToken.equals(cur.gitlabToken());
        boolean llmUrlChanged = !llmBaseUrl.equals(cur.llmBaseUrl());
        boolean llmModelChanged = !llmModel.equals(cur.llmModel());
        boolean llmJsonModeChanged = llmJsonMode != cur.llmJsonMode();
        boolean llmChanged = llmUrlChanged || !llmApiKey.equals(cur.llmApiKey()) || llmModelChanged
                || !embeddingsModel.equals(cur.embeddingsModel()) || llmJsonModeChanged
                || llmContextTokens != cur.llmContextTokens() || llmOutputReserve != cur.llmOutputReserve()
                || llmTimeoutSeconds != cur.llmTimeoutSeconds();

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
                warnings.add("Synchronisation : " + extractMessage(e));
            }
            warnings.addAll(syncService.getStatus().errors());
        }

        int analysesStarted = 0;
        if (Boolean.TRUE.equals(req.startAnalyses()) && (llmChanged || githubChanged || gitlabChanged)) {
            // Analyse forcée de tous les dépôts uniquement si la configuration du modèle (URL, modèle ou JSON) change.
            boolean force = llmUrlChanged || llmModelChanged || llmJsonModeChanged;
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
                    warnings.add("Analyse de " + repo.get("full_name") + " : " + extractMessage(e));
                }
            }
        }
        // I25 : quand la configuration du modèle change, relancer (sans force) les dépôts
        // dont la dernière analyse est en échec, incomplète ou partiellement ignorée — uniquement à la demande.
        if (Boolean.TRUE.equals(req.startAnalyses()) && llmChanged) {
            for (Long repoId : analyses.findRepoIdsNeedingRestart()) {
                Map<String, Object> repo = repos.findById(repoId);
                try {
                    if (!pipeline.startAnalysis(repoId, false).reused()) {
                        analysesStarted++;
                    }
                } catch (RuntimeException e) {
                    warnings.add("Relance de " + (repo == null ? repoId : repo.get("full_name"))
                            + " : " + extractMessage(e));
                }
            }
        }
        return new UpdateResult(getSettings(), analysesStarted, warnings);
    }

    /** Valeurs du .env, limitées aux clés dont la valeur change réellement par rapport à la configuration courante (S3). */
    private Map<String, String> buildChangedEnvValues(Current cur, String githubUser, String githubToken, String gitlabUrl,
            String gitlabToken, String llmBaseUrl, String llmApiKey, String llmModel, int llmContextTokens,
            int llmOutputReserve, boolean llmJsonMode, int llmTimeoutSeconds, String embeddingsModel) {
        Map<String, String> all = buildEnvValues(githubUser, githubToken, gitlabUrl, gitlabToken, llmBaseUrl,
                llmApiKey, llmModel, llmContextTokens, llmOutputReserve, llmJsonMode, llmTimeoutSeconds,
                embeddingsModel);
        Map<String, String> currentValues = buildEnvValues(cur.githubUser(), cur.githubToken(), cur.gitlabUrl(),
                cur.gitlabToken(), cur.llmBaseUrl(), cur.llmApiKey(), cur.llmModel(), cur.llmContextTokens(),
                cur.llmOutputReserve(), cur.llmJsonMode(), cur.llmTimeoutSeconds(), cur.embeddingsModel());
        all.entrySet().removeIf(e -> e.getValue().equals(currentValues.get(e.getKey())));
        return all;
    }

    private Map<String, String> buildEnvValues(String githubUser, String githubToken, String gitlabUrl, String gitlabToken,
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
        return hasText(newValue) ? newValue.trim() : current;
    }

    /** Un nouveau secret ne doit contenir que des caractères imprimables ASCII sans espace ; aucun appel réseau avant. */
    private static void checkSecret(String name, String value) {
        if (value != null && !value.isBlank() && !value.trim().matches("[\\x21-\\x7E]+")) {
            throw new IllegalArgumentException(name
                    + " invalide : seuls les caractères imprimables sans espace (codes 33 à 126) sont autorisés.");
        }
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static boolean isBlank(String s) {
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
            throw new IllegalArgumentException("Vérification du jeton GitHub impossible : " + extractMessage(e));
        }
    }

    private void checkGitlabToken(String url, String token) {
        try {
            gitlab.getLogin(url, token);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Vérification du jeton GitLab impossible : " + extractMessage(e));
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

    private static String extractMessage(RuntimeException e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    /** Valeur de repli si la propriété est absente ou vide. */
    private static String getOrDefault(String value, String fallback) {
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
