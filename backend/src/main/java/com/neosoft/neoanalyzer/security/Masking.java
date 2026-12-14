package com.neosoft.neoanalyzer.security;

import com.neosoft.neoanalyzer.security.SecretMasker;

/** Masquage des preuves du scanner : lignes bornées puis motifs élargis de {@link SecretMasker}. */
final class Masking {

    static final int MAX_LINE = 5000;

    private Masking() {
    }

    /** Masque tout ce qui ressemble à un secret dans un texte libre. Lignes tronquées à 5000 caractères. */
    static String maskAll(String text) {
        return maskFile(null, text);
    }

    /** Comme {@link #maskAll} pour un extrait du fichier indiqué (le code n'est pas abîmé). */
    static String maskFile(String path, String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        return SecretMasker.maskBroadly(truncateLines(text), path);
    }

    /** Masque en plus les valeurs explicitement détectées (avant toute troncature). */
    static String maskValues(String path, String text, String... values) {
        String r = text;
        for (String v : values) {
            if (v != null && v.length() >= 4 && r != null) {
                r = r.replace(v, SecretMasker.mask(v));
            }
        }
        return maskFile(path, r);
    }

    static String truncateLines(String text) {
        if (text.length() <= MAX_LINE) {
            return text;
        }
        StringBuilder sb = new StringBuilder();
        for (String l : text.split("\n", -1)) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(l.length() > MAX_LINE ? l.substring(0, MAX_LINE) + "…" : l);
        }
        return sb.toString();
    }
}
