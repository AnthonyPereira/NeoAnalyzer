package com.neosoft.neoanalyzer.security;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.neosoft.neoanalyzer.common.SecretMasker;

/** Masquage renforcé : motifs de secrets du scanner en plus de {@link SecretMasker#maskInText}. */
final class Masking {

    static final int MAX_LINE = 5000;
    static final Pattern AWS = Pattern.compile("\\b(?:AKIA|ASIA)[0-9A-Z]{16}\\b");
    static final Pattern SK = Pattern.compile("\\bsk-[A-Za-z0-9_-]{16,}");
    static final Pattern GITHUB = Pattern.compile("\\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})");
    static final Pattern JWT = Pattern.compile("\\beyJ[A-Za-z0-9_-]{10,}\\.eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}");
    static final Pattern URL_CREDS = Pattern.compile("[a-zA-Z][a-zA-Z0-9+.-]*://[^\\s/:@'\"]+:([^\\s/@'\"]+)@");
    /** Groupe 1 : clé, 2 : séparateur, 3 : guillemet ouvrant éventuel, 4 : valeur. Préfixe et suffixe bornés (pas de backtracking quadratique). */
    static final Pattern KEY_VALUE = Pattern.compile(
            "(?i)(?<![\\w.\\-])([\\w.\\-]{0,80}?(?:password|passwd|pwd|secret|token|api[_-]?key|apikey|access[_-]?key|private[_-]?key|credentials?)[\\w.\\-]{0,80})[\"']?\\s*(:=|=|:)\\s*([\"']?)([^\\s\"',;]+)");
    /** Masquage seul (plus large que la détection) : key, auth, signature, bearer, credential. */
    private static final Pattern MASK_KV = Pattern.compile(
            "(?i)(?<![\\w.\\-])([\\w.\\-]{0,80}?(?:password|passwd|pwd|secret|token|key|auth|signature|bearer|credential)[\\w.\\-]{0,80})[\"']?\\s*(:=|=|:)\\s*([\"']?)([^\\s\"',;]+)");
    private static final Pattern AUTH_HEADER = Pattern.compile(
            "(?i)(authorization[\"']?\\s*[:=,]\\s*[\"']?(?:Bearer|Basic)\\s+)([^\\s\"',;]+)");
    private static final Pattern BEARER = Pattern.compile("(?i)(\\bBearer\\s+)([A-Za-z0-9._~+/=-]{8,})");

    private Masking() {
    }

    /** Masque tout ce qui ressemble à un secret dans le texte (ligne, extrait de code). Lignes tronquées à 5000 caractères. */
    static String maskAll(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String r = truncateLines(text);
        r = SecretMasker.maskInText(r);
        r = replaceGroup(r, AUTH_HEADER, 2);
        r = replaceGroup(r, BEARER, 2);
        r = replaceGroup(r, MASK_KV, 4);
        r = replaceGroup(r, URL_CREDS, 1);
        for (Pattern p : new Pattern[] {AWS, SK, GITHUB, JWT}) {
            r = replaceGroup(r, p, 0);
        }
        return r;
    }

    /** Masque en plus les valeurs explicitement détectées (avant toute troncature). */
    static String maskAll(String text, String... values) {
        String r = text;
        for (String v : values) {
            if (v != null && v.length() >= 4 && r != null) {
                r = r.replace(v, SecretMasker.mask(v));
            }
        }
        return maskAll(r);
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

    private static String replaceGroup(String text, Pattern p, int group) {
        Matcher m = p.matcher(text);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (m.find()) {
            String value = m.group(group);
            if (value.contains("*")) {
                continue;
            }
            sb.append(text, last, m.start(group)).append(SecretMasker.mask(value));
            last = m.end(group);
        }
        sb.append(text, last, text.length());
        return sb.toString();
    }
}
