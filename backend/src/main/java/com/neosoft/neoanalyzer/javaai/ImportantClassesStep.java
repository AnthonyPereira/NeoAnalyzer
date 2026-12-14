package com.neosoft.neoanalyzer.javaai;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.neosoft.neoanalyzer.llm.ChatMessage;
import com.neosoft.neoanalyzer.llm.LlmCallContext;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.llm.TokenBudget;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import com.neosoft.neoanalyzer.pipeline.AnalysisStep;
import com.neosoft.neoanalyzer.pipeline.StepSkippedException;

import tools.jackson.databind.json.JsonMapper;

/** E4-01 : sélection des classes importantes parmi 60 candidats (score fan-in + complexité/5). */
@Component
public class ImportantClassesStep implements AnalysisStep {

    static final String KIND = "IMPORTANT_CLASSES";
    static final int CANDIDATES = 60;
    static final int MAX_SELECTED = 20;

    private static final String SYSTEM = """
            Tu es un architecte logiciel Java. Parmi les classes candidates (métriques issues de l'analyse statique), \
            choisis les 20 au plus qui sont les plus importantes pour comprendre l'application (cœur métier, points \
            d'entrée, services centraux). Utilise UNIQUEMENT les noms qualifiés (fqn) fournis. Réponds avec \
            {"fqns":["..."],"rationale":"justification courte en français"}.""";

    private final JdbcTemplate jdbc;
    private final LlmClient llm;
    private final TokenBudget budget;
    private final AiStore store;
    private final JsonMapper json;

    public ImportantClassesStep(JdbcTemplate jdbc, LlmClient llm, TokenBudget budget, AiStore store, JsonMapper json) {
        this.jdbc = jdbc;
        this.llm = llm;
        this.budget = budget;
        this.store = store;
        this.json = json;
    }

    @Override
    public String name() {
        return "Classes importantes (IA)";
    }

    @Override
    public int order() {
        return 420;
    }

    @Override
    public void run(AnalysisContext ctx) {
        if (!llm.isConfigured()) {
            throw new StepSkippedException("IA non configurée");
        }
        long id = ctx.analysisId();
        List<String> rows = jdbc.query("""
                SELECT fqn, layer, fan_in, fan_out, method_count FROM java_types WHERE analysis_id = ?
                ORDER BY coalesce(fan_in, 0) + coalesce(complexity, 0) / 5.0 DESC, fqn LIMIT ?""",
                (rs, i) -> rs.getString(1) + " | couche=" + rs.getString(2) + " | fan-in=" + rs.getInt(3)
                        + " | fan-out=" + rs.getInt(4) + " | méthodes=" + rs.getInt(5), id, CANDIDATES);
        if (rows.isEmpty()) {
            throw new StepSkippedException("Aucun type Java");
        }
        Set<String> valid = new java.util.HashSet<>(jdbc.queryForList(
                "SELECT fqn FROM java_types WHERE analysis_id = ?", String.class, id));
        String input = TokenBudget.pack(List.of(String.join("\n", rows)), Math.max(500, budget.inputBudget() - 500)).get(0);
        ImportantClasses res = llm.chatJson(List.of(ChatMessage.system(SYSTEM), ChatMessage.user(input)),
                ImportantClasses.class, new LlmCallContext(id, "classes-importantes"));
        List<String> kept = res.fqns().stream().filter(valid::contains).distinct().limit(MAX_SELECTED).toList();
        if (kept.isEmpty()) {
            throw new IllegalStateException("Le modèle n'a retenu aucune classe existante");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("fqns", kept);
        out.put("rationale", res.rationale());
        store.put(id, KIND, "", json.writeValueAsString(out));
    }
}
