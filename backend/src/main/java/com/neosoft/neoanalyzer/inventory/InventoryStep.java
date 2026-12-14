package com.neosoft.neoanalyzer.inventory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.neosoft.neoanalyzer.inventory.StackDetector.Dependency;
import com.neosoft.neoanalyzer.inventory.StackDetector.Detection;
import com.neosoft.neoanalyzer.inventory.StackDetector.StackItem;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import com.neosoft.neoanalyzer.pipeline.AnalysisStep;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Étape « Inventaire » (déterministe) : langages, stack, dépendances directes, CI/CD, obsolescence. */
@Component
public class InventoryStep implements AnalysisStep {

    private final JdbcTemplate jdbc;
    private final StackDetector detector;
    private final EolChecker eol;
    private final JsonMapper mapper;

    public InventoryStep(JdbcTemplate jdbc, StackDetector detector, EolChecker eol, JsonMapper mapper) {
        this.jdbc = jdbc;
        this.detector = detector;
        this.eol = eol;
        this.mapper = mapper;
    }

    @Override
    public String name() {
        return "Inventaire";
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public void run(AnalysisContext ctx) {
        long id = ctx.analysisId();
        for (String table : List.of("dependencies", "repo_stack", "eol_checks")) {
            jdbc.update("DELETE FROM " + table + " WHERE analysis_id = ?", id);
        }
        List<String> languages = languages(ctx);
        Detection d = detector.detect(ctx.repoDir(), ctx.files());
        List<StackItem> stack = new ArrayList<>();
        languages.forEach(l -> stack.add(new StackItem("LANGUAGE", l, null, null, null)));
        stack.addAll(d.stack());
        for (StackItem s : stack) {
            jdbc.update("INSERT INTO repo_stack(analysis_id, kind, name, version, source_file, source_line) VALUES (?,?,?,?,?,?)",
                    id, s.kind(), s.name(), s.version(), s.sourceFile(), s.sourceLine());
        }
        for (Dependency dep : d.dependencies()) {
            jdbc.update("INSERT INTO dependencies(analysis_id, ecosystem, name, version, scope, direct, source_file, source_line) VALUES (?,?,?,?,?,?,?,?)",
                    id, dep.ecosystem(), dep.name(), dep.version(), dep.scope(), dep.direct() ? 1 : 0,
                    dep.sourceFile(), dep.sourceLine());
        }
        for (EolChecker.EolCheck c : eol.check(stack)) {
            jdbc.update("INSERT INTO eol_checks(analysis_id, product, version, eol_date, status, source_url, checked_at) VALUES (?,?,?,?,?,?,?)",
                    id, c.product(), c.version(), c.eolDate(), c.status(), c.sourceUrl(), c.checkedAt());
        }
    }

    /** Langages triés par importance : octets GitHub si connus, sinon lignes par langage des fichiers retenus. */
    private List<String> languages(AnalysisContext ctx) {
        List<String> repoJson = jdbc.queryForList("SELECT languages FROM repos WHERE id = ?", String.class, ctx.repoId());
        if (!repoJson.isEmpty() && repoJson.get(0) != null && !repoJson.get(0).isBlank()) {
            try {
                Map<String, Number> m = mapper.readValue(repoJson.get(0),
                        new tools.jackson.core.type.TypeReference<Map<String, Number>>() {
                        });
                if (!m.isEmpty()) {
                    return m.entrySet().stream()
                            .sorted((a, b) -> Long.compare(b.getValue().longValue(), a.getValue().longValue()))
                            .map(Map.Entry::getKey).toList();
                }
            } catch (Exception e) {
                // JSON invalide : repli sur le comptage des fichiers
            }
        }
        return jdbc.queryForList("""
                SELECT language FROM files WHERE analysis_id = ? AND language IS NOT NULL
                  AND language NOT IN ('lockfile','JSON','XML','YAML','Markdown','Properties')
                GROUP BY language ORDER BY SUM(COALESCE(lines,0)) DESC, language""", String.class, ctx.analysisId());
    }
}
