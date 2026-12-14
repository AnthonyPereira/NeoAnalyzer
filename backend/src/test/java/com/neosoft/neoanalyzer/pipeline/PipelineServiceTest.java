package com.neosoft.neoanalyzer.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    com.neosoft.neoanalyzer.ingest.AnalysisRepository analyses;
    @Autowired
    com.neosoft.neoanalyzer.ingest.RepoController controller;
    @Autowired
    com.neosoft.neoanalyzer.llm.LlmClient llm;

    /** Crée un dépôt local git avec un commit et l'enregistre ; renvoie son id. */
    private long newGitRepo(String content) throws Exception {
        Path src = Files.createTempDirectory("neoanalyzer-src");
        try (Git git = Git.init().setDirectory(src.toFile()).setInitialBranch("main").call()) {
            write(src, "src/A.java", content);
            git.add().addFilepattern(".").call();
            git.commit().setMessage("init").setAuthor("t", "t@t").setCommitter("t", "t@t").setSign(false).call();
        }
        String name = "pipeline-extra-" + System.nanoTime();
        return repos.upsertLocal(name, src.toString(), "main");
    }

    @Test
    void returnsActiveAnalysisInsteadOfCreatingOne() throws Exception {
        // I23 : une analyse PENDING ou RUNNING pour le même dépôt et la même branche est renvoyée telle quelle.
        long repoId = newGitRepo("class A {\n}\n");
        jdbc.update("INSERT INTO analyses(repo_id, branch, status) VALUES (?, 'main', 'PENDING')", repoId);
        long pendingId = jdbc.queryForObject("SELECT MAX(id) FROM analyses WHERE repo_id=?", Long.class, repoId);

        StartResult result = pipeline.startAnalysis(repoId, true);

        assertTrue(result.reused());
        assertEquals(pendingId, ((Number) result.analysis().get("id")).longValue());
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM analyses WHERE repo_id=?", Integer.class, repoId);
        assertEquals(1, count);
        String status = jdbc.queryForObject("SELECT status FROM analyses WHERE id=?", String.class, pendingId);
        assertEquals("PENDING", status); // aucune nouvelle analyse n'a été démarrée
    }

    @Test
    void doesNotReuseAnalysisSkippedWithoutLlmWhenLlmNowConfigured() throws Exception {
        // I24 : une analyse dont une étape a été ignorée pour « IA non configurée » n'est plus réutilisée
        // une fois l'IA configurée ; elle l'est toujours tant que l'IA reste non configurée.
        long repoId = newGitRepo("class B {\n}\n");
        String sha;
        try (Git git = Git.open(java.nio.file.Path.of(
                jdbc.queryForObject("SELECT local_path FROM repos WHERE id=?", String.class, repoId)).toFile())) {
            sha = git.getRepository().findRef("main").getObjectId().getName();
        }
        jdbc.update("INSERT INTO analyses(repo_id, branch, status, commit_sha, local_path) VALUES (?, 'main', 'DONE', ?, 'clone')", repoId, sha);
        long doneId = jdbc.queryForObject("SELECT MAX(id) FROM analyses WHERE repo_id=?", Long.class, repoId);
        jdbc.update("INSERT INTO analysis_steps(analysis_id, step, step_order, status, message) VALUES (?, 'Domaine métier (IA)', 250, 'SKIPPED', 'IA non configurée')", doneId);

        assertTrue(pipeline.startAnalysis(repoId, false).reused()); // IA non configurée : réutilisation normale

        llm.reconfigure("http://localhost:1", "cle-factice", "modele-factice", "", true, 60);
        try {
            StartResult second = pipeline.startAnalysis(repoId, false);
            assertFalse(second.reused());
            waitDone(((Number) second.analysis().get("id")).longValue());
        } finally {
            llm.reconfigure("", "", "", "", true, 60);
        }
    }

    @Test
    void keepsOnlyThreeLastClones() throws Exception {
        // S1 : après analyse réussie, seuls les clones des 3 dernières analyses du dépôt sont conservés.
        long repoId = newGitRepo("class C {\n}\n");
        for (int i = 0; i < 5; i++) {
            StartResult r = pipeline.startAnalysis(repoId, true);
            assertFalse(r.reused());
            waitDone(((Number) r.analysis().get("id")).longValue());
        }
        List<Long> ids = jdbc.queryForList("SELECT id FROM analyses WHERE repo_id=? ORDER BY id", Long.class, repoId);
        assertEquals(5, ids.size());
        String keptDir = jdbc.queryForObject("SELECT local_path FROM analyses WHERE id=?", String.class, ids.get(4));
        assertNotNull(keptDir);
        // tous les clones sont bien sous le dossier workspace (aucun chemin utilisateur supprimé)
        for (Long id : ids) {
            String dir = jdbc.queryForObject("SELECT local_path FROM analyses WHERE id=?", String.class, id);
            if (dir != null) {
                assertTrue(Files.exists(Path.of(dir)), "clone conservé : " + dir);
            }
        }
        for (int i = 0; i < 2; i++) {
            assertNull(jdbc.queryForObject("SELECT local_path FROM analyses WHERE id=?", String.class, ids.get(i)));
        }
        for (int i = 2; i < 5; i++) {
            assertNotNull(jdbc.queryForObject("SELECT local_path FROM analyses WHERE id=?", String.class, ids.get(i)));
        }
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM analyses WHERE repo_id=? AND local_path IS NOT NULL",
                Integer.class, repoId));
    }

    @Test
    void restartListIncludesLlmSkippedAnalyses() throws Exception {
        // I25 : la dernière analyse DONE dont une étape a été ignorée pour « IA non configurée » doit être relancée
        long repoId = newGitRepo("class F {\n}\n");
        jdbc.update("INSERT INTO analyses(repo_id, branch, status) VALUES (?, 'main', 'DONE')", repoId);
        long id = jdbc.queryForObject("SELECT MAX(id) FROM analyses WHERE repo_id=?", Long.class, repoId);
        jdbc.update("INSERT INTO analysis_steps(analysis_id, step, step_order, status, message) "
                + "VALUES (?, 'Domaine métier (IA)', 250, 'SKIPPED', 'IA non configurée')", id);
        assertTrue(analyses.findRepoIdsNeedingRestart().contains(repoId));

        // un saut pour une autre raison ne déclenche pas de relance
        long repoId2 = newGitRepo("class G {\n}\n");
        jdbc.update("INSERT INTO analyses(repo_id, branch, status) VALUES (?, 'main', 'DONE')", repoId2);
        long id2 = jdbc.queryForObject("SELECT MAX(id) FROM analyses WHERE repo_id=?", Long.class, repoId2);
        jdbc.update("INSERT INTO analysis_steps(analysis_id, step, step_order, status, message) "
                + "VALUES (?, 'Domaine métier (IA)', 250, 'SKIPPED', 'autre raison')", id2);
        assertFalse(analyses.findRepoIdsNeedingRestart().contains(repoId2));
    }

    @Test
    void doesNotReuseAnalysisWithoutLocalClone() throws Exception {
        // S6 : une analyse réutilisable doit disposer de son clone local
        long repoId = newGitRepo("class H {\n}\n");
        String sha;
        try (Git git = Git.open(java.nio.file.Path.of(
                jdbc.queryForObject("SELECT local_path FROM repos WHERE id=?", String.class, repoId)).toFile())) {
            sha = git.getRepository().findRef("main").getObjectId().getName();
        }
        jdbc.update("INSERT INTO analyses(repo_id, branch, status, commit_sha) VALUES (?, 'main', 'DONE', ?)", repoId, sha);

        StartResult result = pipeline.startAnalysis(repoId, false);
        assertFalse(result.reused()); // local_path absent : pas de réutilisation
        waitDone(((Number) result.analysis().get("id")).longValue());
    }

    @Test
    void purgeDeletesClonesWithReadOnlyPacks() throws Exception {
        // S5 : sous Windows les packs git sont en lecture seule ; le dossier purgé doit disparaître
        // et local_path n'est oublié qu'en cas de succès.
        long repoId = newGitRepo("class I {\n}\n");
        String oldestDir = null;
        for (int i = 0; i < 4; i++) {
            StartResult r = pipeline.startAnalysis(repoId, true);
            assertFalse(r.reused());
            long id = ((Number) r.analysis().get("id")).longValue();
            waitDone(id);
            if (i == 0) {
                oldestDir = jdbc.queryForObject("SELECT local_path FROM analyses WHERE id=?", String.class, id);
            }
            if (i < 3) {
                Path pack = Path.of(oldestDir != null && i == 0 ? oldestDir
                        : jdbc.queryForObject("SELECT local_path FROM analyses WHERE id=?", String.class, id),
                        ".git", "objects", "pack");
                Files.createDirectories(pack);
                Path file = pack.resolve("fake.pack");
                Files.writeString(file, "pack");
                file.toFile().setWritable(false);
            }
        }
        // la purge suit la fin de l'analyse : on attend que local_path du plus ancien soit oublié
        long oldestId = jdbc.queryForObject("SELECT MIN(id) FROM analyses WHERE repo_id=?", Long.class, repoId);
        for (int i = 0; i < 60; i++) {
            if (jdbc.queryForObject("SELECT local_path FROM analyses WHERE id=?", String.class, oldestId) == null) {
                break;
            }
            Thread.sleep(100);
        }
        assertFalse(Files.exists(Path.of(oldestDir)), "le clone en lecture seule doit être supprimé");
        assertNull(jdbc.queryForObject("SELECT local_path FROM analyses WHERE id=?", String.class, oldestId));
    }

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
