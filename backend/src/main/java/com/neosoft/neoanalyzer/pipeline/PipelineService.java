package com.neosoft.neoanalyzer.pipeline;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.neosoft.neoanalyzer.ingest.AnalysisRepository;
import com.neosoft.neoanalyzer.ingest.Cloner;
import com.neosoft.neoanalyzer.ingest.FileFilter;
import com.neosoft.neoanalyzer.ingest.FileFilter.FileInfo;
import com.neosoft.neoanalyzer.ingest.RepoRepository;
import com.neosoft.neoanalyzer.llm.LlmClient;

import jakarta.annotation.PreDestroy;

/** Pipeline d'analyse (E1-05/E1-06) : une analyse à la fois, exécution asynchrone. */
@Service
public class PipelineService {
    public static final String CLONE_STEP = "Clonage et filtrage";
    private static final Logger log = LoggerFactory.getLogger(PipelineService.class);

    public record StartResult(Map<String, Object> analysis, boolean reused) {
    }

    private final RepoRepository repos;
    private final AnalysisRepository analyses;
    private final Cloner cloner;
    private final FileFilter filter;
    private final ObjectProvider<AnalysisStep> stepBeans;
    private final LlmClient llm;
    private final Path workspace;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "analysis-pipeline");
        t.setDaemon(true);
        return t;
    });

    public PipelineService(RepoRepository repos, AnalysisRepository analyses, Cloner cloner, FileFilter filter,
                           ObjectProvider<AnalysisStep> stepBeans, LlmClient llm,
                           @Value("${NEOANALYZER_WORKSPACE_DIR:../workspace}") String workspaceDir) {
        this.repos = repos;
        this.analyses = analyses;
        this.cloner = cloner;
        this.filter = filter;
        this.stepBeans = stepBeans;
        this.llm = llm;
        this.workspace = Path.of(workspaceDir).toAbsolutePath().normalize();
    }

    @EventListener(ApplicationReadyEvent.class)
    void failInterruptedAnalyses() {
        analyses.failInterrupted("Analyse interrompue (redémarrage du serveur)");
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public synchronized StartResult startAnalysis(long repoId, boolean force) {
        Map<String, Object> repo = repos.findById(repoId);
        if (repo == null) {
            throw new NoSuchElementException("Dépôt introuvable : " + repoId);
        }
        String branch = branchOf(repo);
        // I23 : une seule analyse à la fois par dépôt et branche.
        Long active = analyses.findActive(repoId, branch);
        if (active != null) {
            return new StartResult(analyses.detail(active), true);
        }
        if (!force) {
            try {
                String sha = cloner.remoteSha(urlOf(repo), branch);
                Long reusable = analyses.findReusable(repoId, sha, branch);
                // I24 : on ne réutilise pas une analyse dont l'IA a été ignorée si l'IA est maintenant configurée.
                if (reusable != null && !(llm.isConfigured() && analyses.countLlmSkips(reusable) > 0)) {
                    return new StartResult(analyses.detail(reusable), true);
                }
            } catch (Exception e) {
                log.warn("SHA distant indisponible pour {} : {}", repo.get("full_name"), e.getMessage());
            }
        }
        long id = analyses.create(repoId, branch);
        try {
            analyses.insertStep(id, CLONE_STEP, 10);
            for (AnalysisStep s : sortedSteps()) {
                analyses.insertStep(id, s.name(), s.order());
            }
        } catch (RuntimeException e) {
            analyses.finish(id, "FAILED", "Création des étapes impossible : " + message(e));
            throw e;
        }
        executor.submit(() -> {
            try {
                run(id, repo, branch);
            } catch (Throwable t) {
                log.error("Analyse {} interrompue", id, t);
                analyses.finish(id, "FAILED", message(t));
            }
        });
        return new StartResult(analyses.detail(id), false);
    }

    private List<AnalysisStep> sortedSteps() {
        List<AnalysisStep> list = new ArrayList<>(stepBeans.stream().toList());
        list.sort(Comparator.comparingInt(AnalysisStep::order));
        return list;
    }

    private void run(long id, Map<String, Object> repo, String branch) {
        analyses.markRunning(id);
        long repoId = ((Number) repo.get("id")).longValue();
        String name = (String) repo.get("name");
        Path dir = workspace.resolve(id + "-" + name.replaceAll("[^A-Za-z0-9_-]", "_")).toAbsolutePath().normalize();
        String sha;
        List<FileInfo> files;
        analyses.startStep(id, CLONE_STEP);
        try {
            if (!dir.startsWith(workspace)) {
                throw new IllegalStateException("Dossier de clone hors de l'espace de travail : " + dir);
            }
            boolean local = "LOCAL".equals(repo.get("source"));
            if (!local) {
                Cloner.ensureSize(repo.get("size_kb") instanceof Number n ? n.intValue() : null);
            }
            sha = cloner.clone(urlOf(repo), branch, dir, !local);
            files = filter.scan(dir);
            analyses.setCloneResult(id, sha, branch, dir.toString());
            analyses.insertFiles(id, files);
            analyses.endStep(id, CLONE_STEP, "DONE", files.size() + " fichiers retenus");
        } catch (Exception e) {
            analyses.endStep(id, CLONE_STEP, "FAILED", message(e));
            analyses.finish(id, "FAILED", message(e));
            return;
        }
        AnalysisContext ctx = new AnalysisContext(id, repoId, (String) repo.get("full_name"), name, dir, sha,
                files.stream().map(FileInfo::path).toList());
        for (AnalysisStep step : sortedSteps()) {
            analyses.startStep(id, step.name());
            try {
                step.run(ctx);
                analyses.endStep(id, step.name(), "DONE", null);
            } catch (StepSkippedException e) {
                analyses.endStep(id, step.name(), "SKIPPED", e.getMessage());
            } catch (Throwable t) {
                log.warn("Étape '{}' en échec : {}", step.name(), t.toString());
                analyses.endStep(id, step.name(), "FAILED", message(t));
            }
        }
        analyses.finish(id, "DONE", null);
        purgeOldClones(repoId);
    }

    /**
     * S1 : après une analyse réussie, seuls les clones des 3 dernières analyses du dépôt sont conservés.
     * Seuls des dossiers situés sous le dossier workspace sont supprimés, jamais un chemin fourni par l'utilisateur.
     */
    private void purgeOldClones(long repoId) {
        List<Map<String, Object>> rows = analyses.clonePaths(repoId);
        int kept = 0;
        for (Map<String, Object> row : rows) {
            String localPath = (String) row.get("local_path");
            if (localPath == null || localPath.isBlank()) {
                continue;
            }
            if (kept < 3) {
                kept++;
                continue;
            }
            long analysisId = ((Number) row.get("id")).longValue();
            Path dir = Path.of(localPath).toAbsolutePath().normalize();
            if (!dir.startsWith(workspace)) {
                continue;
            }
            deleteRecursively(dir);
            analyses.clearClone(analysisId);
        }
    }

    private static void deleteRecursively(Path dir) {
        if (!java.nio.file.Files.exists(dir)) {
            return;
        }
        log.info("Purge du clone de l'analyse : {}", dir);
        try (var paths = java.nio.file.Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    java.nio.file.Files.delete(p);
                } catch (java.io.IOException e) {
                    log.warn("Suppression impossible : {}", p);
                }
            });
        } catch (java.io.IOException e) {
            log.warn("Purge impossible : {}", dir);
        }
    }

    private static String message(Throwable t) {
        return t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
    }

    private static String branchOf(Map<String, Object> repo) {
        return (String) ("LOCAL".equals(repo.get("source")) ? repo.get("branch") : repo.get("default_branch"));
    }

    private static String urlOf(Map<String, Object> repo) {
        return (String) ("LOCAL".equals(repo.get("source")) ? repo.get("local_path") : repo.get("clone_url"));
    }
}
