package com.neosoft.neoanalyzer.javaanalysis;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.neosoft.neoanalyzer.javaai.TestData;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;

/** S14 : les types imbriqués ne doivent pas créer de faux cycle de classes. */
@SpringBootTest
class JavaMetricsStepTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired JavaMetricsStep step;
    @TempDir Path dir;

    @Test
    void nestedTypesDoNotCreateFalseClassCycle() {
        AnalysisContext ctx = TestData.newAnalysis(jdbc, dir);
        long id = ctx.analysisId();
        TestData.type(jdbc, id, "com.acme.n.Order", "ENTITY", "src/Order.java", 1, 50, 50, 2, 3, 2, 1);
        TestData.type(jdbc, id, "com.acme.n.Order.Builder", "ENTITY", "src/Order.java", 20, 40, 20, 1, 1, 1, 0);
        TestData.type(jdbc, id, "com.acme.n.A", "SERVICE", "src/A.java", 1, 10, 10, 1, 1, 2, 1);
        TestData.type(jdbc, id, "com.acme.n.B", "SERVICE", "src/B.java", 1, 10, 10, 1, 1, 2, 1);
        jdbc.update("INSERT INTO java_deps(analysis_id, from_fqn, to_fqn, kind) VALUES (?, 'com.acme.n.Order', 'com.acme.n.Order.Builder', 'USES')", id);
        jdbc.update("INSERT INTO java_deps(analysis_id, from_fqn, to_fqn, kind) VALUES (?, 'com.acme.n.Order.Builder', 'com.acme.n.Order', 'USES')", id);
        jdbc.update("INSERT INTO java_deps(analysis_id, from_fqn, to_fqn, kind) VALUES (?, 'com.acme.n.A', 'com.acme.n.B', 'USES')", id);
        jdbc.update("INSERT INTO java_deps(analysis_id, from_fqn, to_fqn, kind) VALUES (?, 'com.acme.n.B', 'com.acme.n.A', 'USES')", id);

        step.compute(id, Map.of(), List.of());

        List<String> cycles = jdbc.queryForList(
                "SELECT path FROM java_cycles WHERE analysis_id = ? AND level = 'CLASS'", String.class, id);
        assertTrue(cycles.stream().anyMatch(c -> c.contains("com.acme.n.A") && c.contains("com.acme.n.B")),
                cycles.toString());
        assertFalse(cycles.stream().anyMatch(c -> c.contains("Order")), "cycle imbriqué en trop : " + cycles);
        // le graphe de packages ne contient pas de dépendance d'un package vers lui-même via un type imbriqué
        Integer self = jdbc.queryForObject("""
                SELECT count(*) FROM java_package_deps WHERE analysis_id = ? AND from_pkg = to_pkg""", Integer.class, id);
        assertTrue(self == null || self == 0);
    }
}
