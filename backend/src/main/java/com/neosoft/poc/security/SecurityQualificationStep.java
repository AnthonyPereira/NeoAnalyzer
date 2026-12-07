package com.neosoft.poc.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.neosoft.poc.common.SecretMasker;
import com.neosoft.poc.llm.ChatMessage;
import com.neosoft.poc.llm.LlmCallContext;
import com.neosoft.poc.llm.LlmClient;
import com.neosoft.poc.pipeline.AnalysisContext;
import com.neosoft.poc.pipeline.AnalysisStep;
import com.neosoft.poc.pipeline.StepSkippedException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * E6-06 : qualification IA des alertes. L'IA annote (verdict, explication, exploitation, correctif) mais ne supprime
 * jamais une alerte et ne modifie jamais sa sévérité.
 */
@Component
public class SecurityQualificationStep implements AnalysisStep {

    private static final Logger log = LoggerFactory.getLogger(SecurityQualificationStep.class);
    private static final int CONTEXT_LINES = 15;
    private static final int MAX_CODE_CHARS = 6000;

    public record Qualification(@Pattern(regexp = "TRUE_POSITIVE|FALSE_POSITIVE|TO_CHECK") String verdict,
                                @NotBlank String explanation, String exploitScenario, @NotBlank String fix) {
    }

    private static final String SYSTEM = """
            Tu es un expert en sécurité applicative Java/Spring. Tu qualifies une alerte détectée automatiquement par un \
            scanner. Réponds uniquement par un objet JSON de la forme : \
            {"verdict": "TRUE_POSITIVE" | "FALSE_POSITIVE" | "TO_CHECK", "explanation": "...", \
            "exploitScenario": "...", "fix": "..."}. \
            L'explication doit rester prudente et se limiter au code fourni. Si le code ne permet pas de conclure, \
            réponds TO_CHECK. Le scénario d'exploitation peut être vide pour un faux positif. Le correctif est concret et \
            court. Les valeurs secrètes sont masquées (****) : ne tente jamais de les deviner. Écris en français.""";

    private final JdbcTemplate jdbc;
    private final LlmClient llm;
    private final int maxQualify;

    public SecurityQualificationStep(JdbcTemplate jdbc, LlmClient llm,
                                     @Value("${POC_MAX_QUALIFY:40}") int maxQualify) {
        this.jdbc = jdbc;
        this.llm = llm;
        this.maxQualify = maxQualify;
    }

    @Override
    public String name() {
        return "Qualification des alertes (IA)";
    }

    @Override
    public int order() {
        return 500;
    }

    @Override
    public void run(AnalysisContext ctx) {
        if (!llm.isConfigured()) {
            throw new StepSkippedException("IA non configurée");
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, rule, title, severity, file_path, start_line, end_line, principle FROM findings"
                        + " WHERE analysis_id=? AND category='SECURITY' ORDER BY CASE severity WHEN 'CRITICAL' THEN 0"
                        + " WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 ELSE 3 END, file_path, start_line LIMIT ?",
                ctx.analysisId(), maxQualify);
        int done = 0;
        for (Map<String, Object> f : rows) {
            long id = ((Number) f.get("id")).longValue();
            try {
                String code = codeAround(ctx.repoDir(), (String) f.get("file_path"), (Number) f.get("start_line"),
                        (Number) f.get("end_line"));
                String user = "Règle : " + f.get("rule") + "\nTitre : " + f.get("title") + "\nCWE : " + f.get("principle")
                        + "\nSévérité du scanner : " + f.get("severity") + "\nFichier : " + f.get("file_path") + " lignes "
                        + f.get("start_line") + "-" + f.get("end_line") + "\n\nCode environnant (secrets masqués) :\n" + code;
                Qualification q = llm.chatJson(List.of(ChatMessage.system(SYSTEM), ChatMessage.user(user)),
                        Qualification.class, new LlmCallContext(ctx.analysisId(), "security-qualification"));
                jdbc.update("UPDATE findings SET ai_verdict=?, ai_explanation=?, ai_exploit=?, ai_fix=? WHERE id=?",
                        q.verdict(), SecretMasker.maskInText(q.explanation()), SecretMasker.maskInText(q.exploitScenario()),
                        SecretMasker.maskInText(q.fix()), id);
                done++;
            } catch (RuntimeException e) {
                log.warn("Qualification impossible pour le constat {} : {}", id, e.getClass().getSimpleName());
            }
        }
        log.info("Qualification IA : {}/{} constats annotés (analyse {})", done, rows.size(), ctx.analysisId());
    }

    private static String codeAround(Path repoDir, String file, Number start, Number end) {
        if (file == null || start == null || repoDir == null) {
            return "(constat au niveau du dépôt, pas d'extrait de code)";
        }
        try {
            Path p = repoDir.resolve(file).normalize();
            if (!p.startsWith(repoDir.normalize()) || !Files.isRegularFile(p)) {
                return "(fichier indisponible)";
            }
            List<String> lines = Files.readAllLines(p, StandardCharsets.UTF_8);
            int s = Math.max(1, start.intValue() - CONTEXT_LINES);
            int e = Math.min(lines.size(), (end == null ? start : end).intValue() + CONTEXT_LINES);
            List<String> out = new ArrayList<>();
            for (int i = s; i <= e; i++) {
                out.add(i + ": " + lines.get(i - 1));
            }
            String masked = Masking.maskAll(String.join("\n", out));
            return masked.length() > MAX_CODE_CHARS ? masked.substring(0, MAX_CODE_CHARS) + "\n[tronqué]" : masked;
        } catch (IOException | RuntimeException ex) {
            return "(fichier illisible)";
        }
    }
}
