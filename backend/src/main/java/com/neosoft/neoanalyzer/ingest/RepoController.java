package com.neosoft.neoanalyzer.ingest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.neosoft.neoanalyzer.github.GithubClient;
import com.neosoft.neoanalyzer.github.GithubException;
import com.neosoft.neoanalyzer.pipeline.PipelineService;
import com.neosoft.neoanalyzer.pipeline.PipelineService.StartResult;

import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api")
public class RepoController {
    public record BatchRequest(List<Long> repoIds) {
    }

    public record LocalRepoRequest(String name, String path, String branch) {
    }

    private final RepoRepository repos;
    private final AnalysisRepository analyses;
    private final GithubClient github;
    private final PipelineService pipeline;
    private final ContentMasker masker;
    private final JsonMapper json;
    private final RepoSyncService syncService;

    public RepoController(RepoRepository repos, AnalysisRepository analyses, GithubClient github,
                          PipelineService pipeline, ContentMasker masker, JsonMapper json,
                          RepoSyncService syncService) {
        this.repos = repos;
        this.analyses = analyses;
        this.github = github;
        this.pipeline = pipeline;
        this.masker = masker;
        this.json = json;
        this.syncService = syncService;
    }

    @GetMapping("/repos")
    public List<Map<String, Object>> listRepos(@RequestParam(defaultValue = "false") boolean refresh) {
        // La synchronisation est tentée à chaque requête (limitée en interne par l'intervalle minimal).
        syncService.sync(refresh);
        if (refresh) {
            RepoSyncService.Status status = syncService.getStatus();
            if (!status.errors().isEmpty() && repos.countAll() == 0) {
                RuntimeException failure = syncService.getLastFailure();
                if (failure instanceof GithubException ge) {
                    throw ge;
                }
                throw new GithubException(502, status.errors().get(0));
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : repos.findAll()) {
            out.add(toRepoJson(r));
        }
        return out;
    }

    /** État de la dernière synchronisation des dépôts distants. */
    @GetMapping("/repos/sync-status")
    public RepoSyncService.Status getSyncStatus() {
        return syncService.getStatus();
    }

    private Map<String, Object> toRepoJson(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>();
        long id = ((Number) r.get("id")).longValue();
        m.put("id", id);
        m.put("fullName", r.get("full_name"));
        m.put("name", r.get("name"));
        m.put("private", ((Number) r.get("private")).intValue() != 0);
        m.put("defaultBranch", r.get("default_branch"));
        m.put("mainLanguage", r.get("main_language"));
        Object langs = Map.of();
        if (r.get("languages") != null) {
            try {
                langs = json.readValue((String) r.get("languages"), Map.class);
            } catch (RuntimeException e) {
                // JSON invalide : on renvoie une map vide
            }
        }
        m.put("languages", langs);
        m.put("sizeKb", r.get("size_kb"));
        m.put("pushedAt", r.get("pushed_at"));
        m.put("htmlUrl", r.get("html_url"));
        m.put("description", r.get("description"));
        m.put("source", r.get("source"));
        m.put("latestAnalysis", analyses.latestForRepo(id));
        return m;
    }

    @PostMapping("/repos/{id}/analyses")
    public Map<String, Object> analyze(@PathVariable long id, @RequestParam(defaultValue = "false") boolean force) {
        return toJson(pipeline.startAnalysis(id, force));
    }

    @PostMapping("/analyses/batch")
    public List<Map<String, Object>> batch(@RequestBody BatchRequest body) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (body == null || body.repoIds() == null) {
            throw new IllegalArgumentException("repoIds est obligatoire.");
        }
        for (Long id : body.repoIds()) {
            if (id == null) {
                throw new IllegalArgumentException("repoIds contient une valeur nulle.");
            }
            if (repos.findById(id) == null) {
                throw new NoSuchElementException("Dépôt introuvable : " + id);
            }
        }
        for (Long id : body.repoIds()) {
            out.add(toJson(pipeline.startAnalysis(id, false)));
        }
        return out;
    }

    private static Map<String, Object> toJson(StartResult r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("analysis", r.analysis());
        m.put("reused", r.reused());
        return m;
    }

    /** Application locale mono-utilisateur, API sur localhost : le chemin local est fourni par l'utilisateur. */
    @PostMapping("/repos/local")
    public Map<String, Object> addLocal(@RequestBody LocalRepoRequest body) {
        if (body == null || blank(body.name()) || blank(body.path()) || blank(body.branch())) {
            throw new IllegalArgumentException("name, path et branch sont obligatoires.");
        }
        String n = body.name().trim();
        if (n.equals(".") || n.equals("..") || n.contains("/") || n.contains("\\")) {
            throw new IllegalArgumentException("Nom de dépôt invalide : " + n);
        }
        Path p = Path.of(body.path());
        if (!Files.isDirectory(p) || !Files.exists(p.resolve(".git"))) {
            throw new IllegalArgumentException("Le chemin doit être un dossier contenant un dépôt git : " + body.path());
        }
        long id = repos.upsertLocal(body.name().trim(), Path.of(body.path()).toAbsolutePath().toString(),
                body.branch().trim());
        return toRepoJson(repos.findById(id));
    }

    @GetMapping("/analyses")
    public List<Map<String, Object>> listAnalyses() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Long id : analyses.latestIdPerRepo()) {
            out.add(analyses.detail(id));
        }
        return out;
    }

    @GetMapping("/analyses/{id}")
    public Map<String, Object> analysis(@PathVariable long id) {
        Map<String, Object> a = analyses.detail(id);
        if (a == null) {
            throw new NoSuchElementException("Analyse introuvable : " + id);
        }
        return a;
    }

    @GetMapping("/analyses/{id}/files")
    public List<Map<String, Object>> files(@PathVariable long id) {
        analysis(id);
        return analyses.files(id);
    }

    @GetMapping("/analyses/{id}/file")
    public Map<String, Object> file(@PathVariable long id, @RequestParam String path) throws IOException {
        Map<String, Object> row = analyses.findRow(id);
        if (row == null) {
            throw new NoSuchElementException("Analyse introuvable : " + id);
        }
        if (row.get("local_path") == null) {
            // S1 : le clone a été supprimé (rétention des 3 dernières analyses du dépôt).
            throw new NoSuchElementException(
                    "Le clone de cette analyse a été purgé (rétention des 3 dernières analyses). "
                            + "Relancez une analyse pour consulter le code.");
        }
        if (java.util.Arrays.asList(path.split("/")).contains("..") || path.startsWith("/") || path.contains("\\") || path.contains(":")) {
            throw new IllegalArgumentException("Chemin refusé : " + path);
        }
        Path root = Path.of((String) row.get("local_path")).toAbsolutePath().normalize();
        Path target = root.resolve(path).normalize();
        List<String> lang = analyses.fileLanguage(id, path);
        if (!target.startsWith(root) || lang.isEmpty() || !Files.isRegularFile(target)) {
            throw new NoSuchElementException("Fichier introuvable dans l'analyse : " + path);
        }
        String content = new String(Files.readAllBytes(target), StandardCharsets.UTF_8);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("path", path);
        out.put("language", lang.get(0).isEmpty() ? null : lang.get(0));
        out.put("content", masker.mask(path, content));
        return out;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    @ExceptionHandler(GithubException.class)
    public ResponseEntity<Map<String, String>> onGithub(GithubException e) {
        return ResponseEntity.status(e.status()).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> onBadRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Map<String, String>> onNotFound(NoSuchElementException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
    }
}
