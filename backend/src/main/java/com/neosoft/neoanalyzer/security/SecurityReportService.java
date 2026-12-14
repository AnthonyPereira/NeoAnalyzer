package com.neosoft.neoanalyzer.security;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.neosoft.neoanalyzer.common.NotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** E6-07 / E6-08 : assemblage du rapport de sécurité et mise à jour du statut des constats. */
@Service
public class SecurityReportService {

    public static final String DISCLAIMER = "Pré-audit assisté par IA — ne remplace pas un audit de sécurité professionnel.";
    static final Set<String> STATUSES = Set.of("TODO", "CONFIRMED", "FALSE_POSITIVE", "FIXED");
    private static final String SEV_ORDER = "CASE severity WHEN 'CRITICAL' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2"
            + " WHEN 'LOW' THEN 3 ELSE 4 END";

    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;
    private final SecuritySummaryStep summaryStep;

    public SecurityReportService(JdbcTemplate jdbc, JsonMapper mapper, SecuritySummaryStep summaryStep) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.summaryStep = summaryStep;
    }

    static Map<String, Integer> countsOf(JdbcTemplate jdbc, long analysisId) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String s : List.of("CRITICAL", "HIGH", "MEDIUM", "LOW")) {
            counts.put(s, 0);
        }
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT severity, count(*) AS n FROM findings WHERE analysis_id=? AND category='SECURITY' GROUP BY severity",
                analysisId)) {
            counts.computeIfPresent((String) row.get("severity"), (k, v) -> ((Number) row.get("n")).intValue());
        }
        return counts;
    }

    public Map<String, Object> report(long analysisId) {
        Integer exists = jdbc.queryForObject("SELECT count(*) FROM analyses WHERE id=?", Integer.class, analysisId);
        if (exists == null || exists == 0) {
            throw new NotFoundException("Analyse introuvable : " + analysisId);
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("disclaimer", DISCLAIMER);
        report.put("analysisId", analysisId);
        report.put("summary", summary(analysisId));
        report.put("counts", countsOf(jdbc, analysisId));
        report.put("findings", findings(analysisId));
        List<Map<String, Object>> vulns = vulnerabilities(analysisId);
        report.put("vulnerabilities", vulns);
        Map<String, Integer> vc = new LinkedHashMap<>();
        for (String s : List.of("CRITICAL", "HIGH", "MEDIUM", "LOW", "UNKNOWN")) {
            vc.put(s, (int) vulns.stream().filter(v -> s.equals(v.get("severity"))).count());
        }
        report.put("vulnerabilityCounts", vc);
        report.put("vulnerabilityCheck", osvStatus(analysisId));
        return report;
    }

    /** État de la vérification OSV : {checked, checkedAt, error}. Absent = non effectuée. */
    private Map<String, Object> osvStatus(long analysisId) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<String> json = jdbc.queryForList(
                "SELECT json FROM ai_results WHERE analysis_id=? AND kind='OSV_STATUS' AND item_key=''", String.class, analysisId);
        if (json.isEmpty()) {
            out.put("checked", false);
            out.put("checkedAt", null);
            out.put("error", "Vérification OSV non lancée");
            return out;
        }
        JsonNode n = mapper.readTree(json.get(0));
        out.put("checked", n.path("checked").asBoolean(false));
        out.put("checkedAt", n.path("checkedAt").isMissingNode() || n.path("checkedAt").isNull() ? null : n.path("checkedAt").asString());
        out.put("error", n.path("error").isMissingNode() || n.path("error").isNull() ? null : n.path("error").asString());
        out.put("uncheckedDependencies", n.path("uncheckedDependencies").asInt(0));
        out.put("rangeVersions", n.path("rangeVersions").asInt(0));
        return out;
    }

    private static String cell(Object o) {
        return o == null ? "—" : o.toString().replace("|", "\\|").replace("\r", " ").replace("\n", " ");
    }

    private Map<String, Object> summary(long analysisId) {
        List<String> json = jdbc.queryForList(
                "SELECT json FROM ai_results WHERE analysis_id=? AND kind='SECURITY_SUMMARY' AND item_key=''", String.class,
                analysisId);
        Map<String, Object> out = new LinkedHashMap<>();
        if (!json.isEmpty()) {
            JsonNode n = mapper.readTree(json.get(0));
            out.put("text", n.path("text").asString(n.path("summary").asString("")));
            List<String> priorities = new ArrayList<>();
            n.path("priorities").forEach(p -> priorities.add(p.asString()));
            out.put("priorities", priorities);
            out.put("aiGenerated", n.path("aiGenerated").asBoolean(false));
            return out;
        }
        Map<String, Object> d = summaryStep.deterministic(analysisId);
        out.put("text", d.get("text"));
        out.put("priorities", d.get("priorities"));
        out.put("aiGenerated", false);
        return out;
    }

    List<Map<String, Object>> findings(long analysisId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM findings WHERE analysis_id=? AND category='SECURITY'"
                + " ORDER BY " + SEV_ORDER + ", file_path, start_line, id", analysisId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("id", r.get("id"));
            f.put("rule", r.get("rule"));
            f.put("title", r.get("title"));
            f.put("severity", r.get("severity"));
            f.put("cwe", r.get("principle"));
            f.put("filePath", r.get("file_path"));
            f.put("startLine", r.get("start_line"));
            f.put("endLine", r.get("end_line"));
            f.put("evidence", r.get("evidence"));
            f.put("aiVerdict", r.get("ai_verdict"));
            f.put("aiExplanation", r.get("ai_explanation"));
            f.put("aiExploit", r.get("ai_exploit"));
            f.put("aiFix", r.get("ai_fix"));
            f.put("status", r.get("status"));
            f.put("statusComment", r.get("status_comment"));
            f.put("source", "DETERMINISTIC");
            f.put("aiQualified", r.get("ai_verdict") != null);
            Object extra = r.get("extra");
            f.put("extra", extra == null ? null : mapper.readTree(extra.toString()));
            out.add(f);
        }
        return out;
    }

    List<Map<String, Object>> vulnerabilities(long analysisId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM vulnerabilities WHERE analysis_id=? ORDER BY "
                + SEV_ORDER.replace("ELSE 4", "WHEN 'UNKNOWN' THEN 4 ELSE 5") + ", cvss_score DESC, name", analysisId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("id", r.get("id"));
            v.put("ecosystem", r.get("ecosystem"));
            v.put("name", r.get("name"));
            v.put("version", r.get("version"));
            v.put("vulnId", r.get("vuln_id"));
            Object aliases = r.get("aliases");
            v.put("aliases", aliases == null ? List.of() : mapper.readTree(aliases.toString()));
            v.put("summary", r.get("summary"));
            v.put("severity", r.get("severity"));
            v.put("cvssScore", r.get("cvss_score"));
            v.put("fixedVersion", r.get("fixed_version"));
            v.put("sourceUrl", r.get("source_url"));
            v.put("checkedAt", r.get("checked_at"));
            out.add(v);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    public String markdown(long analysisId) {
        Map<String, Object> r = report(analysisId);
        Map<String, Object> summary = (Map<String, Object>) r.get("summary");
        StringBuilder md = new StringBuilder();
        md.append("> **").append(DISCLAIMER).append("**\n\n# Rapport de sécurité (analyse ").append(analysisId).append(")\n\n");
        md.append("## Synthèse").append(Boolean.TRUE.equals(summary.get("aiGenerated")) ? " (générée par l'IA)" : " (déterministe)")
                .append("\n\n").append(summary.get("text")).append("\n\n");
        List<String> priorities = (List<String>) summary.get("priorities");
        if (!priorities.isEmpty()) {
            md.append("Priorités :\n\n");
            priorities.forEach(p -> md.append("1. ").append(p).append('\n'));
            md.append('\n');
        }
        Map<String, Integer> c = (Map<String, Integer>) r.get("counts");
        md.append("## Constats par sévérité\n\n| Critique | Élevé | Moyen | Faible |\n|---|---|---|---|\n| ").append(c.get("CRITICAL"))
                .append(" | ").append(c.get("HIGH")).append(" | ").append(c.get("MEDIUM")).append(" | ").append(c.get("LOW"))
                .append(" |\n\n## Constats\n\n");
        List<Map<String, Object>> findings = (List<Map<String, Object>>) r.get("findings");
        if (findings.isEmpty()) {
            md.append("Aucun constat.\n\n");
        }
        for (Map<String, Object> f : findings) {
            md.append("### [").append(f.get("severity")).append("] ").append(f.get("title")).append("\n\n");
            md.append("- Règle : `").append(f.get("rule")).append("` (").append(f.get("cwe")).append(")\n");
            md.append("- Source : fait détecté par analyse déterministe");
            md.append(Boolean.TRUE.equals(f.get("aiQualified")) ? " ; qualification : déduction de l'IA\n" : "\n");
            if (f.get("filePath") != null) {
                md.append("- Emplacement : `").append(f.get("filePath")).append(":").append(f.get("startLine")).append("`\n");
            }
            md.append("- Statut : ").append(f.get("status"));
            if (f.get("statusComment") != null) {
                md.append(" (").append(f.get("statusComment")).append(')');
            }
            md.append('\n');
            if (f.get("evidence") != null) {
                md.append("\n```\n").append(f.get("evidence").toString().replace("```", "`​``")).append("\n```\n");
            }
            if (f.get("aiVerdict") != null) {
                md.append("\nQualification IA (déduit) : **").append(f.get("aiVerdict")).append("** — ")
                        .append(f.get("aiExplanation")).append('\n');
                if (f.get("aiExploit") != null && !f.get("aiExploit").toString().isBlank()) {
                    md.append("\nScénario d'exploitation : ").append(f.get("aiExploit")).append('\n');
                }
                md.append("\nCorrectif proposé : ").append(f.get("aiFix")).append('\n');
            }
            md.append('\n');
        }
        md.append("## Dépendances vulnérables (OSV.dev)\n\n");
        List<Map<String, Object>> vulns = (List<Map<String, Object>>) r.get("vulnerabilities");
        Map<String, Object> check = (Map<String, Object>) r.get("vulnerabilityCheck");
        if (!Boolean.TRUE.equals(check.get("checked"))) {
            md.append("**Vérification OSV non effectuée**").append(check.get("error") == null ? "" : " : " + cell(check.get("error")))
                    .append("\n\n");
        } else {
            int unchecked = check.get("uncheckedDependencies") instanceof Number n ? n.intValue() : 0;
            int rangeVersions = check.get("rangeVersions") instanceof Number n ? n.intValue() : 0;
            if (unchecked > 0) {
                md.append("**Attention** : ").append(unchecked)
                        .append(" dépendance(s) non vérifiée(s) auprès d'OSV.dev (version absente ou plage non exploitable).\n\n");
            }
            if (rangeVersions > 0) {
                md.append("**Attention** : ").append(rangeVersions)
                        .append(" version(s) déduite(s) d'une plage (ex. ^1.2.3) : le résultat peut être approximatif.\n\n");
            }
            if (check.get("error") != null) {
                md.append("**Attention** : ").append(cell(check.get("error"))).append("\n\n");
            }
        }
        if (vulns.isEmpty()) {
            if (Boolean.TRUE.equals(check.get("checked"))) {
                md.append("Aucune vulnérabilité connue relevée.\n");
            }
        } else {
            md.append("| Dépendance | Version | Vulnérabilité | Sévérité | Correctif |\n|---|---|---|---|---|\n");
            for (Map<String, Object> v : vulns) {
                md.append("| ").append(cell(v.get("name"))).append(" | ").append(cell(v.get("version"))).append(" | [")
                        .append(cell(v.get("vulnId"))).append("](").append(cell(v.get("sourceUrl"))).append(") | ")
                        .append(cell(v.get("severity"))).append(" | ").append(cell(v.get("fixedVersion"))).append(" |\n");
            }
        }
        return md.toString();
    }

    public Map<String, Object> updateStatus(long findingId, String status, String comment) {
        if (status == null || !STATUSES.contains(status)) {
            throw new IllegalArgumentException("Statut invalide : valeurs acceptées TODO, CONFIRMED, FALSE_POSITIVE, FIXED");
        }
        if (comment != null) {
            comment = comment.length() > 1000 ? comment.substring(0, 1000) : comment;
            comment = Masking.maskAll(comment);
        }
        int n = jdbc.update("UPDATE findings SET status=?, status_comment=? WHERE id=?", status, comment, findingId);
        if (n == 0) {
            throw new NotFoundException("Constat introuvable : " + findingId);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", findingId);
        out.put("status", status);
        out.put("statusComment", comment);
        return out;
    }
}
