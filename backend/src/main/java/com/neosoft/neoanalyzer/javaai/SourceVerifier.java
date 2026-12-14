package com.neosoft.neoanalyzer.javaai;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;

import com.neosoft.neoanalyzer.javaai.ArchitectureSummary.SourceRef;

/**
 * Vérifie les sources citées par l'IA : le fichier doit exister dans la table files de l'analyse ; sinon on tente
 * une correspondance par nom de type (fqn ou nom simple) vers le fichier de java_types ; sinon la source est retirée.
 */
public class SourceVerifier {

    private final Map<String, Integer> fileLines = new HashMap<>();
    private final Map<String, String> typeToFile = new HashMap<>();

    public SourceVerifier(JdbcTemplate jdbc, long analysisId) {
        jdbc.query("SELECT path, lines FROM files WHERE analysis_id = ?", rs -> {
            fileLines.put(rs.getString(1), rs.getObject(2) == null ? null : rs.getInt(2));
        }, analysisId);
        jdbc.query("SELECT fqn, name, file_path FROM java_types WHERE analysis_id = ? ORDER BY fqn", rs -> {
            typeToFile.putIfAbsent(rs.getString(1), rs.getString(3));
            typeToFile.putIfAbsent(rs.getString(2), rs.getString(3));
        }, analysisId);
    }

    public Optional<SourceRef> verify(SourceRef ref) {
        if (ref == null || ref.filePath() == null || ref.filePath().isBlank()) {
            return Optional.empty();
        }
        String p = ref.filePath().trim().replace('\\', '/');
        while (p.startsWith("./")) {
            p = p.substring(2);
        }
        String file = null;
        if (fileLines.containsKey(p)) {
            file = p;
        } else {
            String key = p.endsWith(".java") ? p.substring(p.lastIndexOf('/') + 1, p.length() - 5) : p;
            file = typeToFile.get(key);
            if (file == null && !p.contains("/")) {
                file = typeToFile.get(p);
            }
        }
        if (file == null) {
            return Optional.empty();
        }
        Integer line = ref.line();
        Integer max = fileLines.get(file);
        if (line != null && (line < 1 || (max != null && line > max))) {
            line = null;
        }
        return Optional.of(new SourceRef(file, line));
    }

    public List<SourceRef> verifyAll(List<SourceRef> refs) {
        if (refs == null) {
            return List.of();
        }
        return refs.stream().map(this::verify).flatMap(Optional::stream).distinct().toList();
    }
}
