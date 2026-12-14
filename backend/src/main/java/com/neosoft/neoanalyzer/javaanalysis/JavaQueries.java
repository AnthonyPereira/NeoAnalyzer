package com.neosoft.neoanalyzer.javaanalysis;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.neosoft.neoanalyzer.common.NotFoundException;

import tools.jackson.databind.json.JsonMapper;

/** Lectures partagées par l'API Java et l'API UML. */
@Component
public class JavaQueries {

    public static final int MAX_CHAIN_DEPTH = 6;

    public record CallRow(String fromFqn, String fromMethod, String toFqn, String toMethod, String filePath, int line,
                          boolean resolved) {
    }

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public JavaQueries(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void requireAnalysis(long id) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM analyses WHERE id = ?", Integer.class, id);
        if (n == null || n == 0) {
            throw new NotFoundException("Analyse introuvable : " + id);
        }
    }

    public List<String> jsonList(String s) {
        if (s == null || s.isBlank()) {
            return List.of();
        }
        try {
            return json.readValue(s, new tools.jackson.core.type.TypeReference<List<String>>() { });
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    public Map<String, Object> typeMap(ResultSet rs) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", rs.getLong("id"));
        m.put("fqn", rs.getString("fqn"));
        m.put("package", rs.getString("package"));
        m.put("name", rs.getString("name"));
        m.put("kind", rs.getString("kind"));
        m.put("filePath", rs.getString("file_path"));
        m.put("startLine", rs.getInt("start_line"));
        m.put("endLine", rs.getInt("end_line"));
        m.put("annotations", jsonList(rs.getString("annotations")));
        m.put("extendsFqn", rs.getString("extends_fqn"));
        m.put("implements", jsonList(rs.getString("implements")));
        m.put("layer", rs.getString("layer"));
        m.put("loc", rs.getObject("loc"));
        m.put("methodCount", rs.getObject("method_count"));
        m.put("complexity", rs.getObject("complexity"));
        m.put("fanIn", rs.getObject("fan_in"));
        m.put("fanOut", rs.getObject("fan_out"));
        return m;
    }

    public Map<String, Object> memberMap(ResultSet rs) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", rs.getLong("id"));
        m.put("kind", rs.getString("kind"));
        m.put("name", rs.getString("name"));
        m.put("signature", rs.getString("signature"));
        m.put("typeName", rs.getString("type_name"));
        m.put("visibility", rs.getString("visibility"));
        m.put("isStatic", rs.getInt("is_static") == 1);
        m.put("annotations", jsonList(rs.getString("annotations")));
        m.put("startLine", rs.getInt("start_line"));
        m.put("endLine", rs.getInt("end_line"));
        m.put("complexity", rs.getObject("complexity"));
        return m;
    }

    public Map<String, Object> endpointMap(ResultSet rs) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", rs.getLong("id"));
        m.put("method", rs.getString("http_method"));
        m.put("path", rs.getString("path"));
        m.put("controller", rs.getString("controller_fqn"));
        m.put("handler", rs.getString("method_name"));
        m.put("file", rs.getString("file_path"));
        m.put("line", rs.getInt("line"));
        return m;
    }

    public Map<String, Object> endpoint(long analysisId, long endpointId) {
        List<Map<String, Object>> l = jdbc.query("SELECT * FROM endpoints WHERE analysis_id = ? AND id = ?",
                (rs, i) -> endpointMap(rs), analysisId, endpointId);
        if (l.isEmpty()) {
            throw new NotFoundException("Endpoint introuvable : " + endpointId);
        }
        return l.get(0);
    }

    /** Parcours en largeur depuis le handler, profondeur max 6, sans boucle. */
    public List<CallRow> callChain(long analysisId, String controller, String handler) {
        Map<String, List<CallRow>> byCaller = new LinkedHashMap<>();
        jdbc.query("""
                SELECT caller_fqn, caller_method, callee_fqn, callee_method, file_path, line, resolved
                FROM java_calls WHERE analysis_id = ? ORDER BY caller_fqn, caller_method, line, rowid""", rs -> {
            CallRow c = new CallRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                    rs.getInt(6), rs.getInt(7) == 1);
            byCaller.computeIfAbsent(c.fromFqn() + "#" + c.fromMethod(), k -> new ArrayList<>()).add(c);
        }, analysisId);
        // implémentations : interface -> classes qui l'implémentent, classe -> sous-classes
        Set<String> classes = new HashSet<>(jdbc.queryForList(
                "SELECT fqn FROM java_types WHERE analysis_id = ? AND kind = 'CLASS'", String.class, analysisId));
        Map<String, Set<String>> implsOf = new HashMap<>();
        jdbc.query("SELECT from_fqn, to_fqn FROM java_deps WHERE analysis_id = ? AND kind IN ('IMPLEMENTS','EXTENDS')", rs -> {
            if (classes.contains(rs.getString(1))) {
                implsOf.computeIfAbsent(rs.getString(2), k -> new java.util.TreeSet<>()).add(rs.getString(1));
            }
        }, analysisId);
        List<CallRow> result = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        Deque<Object[]> queue = new ArrayDeque<>();
        String start = controller + "#" + handler;
        visited.add(start);
        queue.add(new Object[] {start, 0});
        while (!queue.isEmpty()) {
            Object[] cur = queue.poll();
            String key = (String) cur[0];
            int depth = (Integer) cur[1];
            if (depth >= MAX_CHAIN_DEPTH) {
                continue;
            }
            for (CallRow c : byCaller.getOrDefault(key, List.of())) {
                result.add(c);
                if (c.toFqn() == null) {
                    continue;
                }
                String next = c.toFqn() + "#" + c.toMethod();
                if (visited.add(next)) {
                    queue.add(new Object[] {next, depth + 1});
                }
                // interface (ou classe abstraite) sans corps connu : passage à l'unique implémentation
                Set<String> impls = implsOf.getOrDefault(c.toFqn(), Set.of());
                if (!byCaller.containsKey(next) && impls.size() == 1) {
                    String impl = impls.iterator().next();
                    String implKey = impl + "#" + c.toMethod();
                    if (visited.add(implKey)) {
                        result.add(new CallRow(c.toFqn(), c.toMethod(), impl, c.toMethod(), c.filePath(), c.line(), false));
                        queue.add(new Object[] {implKey, depth + 1});
                    }
                }
            }
        }
        return result;
    }
}
