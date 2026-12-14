package com.neosoft.poc.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Mise à jour du fichier .env (format properties) : remplace les lignes des clés données,
 * conserve commentaires et autres lignes, ajoute les clés absentes. Écriture atomique en UTF-8.
 */
@Component
public class EnvFile {

    private final Path file;

    public EnvFile(@Value("${POC_ENV_FILE:../.env}") String path) {
        this.file = Path.of(path);
    }

    /** Remplace (ou ajoute) chaque clé ; refuse tout saut de ligne dans une valeur. */
    public void update(Map<String, String> values) {
        for (Map.Entry<String, String> e : values.entrySet()) {
            String value = e.getValue() == null ? "" : e.getValue();
            if (value.contains("\r") || value.contains("\n")) {
                throw new IllegalArgumentException("Valeur interdite pour " + e.getKey()
                        + " : les sauts de ligne ne sont pas autorisés.");
            }
        }
        try {
            List<String> lines = Files.exists(file)
                    ? new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8))
                    : new ArrayList<>();
            Map<String, String> remaining = new LinkedHashMap<>(values);
            for (int i = 0; i < lines.size(); i++) {
                String trimmed = lines.get(i).stripLeading();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                String key = keyOf(trimmed);
                if (key != null && remaining.containsKey(key)) {
                    lines.set(i, key + "=" + escape(remaining.remove(key)));
                }
            }
            for (Map.Entry<String, String> e : remaining.entrySet()) {
                lines.add(e.getKey() + "=" + escape(e.getValue()));
            }
            writeAtomically(lines);
        } catch (IOException e) {
            throw new IllegalStateException("Mise à jour du fichier .env impossible : " + e.getClass().getSimpleName(),
                    e);
        }
    }

    /** Clé de la ligne « CLE=... », ou null. */
    private static String keyOf(String line) {
        int eq = line.indexOf('=');
        if (eq <= 0) {
            return null;
        }
        String key = line.substring(0, eq).trim();
        if (key.isEmpty() || key.contains(" ")) {
            return null;
        }
        return key;
    }

    /** Le fichier est relu comme un fichier .properties : les antislashs sont doublés. */
    private static String escape(String value) {
        return value.replace("\\", "\\\\");
    }

    private void writeAtomically(List<String> lines) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            sb.append(line).append('\n');
        }
        Path tmp = parent == null ? Files.createTempFile("env-", ".tmp")
                : Files.createTempFile(parent, file.getFileName().toString(), ".tmp");
        try {
            Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
