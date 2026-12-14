package com.neosoft.neoanalyzer.security;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.neosoft.neoanalyzer.security.SecretMasker;
import com.neosoft.neoanalyzer.llm.ChatMessage;
import com.neosoft.neoanalyzer.llm.LlmCallContext;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import com.neosoft.neoanalyzer.pipeline.AnalysisStep;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** E6-07 (synthèse) : résumé IA des constats, ou synthèse déterministe si l'IA n'est pas disponible. */
@Component
public class SecuritySummaryStep implements AnalysisStep {

    private static final Logger log = LoggerFactory.getLogger(SecuritySummaryStep.class);

    public record SecuritySummary(@NotBlank String summary, @NotNull List<String> priorities) {
    }

    private final JdbcTemplate jdbc;
    private final LlmClient llm;
    private final JsonMapper mapper;

    public SecuritySummaryStep(JdbcTemplate jdbc, LlmClient llm, JsonMapper mapper) {
        this.jdbc = jdbc;
        this.llm = llm;
        this.mapper = mapper;
    }

    @Override
    public String name() {
        return "Synthèse sécurité";
    }

    @Override
    public int order() {
        return 520;
    }

    @Override
    public void run(AnalysisContext ctx) {
        Map<String, Object> summary = deterministic(ctx.analysisId());
        List<Map<String, Object>> top = topFindings(ctx.analysisId(), 15);
        if (llm.isConfigured() && !top.isEmpty()) {
            try {
                StringBuilder sb = new StringBuilder("Comptes par sévérité : " + summary.get("counts") + "\nConstats les plus graves :\n");
                for (Map<String, Object> f : top) {
                    sb.append("- [").append(f.get("severity")).append("] ").append(f.get("title")).append(" (")
                            .append(f.get("file_path") == null ? "dépôt" : f.get("file_path")).append(", ")
                            .append(f.get("principle")).append(")\n");
                }
                SecuritySummary s = llm.chatJson(List.of(ChatMessage.system("""
                        Tu es un expert en sécurité applicative. À partir de la liste de constats d'un scanner automatique, \
                        rédige une synthèse courte en français (3 à 5 phrases) et une liste ordonnée de priorités de correction. \
                        Réponds uniquement par un objet JSON {"summary": "...", "priorities": ["...", "..."]}. \
                        N'invente aucun constat absent de la liste."""), ChatMessage.user(sb.toString())),
                        SecuritySummary.class, new LlmCallContext(ctx.analysisId(), "security-summary"));
                summary.put("text", Masking.maskAll(SecretMasker.maskInText(s.summary())));
                summary.put("priorities", s.priorities().stream()
                        .map(p -> Masking.maskAll(SecretMasker.maskInText(p))).toList());
                summary.put("aiGenerated", true);
            } catch (RuntimeException e) {
                log.warn("Synthèse IA impossible, synthèse déterministe conservée : {}", e.getClass().getSimpleName());
            }
        }
        summary.remove("counts");
        jdbc.update("INSERT INTO ai_results(analysis_id, kind, item_key, json, created_at) VALUES (?, 'SECURITY_SUMMARY', '', ?, ?)"
                + " ON CONFLICT(analysis_id, kind, item_key) DO UPDATE SET json=excluded.json, created_at=excluded.created_at",
                ctx.analysisId(), mapper.writeValueAsString(summary), Instant.now().toString());
    }

    List<Map<String, Object>> topFindings(long analysisId, int limit) {
        return jdbc.queryForList("SELECT severity, title, file_path, principle FROM findings WHERE analysis_id=?"
                + " AND category='SECURITY' ORDER BY CASE severity WHEN 'CRITICAL' THEN 0 WHEN 'HIGH' THEN 1"
                + " WHEN 'MEDIUM' THEN 2 ELSE 3 END, file_path, start_line LIMIT ?", analysisId, limit);
    }

    /** Synthèse sans IA : comptes par sévérité et trois constats les plus graves. */
    Map<String, Object> deterministic(long analysisId) {
        Map<String, Integer> counts = SecurityReportService.countsOf(jdbc, analysisId);
        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        List<String> priorities = new ArrayList<>();
        for (Map<String, Object> f : topFindings(analysisId, 3)) {
            priorities.add("[" + f.get("severity") + "] " + f.get("title")
                    + (f.get("file_path") == null ? "" : " (" + f.get("file_path") + ")"));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("text", total == 0 ? "Aucun constat de sécurité détecté par le scan déterministe."
                : total + " constat(s) de sécurité : " + counts.get("CRITICAL") + " critique(s), " + counts.get("HIGH")
                        + " élevé(s), " + counts.get("MEDIUM") + " moyen(s), " + counts.get("LOW") + " faible(s).");
        m.put("priorities", priorities);
        m.put("aiGenerated", false);
        m.put("counts", counts);
        return m;
    }
}
