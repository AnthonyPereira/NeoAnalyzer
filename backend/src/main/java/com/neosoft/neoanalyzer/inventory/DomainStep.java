package com.neosoft.neoanalyzer.inventory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import com.neosoft.neoanalyzer.security.SecretMasker;
import com.neosoft.neoanalyzer.llm.ChatMessage;
import com.neosoft.neoanalyzer.llm.LlmCallContext;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import com.neosoft.neoanalyzer.pipeline.AnalysisStep;
import com.neosoft.neoanalyzer.pipeline.StepSkippedException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Étape IA « Domaine métier » (E2-04) : fiche de profil du dépôt, validée par schéma et sourcée. */
@Component
public class DomainStep implements AnalysisStep {

    public static final String KIND = "REPO_PROFILE";
    private static final Pattern README = Pattern.compile("(?i)readme(\\.(md|txt|rst|adoc))?");

    private final LlmClient llm;
    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;

    public DomainStep(LlmClient llm, JdbcTemplate jdbc, JsonMapper mapper) {
        this.llm = llm;
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public String name() {
        return "Domaine métier (IA)";
    }

    @Override
    public int order() {
        return 250;
    }

    @Override
    public void run(AnalysisContext ctx) throws Exception {
        if (!llm.isConfigured()) {
            throw new StepSkippedException("IA non configurée");
        }
        List<ChatMessage> messages = List.of(
                ChatMessage.system("""
                        Tu es un analyste du patrimoine applicatif. À partir des éléments fournis, tu décris à quoi sert \
                        le dépôt et son domaine métier. Réponds uniquement par un objet JSON, en français, de la forme : \
                        {"summary": "3 phrases maximum", \
                        "detailedSummary": "1 à 2 paragraphes, 200 mots maximum", \
                        "domain": "domaine métier en quelques mots", \
                        "keyFeatures": ["fonctionnalité", ...], "confidence": "HIGH|MEDIUM|LOW", \
                        "evidence": ["fichier ou classe ayant servi à la déduction", ...]}. \
                        detailedSummary décrit, pour un lecteur qui n'ouvrira pas le code : la finalité de l'application, \
                        ses utilisateurs visés, ses fonctionnalités principales et ses grandes briques techniques. \
                        Le champ evidence doit citer précisément les éléments (fichiers, classes) sur lesquels tu t'appuies. \
                        Si les éléments sont insuffisants, dis-le dans summary et mets confidence à LOW. \
                        Si rien n'est déductible (ni README ni code exploitable), mets exactement "indéterminé" \
                        dans detailedSummary. N'invente rien."""),
                ChatMessage.user(buildPrompt(ctx)));
        RepoProfile profile = llm.chatJson(messages, RepoProfile.class, new LlmCallContext(ctx.analysisId(), "REPO_PROFILE"));
        profile = filterEvidence(profile, ctx.analysisId());
        jdbc.update("""
                INSERT INTO ai_results(analysis_id, kind, item_key, json, created_at) VALUES (?,?, '', ?, ?)
                ON CONFLICT(analysis_id, kind, item_key) DO UPDATE SET json = excluded.json, created_at = excluded.created_at""",
                ctx.analysisId(), KIND, mapper.writeValueAsString(profile), Instant.now().toString());
    }

    /**
     * Garde seulement les evidence vérifiables (I14) : un chemin présent dans files, ou un nom de type
     * (fqn ou nom simple, avec ou sans .java) présent dans java_types — méthode inspirée de SourceVerifier.
     */
    RepoProfile filterEvidence(RepoProfile profile, long analysisId) {
        if (profile.evidence() == null || profile.evidence().isEmpty()) {
            return profile;
        }
        Set<String> files = new HashSet<>();
        jdbc.query("SELECT path FROM files WHERE analysis_id = ?", rs -> {
            files.add(rs.getString(1));
        }, analysisId);
        Set<String> types = new HashSet<>();
        Integer table = jdbc.queryForObject(
                "SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name = 'java_types'", Integer.class);
        if (table != null && table > 0) {
            jdbc.query("SELECT fqn, name FROM java_types WHERE analysis_id = ?", rs -> {
                types.add(rs.getString(1));
                types.add(rs.getString(2));
            }, analysisId);
        }
        List<String> kept = profile.evidence().stream().filter(e -> isVerifiableEvidence(e, files, types)).toList();
        return new RepoProfile(profile.summary(), profile.detailedSummary(), profile.domain(),
                profile.keyFeatures(), profile.confidence(), kept);
    }

    /** Une evidence est gardée si c'est un fichier retenu ou un type Java connu (chemin, fqn ou nom simple). */
    private static boolean isVerifiableEvidence(String evidence, Set<String> files, Set<String> types) {
        if (evidence == null || evidence.isBlank()) {
            return false;
        }
        String p = evidence.trim().replace('\\', '/');
        while (p.startsWith("./")) {
            p = p.substring(2);
        }
        if (files.contains(p)) {
            return true;
        }
        String key = p;
        int slash = key.lastIndexOf('/');
        if (slash >= 0) {
            key = key.substring(slash + 1);
        }
        if (key.endsWith(".java")) {
            key = key.substring(0, key.length() - 5);
        }
        return types.contains(key) || types.contains(p);
    }

    String buildPrompt(AnalysisContext ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("Dépôt : ").append(ctx.repoName()).append("\n\n");
        sb.append("## README (début)\n").append(readme(ctx)).append("\n\n");
        sb.append("## Arborescence (profondeur 3)\n").append(SecretMasker.maskInText(tree(ctx.files()))).append("\n\n");
        sb.append("## Stack détectée\n");
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT kind, name, version FROM repo_stack WHERE analysis_id = ? AND kind <> 'CICD' ORDER BY id",
                ctx.analysisId())) {
            sb.append("- ").append(r.get("kind")).append(" : ").append(r.get("name"));
            if (r.get("version") != null) {
                sb.append(' ').append(r.get("version"));
            }
            sb.append('\n');
        }
        List<String> types = javaTypes(ctx.analysisId());
        if (!types.isEmpty()) {
            sb.append("\n## Types Java (couches ENTITY, CONTROLLER, SERVICE)\n").append(String.join("\n", types)).append('\n');
        }
        return sb.toString();
    }

    private String readme(AnalysisContext ctx) {
        String path = ctx.files().stream().filter(f -> README.matcher(f).matches()).findFirst()
                .orElseGet(() -> ctx.files().stream()
                        .filter(f -> README.matcher(f.substring(f.lastIndexOf('/') + 1)).matches()).findFirst().orElse(null));
        if (path == null) {
            return "(aucun README)";
        }
        try {
            Path p = ctx.repoDir().resolve(path);
            String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            String masked = SecretMasker.maskInText(text, path);
            return masked.length() > 3000 ? masked.substring(0, 3000) : masked;
        } catch (Exception e) {
            return "(README illisible)";
        }
    }

    static String tree(List<String> files) {
        TreeSet<String> dirs = new TreeSet<>();
        for (String f : files) {
            String[] parts = f.split("/");
            StringBuilder cur = new StringBuilder();
            for (int i = 0; i < Math.min(parts.length - 1, 3); i++) {
                cur.append(i == 0 ? "" : "/").append(parts[i]);
                dirs.add(cur + "/");
            }
        }
        return dirs.stream().limit(150).reduce((a, b) -> a + "\n" + b).orElse("(racine uniquement)");
    }

    private List<String> javaTypes(long analysisId) {
        Integer table = jdbc.queryForObject(
                "SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name = 'java_types'", Integer.class);
        if (table == null || table == 0) {
            return List.of();
        }
        return jdbc.query("""
                SELECT layer, name FROM java_types WHERE analysis_id = ? AND layer IN ('ENTITY','CONTROLLER','SERVICE')
                ORDER BY CASE layer WHEN 'ENTITY' THEN 1 WHEN 'CONTROLLER' THEN 2 ELSE 3 END, name LIMIT 80""",
                (rs, i) -> rs.getString("layer").toLowerCase(Locale.ROOT) + " : " + rs.getString("name"), analysisId);
    }
}
