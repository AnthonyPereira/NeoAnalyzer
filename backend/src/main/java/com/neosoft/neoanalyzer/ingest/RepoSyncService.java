package com.neosoft.neoanalyzer.ingest;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

import org.springframework.stereotype.Service;

import com.neosoft.neoanalyzer.github.GithubClient;
import com.neosoft.neoanalyzer.github.GithubRepo;
import com.neosoft.neoanalyzer.gitlab.GitlabClient;

import tools.jackson.databind.json.JsonMapper;

/**
 * Synchronisation des dépôts distants avec les comptes configurés : la liste en base
 * reflète toujours ce que renvoient GitHub et GitLab (ajout, mise à jour, archivage).
 */
@Service
public class RepoSyncService {

    public record Status(String lastSyncAt, List<String> errors) {
    }

    private static final long MIN_INTERVAL_WITH_TOKEN_SECONDS = 30;
    private static final long MIN_INTERVAL_WITHOUT_TOKEN_SECONDS = 600;

    private final GithubClient github;
    private final GitlabClient gitlab;
    private final RepoRepository repos;
    private final JsonMapper mapper;

    private final ReentrantLock lock = new ReentrantLock();
    private volatile Instant lastAttempt;
    private volatile String lastSyncAt;
    private volatile List<String> errors = List.of();
    private volatile RuntimeException lastFailure;

    public RepoSyncService(GithubClient github, GitlabClient gitlab, RepoRepository repos, JsonMapper mapper) {
        this.github = github;
        this.gitlab = gitlab;
        this.repos = repos;
        this.mapper = mapper;
    }

    /** La prochaine synchronisation est immédiate. */
    public void reset() {
        lastAttempt = null;
    }

    /** Sans force, rend la main si une synchronisation est déjà en cours : la liste en base suffit. */
    public void sync(boolean force) {
        if (force) {
            lock.lock();
        } else if (!lock.tryLock()) {
            return;
        }
        try {
            synchronize(force);
        } finally {
            lock.unlock();
        }
    }

    private void synchronize(boolean force) {
        Instant now = Instant.now();
        if (!force && lastAttempt != null
                && Duration.between(lastAttempt, now).getSeconds() < minIntervalSeconds()) {
            return;
        }
        lastAttempt = now;
        List<String> errs = new ArrayList<>();
        RuntimeException githubFailure = null;
        RuntimeException gitlabFailure = null;
        // GitHub est toujours synchronisé ; GitLab seulement si un jeton est configuré.
        try {
            List<GithubRepo> all = github.listRepos();
            List<GithubRepo> list = all.stream()
                    .filter(r -> isOwnedByAnthony(r.fullName()))
                    .toList();
            upsertAll(list, "GITHUB");
            if (list.isEmpty() && !all.isEmpty()) {
                errs.add("GitHub : aucun dépôt du compte AnthonyPereira, vérifiez le jeton.");
            }
            repos.archiveMissing("GITHUB", list.stream().map(GithubRepo::fullName).toList());
        } catch (RuntimeException e) {
            errs.add("GitHub : " + extractMessage(e));
            githubFailure = e;
        }
        if (gitlab.isTokenConfigured()) {
            try {
                List<GithubRepo> list = gitlab.listRepos();
                upsertAll(list, "GITLAB");
                repos.archiveMissing("GITLAB", list.stream().map(GithubRepo::fullName).toList());
            } catch (RuntimeException e) {
                errs.add("GitLab : " + extractMessage(e));
                gitlabFailure = e;
            }
        } else {
            // Pas de jeton GitLab : impossible de connaître la liste, on archive tous les dépôts GITLAB.
            repos.archiveMissing("GITLAB", List.of());
        }
        this.errors = List.copyOf(errs);
        this.lastSyncAt = now.toString();
        this.lastFailure = githubFailure != null ? githubFailure : gitlabFailure;
    }

    /** Intervalle minimal entre deux synchronisations : 30 s avec jeton GitHub, 10 min sinon (60 req./h). */
    long minIntervalSeconds() {
        return github.tokenConfigured() ? MIN_INTERVAL_WITH_TOKEN_SECONDS : MIN_INTERVAL_WITHOUT_TOKEN_SECONDS;
    }

    /** Règle du projet : seuls les dépôts du compte AnthonyPereira sont conservés (sans casse). */
    private static boolean isOwnedByAnthony(String fullName) {
        return fullName != null
                && fullName.regionMatches(true, 0, "AnthonyPereira/", 0, "AnthonyPereira/".length());
    }

    public Status getStatus() {
        return new Status(lastSyncAt, errors);
    }

    /** Dernière erreur d'une source, pour la renvoyer comme avant quand la base est vide. */
    public RuntimeException getLastFailure() {
        return lastFailure;
    }

    /** Upsert de chaque dépôt ; les langages ne sont redemandés que si nécessaire (S2 : échec = anciennes valeurs conservées). */
    private void upsertAll(List<GithubRepo> list, String source) {
        for (GithubRepo r : list) {
            Map<String, Object> existing = repos.findByFullName(r.fullName());
            String languages = existing == null ? null : (String) existing.get("languages");
            String pushedAt = existing == null ? null : (String) existing.get("pushed_at");
            if (languages == null || !Objects.equals(pushedAt, r.pushedAt())) {
                try {
                    Map<String, Object> langs = "GITHUB".equals(source)
                            ? github.languages(r.fullName())
                            : gitlab.fetchLanguages(r.fullName(), r.sizeKb());
                    languages = mapper.writeValueAsString(langs);
                    repos.upsert(r, languages, source);
                } catch (RuntimeException e) {
                    // S2 : échec de lecture des langages -> on garde l'ancienne valeur et l'ancien pushedAt.
                    if (existing != null) {
                        repos.upsert(r, languages, source, pushedAt);
                    } else {
                        repos.upsert(r, null, source);
                    }
                }
            } else {
                repos.upsert(r, languages, source);
            }
        }
    }

    private static String extractMessage(RuntimeException e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }
}
