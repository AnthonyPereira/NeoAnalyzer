package com.neosoft.neoanalyzer.security;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.neosoft.neoanalyzer.security.SecretMasker;

/** E6-01 : détection de secrets codés en dur. Jamais de valeur en clair dans les constats. */
final class SecretRules {

    private static final Pattern PRIVATE_KEY = Pattern.compile("-----BEGIN (?:[A-Z]+ )?PRIVATE KEY(?: BLOCK)?-----");
    private static final Pattern ENTROPY_CANDIDATE = Pattern.compile("[\"'=:]\\s*([A-Za-z0-9+/_\\-]{20,}={0,2})(?=[\"'\\s,;]|$)");
    private static final Pattern WORD_RUN = Pattern.compile(".*[A-Za-z][a-z]{5,}.*");
    private static final Pattern SUSPECT_CONTEXT = Pattern
            .compile("(?i)key|secret|token|passw|pwd|auth|credential|signature|bearer");
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "(?i)^(change[-_]?me.*|x{3,}.*|\\*+|\\.{3,}|your[-_].*|<.*>|todo|null|none|nil|true|false|dummy|example.*|placeholder|password|secret|token|undefined|string|empty)$");
    private static final Pattern BAD_KEY_SUFFIX = Pattern.compile(
            "(?i)(?:expir\\w*|validity|ttl|uri|url|header|type|prefix|name|length|endpoint|path|enabled|timeout|duration|claim|field|param\\w*|attribute|location|file|id|encoder|strength|policy|pattern|regex|min\\w*|max\\w*|required|mask|class|provider|algorithm|alg|issuer|audience)");
    private static final Pattern WORD_BOUNDARY = Pattern
            .compile("[.\\-_]+|(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])");
    private static final Pattern ALPHA_ONLY = Pattern.compile("[A-Za-z]+");

    private SecretRules() {
    }

    /** @param code true pour du code source/JSON (valeur littérale entre guillemets exigée) */
    static List<ScanFinding> scanLine(String path, int lineNo, String line, boolean testFile, boolean code) {
        String lowerPath = path.toLowerCase(Locale.ROOT);
        boolean kvAllowed = !lowerPath.matches(".*(\\.md|\\.sql|\\.cmd|\\.ps1|\\.bat|\\.txt|\\.adoc)$") && !lowerPath.matches("(.*/)?mvnw(\\.cmd)?$");
        boolean colonAllowed = lowerPath.matches(".*\\.(ts|tsx|js|jsx|json|py|yml|yaml|properties|conf|toml|ini|env)$")
                || lowerPath.endsWith("/.env") || lowerPath.equals(".env");
        List<ScanFinding> out = new ArrayList<>();
        boolean longLine = line.length() > Masking.MAX_LINE;
        Set<String> seen = new HashSet<>();
        String sevHigh = testFile ? "MEDIUM" : "HIGH";
        String sevCrit = testFile ? "MEDIUM" : "CRITICAL";

        if (PRIVATE_KEY.matcher(line).find()) {
            out.add(new ScanFinding("SECRET_PRIVATE_KEY", "Clé privée en clair dans le dépôt", sevCrit, path, lineNo,
                    trim(Masking.maskFile(path, line)), "CWE-321"));
        }
        find(out, seen, SecretMasker.AWS, 0, "SECRET_AWS_KEY", "Clé d'accès AWS en dur", sevCrit, "CWE-798", path, lineNo, line);
        find(out, seen, SecretMasker.SK, 0, "SECRET_API_KEY", "Clé d'API (sk-…) en dur", sevHigh, "CWE-798", path, lineNo, line);
        find(out, seen, SecretMasker.GITHUB, 0, "SECRET_GITHUB_TOKEN", "Jeton GitHub en dur", sevHigh, "CWE-798", path, lineNo,
                line);
        find(out, seen, SecretMasker.GITLAB, 0, "SECRET_GITLAB_TOKEN", "Jeton GitLab en dur", sevHigh, "CWE-798", path, lineNo,
                line);
        find(out, seen, SecretMasker.JWT, 0, "SECRET_JWT", "Jeton JWT en dur", sevHigh, "CWE-798", path, lineNo, line);
        if (longLine) {
            return out; // lignes très longues (minifiées) : seuls les motifs fixes ci-dessus sont cherchés
        }
        Matcher um = SecretMasker.URL_CREDS.matcher(line);
        while (um.find()) {
            String pwd = um.group(1);
            if (!isPlaceholder(pwd) && seen.add(pwd)) {
                out.add(new ScanFinding("SECRET_URL_CREDENTIALS", "URL contenant des identifiants", sevHigh, path, lineNo,
                        trim(Masking.maskValues(path, line, pwd)), "CWE-798"));
            }
        }

        Matcher kv = SecretMasker.KEY_VALUE.matcher(line);
        while (kv.find()) {
            String key = kv.group(1);
            String sep = kv.group(2);
            String quote = kv.group(3) == null ? "" : kv.group(3);
            String value = line.substring(kv.end(), SecretMasker.findValueEnd(line, kv, path));
            if (seen.contains(value) || SecretMasker.isMasked(value) || isPlaceholder(value) || value.length() < 4
                    || (code && SecretMasker.isExpression(value))) {
                continue;
            }
            if (code && quote.isEmpty()) {
                continue;
            }
            if (!kvAllowed || (sep.equals(":") && !colonAllowed) || insidePlaceholder(line, kv.start())) {
                continue;
            }
            if (BAD_KEY_SUFFIX.matcher(findLastWord(key)).matches()) {
                continue;
            }
            if (value.equalsIgnoreCase(key) || (code && ALPHA_ONLY.matcher(value).matches() && value.length() <= 20)) {
                continue;
            }
            boolean passwordKey = key.toLowerCase(Locale.ROOT).matches(".*(password|passwd|pwd).*");
            if (!code && (value.matches("(?i)([a-z_.\\-]+\\(.*|\\$.*|%.*|@.*)")
                    || (lowerPath.matches(".*\\.ya?ml$") && value.matches("[!&*].*"))
                    || (!passwordKey && value.matches("\\d+")))) {
                continue;
            }
            if (code && value.matches(".*[(){}\\[\\]].*|.*\\$\\{.*")) {
                continue;
            }
            if (seen.add(value)) {
                out.add(new ScanFinding("SECRET_HARDCODED", "Secret codé en dur (" + key + ")", sevHigh, path, lineNo,
                        trim(Masking.maskValues(path, line, value)), "CWE-798"));
            }
        }

        if (out.isEmpty() && kvAllowed && SUSPECT_CONTEXT.matcher(line).find()) {
            Matcher em = ENTROPY_CANDIDATE.matcher(line);
            while (em.find()) {
                String cand = em.group(1);
                if (cand.length() < 20 || isPlaceholder(cand) || WORD_RUN.matcher(cand).matches() || !cand.matches(".*\\d.*") || !cand.matches(".*[A-Za-z].*")
                        || cand.chars().filter(c -> c == '/').count() > 2 || cand.startsWith("sha")
                        || line.toLowerCase(Locale.ROOT).matches(".*(integrity|checksum|hash|sha\\d+-).*")
                        || entropy(cand) < 3.5) {
                    continue;
                }
                out.add(new ScanFinding("SECRET_HIGH_ENTROPY", "Chaîne à forte entropie en contexte sensible", sevHigh,
                        path, lineNo, trim(Masking.maskValues(path, line, cand)), "CWE-798"));
                break;
            }
        }
        return out;
    }

    private static void find(List<ScanFinding> out, Set<String> seen, Pattern p, int group, String rule, String title,
                             String sev, String cwe, String path, int lineNo, String line) {
        Matcher m = p.matcher(line);
        while (m.find()) {
            String v = m.group(group);
            if (seen.add(v)) {
                out.add(new ScanFinding(rule, title, sev, path, lineNo, trim(Masking.maskValues(path, line, v)), cwe));
            }
        }
    }

    /** Dernier mot d'une clé découpée sur . - _ et camelCase. */
    private static String findLastWord(String key) {
        String[] words = WORD_BOUNDARY.split(key);
        return words.length == 0 ? key : words[words.length - 1];
    }

    /** Vrai si la position est à l'intérieur d'un ${...} (substitution shell ou Spring). */
    private static boolean insidePlaceholder(String line, int pos) {
        return line.lastIndexOf("${", pos) > line.lastIndexOf('}', pos) && line.lastIndexOf("${", pos) >= 0;
    }

    static boolean isPlaceholder(String v) {
        return v == null || v.isBlank() || v.contains("${") || v.startsWith("$") || v.startsWith("{{")
                || PLACEHOLDER.matcher(v).matches() || v.startsWith("<");
    }

    static double entropy(String s) {
        int[] freq = new int[256];
        for (char c : s.toCharArray()) {
            freq[c & 0xFF]++;
        }
        double h = 0;
        for (int f : freq) {
            if (f > 0) {
                double p = (double) f / s.length();
                h -= p * Math.log(p) / Math.log(2);
            }
        }
        return h;
    }

    static String trim(String line) {
        String t = line.strip();
        return t.length() > 300 ? t.substring(0, 300) + "…" : t;
    }
}
