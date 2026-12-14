package com.neosoft.neoanalyzer.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.neosoft.neoanalyzer.ingest.RepoRepository;
import com.neosoft.neoanalyzer.pipeline.PipelineService.StartResult;

@SpringBootTest(properties = "NEOANALYZER_WORKSPACE_DIR=target/test-workspace")
@Import(PipelineServiceTest.Steps.class)
class PipelineServiceTest {
    static final List<AnalysisContext> seen = new CopyOnWriteArrayList<>();

    @TestConfiguration
    static class Steps {
        @Bean
        AnalysisStep okStep() {
            return new Fake("Test OK", 100, c -> seen.add(c));
        }

        @Bean
        AnalysisStep failingStep() {
            return new Fake("Test échec", 110, c -> {
                throw new IllegalStateException("boum");
            });
        }

        @Bean
        AnalysisStep skippedStep() {
            return new Fake("Test ignoré", 120, c -> {
                throw new StepSkippedException("IA non configurée");
            });
        }
    }

    interface Body {
        void run(AnalysisContext c) throws Exception;
    }

    record Fake(String name, int order, Body body) implements AnalysisStep {
        @Override
        public void run(AnalysisContext ctx) throws Exception {
            body.run(ctx);
        }
    }

    @Autowired
    PipelineService pipeline;
    @Autowired
    RepoRepository repos;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    com.neosoft.neoanalyzer.ingest.RepoController controller;

    @Test
    void rejectsDotDotName() throws Exception {
        Path src = Files.createTempDirectory("neoanalyzer-src2");
        Files.createDirectories(src.resolve(".git"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> controller.addLocal(new com.neosoft.neoanalyzer.ingest.RepoController.LocalRepoRequest("..", src.toString(), "main")));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> controller.addLocal(new com.neosoft.neoanalyzer.ingest.RepoController.LocalRepoRequest("ok", src.getParent().toString(), "main")));
    }

    @Test
    void analyzesLocalRepoAndReuses() throws Exception {
        Path src = Files.createTempDirectory("neoanalyzer-src");
        try (Git git = Git.init().setDirectory(src.toFile()).setInitialBranch("main").call()) {
            write(src, "src/A.java", "class A {\n}\n");
            write(src, "src/B.java", "class B {}\n");
            write(src, "node_modules/x.js", "x");
            Files.write(src.resolve("logo.png"), new byte[] {1, 2, 3});
            git.add().addFilepattern(".").call();
            git.commit().setMessage("init").setAuthor("t", "t@t").setCommitter("t", "t@t").setSign(false).call();
        }
        String name = "pipeline-test-" + System.nanoTime();
        long repoId = repos.upsertLocal(name, src.toString(), "main");

        StartResult first = pipeline.startAnalysis(repoId, false);
        assertFalse(first.reused());
        long id = ((Number) first.analysis().get("id")).longValue();
        waitDone(id);

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM analyses WHERE id=?", id);
        assertEquals("DONE", row.get("status"));
        String sha = (String) row.get("commit_sha");
        assertNotNull(sha);
        assertEquals(40, sha.length());
        assertEquals("main", row.get("branch"));

        List<String> paths = jdbc.queryForList("SELECT path FROM files WHERE analysis_id=? ORDER BY path",
                String.class, id);
        assertEquals(List.of("src/A.java", "src/B.java"), paths);

        assertEquals("DONE", stepStatus(id, "Clonage et filtrage"));
        assertEquals("DONE", stepStatus(id, "Test OK"));
        assertEquals("FAILED", stepStatus(id, "Test échec"));
        assertEquals("SKIPPED", stepStatus(id, "Test ignoré"));
        assertEquals("boum", jdbc.queryForObject(
                "SELECT message FROM analysis_steps WHERE analysis_id=? AND step='Test échec'", String.class, id));
        assertTrue(seen.stream().anyMatch(c -> c.analysisId() == id && c.commitSha().equals(sha)
                && c.files().size() == 2));

        // une étape en échec empêche la réutilisation
        assertFalse(pipeline.startAnalysis(repoId, false).reused());
        waitDone(jdbc.queryForObject("SELECT MAX(id) FROM analyses WHERE repo_id=?", Long.class, repoId));
        jdbc.update("UPDATE analysis_steps SET status='DONE' WHERE analysis_id=? AND status='FAILED'", id);
        StartResult second = pipeline.startAnalysis(repoId, false);
        assertTrue(second.reused());
        assertEquals(id, ((Number) second.analysis().get("id")).longValue());

        Long other = jdbc.queryForObject("SELECT MAX(id) FROM analyses WHERE repo_id=?", Long.class, repoId);
        String d1 = jdbc.queryForObject("SELECT local_path FROM analyses WHERE id=?", String.class, id);
        String d2 = jdbc.queryForObject("SELECT local_path FROM analyses WHERE id=?", String.class, other);
        assertFalse(d1.equals(d2));

        StartResult forced = pipeline.startAnalysis(repoId, true);
        assertFalse(forced.reused());
        waitDone(((Number) forced.analysis().get("id")).longValue());
    }

    private String stepStatus(long id, String step) {
        return jdbc.queryForObject("SELECT status FROM analysis_steps WHERE analysis_id=? AND step=?",
                String.class, id, step);
    }

    private void waitDone(long id) throws Exception {
        for (int i = 0; i < 300; i++) {
            String s = jdbc.queryForObject("SELECT status FROM analyses WHERE id=?", String.class, id);
            if (s.equals("DONE") || s.equals("FAILED")) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Analyse non terminée");
    }

    private static void write(Path root, String rel, String content) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }
}
