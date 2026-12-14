package com.neosoft.neoanalyzer.security;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** E6-05 (partie configuration) : propriétés Spring dangereuses dans .properties / .yml / .yaml. */
final class ConfigRules {

    private static final Pattern YAML_LINE = Pattern.compile("^(\\s*)([\\w.\\-\\[\\]/\"']+)\\s*:(?:\\s+(.*))?$");

    private ConfigRules() {
    }

    static List<ScanFinding> scan(String path, List<String> lines) {
        List<ScanFinding> out = new ArrayList<>();
        boolean yaml = path.endsWith(".yml") || path.endsWith(".yaml");
        List<Integer> indents = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String trimmed = raw.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) {
                continue;
            }
            String key;
            String value;
            if (yaml) {
                Matcher m = YAML_LINE.matcher(raw);
                if (!m.matches()) {
                    continue;
                }
                int indent = m.group(1).length();
                while (!indents.isEmpty() && indents.get(indents.size() - 1) >= indent) {
                    indents.remove(indents.size() - 1);
                    keys.remove(keys.size() - 1);
                }
                indents.add(indent);
                keys.add(m.group(2).replace("\"", "").replace("'", ""));
                key = String.join(".", keys);
                value = m.group(3) == null ? "" : m.group(3);
            } else {
                int eq = trimmed.indexOf('=');
                int colon = trimmed.indexOf(':');
                int sep = eq < 0 ? colon : colon < 0 ? eq : Math.min(eq, colon);
                if (sep <= 0) {
                    continue;
                }
                key = trimmed.substring(0, sep).strip();
                value = trimmed.substring(sep + 1);
            }
            value = value.replaceAll("\\s+#.*$", "").strip().replaceAll("^[\"']|[\"']$", "");
            String k = key.toLowerCase(Locale.ROOT);
            int line = i + 1;
            String evidence = SecretRules.trim(Masking.maskFile(path, trimmed));
            if (k.endsWith("server.error.include-stacktrace") && value.equalsIgnoreCase("always")) {
                out.add(new ScanFinding("STACKTRACE_EXPOSED", "Stack traces renvoyées aux clients (include-stacktrace=always)",
                        "MEDIUM", path, line, evidence, "CWE-209"));
            } else if (k.equals("debug") && value.equalsIgnoreCase("true")) {
                out.add(new ScanFinding("DEBUG_ENABLED", "Mode debug activé dans la configuration", "MEDIUM", path, line,
                        evidence, "CWE-489"));
            } else if ((k.endsWith("jpa.show-sql") || k.endsWith("jpa.show_sql")) && value.equalsIgnoreCase("true")) {
                out.add(new ScanFinding("SHOW_SQL", "Requêtes SQL journalisées (show-sql=true)", "LOW", path, line,
                        evidence, "CWE-532"));
            } else if (k.endsWith("management.endpoints.web.exposure.include") && value.contains("*")) {
                out.add(new ScanFinding("ACTUATOR_EXPOSED", "Tous les endpoints Actuator exposés (include=*)", "MEDIUM",
                        path, line, evidence, "CWE-200"));
            }
        }
        return out;
    }
}
