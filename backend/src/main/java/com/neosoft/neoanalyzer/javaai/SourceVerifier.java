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
    /** Nom simple de fichier (sans chemin ni extension) → chemin unique ; le nom est absent si ambigu. */
    private final Map<String, String> fileBySimpleName = new HashMap<>();

    public SourceVerifier(JdbcTemplate jdbc, long analysisId) {
        jdbc.query("SELECT path, lines FROM files WHERE analysis_id = ?", rs -> {
            fileLines.put(rs.getString(1), rs.getObject(2) == null ? null : rs.getInt(2));
        }, analysisId);
        for (String path : fileLines.keySet()) {
            String simple = extractSimpleFileName(path);
            if (simple.endsWith(".java")) {
                simple = simple.substring(0, simple.length() - 5);
            }
            if (fileBySimpleName.containsKey(simple)) {
                fileBySimpleName.put(simple, null);
            } else {
                fileBySimpleName.put(simple, path);
            }
        }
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
        Integer line = ref.line();
        if (fileLines.containsKey(p)) {
            file = p;
        } else {
            String base = extractSimpleFileName(p);
            if (base.endsWith(".java")) {
                base = base.substring(0, base.length() - 5);
            }
            if (fileBySimpleName.containsKey(base)) {
                // Repli par nom simple de fichier : uniquement s'il est unique dans le dépôt, et sans numéro de ligne.
                String byName = fileBySimpleName.get(base);
                if (byName == null) {
                    // Nom simple ambigu : la source est rejetée, sans repli sur java_types.
                    return Optional.empty();
                }
                file = byName;
                line = null;
            } else {
                file = typeToFile.get(base);
                if (file == null && !p.contains("/")) {
                    file = typeToFile.get(p);
                }
            }
        }
        if (file == null) {
            return Optional.empty();
        }
        Integer max = fileLines.get(file);
        if (line != null && (line < 1 || (max != null && line > max))) {
            line = null;
        }
        return Optional.of(new SourceRef(file, line));
    }

    private static String extractSimpleFileName(String path) {
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    public List<SourceRef> verifyAll(List<SourceRef> refs) {
        if (refs == null) {
            return List.of();
        }
        return refs.stream().map(this::verify).flatMap(Optional::stream).distinct().toList();
    }
}
