package com.neosoft.neoanalyzer.javaai;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.neosoft.neoanalyzer.javaanalysis.JavaMetricsStep;
import com.neosoft.neoanalyzer.javaanalysis.JavaParseStep;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;

/** Ne s'exécute que si un endpoint LLM réel est configuré (variable d'environnement LLM_BASE_URL). */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "LLM_BASE_URL", matches = ".+")
@EnabledIf("dirPresent")
class ArchitectureRealLlmTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired JavaParseStep parse;
    @Autowired JavaMetricsStep metrics;
    @Autowired ArchitectureSummaryStep step;
    @Autowired ImportantClassesStep important;

    static Path dir() {
        return Path.of(System.getenv().getOrDefault("NEOANALYZER_GT_DIR", "../workspace/gt") + "/ecommerce");
    }

    static boolean dirPresent() {
        return Files.isDirectory(dir());
    }

    @Test
    void summarizesEcommerce() throws Exception {
        AnalysisContext b = TestData.newAnalysis(jdbc, dir());
        List<String> files;
        try (Stream<Path> s = Files.walk(dir())) {
            files = s.filter(Files::isRegularFile).map(p -> dir().relativize(p).toString().replace('\\', '/'))
                    .filter(p -> !p.startsWith(".git/") && !p.contains("node_modules/")).toList();
        }
        AnalysisContext ctx = new AnalysisContext(b.analysisId(), b.repoId(), b.repoFullName(), b.repoName(), dir(), "gt", files);
        for (String f : files) {
            jdbc.update("INSERT OR IGNORE INTO files(analysis_id, path) VALUES (?, ?)", ctx.analysisId(), f);
        }
        parse.run(ctx);
        metrics.run(ctx);
        step.run(ctx);
        important.run(ctx);
        assertNotNull(jdbc.queryForObject("SELECT json FROM ai_results WHERE analysis_id = ? AND kind = 'ARCHITECTURE_SUMMARY'",
                String.class, ctx.analysisId()));
    }
}
