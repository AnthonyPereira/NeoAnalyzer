package com.neosoft.neoanalyzer.ingest;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.neosoft.neoanalyzer.github.GithubRepo;

@Repository
public class RepoRepository {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public RepoRepository(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public static long insertReturningId(JdbcTemplate jdbc, String sql, Object... args) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    public int countGithub() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM repos WHERE source='GITHUB'", Integer.class);
        return n == null ? 0 : n;
    }

    public int countAll() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM repos", Integer.class);
        return n == null ? 0 : n;
    }

    public List<Map<String, Object>> findAll() {
        return jdbc.queryForList("SELECT * FROM repos ORDER BY LOWER(name)");
    }

    public Map<String, Object> findById(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM repos WHERE id = ?", id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public Map<String, Object> findByFullName(String fullName) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM repos WHERE full_name = ?", fullName);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Insère ou met à jour un dépôt distant (GITHUB ou GITLAB), en restaurant sa ligne archivée avec le même id. */
    public void upsert(GithubRepo r, String languagesJson, String source) {
        upsert(r, languagesJson, source, r.pushedAt());
    }

    /** Variante avec pushedAt imposé (S2 : conservation de l'ancienne valeur en cas d'échec de lecture des langages). */
    public void upsert(GithubRepo r, String languagesJson, String source, String pushedAt) {
        restoreIfRemoved(r.fullName());
        jdbc.update("""
                INSERT INTO repos(full_name, name, private, default_branch, main_language, languages, size_kb,
                  pushed_at, html_url, clone_url, description, source)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(full_name) DO UPDATE SET name=excluded.name, private=excluded.private,
                  default_branch=excluded.default_branch, main_language=excluded.main_language,
                  languages=excluded.languages, size_kb=excluded.size_kb, pushed_at=excluded.pushed_at,
                  html_url=excluded.html_url, clone_url=excluded.clone_url, description=excluded.description,
                  source=excluded.source
                """, r.fullName(), r.name(), r.isPrivate() ? 1 : 0, r.defaultBranch(), r.language(), languagesJson,
                r.sizeKb(), pushedAt, r.htmlUrl(), r.cloneUrl(), r.description(), source);
    }

    public void upsertGithub(GithubRepo r, String languagesJson) {
        upsert(r, languagesJson, "GITHUB");
    }

    /** Si le dépôt était archivé dans removed_repos, le remet dans repos AVEC LE MÊME id (analyses conservées). */
    private void restoreIfRemoved(String fullName) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM removed_repos WHERE full_name = ?", Integer.class,
                fullName);
        if (n == null || n == 0) {
            return;
        }
        tx.executeWithoutResult(s -> {
            jdbc.update("""
                    INSERT OR IGNORE INTO repos(id, full_name, name, private, default_branch, main_language,
                      languages, size_kb, pushed_at, html_url, clone_url, description, source, local_path, branch)
                    SELECT id, full_name, name, private, default_branch, main_language,
                      languages, size_kb, pushed_at, html_url, clone_url, description, source, local_path, branch
                    FROM removed_repos WHERE full_name = ?""", fullName);
            jdbc.update("DELETE FROM removed_repos WHERE full_name = ?", fullName);
        });
    }

    /**
     * Archive (dans removed_repos puis suppression de repos, transactionnellement) les dépôts de la source
     * dont le full_name n'est pas dans la liste reçue. Les dépôts LOCAL ne sont jamais archivés.
     */
    public void archiveMissing(String source, List<String> keepFullNames) {
        if ("LOCAL".equals(source)) {
            return;
        }
        Set<String> keep = new HashSet<>();
        for (String name : keepFullNames) {
            keep.add(name == null ? "" : name.toLowerCase(Locale.ROOT));
        }
        List<Long> toArchive = new ArrayList<>();
        for (Map<String, Object> row : jdbc.queryForList("SELECT id, full_name FROM repos WHERE source = ?", source)) {
            String fullName = String.valueOf(row.get("full_name")).toLowerCase(Locale.ROOT);
            if (!keep.contains(fullName)) {
                toArchive.add(((Number) row.get("id")).longValue());
            }
        }
        if (toArchive.isEmpty()) {
            return;
        }
        tx.executeWithoutResult(s -> {
            for (Long id : toArchive) {
                jdbc.update("""
                        INSERT OR IGNORE INTO removed_repos(id, full_name, name, private, default_branch,
                          main_language, languages, size_kb, pushed_at, html_url, clone_url, description, source,
                          local_path, branch)
                        SELECT id, full_name, name, private, default_branch,
                          main_language, languages, size_kb, pushed_at, html_url, clone_url, description, source,
                          local_path, branch
                        FROM repos WHERE id = ?""", id);
                jdbc.update("DELETE FROM repos WHERE id = ?", id);
            }
        });
    }

    /** Enregistre (ou met à jour) un dépôt local ; renvoie son id. */
    public long upsertLocal(String name, String path, String branch) {
        String fullName = "local/" + name;
        jdbc.update("""
                INSERT INTO repos(full_name, name, private, default_branch, source, local_path, branch)
                VALUES (?,?,1,?, 'LOCAL', ?, ?)
                ON CONFLICT(full_name) DO UPDATE SET local_path=excluded.local_path, branch=excluded.branch,
                  default_branch=excluded.default_branch
                """, fullName, name, branch, path, branch);
        return jdbc.queryForObject("SELECT id FROM repos WHERE full_name = ?", Long.class, fullName);
    }
}
