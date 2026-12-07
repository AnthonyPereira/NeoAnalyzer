package com.neosoft.poc.quality;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.neosoft.poc.javaai.TestData;
import com.neosoft.poc.javaanalysis.JavaMetricsStep;
import com.neosoft.poc.javaanalysis.JavaParseStep;
import com.neosoft.poc.pipeline.AnalysisContext;

/** Vérification réelle E5-01 : parsing + métriques + QualityStep (sans IA) sur ecommerce et bankflow. */
@SpringBootTest
@EnabledIf("available")
class QualityRealReposTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired JavaParseStep parse;
    @Autowired JavaMetricsStep metrics;
    @Autowired QualityStep quality;

    static Path gtRoot() {
        String env = System.getenv("POC_GT_DIR");
        for (String c : new String[] {env, "../workspace/gt", "C:/Users/antho/Desktop/projet/POC-neosoft/workspace/gt"}) {
            if (c != null && Files.isDirectory(Path.of(c).resolve("ecommerce"))) {
                return Path.of(c).toAbsolutePath().normalize();
            }
        }
        return null;
    }

    static boolean available() {
        return gtRoot() != null;
    }

    static List<String> listFiles(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(Files::isRegularFile).map(p -> root.relativize(p).toString().replace('\\', '/'))
                    .filter(p -> !p.startsWith(".git/") && !p.contains("node_modules/")).sorted().toList();
        }
    }

    record Res(String repo, Map<String, Integer> counts, List<String> examples) {
    }

    Res run(String repo) throws Exception {
        Path dir = gtRoot().resolve(repo);
        AnalysisContext base = TestData.newAnalysis(jdbc, dir);
        AnalysisContext ctx = new AnalysisContext(base.analysisId(), base.repoId(), base.repoFullName(), base.repoName(),
                dir, "gt", listFiles(dir));
        parse.run(ctx);
        metrics.run(ctx);
        quality.run(ctx);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String rule : List.of("GOD_CLASS", "LONG_METHOD", "COMPLEX_METHOD", "HIGH_COUPLING", "CYCLE", "DUPLICATION",
                "LAYER_VIOLATION")) {
            counts.put(rule, jdbc.queryForObject("SELECT count(*) FROM findings WHERE analysis_id = ? AND category = 'QUALITY' "
                    + "AND rule = ?", Integer.class, ctx.analysisId(), rule));
        }
        int missing = jdbc.queryForObject("SELECT count(*) FROM findings WHERE analysis_id = ? AND category = 'QUALITY' AND "
                + "(file_path IS NULL OR start_line IS NULL OR end_line IS NULL OR ai_effort IS NULL)", Integer.class,
                ctx.analysisId());
        assertTrue(missing == 0, "constats sans fichier/ligne/effort : " + missing);
        List<String> examples = new ArrayList<>();
        for (String rule : counts.keySet()) {
            for (Map<String, Object> f : jdbc.queryForList("SELECT file_path, start_line, title FROM findings WHERE analysis_id = ? "
                    + "AND rule = ? ORDER BY id LIMIT 1", ctx.analysisId(), rule)) {
                examples.add("`" + f.get("file_path") + ":" + f.get("start_line") + "` — " + rule + " — " + f.get("title"));
            }
        }
        return new Res(repo, counts, examples.size() > 5 ? examples.subList(0, 5) : examples);
    }

    @Test
    void writeQualityReport() throws Exception {
        List<Res> all = List.of(run("ecommerce"), run("bankflow"));
        StringBuilder sb = new StringBuilder("# Qualité de conception (E5-01, déterministe, sans IA)\n\n");
        sb.append("Règles : GOD_CLASS (loc > 500 ou méthodes > 30 ou complexité > 80), LONG_METHOD (> 60 lignes), "
                + "COMPLEX_METHOD (> 15), HIGH_COUPLING (fan-out > 15), CYCLE, DUPLICATION (≥ 20 lignes), "
                + "LAYER_VIOLATION (contrôleur → dépôt).\n\n| Règle |");
        all.forEach(r -> sb.append(' ').append(r.repo()).append(" |"));
        sb.append("\n|---|").append("---|".repeat(all.size())).append('\n');
        for (String rule : all.get(0).counts().keySet()) {
            sb.append("| ").append(rule).append(" |");
            all.forEach(r -> sb.append(' ').append(r.counts().get(rule)).append(" |"));
            sb.append('\n');
        }
        for (Res r : all) {
            sb.append("\n## Exemples — ").append(r.repo()).append("\n\n");
            r.examples().forEach(e -> sb.append("- ").append(e).append('\n'));
        }
        sb.append("\nPré-audit assisté par IA — ne remplace pas un audit professionnel (ici : règles déterministes uniquement).\n");
        Path out = Path.of("../eval/results/quality.md");
        if (Boolean.getBoolean("eval.write")) {
            Files.createDirectories(out.getParent());
            Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
        } else {
            System.out.println(sb);
        }
    }
}
