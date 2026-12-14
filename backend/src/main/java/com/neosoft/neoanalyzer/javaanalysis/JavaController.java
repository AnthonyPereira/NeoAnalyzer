package com.neosoft.neoanalyzer.javaanalysis;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.neosoft.neoanalyzer.web.NotFoundException;
import com.neosoft.neoanalyzer.javaanalysis.JavaQueries.CallRow;

import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/analyses/{id}/java")
public class JavaController {

    private final JdbcTemplate jdbc;
    private final JavaQueries q;
    private final JsonMapper json;

    public JavaController(JdbcTemplate jdbc, JavaQueries q, JsonMapper json) {
        this.jdbc = jdbc;
        this.q = q;
        this.json = json;
    }

    @GetMapping("/types")
    public List<Map<String, Object>> types(@PathVariable long id, @RequestParam(name = "package", required = false) String packageName) {
        q.requireAnalysis(id);
        String p = packageName;
        if (p == null || p.isBlank()) {
            return jdbc.query("SELECT * FROM java_types WHERE analysis_id = ? ORDER BY fqn", (rs, i) -> q.typeMap(rs), id);
        }
        return jdbc.query("SELECT * FROM java_types WHERE analysis_id = ? AND package = ? ORDER BY fqn",
                (rs, i) -> q.typeMap(rs), id, p);
    }

    @GetMapping("/types/{typeId}")
    public Map<String, Object> type(@PathVariable long id, @PathVariable long typeId) {
        q.requireAnalysis(id);
        List<Map<String, Object>> l = jdbc.query("SELECT * FROM java_types WHERE analysis_id = ? AND id = ?",
                (rs, i) -> q.typeMap(rs), id, typeId);
        if (l.isEmpty()) {
            throw new NotFoundException("Type introuvable : " + typeId);
        }
        Map<String, Object> t = new LinkedHashMap<>(l.get(0));
        t.put("members", jdbc.query("SELECT * FROM java_members WHERE analysis_id = ? AND type_id = ? ORDER BY start_line, id",
                (rs, i) -> q.memberMap(rs), id, typeId));
        return t;
    }

    @GetMapping("/packages")
    public List<Map<String, Object>> packages(@PathVariable long id) {
        q.requireAnalysis(id);
        return jdbc.query("""
                SELECT package, count(*) AS n, coalesce(sum(loc), 0) AS loc FROM java_types
                WHERE analysis_id = ? GROUP BY package ORDER BY package""", (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", rs.getString(1));
            m.put("typeCount", rs.getInt(2));
            m.put("loc", rs.getInt(3));
            return m;
        }, id);
    }

    @GetMapping("/metrics/top")
    public List<Map<String, Object>> top(@PathVariable long id, @RequestParam(defaultValue = "10") int limit) {
        q.requireAnalysis(id);
        return jdbc.query("""
                SELECT * FROM java_types WHERE analysis_id = ? ORDER BY coalesce(complexity, 0) DESC, fqn LIMIT ?""",
                (rs, i) -> q.typeMap(rs), id, Math.max(1, Math.min(limit, 500)));
    }

    @GetMapping("/cycles")
    public List<Map<String, Object>> cycles(@PathVariable long id) {
        q.requireAnalysis(id);
        return jdbc.query("SELECT id, level, path FROM java_cycles WHERE analysis_id = ? ORDER BY level, id", (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getLong(1));
            m.put("level", rs.getString(2));
            m.put("path", q.jsonList(rs.getString(3)));
            return m;
        }, id);
    }

    @GetMapping("/endpoints")
    public ResponseEntity<?> listEndpoints(@PathVariable long id, @RequestParam(required = false) String format) {
        q.requireAnalysis(id);
        List<Map<String, Object>> l = jdbc.query("SELECT * FROM endpoints WHERE analysis_id = ? ORDER BY path, http_method, id",
                (rs, i) -> q.endpointMap(rs), id);
        if (!"csv".equalsIgnoreCase(format)) {
            return ResponseEntity.ok(l);
        }
        StringBuilder sb = new StringBuilder("method,path,controller,handler,file,line\n");
        for (Map<String, Object> e : l) {
            sb.append(csv(e.get("method"))).append(',').append(csv(e.get("path"))).append(',')
                    .append(csv(e.get("controller"))).append(',').append(csv(e.get("handler"))).append(',')
                    .append(csv(e.get("file"))).append(',').append(e.get("line")).append('\n');
        }
        return ResponseEntity.ok().contentType(new MediaType("text", "csv", StandardCharsets.UTF_8)).body(sb.toString());
    }

    private static String csv(Object o) {
        String s = String.valueOf(o);
        return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    @GetMapping("/duplicates")
    public List<Map<String, Object>> duplicates(@PathVariable long id) {
        q.requireAnalysis(id);
        return jdbc.query("SELECT * FROM duplicates WHERE analysis_id = ? ORDER BY lines DESC, id", (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getLong("id"));
            m.put("fileA", rs.getString("file_a"));
            m.put("startA", rs.getInt("start_a"));
            m.put("endA", rs.getInt("end_a"));
            m.put("fileB", rs.getString("file_b"));
            m.put("startB", rs.getInt("start_b"));
            m.put("endB", rs.getInt("end_b"));
            m.put("lines", rs.getInt("lines"));
            return m;
        }, id);
    }

    @GetMapping("/parse-errors")
    public List<Map<String, Object>> parseErrors(@PathVariable long id) {
        q.requireAnalysis(id);
        return jdbc.query("SELECT file_path, message FROM parse_errors WHERE analysis_id = ? ORDER BY file_path", (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("filePath", rs.getString(1));
            m.put("message", rs.getString(2));
            return m;
        }, id);
    }

    @GetMapping("/graph")
    public Map<String, Object> graph(@PathVariable long id) {
        q.requireAnalysis(id);
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("nodes", jdbc.query("SELECT fqn, package, layer FROM java_types WHERE analysis_id = ? ORDER BY fqn", (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("fqn", rs.getString(1));
            m.put("package", rs.getString(2));
            m.put("layer", rs.getString(3));
            return m;
        }, id));
        g.put("edges", jdbc.query("""
                SELECT d.from_fqn, d.to_fqn, d.kind FROM java_deps d
                WHERE d.analysis_id = ? AND d.to_fqn IN (SELECT fqn FROM java_types WHERE analysis_id = ?)
                ORDER BY d.from_fqn, d.to_fqn, d.kind""", (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("from", rs.getString(1));
            m.put("to", rs.getString(2));
            m.put("kind", rs.getString(3));
            return m;
        }, id, id));
        g.put("packageEdges", jdbc.query("""
                SELECT from_pkg, to_pkg, weight FROM java_package_deps WHERE analysis_id = ? ORDER BY from_pkg, to_pkg""",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("from", rs.getString(1));
                    m.put("to", rs.getString(2));
                    m.put("weight", rs.getInt(3));
                    return m;
                }, id));
        return g;
    }

    @GetMapping("/endpoints/{endpointId}/call-chain")
    public Map<String, Object> callChain(@PathVariable long id, @PathVariable long endpointId) {
        q.requireAnalysis(id);
        Map<String, Object> ep = q.endpoint(id, endpointId);
        List<CallRow> calls = q.callChain(id, (String) ep.get("controller"), (String) ep.get("handler"));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("endpoint", ep);
        r.put("calls", new ArrayList<>(calls));
        return r;
    }
}
