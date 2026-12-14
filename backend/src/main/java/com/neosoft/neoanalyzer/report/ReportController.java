package com.neosoft.neoanalyzer.report;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import com.neosoft.neoanalyzer.common.NotFoundException;
import com.neosoft.neoanalyzer.ingest.AnalysisRepository;
import com.neosoft.neoanalyzer.inventory.InventoryQueries;
import com.neosoft.neoanalyzer.quality.QualityController;
import com.neosoft.neoanalyzer.security.SecurityReportService;
import com.neosoft.neoanalyzer.uml.UmlController;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** E8-08 : rapport complet d'une analyse au format Markdown. */
@RestController
public class ReportController {

    private final AnalysisRepository analyses;
    private final InventoryQueries inventory;
    private final UmlController uml;
    private final QualityController quality;
    private final SecurityReportService security;
    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;

    public ReportController(AnalysisRepository analyses, InventoryQueries inventory, UmlController uml,
                            QualityController quality, SecurityReportService security, JdbcTemplate jdbc, JsonMapper mapper) {
        this.analyses = analyses;
        this.inventory = inventory;
        this.uml = uml;
        this.quality = quality;
        this.security = security;
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @GetMapping("/api/analyses/{id}/report.md")
    public ResponseEntity<String> report(@PathVariable long id) {
        return ResponseEntity.ok().contentType(new MediaType("text", "markdown", StandardCharsets.UTF_8))
                .body(markdown(id));
    }

    @SuppressWarnings("unchecked")
    String markdown(long id) {
        Map<String, Object> a = analyses.detail(id);
        if (a == null) {
            throw new NotFoundException("Analyse introuvable : " + id);
        }
        StringBuilder md = new StringBuilder();
        Map<String, Object> cost = jdbc.queryForMap("""
                SELECT count(*) AS n, coalesce(sum(prompt_tokens),0) AS p, coalesce(sum(completion_tokens),0) AS c,
                  coalesce(sum(duration_ms),0) AS d FROM llm_calls WHERE analysis_id = ?""", id);
        md.append("# Rapport d'analyse : ").append(a.get("repoName")).append("\n\n");
        md.append("- Dépôt : `").append(a.get("repoName")).append("`\n");
        md.append("- Branche : `").append(a.get("branch")).append("`\n");
        md.append("- Commit analysé : `").append(a.get("commitSha")).append("`\n");
        md.append("- Date de l'analyse : ").append(a.get("finishedAt") != null ? a.get("finishedAt") : a.get("startedAt")).append('\n');
        md.append("- Coût IA : ").append(cost.get("n")).append(" appel(s), ")
                .append(((Number) cost.get("p")).longValue() + ((Number) cost.get("c")).longValue()).append(" tokens, ")
                .append(cost.get("d")).append(" ms\n\n");
        md.append("> **").append(SecurityReportService.DISCLAIMER).append("**\n\n");

        Map<String, Object> inv = inventory.inventory(id);
        md.append("## Inventaire\n\n### Stack\n\n");
        List<Map<String, Object>> stack = (List<Map<String, Object>>) inv.get("stack");
        if (stack.isEmpty()) {
            md.append("Aucune technologie détectée.\n");
        }
        for (Map<String, Object> s : stack) {
            md.append("- ").append(s.get("kind")).append(" : ").append(s.get("name"))
                    .append(s.get("version") == null ? "" : " " + s.get("version"))
                    .append(s.get("sourceFile") == null ? "" : " (`" + s.get("sourceFile") + "`)").append('\n');
        }
        List<Map<String, Object>> deps = (List<Map<String, Object>>) inv.get("dependencies");
        md.append("\n### Dépendances principales (").append(deps.size()).append(" au total)\n\n");
        deps.stream().filter(d -> Boolean.TRUE.equals(d.get("direct"))).limit(15).forEach(d -> md.append("- ")
                .append(d.get("ecosystem")).append(" : ").append(d.get("name"))
                .append(d.get("version") == null ? "" : " " + d.get("version")).append('\n'));
        md.append("\n### CI/CD\n\n");
        List<Map<String, Object>> cicd = (List<Map<String, Object>>) inv.get("cicd");
        if (cicd.isEmpty()) {
            md.append("Aucun pipeline détecté.\n");
        }
        cicd.forEach(c -> md.append("- ").append(c.get("name")).append(" (`").append(c.get("sourceFile")).append("`)\n"));
        md.append("\n### Obsolescence\n\n");
        List<Map<String, Object>> eol = (List<Map<String, Object>>) inv.get("eol");
        if (eol.isEmpty()) {
            md.append("Aucune vérification de fin de vie disponible.\n");
        }
        eol.forEach(e -> md.append("- ").append(e.get("product")).append(' ').append(e.get("version")).append(" : ")
                .append(e.get("status")).append(e.get("eolDate") == null ? "" : " (fin de vie " + e.get("eolDate") + ")").append('\n'));
        md.append("\n### Domaine métier (déduit par l'IA)\n\n");
        Map<String, Object> profile = (Map<String, Object>) inv.get("profile");
        if (profile == null) {
            md.append("Non disponible (IA non configurée ou étape non exécutée).\n");
        } else {
            md.append("Domaine : ").append(profile.get("domain")).append("\n\n").append(profile.get("summary")).append('\n');
        }

        md.append("\n## Architecture\n\n");
        List<String> arch = jdbc.queryForList(
                "SELECT json FROM ai_results WHERE analysis_id = ? AND kind = 'ARCHITECTURE_SUMMARY' AND item_key = ''",
                String.class, id);
        if (arch.isEmpty()) {
            md.append("Résumé d'architecture non disponible (IA non configurée ou étape non exécutée).\n");
        } else {
            JsonNode n = mapper.readTree(arch.get(0));
            md.append("Résumé déduit par l'IA. Style : ").append(n.path("style").asString("")).append("\n\n")
                    .append(n.path("overview").asString("")).append("\n\n");
            n.path("modules").forEach(m -> md.append("- **").append(m.path("name").asString()).append("** : ")
                    .append(m.path("responsibility").asString()).append('\n'));
        }

        md.append("\n## Diagrammes\n\n### Classes (vue synthèse)\n\n");
        mermaid(md, uml.classDiagram(id, null, true, null));
        md.append("\n### Packages\n\n");
        mermaid(md, uml.packageDiagram(id));

        md.append("\n## Classes les plus complexes\n\n");
        Map<String, Object> q = quality.quality(id);
        List<Map<String, Object>> top = (List<Map<String, Object>>) q.get("topComplex");
        if (top.isEmpty()) {
            md.append("Aucune classe Java analysée.\n");
        } else {
            md.append("| Classe | Complexité | Lignes | Fichier |\n|---|---|---|---|\n");
            top.forEach(t -> md.append("| ").append(t.get("fqn")).append(" | ").append(t.get("complexity")).append(" | ")
                    .append(t.get("loc")).append(" | `").append(t.get("filePath")).append(':').append(t.get("startLine"))
                    .append("` |\n"));
        }

        md.append("\n## Qualité\n\n");
        List<Map<String, Object>> findings = (List<Map<String, Object>>) q.get("findings");
        if (findings.isEmpty()) {
            md.append("Aucun constat de conception.\n");
        }
        for (Map<String, Object> f : findings) {
            md.append("- [").append(f.get("severity")).append("] ").append(f.get("title")).append(" (`").append(f.get("rule"))
                    .append("`)").append(f.get("filePath") == null ? "" : " : `" + f.get("filePath") + ":" + f.get("startLine") + "`")
                    .append('\n');
        }

        md.append("\n## Sécurité\n\n").append(demoteHeadings(security.markdown(id)));
        return md.toString();
    }

    @SuppressWarnings("unchecked")
    private static void mermaid(StringBuilder md, Map<String, Object> diagram) {
        md.append("```mermaid\n").append(diagram.get("mermaid")).append("\n```\n");
    }

    /** Décale les titres de deux niveaux (hors blocs de code) et retire le bandeau déjà affiché en tête. */
    static String demoteHeadings(String markdown) {
        StringBuilder out = new StringBuilder();
        boolean fenced = false;
        for (String line : markdown.split("\n", -1)) {
            if (line.startsWith("```")) {
                fenced = !fenced;
            }
            if (!fenced && line.startsWith("> **")) {
                continue;
            }
            if (!fenced && line.startsWith("# Rapport de sécurité")) {
                continue;
            }
            out.append(!fenced && line.startsWith("#") ? "#" + line : line).append('\n');
        }
        return out.toString();
    }
}
