package com.neosoft.poc.ingest;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import com.neosoft.poc.github.GithubRepo;

@Repository
public class RepoRepository {
    private final JdbcTemplate jdbc;

    public RepoRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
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

    public List<Map<String, Object>> findAll() {
        return jdbc.queryForList("SELECT * FROM repos ORDER BY LOWER(name)");
    }

    public Map<String, Object> findById(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM repos WHERE id = ?", id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void upsertGithub(GithubRepo r, String languagesJson) {
        jdbc.update("""
                INSERT INTO repos(full_name, name, private, default_branch, main_language, languages, size_kb,
                  pushed_at, html_url, clone_url, description, source)
                VALUES (?,?,?,?,?,?,?,?,?,?,?, 'GITHUB')
                ON CONFLICT(full_name) DO UPDATE SET name=excluded.name, private=excluded.private,
                  default_branch=excluded.default_branch, main_language=excluded.main_language,
                  languages=excluded.languages, size_kb=excluded.size_kb, pushed_at=excluded.pushed_at,
                  html_url=excluded.html_url, clone_url=excluded.clone_url, description=excluded.description
                """, r.fullName(), r.name(), r.isPrivate() ? 1 : 0, r.defaultBranch(), r.language(), languagesJson,
                r.sizeKb(), r.pushedAt(), r.htmlUrl(), r.cloneUrl(), r.description());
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
