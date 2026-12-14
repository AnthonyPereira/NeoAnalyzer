package com.neosoft.neoanalyzer.javaanalysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Member;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Output;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Type;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import com.neosoft.neoanalyzer.pipeline.AnalysisStep;
import com.neosoft.neoanalyzer.pipeline.StepSkippedException;

import tools.jackson.databind.json.JsonMapper;

/** E3-01 / E3-07 : parsing Java déterministe, écriture des types, membres, dépendances, endpoints et appels. */
@Component
public class JavaParseStep implements AnalysisStep {

    private static final Logger log = LoggerFactory.getLogger(JavaParseStep.class);

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final TransactionTemplate tx;

    public JavaParseStep(JdbcTemplate jdbc, JsonMapper json, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.json = json;
        this.tx = tx;
    }

    @Override
    public String name() {
        return "Parsing Java";
    }

    @Override
    public int order() {
        return 200;
    }

    @Override
    public void run(AnalysisContext ctx) {
        if (ctx.files().stream().noneMatch(JavaSourceParser::isMainJava)) {
            throw new StepSkippedException("Aucun fichier Java");
        }
        Output out = new JavaSourceParser().parse(ctx.repoDir(), ctx.files());
        tx.executeWithoutResult(s -> persist(ctx.analysisId(), out));
        log.info("Analyse {} : {} types, {} dépendances, {} endpoints, {} appels, {} erreurs de parsing",
                ctx.analysisId(), out.types().size(), out.deps().size(), out.endpoints().size(), out.calls().size(),
                out.errors().size());
    }

    private String js(Object o) {
        return json.writeValueAsString(o);
    }

    void persist(long id, Output out) {
        for (String t : List.of("java_members", "java_types", "java_deps", "endpoints", "java_calls",
                "java_package_deps", "java_cycles", "duplicates", "parse_errors")) {
            jdbc.update("DELETE FROM " + t + " WHERE analysis_id = ?", id);
        }
        jdbc.batchUpdate("""
                INSERT INTO java_types(analysis_id, fqn, package, name, kind, file_path, start_line, end_line, annotations,
                  extends_fqn, implements, layer) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)""", out.types(), 500, (ps, t) -> {
            ps.setLong(1, id);
            ps.setString(2, t.fqn());
            ps.setString(3, t.pkg());
            ps.setString(4, t.name());
            ps.setString(5, t.kind());
            ps.setString(6, t.filePath());
            ps.setInt(7, t.startLine());
            ps.setInt(8, t.endLine());
            ps.setString(9, js(t.annotations()));
            ps.setString(10, t.extendsFqn());
            ps.setString(11, js(t.implementsList()));
            ps.setString(12, t.layer());
        });
        Map<String, Long> ids = new java.util.HashMap<>();
        jdbc.query("SELECT id, fqn FROM java_types WHERE analysis_id = ?", rs -> {
            ids.put(rs.getString(2), rs.getLong(1));
        }, id);
        List<Object[]> rows = new ArrayList<>();
        for (Type t : out.types()) {
            for (Member m : t.members()) {
                rows.add(new Object[] {id, ids.get(t.fqn()), m.kind(), m.name(), m.signature(), m.typeName(),
                        m.visibility(), m.isStatic() ? 1 : 0, js(m.annotations()), m.startLine(), m.endLine(),
                        "FIELD".equals(m.kind()) ? null : m.complexity()});
            }
        }
        jdbc.batchUpdate("""
                INSERT INTO java_members(analysis_id, type_id, kind, name, signature, type_name, visibility, is_static,
                  annotations, start_line, end_line, complexity) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)""", rows, 1000,
                (ps, r) -> {
                    for (int i = 0; i < r.length; i++) {
                        ps.setObject(i + 1, r[i]);
                    }
                });
        jdbc.batchUpdate("INSERT INTO java_deps(analysis_id, from_fqn, to_fqn, kind) VALUES (?,?,?,?)", out.deps(), 1000,
                (ps, d) -> {
                    ps.setLong(1, id);
                    ps.setString(2, d.from());
                    ps.setString(3, d.to());
                    ps.setString(4, d.kind());
                });
        jdbc.batchUpdate("""
                INSERT INTO endpoints(analysis_id, http_method, path, controller_fqn, method_name, file_path, line)
                VALUES (?,?,?,?,?,?,?)""", out.endpoints(), 500, (ps, e) -> {
            ps.setLong(1, id);
            ps.setString(2, e.method());
            ps.setString(3, e.path());
            ps.setString(4, e.controller());
            ps.setString(5, e.handler());
            ps.setString(6, e.file());
            ps.setInt(7, e.line());
        });
        jdbc.batchUpdate("""
                INSERT INTO java_calls(analysis_id, caller_fqn, caller_method, callee_fqn, callee_method, file_path, line,
                  resolved) VALUES (?,?,?,?,?,?,?,?)""", out.calls(), 1000, (ps, c) -> {
            ps.setLong(1, id);
            ps.setString(2, c.callerFqn());
            ps.setString(3, c.callerMethod());
            ps.setString(4, c.calleeFqn());
            ps.setString(5, c.calleeMethod());
            ps.setString(6, c.file());
            ps.setInt(7, c.line());
            ps.setInt(8, c.resolved() ? 1 : 0);
        });
        jdbc.batchUpdate("INSERT INTO parse_errors(analysis_id, file_path, message) VALUES (?,?,?)", out.errors(), 500,
                (ps, e) -> {
                    ps.setLong(1, id);
                    ps.setString(2, e.file());
                    ps.setString(3, e.message());
                });
    }
}
