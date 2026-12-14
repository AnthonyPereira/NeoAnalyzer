package com.neosoft.neoanalyzer.quality;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.neosoft.neoanalyzer.security.SecretMasker;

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
            Path root = Path.of(repoDir).toRealPath();
            Path candidate = root.resolve(filePath).normalize();
            if (!candidate.startsWith(root) || !Files.isRegularFile(candidate)) {
                return "";
            }
            Path file = candidate.toRealPath();
            if (!file.startsWith(root)) {
                return ""; // lien symbolique sortant du dépôt
            }
            // masquage du texte complet avant découpage en lignes
            String text = SecretMasker.maskInText(Files.readString(file, StandardCharsets.UTF_8), filePath);
            String[] lines = text.split("\r?\n", -1);
            int s = Math.max(1, (start == null ? 1 : start) - margin);
            int e = Math.min(lines.length, (end == null ? s : end) + margin);
            StringBuilder sb = new StringBuilder();
            for (int i = s; i <= e; i++) {
                String l = lines[i - 1];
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
