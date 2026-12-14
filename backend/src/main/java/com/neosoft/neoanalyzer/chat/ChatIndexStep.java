package com.neosoft.neoanalyzer.chat;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.neosoft.neoanalyzer.security.SecretMasker;
import com.neosoft.neoanalyzer.llm.LlmCallContext;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import com.neosoft.neoanalyzer.pipeline.AnalysisStep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** E7-01 : indexation du code, des fiches et des constats pour le chat (plein texte FTS5, embeddings si disponibles). */
@Component
public class ChatIndexStep implements AnalysisStep {

    private static final Logger log = LoggerFactory.getLogger(ChatIndexStep.class);
    static final int MAX_METHOD_CHARS = 1500;
    static final int BLOCK_LINES = 60;
    private static final long MAX_FILE_BYTES = 400_000;
    private static final int MAX_EMBEDDED = 800;
    private static final Set<String> TEXT_EXT = Set.of("ts", "html", "properties", "yml", "yaml", "sql", "md", "xml", "gradle",
            "js", "scss", "css", "sh", "toml", "txt", "conf", "env", "kt", "py", "cs", "php", "c", "cpp", "h");

    /** Un passage indexé. */
    record Chunk(String kind, String label, String filePath, Integer start, Integer end, String content) {
    }

    private record TypeRow(long id, String fqn, String name, String kind, String file, int start, int end, String annotations) {
    }

    private record MemberRow(long typeId, String kind, String name, String signature, String annotations, int start, int end) {
    }

    private final JdbcTemplate jdbc;
    private final LlmClient llm;
    private final JsonMapper mapper;
    private final TransactionTemplate tx;

    public ChatIndexStep(JdbcTemplate jdbc, LlmClient llm, JsonMapper mapper, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.llm = llm;
        this.mapper = mapper;
        this.tx = tx;
    }

    @Override
    public String name() {
        return "Indexation pour le chat";
    }

    @Override
    public int order() {
        return 900;
    }

    @Override
    public void run(AnalysisContext ctx) {
        try {
            List<Chunk> chunks = new ArrayList<>();
            javaChunks(ctx, chunks);
            fileChunks(ctx, chunks);
            ficheChunk(ctx, chunks);
            findingChunks(ctx, chunks);
            long id = ctx.analysisId();
            tx.executeWithoutResult(s -> store(id, chunks));
            log.info("Analyse {} : {} passages indexés pour le chat", id, chunks.size());
            embedAll(id);
        } catch (Exception e) {
            log.warn("Indexation pour le chat incomplète (analyse {}) : {}", ctx.analysisId(), e.getMessage());
        }
    }

    // ---------------------------------------------------------------- écriture

    void store(long analysisId, List<Chunk> chunks) {
        jdbc.update("DELETE FROM chat_fts WHERE analysis_id = ?", analysisId);
        jdbc.update("DELETE FROM chat_embeddings WHERE chunk_id IN (SELECT id FROM chat_chunks WHERE analysis_id = ?)", analysisId);
        jdbc.update("DELETE FROM chat_chunks WHERE analysis_id = ?", analysisId);
        jdbc.batchUpdate("INSERT INTO chat_chunks(analysis_id, kind, label, file_path, start_line, end_line, content) VALUES (?,?,?,?,?,?,?)",
                chunks, 500, (ps, c) -> {
                    ps.setLong(1, analysisId);
                    ps.setString(2, c.kind());
                    ps.setString(3, c.label());
                    ps.setString(4, c.filePath());
                    ps.setObject(5, c.start());
                    ps.setObject(6, c.end());
                    ps.setString(7, c.content());
                });
        List<Object[]> rows = jdbc.query("SELECT id, label, content FROM chat_chunks WHERE analysis_id = ?",
                (rs, i) -> new Object[] {rs.getLong(1), rs.getString(2), rs.getString(3)}, analysisId);
        jdbc.batchUpdate("INSERT INTO chat_fts(content, label, chunk_id, analysis_id) VALUES (?,?,?,?)", rows, 500, (ps, r) -> {
            ps.setString(1, ChatText.augment((String) r[2]));
            ps.setString(2, r[1] == null ? "" : ChatText.augment((String) r[1]));
            ps.setLong(3, (Long) r[0]);
            ps.setLong(4, analysisId);
        });
    }

    private void embedAll(long analysisId) {
        if (!llm.embeddingsAvailable()) {
            return;
        }
        try {
            List<Object[]> rows = pickForEmbedding(jdbc.query("SELECT id, content, kind, file_path FROM chat_chunks WHERE analysis_id = ? ORDER BY id",
                    (rs, i) -> new Object[] {rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)}, analysisId));
            LlmCallContext cc = new LlmCallContext(analysisId, "chat-index");
            int failures = 0;
            List<Object[]> batch = new ArrayList<>();
            for (Object[] r : rows) {
                try {
                    String text = (String) r[1];
                    float[] v = llm.embed(text.length() > 2000 ? text.substring(0, 2000) : text, cc);
                    batch.add(new Object[] {r[0], toBytes(v)});
                    failures = 0;
                } catch (Exception e) {
                    if (++failures >= 5) {
                        break;
                    }
                }
                if (batch.size() >= 100) {
                    flush(batch);
                }
            }
            flush(batch);
        } catch (Exception e) {
            log.warn("Embeddings du chat ignorés : {}", e.getMessage());
        }
    }

    /** Plafond de MAX_EMBEDDED : fiches et constats d'abord, puis un chunk non-Java sur trois (mélange). */
    static List<Object[]> pickForEmbedding(List<Object[]> all) {
        List<Object[]> first = new ArrayList<>();
        List<Object[]> java = new ArrayList<>();
        List<Object[]> other = new ArrayList<>();
        for (Object[] r : all) {
            String file = (String) r[3];
            if (!"CODE".equals(r[2])) {
                first.add(r);
            } else if (file != null && file.endsWith(".java")) {
                java.add(r);
            } else {
                other.add(r);
            }
        }
        List<Object[]> out = new ArrayList<>(first.subList(0, Math.min(first.size(), MAX_EMBEDDED)));
        int ji = 0, oi = 0, n = 0;
        while (out.size() < MAX_EMBEDDED && (ji < java.size() || oi < other.size())) {
            boolean takeOther = (n++ % 3 == 2 && oi < other.size()) || ji >= java.size();
            out.add(takeOther ? other.get(oi++) : java.get(ji++));
        }
        return out;
    }

    private void flush(List<Object[]> batch) {
        if (batch.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("INSERT OR REPLACE INTO chat_embeddings(chunk_id, vector) VALUES (?,?)", batch, 100, (ps, r) -> {
            ps.setLong(1, (Long) r[0]);
            ps.setBytes(2, (byte[]) r[1]);
        });
        batch.clear();
    }

    static byte[] toBytes(float[] v) {
        ByteBuffer b = ByteBuffer.allocate(v.length * 4);
        for (float f : v) {
            b.putFloat(f);
        }
        return b.array();
    }

    static float[] toFloats(byte[] b) {
        ByteBuffer bb = ByteBuffer.wrap(b);
        float[] v = new float[b.length / 4];
        for (int i = 0; i < v.length; i++) {
            v[i] = bb.getFloat();
        }
        return v;
    }

    // ---------------------------------------------------------------- Java

    private void javaChunks(AnalysisContext ctx, List<Chunk> out) {
        long id = ctx.analysisId();
        List<TypeRow> types = jdbc.query("""
                SELECT id, fqn, name, kind, file_path, COALESCE(start_line,1), COALESCE(end_line,1), annotations
                FROM java_types WHERE analysis_id = ? ORDER BY file_path, start_line""",
                (rs, i) -> new TypeRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getInt(6), rs.getInt(7), rs.getString(8)), id);
        Map<Long, List<MemberRow>> members = new HashMap<>();
        jdbc.query("""
                SELECT type_id, kind, name, signature, annotations, COALESCE(start_line,0), COALESCE(end_line,0)
                FROM java_members WHERE analysis_id = ? ORDER BY id""", rs -> {
            members.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new MemberRow(rs.getLong(1), rs.getString(2),
                    rs.getString(3), rs.getString(4), rs.getString(5), rs.getInt(6), rs.getInt(7)));
        }, id);
        String cachedPath = null;
        List<String> cached = List.of();
        for (TypeRow t : types) {
            if (!t.file().equals(cachedPath)) {
                cachedPath = t.file();
                cached = readLines(ctx.repoDir(), t.file());
            }
            List<MemberRow> ms = members.getOrDefault(t.id(), List.of());
            StringBuilder sig = new StringBuilder(t.kind()).append(' ').append(t.fqn());
            if (t.annotations() != null && !t.annotations().isBlank() && !"[]".equals(t.annotations())) {
                sig.append("\nannotations : ").append(t.annotations());
            }
            for (MemberRow m : ms) {
                if ("FIELD".equals(m.kind())) {
                    sig.append("\nchamp ").append(m.signature() != null ? m.signature() : m.name());
                }
            }
            out.add(new Chunk("CODE", t.fqn(), t.file(), t.start(), t.end(), mask(t.file(), truncate(sig.toString(), 2500))));
            for (MemberRow m : ms) {
                if (!"METHOD".equals(m.kind()) && !"CONSTRUCTOR".equals(m.kind())) {
                    continue;
                }
                StringBuilder body = new StringBuilder(t.fqn()).append('#').append(m.name()).append('\n');
                if (!cached.isEmpty() && m.start() > 0) {
                    int from = Math.max(1, m.start());
                    int to = Math.min(cached.size(), Math.max(from, m.end()));
                    for (int i = from; i <= to && body.length() < MAX_METHOD_CHARS + 200; i++) {
                        body.append(cached.get(i - 1)).append('\n');
                    }
                } else if (m.signature() != null) {
                    body.append(m.signature());
                }
                out.add(new Chunk("CODE", t.fqn() + "#" + m.name(), t.file(), m.start() > 0 ? m.start() : t.start(),
                        m.end() > 0 ? m.end() : t.end(), mask(t.file(), truncate(body.toString(), MAX_METHOD_CHARS))));
            }
        }
    }

    // ---------------------------------------------------------------- autres fichiers texte

    private void fileChunks(AnalysisContext ctx, List<Chunk> out) {
        for (String path : ctx.files()) {
            String lower = path.toLowerCase(Locale.ROOT);
            String fileName = lower.substring(lower.lastIndexOf('/') + 1);
            int dot = fileName.lastIndexOf('.');
            String ext = dot < 0 ? "" : fileName.substring(dot + 1);
            boolean dockerfile = fileName.startsWith("dockerfile");
            if (lower.endsWith(".java") || (!dockerfile && !TEXT_EXT.contains(ext)) || fileName.endsWith(".min.js")
                    || fileName.contains("lock")) {
                continue;
            }
            Path p = ctx.repoDir().resolve(path);
            try {
                if (!Files.isRegularFile(p) || Files.size(p) > MAX_FILE_BYTES) {
                    continue;
                }
            } catch (Exception e) {
                continue;
            }
            List<String> lines = readLines(ctx.repoDir(), path);
            for (int from = 0; from < lines.size(); from += BLOCK_LINES) {
                int to = Math.min(lines.size(), from + BLOCK_LINES);
                String text = String.join("\n", lines.subList(from, to));
                if (text.isBlank()) {
                    continue;
                }
                out.add(new Chunk("CODE", path, path, from + 1, to, mask(path, text)));
            }
        }
    }

    private List<String> readLines(Path dir, String rel) {
        // le texte complet est masqué avant tout découpage (un secret ne peut pas être coupé entre deux blocs)
        try {
            return mask(rel, Files.readString(dir.resolve(rel), StandardCharsets.UTF_8)).lines().toList();
        } catch (Exception e) {
            try {
                return mask(rel, Files.readString(dir.resolve(rel), StandardCharsets.ISO_8859_1)).lines().toList();
            } catch (Exception e2) {
                return List.of();
            }
        }
    }

    // ---------------------------------------------------------------- fiche et constats

    private void ficheChunk(AnalysisContext ctx, List<Chunk> out) {
        long id = ctx.analysisId();
        StringBuilder sb = new StringBuilder("Fiche du dépôt ").append(ctx.repoName()).append('\n');
        List<String> prof = jdbc.queryForList("SELECT json FROM ai_results WHERE analysis_id = ? AND kind = 'REPO_PROFILE' LIMIT 1",
                String.class, id);
        if (!prof.isEmpty()) {
            try {
                JsonNode n = mapper.readTree(prof.get(0));
                sb.append("Domaine (déduit par l'IA) : ").append(n.path("domain").asString("")).append('\n');
                sb.append("Résumé (déduit par l'IA) : ").append(n.path("summary").asString("")).append('\n');
                String detailed = n.path("detailedSummary").asString("");
                if (!detailed.isBlank() && !com.neosoft.neoanalyzer.inventory.RepoProfile.isUndetermined(detailed)) {
                    sb.append("Résumé détaillé (déduit par l'IA) : ").append(detailed).append('\n');
                }
                List<String> kf = new ArrayList<>();
                n.path("keyFeatures").forEach(k -> kf.add(k.asString("")));
                if (!kf.isEmpty()) {
                    sb.append("Fonctionnalités : ").append(String.join(", ", kf)).append('\n');
                }
            } catch (Exception ignored) {
                // profil illisible : fiche sans profil
            }
        }
        List<String> stack = jdbc.query("SELECT kind, name, version FROM repo_stack WHERE analysis_id = ? AND kind <> 'CICD' ORDER BY id",
                (rs, i) -> rs.getString(1) + " " + rs.getString(2) + (rs.getString(3) == null ? "" : " " + rs.getString(3)), id);
        if (!stack.isEmpty()) {
            sb.append("Stack : ").append(String.join(", ", stack)).append('\n');
        }
        List<String> deps = jdbc.query("SELECT name, version FROM dependencies WHERE analysis_id = ? AND direct = 1 ORDER BY id LIMIT 40",
                (rs, i) -> rs.getString(1) + (rs.getString(2) == null ? "" : " " + rs.getString(2)), id);
        if (!deps.isEmpty()) {
            sb.append("Dépendances principales : ").append(String.join(", ", deps)).append('\n');
        }
        List<String> eps = jdbc.query("SELECT http_method, path FROM endpoints WHERE analysis_id = ? ORDER BY id LIMIT 60",
                (rs, i) -> rs.getString(1) + " " + rs.getString(2), id);
        if (!eps.isEmpty()) {
            sb.append("Endpoints : ").append(String.join(", ", eps)).append('\n');
        }
        out.add(new Chunk("FICHE", ctx.repoName(), null, null, null, mask(sb.toString())));
    }

    private void findingChunks(AnalysisContext ctx, List<Chunk> out) {
        jdbc.query("""
                SELECT title, rule, severity, file_path, start_line, end_line, ai_explanation, category
                FROM findings WHERE analysis_id = ? ORDER BY id""", rs -> {
            String file = rs.getString(4);
            Integer line = (Integer) rs.getObject(5);
            StringBuilder sb = new StringBuilder(rs.getString(1)).append("\nCatégorie : ").append(rs.getString(8))
                    .append("\nRègle : ").append(rs.getString(2)).append("\nSévérité : ").append(rs.getString(3));
            if (file != null) {
                sb.append("\nEmplacement : ").append(file).append(line == null ? "" : ":" + line);
            }
            if (rs.getString(7) != null) {
                sb.append("\nExplication (IA) : ").append(rs.getString(7));
            }
            out.add(new Chunk("FINDING", rs.getString(1), file, line, (Integer) rs.getObject(6), mask(sb.toString())));
        }, ctx.analysisId());
    }

    private static String mask(String s) {
        return SecretMasker.maskInText(s);
    }

    private static String mask(String path, String s) {
        return SecretMasker.maskInText(s, path);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
