package com.neosoft.neoanalyzer.quality;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.neosoft.neoanalyzer.common.NotFoundException;
import com.neosoft.neoanalyzer.javaanalysis.JavaQueries;
import com.neosoft.neoanalyzer.llm.ChatMessage;
import com.neosoft.neoanalyzer.llm.LlmCallContext;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.llm.LlmException;
import com.neosoft.neoanalyzer.llm.TokenBudget;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** E5-01 à E5-05 : constats de conception, top complexité et refactorisation proposée (diff jamais appliqué). */
@RestController
public class QualityController {

    private static final Pattern HUNK = Pattern.compile("(?m)^@@ .*@@");
    private static final Pattern OLD = Pattern.compile("(?m)^--- ");
    private static final Pattern NEW = Pattern.compile("(?m)^\\+\\+\\+ ");

    private static final String SYSTEM = """
            Tu proposes une refactorisation sous forme de diff unifié (--- a/chemin, +++ b/chemin, blocs @@) pour le \
            constat fourni, en suivant les étapes données. Le diff ne doit porter que sur le fichier fourni et ses \
            lignes de contexte réelles ; ne recopie pas de secret. Le diff est une proposition : il ne sera jamais \
            appliqué automatiquement. Format : {"diff":"diff unifié","notes":"remarques en français (limites, \
            vérifications à faire)"}.""";

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final JavaQueries q;
    private final LlmClient llm;
    private final TokenBudget budget;

    public QualityController(JdbcTemplate jdbc, JsonMapper json, JavaQueries q, LlmClient llm, TokenBudget budget) {
        this.jdbc = jdbc;
        this.json = json;
        this.q = q;
        this.llm = llm;
        this.budget = budget;
    }

    @GetMapping("/api/analyses/{id}/quality")
    public Map<String, Object> quality(@PathVariable long id) {
        q.requireAnalysis(id);
        List<Map<String, Object>> findings = jdbc.queryForList("""
                SELECT id, category, rule, title, severity, file_path AS filePath, start_line AS startLine, end_line AS endLine,
                evidence, principle, ai_verdict AS aiVerdict, ai_explanation AS aiExplanation, ai_exploit AS aiExploit,
                ai_fix AS aiFix, ai_effort AS aiEffort, ai_refactoring AS aiRefactoring, ai_diff AS aiDiff, status,
                status_comment AS statusComment, extra, created_at AS createdAt
                FROM findings WHERE analysis_id = ? AND category = 'QUALITY' ORDER BY CASE severity
                WHEN 'CRITICAL' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 ELSE 3 END, id""", id);
        for (Map<String, Object> f : findings) {
            f.put("aiRefactoring", parse((String) f.get("aiRefactoring")));
            f.put("extra", parse((String) f.get("extra")));
        }
        List<Map<String, Object>> top = jdbc.queryForList("""
                SELECT fqn, name, layer, file_path AS filePath, start_line AS startLine, loc, method_count AS methodCount,
                  complexity, fan_in AS fanIn, fan_out AS fanOut FROM java_types WHERE analysis_id = ?
                ORDER BY coalesce(complexity, 0) DESC, fqn LIMIT 10""", id);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("findings", findings);
        res.put("topComplex", top);
        return res;
    }

    private Object parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return json.readTree(raw);
        } catch (RuntimeException e) {
            return raw;
        }
    }

    @PostMapping("/api/findings/{id}/refactoring")
    public ResponseEntity<Map<String, Object>> refactoring(@PathVariable long id) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT f.*, a.local_path AS repo_dir FROM findings f LEFT JOIN analyses a ON a.id = f.analysis_id
                WHERE f.id = ?""", id);
        if (rows.isEmpty()) {
            throw new NotFoundException("Constat introuvable : " + id);
        }
        if (!llm.isConfigured()) {
            throw new LlmException("IA non configurée : renseigner LLM_BASE_URL et LLM_MODEL dans .env");
        }
        Map<String, Object> f = rows.get(0);
        String file = (String) f.get("file_path");
        Integer start = f.get("start_line") == null ? null : ((Number) f.get("start_line")).intValue();
        Integer end = f.get("end_line") == null ? null : ((Number) f.get("end_line")).intValue();
        Object steps = parse((String) f.get("ai_refactoring"));
        StringBuilder head = new StringBuilder("Constat : ").append(f.get("rule")).append(" — ")
                .append(cap(String.valueOf(f.get("title")), 400)).append("\nFichier : ").append(file).append(':')
                .append(start).append('-').append(end).append('\n');
        if (f.get("ai_explanation") != null) {
            head.append("Explication : ").append(cap(String.valueOf(f.get("ai_explanation")), 1500)).append('\n');
        }
        if (steps != null) {
            head.append("Étapes de refactorisation prévues : ").append(cap(json.writeValueAsString(steps), 3000))
                    .append('\n');
        }
        long analysisId = ((Number) f.get("analysis_id")).longValue();
        int inputBudget = budget.inputBudget();
        int maxChars = Math.min(20000, (inputBudget - 1200 - TokenBudget.estimate(head.toString())) * 3);
        RefactoringDiff r = null;
        boolean hasCode = false;
        for (int attempt = 0; attempt < 4 && maxChars >= 200; attempt++, maxChars /= 2) {
            String code = CodeExcerpt.read((String) f.get("repo_dir"), file, start, end, maxChars, 10);
            if (code.isBlank()) {
                break;
            }
            hasCode = true;
            List<ChatMessage> msgs = List.of(ChatMessage.system(SYSTEM),
                    ChatMessage.user(head + "Contenu du fichier (extrait autour des lignes) :\n" + code));
            if (TokenBudget.estimate(msgs) > inputBudget) {
                hasCode = false;
                continue;
            }
            r = llm.chatJson(msgs, RefactoringDiff.class, new LlmCallContext(analysisId, "refactoring-" + id));
            break;
        }
        if (r == null) {
            return ResponseEntity.unprocessableEntity()
                    .body(new LinkedHashMap<>(Map.of("error", "Code source indisponible pour ce constat")));
        }
        String diff = stripFence(r.diff());
        if (!looksLikeDiff(diff)) {
            throw new LlmException("Le modèle n'a pas produit de diff unifié valide");
        }
        jdbc.update("UPDATE findings SET ai_diff = ? WHERE id = ?", diff, id);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("steps", steps == null ? List.of() : steps);
        res.put("effort", f.get("ai_effort"));
        res.put("diff", diff);
        res.put("notes", r.notes() + "\nDiff généré sur un extrait : numéros de ligne à vérifier.");
        res.put("applied", false);
        return ResponseEntity.ok(res);
    }

    private static String cap(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    static boolean looksLikeDiff(String d) {
        return OLD.matcher(d).find() && NEW.matcher(d).find() && HUNK.matcher(d).find();
    }

    private static String stripFence(String s) {
        String t = s.strip();
        if (t.startsWith("```")) {
            int nl = t.indexOf('\n');
            t = nl < 0 ? "" : t.substring(nl + 1);
            if (t.endsWith("```")) {
                t = t.substring(0, t.length() - 3);
            }
        }
        return t.strip() + "\n";
    }
}
