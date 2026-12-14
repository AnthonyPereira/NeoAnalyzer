package com.neosoft.neoanalyzer.javaanalysis;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.jdbc.core.JdbcTemplate;

import com.neosoft.neoanalyzer.pipeline.AnalysisContext;

final class JavaTestSupport {
    private JavaTestSupport() {
    }

    /** Crée un dépôt + une analyse (lignes uniques) et renvoie le contexte d'analyse. */
    static AnalysisContext newAnalysis(JdbcTemplate jdbc, Path repoDir) throws IOException {
        String name = "t5-" + System.nanoTime();
        jdbc.update("INSERT INTO repos(full_name, name, source) VALUES (?, ?, 'LOCAL')", "test/" + name, name);
        Long repoId = jdbc.queryForObject("SELECT id FROM repos WHERE full_name = ?", Long.class, "test/" + name);
        jdbc.update("INSERT INTO analyses(repo_id, status, local_path) VALUES (?, 'DONE', ?)", repoId, repoDir.toString());
        Long id = jdbc.queryForObject("SELECT max(id) FROM analyses WHERE repo_id = ?", Long.class, repoId);
        return new AnalysisContext(id, repoId, "test/" + name, name, repoDir, "abc", listFiles(repoDir));
    }

    static List<String> listFiles(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(Files::isRegularFile)
                    .map(p -> root.relativize(p).toString().replace('\\', '/'))
                    .filter(p -> !p.startsWith(".git/") && !p.contains("/node_modules/") && !p.startsWith("node_modules/"))
                    .sorted().toList();
        }
    }

    static void write(Path root, String rel, String content) throws IOException {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }
}
