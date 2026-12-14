package com.neosoft.neoanalyzer.uml;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.neosoft.neoanalyzer.javaanalysis.GraphAlgorithms;
import com.neosoft.neoanalyzer.javaanalysis.JavaQueries;
import com.neosoft.neoanalyzer.javaanalysis.JavaQueries.CallRow;
import com.neosoft.neoanalyzer.uml.MermaidRenderer.ClassNode;
import com.neosoft.neoanalyzer.uml.MermaidRenderer.Edge;
import com.neosoft.neoanalyzer.uml.MermaidRenderer.MemberLine;
import com.neosoft.neoanalyzer.uml.MermaidRenderer.PackageEdge;
import com.neosoft.neoanalyzer.uml.MermaidRenderer.Rendered;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** E4-01 / E4-02 / E4-03 (version déterministe) : diagrammes Mermaid générés à partir du parsing. */
@RestController
@RequestMapping("/api/analyses/{id}/uml")
public class UmlController {

    static final int MAX_CLASSES = 60;
    static final int SUMMARY_SIZE = 15;
    static final int SUMMARY_AI_LIMIT = 30;
    static final int SUMMARY_MAX_MEMBERS = 10;

    private final JdbcTemplate jdbc;
    private final JavaQueries q;
    private final JsonMapper json;

    public UmlController(JdbcTemplate jdbc, JavaQueries q, JsonMapper json) {
        this.jdbc = jdbc;
        this.q = q;
        this.json = json;
    }

    private record TypeRef(long id, String fqn, String pkg, String name, String kind, String layer, String file, int line,
                           double score) {
    }

    @GetMapping("/class")
    public Map<String, Object> classDiagram(@PathVariable long id,
                                            @RequestParam(name = "package", required = false) String pkg,
                                            @RequestParam(defaultValue = "true") boolean hideAccessors,
                                            @RequestParam(required = false) String view) {
        q.requireAnalysis(id);
        List<TypeRef> all = jdbc.query("""
                SELECT id, fqn, package, name, kind, layer, file_path, start_line,
                       coalesce(fan_in, 0) + coalesce(complexity, 0) / 5.0 FROM java_types WHERE analysis_id = ?
                ORDER BY fqn""", (rs, i) -> new TypeRef(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getInt(8), rs.getDouble(9)), id);
        boolean byPackage = pkg != null && !pkg.isBlank();
        boolean summary = !byPackage && !"full".equalsIgnoreCase(view);
        List<TypeRef> selected;
        boolean truncated = false;
        if (byPackage) {
            selected = new ArrayList<>(all.stream().filter(t -> t.pkg() != null
                    && (t.pkg().equals(pkg) || t.pkg().startsWith(pkg + "."))).toList());
        } else if (summary) {
            selected = summarySelection(id, all);
        } else {
            selected = new ArrayList<>(all);
        }
        if (!summary && selected.size() > MAX_CLASSES) {
            selected.sort(Comparator.comparingDouble(TypeRef::score).reversed().thenComparing(TypeRef::fqn));
            selected = new ArrayList<>(selected.subList(0, MAX_CLASSES));
            truncated = true;
        }
        Set<String> fqns = new LinkedHashSet<>();
        selected.forEach(t -> fqns.add(t.fqn()));

        Map<Long, List<MemberLine>> members = new HashMap<>();
        String idList = selected.isEmpty() ? "-1"
                : selected.stream().map(t -> Long.toString(t.id())).collect(java.util.stream.Collectors.joining(","));
        jdbc.query("SELECT type_id, kind, name, signature, type_name, visibility FROM java_members"
                + " WHERE analysis_id = ? AND type_id IN (" + idList + ") ORDER BY start_line, id", rs -> {
            members.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new MemberLine(rs.getString(2),
                    rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6)));
        }, id);
        List<ClassNode> nodes = selected.stream().map(t -> new ClassNode(t.fqn(), t.name(), t.kind(), t.layer(),
                t.file(), t.line(), members.getOrDefault(t.id(), List.of()))).toList();
        List<Edge> edges = jdbc.query("SELECT from_fqn, to_fqn, kind FROM java_deps WHERE analysis_id = ? ORDER BY from_fqn, to_fqn, kind",
                (rs, i) -> new Edge(rs.getString(1), rs.getString(2), rs.getString(3)), id).stream()
                .filter(e -> fqns.contains(e.from()) && fqns.contains(e.to())).toList();
        Rendered r = MermaidRenderer.classDiagram(nodes, edges, hideAccessors, byPackage,
                summary ? SUMMARY_MAX_MEMBERS : 0);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("mermaid", r.mermaid());
        res.put("nodes", r.nodes());
        res.put("truncated", truncated);
        return res;
    }

    /** Classes importantes validées par l'IA si disponibles (fqn existants uniquement), sinon top 15 déterministe. */
    private List<TypeRef> summarySelection(long id, List<TypeRef> all) {
        Map<String, TypeRef> byFqn = new HashMap<>();
        all.forEach(t -> byFqn.put(t.fqn(), t));
        List<String> rows = jdbc.queryForList(
                "SELECT json FROM ai_results WHERE analysis_id = ? AND kind = 'IMPORTANT_CLASSES' ORDER BY id DESC LIMIT 1",
                String.class, id);
        if (!rows.isEmpty()) {
            try {
                JsonNode fq = json.readTree(rows.get(0)).get("fqns");
                List<TypeRef> picked = new ArrayList<>();
                if (fq != null && fq.isArray()) {
                    for (JsonNode n : fq) {
                        if (picked.size() >= SUMMARY_AI_LIMIT) {
                            break;
                        }
                        TypeRef t = byFqn.get(n.asString());
                        if (t != null && !picked.contains(t)) {
                            picked.add(t);
                        }
                    }
                }
                if (!picked.isEmpty()) {
                    return picked;
                }
            } catch (RuntimeException e) {
                // JSON illisible : repli déterministe
            }
        }
        return all.stream().sorted(Comparator.comparingDouble(TypeRef::score).reversed().thenComparing(TypeRef::fqn))
                .limit(SUMMARY_SIZE).toList();
    }

    @GetMapping("/package")
    public Map<String, Object> packageDiagram(@PathVariable long id) {
        q.requireAnalysis(id);
        List<String> pkgs = jdbc.queryForList(
                "SELECT DISTINCT package FROM java_types WHERE analysis_id = ? AND package <> '' ORDER BY package", String.class, id);
        List<PackageEdge> edges = jdbc.query("""
                SELECT from_pkg, to_pkg, weight FROM java_package_deps WHERE analysis_id = ?
                ORDER BY from_pkg, to_pkg""", (rs, i) -> new PackageEdge(rs.getString(1), rs.getString(2), rs.getInt(3)), id);
        Map<String, Set<String>> adj = new TreeMap<>();
        edges.forEach(e -> adj.computeIfAbsent(e.from(), k -> new TreeSet<>()).add(e.to()));
        Rendered r = MermaidRenderer.packageDiagram(pkgs, edges, GraphAlgorithms.sccs(adj));
        List<List<String>> cycles = jdbc.queryForList(
                "SELECT path FROM java_cycles WHERE analysis_id = ? AND level = 'PACKAGE' ORDER BY id", String.class, id)
                .stream().map(q::jsonList).toList();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("mermaid", r.mermaid());
        res.put("nodes", r.nodes());
        res.put("cycles", cycles);
        return res;
    }

    @GetMapping("/sequence/{endpointId}")
    public Map<String, Object> sequence(@PathVariable long id, @PathVariable long endpointId) {
        q.requireAnalysis(id);
        Map<String, Object> ep = q.endpoint(id, endpointId);
        List<CallRow> calls = q.callChain(id, (String) ep.get("controller"), (String) ep.get("handler"));
        MermaidRenderer.Sequence s = MermaidRenderer.sequence((String) ep.get("method"), (String) ep.get("path"),
                (String) ep.get("controller"), (String) ep.get("handler"), calls);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("mermaid", s.mermaid());
        res.put("uncertain", s.uncertain());
        res.put("aiFormatted", false);
        return res;
    }
}
