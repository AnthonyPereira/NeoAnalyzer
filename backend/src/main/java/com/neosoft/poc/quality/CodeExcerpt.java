package com.neosoft.poc.quality;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.neosoft.poc.common.SecretMasker;

/** Extrait de code lu dans le clone local : secrets masqués, taille bornée, lecture seule. */
final class CodeExcerpt {

    private CodeExcerpt() {
    }

    /** Lignes [start-margin, end+margin] tronquées à maxChars ; chaîne vide si illisible. */
    static String read(String repoDir, String filePath, Integer start, Integer end, int maxChars, int margin) {
        if (repoDir == null || filePath == null || maxChars <= 0) {
            return "";
        }
        try {
            Path root = Path.of(repoDir).toAbsolutePath().normalize();
            Path file = root.resolve(filePath).normalize();
            if (!file.startsWith(root) || !Files.isRegularFile(file)) {
                return "";
            }
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            int s = Math.max(1, (start == null ? 1 : start) - margin);
            int e = Math.min(lines.size(), (end == null ? s : end) + margin);
            StringBuilder sb = new StringBuilder();
            for (int i = s; i <= e; i++) {
                String l = SecretMasker.maskInText(lines.get(i - 1));
                if (sb.length() + l.length() + 1 > maxChars) {
                    sb.append("[tronqué]\n");
                    break;
                }
                sb.append(l).append('\n');
            }
            return sb.toString();
        } catch (IOException | RuntimeException ex) {
            return "";
        }
    }
}
