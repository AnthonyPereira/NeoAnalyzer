package com.neosoft.neoanalyzer.chat;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Utilitaires de texte : normalisation, découpage camelCase. */
final class ChatText {

    private static final Pattern CAMEL = Pattern.compile("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])|_");
    private static final Pattern IDENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{3,}");

    private ChatText() {
    }

    static String normalize(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replace('’', '\'');
    }

    /** Parties minuscules d'un identifiant camelCase / snake_case ; vide si l'identifiant n'est pas composé. */
    static List<String> splitIdentifier(String id) {
        String[] parts = CAMEL.split(id);
        if (parts.length < 2) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String p : parts) {
            if (!p.isBlank()) {
                out.add(p.toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    /** Texte complété des mots issus du découpage des identifiants (pour l'index plein texte uniquement). */
    static String augment(String content) {
        Set<String> words = new LinkedHashSet<>();
        var m = IDENT.matcher(content);
        while (m.find() && words.size() < 400) {
            words.addAll(splitIdentifier(m.group()));
        }
        return words.isEmpty() ? content : content + "\n" + String.join(" ", words);
    }
}
