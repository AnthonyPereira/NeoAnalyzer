package com.neosoft.neoanalyzer.javaai;

import java.nio.file.Path;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;

import com.neosoft.neoanalyzer.pipeline.AnalysisContext;

/** Insertion de lignes de test (ids uniques) : dépôt, analyse, fichiers, types. */
public final class TestData {

    private TestData() {
    }

    public static AnalysisContext newAnalysis(JdbcTemplate jdbc, Path repoDir) {
        String name = "t7-" + System.nanoTime();
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES (?, ?, 'LOCAL')", "test/" + name, name);
        Long repoId = jdbc.queryForObject("SELECT id FROM repos WHERE full_name = ?", Long.class, "test/" + name);
        jdbc.update("INSERT INTO analyses(repo_id, status, local_path) VALUES (?, 'DONE', ?)", repoId, repoDir.toString());
        Long id = jdbc.queryForObject("SELECT max(id) FROM analyses WHERE repo_id = ?", Long.class, repoId);
        return new AnalysisContext(id, repoId, "test/" + name, name, repoDir, "abc", List.of());
    }

    public static void file(JdbcTemplate jdbc, long id, String path, int lines) {
        jdbc.update("INSERT INTO files(analysis_id, path, language, size_bytes, lines) VALUES (?,?,?,?,?)", id, path,
                "Java", lines * 20, lines);
    }

    public static void type(JdbcTemplate jdbc, long id, String fqn, String layer, String file, int start, int end,
            int loc, int methods, int complexity, int fanIn, int fanOut) {
        int dot = fqn.lastIndexOf('.');
        jdbc.update("""
                INSERT INTO java_types(analysis_id, fqn, package, name, kind, file_path, start_line, end_line, annotations,
                  layer, loc, method_count, complexity, fan_in, fan_out) VALUES (?,?,?,?,'CLASS',?,?,?,'[]',?,?,?,?,?,?)""",
                id, fqn, dot < 0 ? "" : fqn.substring(0, dot), fqn.substring(dot + 1), file, start, end, layer, loc,
                methods, complexity, fanIn, fanOut);
    }
}
