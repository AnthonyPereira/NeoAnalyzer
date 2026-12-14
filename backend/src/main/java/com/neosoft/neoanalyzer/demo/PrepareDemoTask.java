package com.neosoft.neoanalyzer.demo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.neosoft.neoanalyzer.github.GithubClient;
import com.neosoft.neoanalyzer.github.GithubRepo;
import com.neosoft.neoanalyzer.ingest.AnalysisRepository;
import com.neosoft.neoanalyzer.ingest.RepoRepository;
import com.neosoft.neoanalyzer.pipeline.PipelineService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** E10-02 : {@code --neoanalyzer.task=prepare-demo} enregistre les dépôts de démonstration et lance leurs analyses. */
@Component
@ConditionalOnProperty(name = "neoanalyzer.task", havingValue = "prepare-demo")
public class PrepareDemoTask implements CommandLineRunner {

    private static final long TIMEOUT_MS = 45 * 60_000L;

    private final RepoRepository repos;
    private final AnalysisRepository analyses;
    private final PipelineService pipeline;
    private final GithubClient github;
    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;
    private final ApplicationContext ctx;
    private final Path gtDir;

    public PrepareDemoTask(RepoRepository repos, AnalysisRepository analyses, PipelineService pipeline, GithubClient github,
                           JdbcTemplate jdbc, JsonMapper mapper, ApplicationContext ctx,
                           @Value("${NEOANALYZER_GT_DIR:../workspace/gt}") String gtDir) {
        this.repos = repos;
        this.analyses = analyses;
        this.pipeline = pipeline;
        this.github = github;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.ctx = ctx;
        this.gtDir = Path.of(gtDir).toAbsolutePath().normalize();
    }

    @Override
    public void run(String... args) {
        int code = 0;
        try {
            code = prepare();
        } catch (Exception e) {
            System.out.println("Échec de prepare-demo : " + e.getMessage());
            code = 1;
        }
        final int exit = code;
        System.exit(SpringApplication.exit(ctx, () -> exit));
    }

    int prepare() throws InterruptedException {
        List<Long> ids = new java.util.ArrayList<>();
        addLocal(ids, "ecommerce", "ecommerce", "master");
        addLocal(ids, "bankflow-security-demo", "bankflow", "poc-security-demo");
        try {
            for (GithubRepo r : github.listRepos()) {
                if ("AnthonyPereira/bankflow".equalsIgnoreCase(r.fullName())) {
                    String langs;
                    try {
                        langs = mapper.writeValueAsString(github.languages(r.fullName()));
                    } catch (RuntimeException e) {
                        langs = "{}";
                    }
                    repos.upsertGithub(r, langs);
                    ids.add(jdbc.queryForObject("SELECT id FROM repos WHERE full_name = ?", Long.class, r.fullName()));
                }
            }
            if (ids.size() < 3) {
                System.out.println("GitHub : dépôt AnthonyPereira/bankflow introuvable, ignoré.");
            }
        } catch (RuntimeException e) {
            System.out.println("GitHub : API indisponible (" + e.getMessage() + "), dépôt GitHub ignoré.");
        }
        int failures = missing;
        for (long repoId : ids) {
            String name = jdbc.queryForObject("SELECT full_name FROM repos WHERE id = ?", String.class, repoId);
            System.out.println("== Analyse de " + name + " ...");
            long aid = ((Number) pipeline.startAnalysis(repoId, true).analysis().get("id")).longValue();
            long t0 = System.currentTimeMillis();
            String status;
            do {
                Thread.sleep(1000);
                status = jdbc.queryForObject("SELECT status FROM analyses WHERE id = ?", String.class, aid);
            } while (!"DONE".equals(status) && !"FAILED".equals(status) && System.currentTimeMillis() - t0 < TIMEOUT_MS);
            if (!"DONE".equals(status)) {
                failures++;
                status = "FAILED".equals(status) ? status : "EXPIRÉE";
            }
            Map<String, Object> d = analyses.detail(aid);
            System.out.println("Analyse " + aid + " : " + status + (d.get("error") == null ? "" : " (" + d.get("error") + ")"));
            for (Object s : (List<?>) d.get("steps")) {
                Map<?, ?> m = (Map<?, ?>) s;
                System.out.println("  - " + m.get("step") + " : " + m.get("status") + (m.get("message") == null ? "" : " (" + m.get("message") + ")"));
            }
        }
        return failures > 0 ? 1 : 0;
    }

    private int missing = 0;

    private void addLocal(List<Long> ids, String name, String dirName, String branch) {
        Path p = gtDir.resolve(dirName);
        if (!Files.isDirectory(p.resolve(".git"))) {
            missing++;
            System.out.println("Dépôt git local introuvable (dossier absent ou sans .git), ignoré : " + p + " (vérifier NEOANALYZER_GT_DIR)");
            return;
        }
        ids.add(repos.upsertLocal(name, p.toString(), branch));
    }
}
