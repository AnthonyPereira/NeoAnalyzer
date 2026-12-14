package com.neosoft.neoanalyzer.ingest;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.neosoft.neoanalyzer.ingest.FileFilter.FileInfo;

@Repository
public class AnalysisRepository {
    private final JdbcTemplate jdbc;

    public AnalysisRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static String now() {
        return Instant.now().toString();
    }

    public long create(long repoId, String branch) {
        return RepoRepository.insertReturningId(jdbc,
                "INSERT INTO analyses(repo_id, branch, status, started_at) VALUES (?,?,'PENDING',?)",
                repoId, branch, now());
    }

    public void insertStep(long analysisId, String step, int order) {
        jdbc.update("INSERT INTO analysis_steps(analysis_id, step, step_order, status) VALUES (?,?,?,'PENDING')",
                analysisId, step, order);
    }

    public void startStep(long analysisId, String step) {
        jdbc.update("UPDATE analysis_steps SET status='RUNNING', started_at=? WHERE analysis_id=? AND step=?",
                now(), analysisId, step);
        jdbc.update("UPDATE analyses SET current_step=? WHERE id=?", step, analysisId);
    }

    public void endStep(long analysisId, String step, String status, String message) {
        jdbc.update("UPDATE analysis_steps SET status=?, message=?, finished_at=? WHERE analysis_id=? AND step=?",
                status, message, now(), analysisId, step);
    }

    public void failInterrupted(String message) {
        String now = now();
        jdbc.update("UPDATE analysis_steps SET status='FAILED', message=?, finished_at=? WHERE status IN ('RUNNING','PENDING')",
                message, now);
        jdbc.update("UPDATE analyses SET status='FAILED', error=?, current_step=NULL, finished_at=? WHERE status IN ('PENDING','RUNNING')",
                message, now);
    }

    public boolean exists(long id) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM analyses WHERE id=?", Integer.class, id);
        return n != null && n > 0;
    }

    public void markRunning(long id) {
        jdbc.update("UPDATE analyses SET status='RUNNING' WHERE id=?", id);
    }

    public void setCloneResult(long id, String sha, String branch, String localPath) {
        jdbc.update("UPDATE analyses SET commit_sha=?, branch=?, local_path=? WHERE id=?", sha, branch, localPath, id);
    }

    public void finish(long id, String status, String error) {
        jdbc.update("UPDATE analyses SET status=?, error=?, current_step=NULL, finished_at=? WHERE id=?",
                status, error, now(), id);
    }

    public void insertFiles(long analysisId, List<FileInfo> files) {
        jdbc.batchUpdate("INSERT OR REPLACE INTO files(analysis_id, path, language, size_bytes, lines) VALUES (?,?,?,?,?)",
                files, 500, (ps, f) -> {
                    ps.setLong(1, analysisId);
                    ps.setString(2, f.path());
                    ps.setString(3, f.language());
                    ps.setLong(4, f.sizeBytes());
                    ps.setInt(5, f.lines());
                });
    }

    /** Dépôts dont la dernière analyse est en échec, incomplète ou dont des étapes sont ignorées pour « IA non configurée »
     *  (I25 : relance après changement de config du modèle). */
    public List<Long> findRepoIdsNeedingRestart() {
        return jdbc.queryForList("""
                SELECT a.repo_id FROM analyses a
                WHERE a.id IN (SELECT MAX(id) FROM analyses GROUP BY repo_id)
                  AND (a.status IN ('PENDING', 'RUNNING', 'FAILED')
                    OR EXISTS (SELECT 1 FROM analysis_steps s WHERE s.analysis_id = a.id AND s.status = 'FAILED')
                    OR EXISTS (SELECT 1 FROM analysis_steps s WHERE s.analysis_id = a.id
                        AND s.status = 'SKIPPED' AND s.message = 'IA non configurée'))
                ORDER BY a.repo_id
                """, Long.class);
    }

    /** Analyse en cours (PENDING ou RUNNING) pour ce dépôt et cette branche, ou null (I23). */
    public Long findActive(long repoId, String branch) {
        List<Long> ids = jdbc.queryForList("""
                SELECT id FROM analyses WHERE repo_id=? AND status IN ('PENDING','RUNNING')
                  AND (branch IS ? OR branch = ?)
                ORDER BY id DESC LIMIT 1
                """, Long.class, repoId, branch, branch);
        return ids.isEmpty() ? null : ids.get(0);
    }

    /** Nombre d'étapes ignorées pour « IA non configurée » dans une analyse (I24). */
    public int countLlmSkips(long analysisId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM analysis_steps WHERE analysis_id=? AND status='SKIPPED' AND message='IA non configurée'",
                Integer.class, analysisId);
        return n == null ? 0 : n;
    }

    /** Chemins de clones (local_path) des analyses du dépôt, de la plus récente à la plus ancienne (S1). */
    public List<Map<String, Object>> findClonePaths(long repoId) {
        return jdbc.queryForList(
                "SELECT id, local_path FROM analyses WHERE repo_id=? AND local_path IS NOT NULL ORDER BY id DESC",
                repoId);
    }

    /** Oublie le chemin du clone d'une analyse purgée (S1). */
    public void clearClone(long analysisId) {
        jdbc.update("UPDATE analyses SET local_path=NULL WHERE id=?", analysisId);
    }

    /** Dernière analyse terminée (DONE) du dépôt pour ce SHA et cette branche, ou null. */
    public Long findReusable(long repoId, String sha, String branch) {
        List<Long> ids = jdbc.queryForList("""
                SELECT id FROM analyses WHERE repo_id=? AND status='DONE' AND commit_sha=?
                  AND (branch IS ? OR branch = ?) AND local_path IS NOT NULL
                  AND NOT EXISTS (SELECT 1 FROM analysis_steps s WHERE s.analysis_id = analyses.id AND s.status='FAILED')
                ORDER BY id DESC LIMIT 1
                """, Long.class, repoId, sha, branch, branch);
        return ids.isEmpty() ? null : ids.get(0);
    }

    public Map<String, Object> latestForRepo(long repoId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, status, commit_sha, finished_at FROM analyses WHERE repo_id=? ORDER BY id DESC LIMIT 1",
                repoId);
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> r = rows.get(0);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", r.get("id"));
        out.put("status", r.get("status"));
        out.put("commitSha", r.get("commit_sha"));
        out.put("finishedAt", r.get("finished_at"));
        return out;
    }

    public List<Long> latestIdPerRepo() {
        return jdbc.queryForList("""
                SELECT MAX(a.id) FROM analyses a JOIN repos r ON r.id = a.repo_id
                GROUP BY a.repo_id ORDER BY MAX(a.id) DESC
                """, Long.class);
    }

    public Map<String, Object> findRow(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM analyses WHERE id=?", id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public Map<String, Object> detail(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT a.*, r.name AS repo_name FROM analyses a LEFT JOIN repos r ON r.id=a.repo_id WHERE a.id=?", id);
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> a = rows.get(0);
        List<Map<String, Object>> steps = new ArrayList<>();
        for (Map<String, Object> s : jdbc.queryForList(
                "SELECT * FROM analysis_steps WHERE analysis_id=? ORDER BY step_order, id", id)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("step", s.get("step"));
            m.put("order", s.get("step_order"));
            m.put("status", s.get("status"));
            m.put("message", s.get("message"));
            m.put("startedAt", s.get("started_at"));
            m.put("finishedAt", s.get("finished_at"));
            steps.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", a.get("id"));
        out.put("repoId", a.get("repo_id"));
        out.put("repoName", a.get("repo_name"));
        out.put("commitSha", a.get("commit_sha"));
        out.put("branch", a.get("branch"));
        out.put("status", a.get("status"));
        out.put("currentStep", a.get("current_step"));
        out.put("startedAt", a.get("started_at"));
        out.put("finishedAt", a.get("finished_at"));
        out.put("error", a.get("error"));
        out.put("steps", steps);
        return out;
    }

    public List<Map<String, Object>> files(long analysisId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> f : jdbc.queryForList(
                "SELECT path, language, size_bytes, lines FROM files WHERE analysis_id=? ORDER BY path", analysisId)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("path", f.get("path"));
            m.put("language", f.get("language"));
            m.put("sizeBytes", f.get("size_bytes"));
            m.put("lines", f.get("lines"));
            out.add(m);
        }
        return out;
    }

    /** Langage du fichier retenu, ou Optional vide-like : renvoie une liste vide si le fichier n'est pas retenu. */
    public List<String> fileLanguage(long analysisId, String path) {
        return jdbc.query("SELECT COALESCE(language,'') FROM files WHERE analysis_id=? AND path=?",
                (rs, i) -> rs.getString(1), analysisId, path);
    }
}
