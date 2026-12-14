package com.neosoft.neoanalyzer.security;

import java.util.HashMap;
import java.util.Map;

/** Calcul du score de base CVSS v3.x à partir d'un vecteur. Renvoie null si le vecteur n'est pas du v3. */
final class Cvss {

    private Cvss() {
    }

    static Double baseScore(String vector) {
        if (vector == null || !(vector.startsWith("CVSS:3.0/") || vector.startsWith("CVSS:3.1/"))) {
            return null;
        }
        boolean v31 = vector.startsWith("CVSS:3.1/");
        Map<String, String> m = new HashMap<>();
        for (String part : vector.split("/")) {
            int i = part.indexOf(':');
            if (i > 0) {
                m.put(part.substring(0, i), part.substring(i + 1));
            }
        }
        try {
            boolean changed = "C".equals(m.get("S"));
            double av = switch (m.get("AV")) {
                case "N" -> 0.85;
                case "A" -> 0.62;
                case "L" -> 0.55;
                case "P" -> 0.2;
                default -> throw new IllegalArgumentException();
            };
            double ac = "L".equals(m.get("AC")) ? 0.77 : 0.44;
            double pr = switch (m.get("PR")) {
                case "N" -> 0.85;
                case "L" -> changed ? 0.68 : 0.62;
                case "H" -> changed ? 0.5 : 0.27;
                default -> throw new IllegalArgumentException();
            };
            double ui = "N".equals(m.get("UI")) ? 0.85 : 0.62;
            double iss = 1 - (1 - cia(m.get("C"))) * (1 - cia(m.get("I"))) * (1 - cia(m.get("A")));
            // portée modifiée : formule CVSS:3.1 (exposant 13, base iss*0.9731) ; les vecteurs 3.0 gardent la formule 3.0
            double impact = changed ? (v31 ? 7.52 * (iss - 0.029) - 3.25 * Math.pow(iss * 0.9731 - 0.02, 13)
                    : 7.52 * (iss - 0.029) - 3.25 * Math.pow(iss - 0.02, 15)) : 6.42 * iss;
            double exploit = 8.22 * av * ac * pr * ui;
            if (impact <= 0) {
                return 0.0;
            }
            double raw = changed ? 1.08 * (impact + exploit) : impact + exploit;
            return roundUp(Math.min(raw, 10));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static double cia(String v) {
        return switch (v) {
            case "H" -> 0.56;
            case "L" -> 0.22;
            case "N" -> 0.0;
            default -> throw new IllegalArgumentException();
        };
    }

    private static double roundUp(double x) {
        long i = Math.round(x * 100000);
        return i % 10000 == 0 ? i / 100000.0 : (Math.floor(i / 10000.0) + 1) / 10.0;
    }

    static String severityOf(double score) {
        if (score >= 9.0) {
            return "CRITICAL";
        }
        if (score >= 7.0) {
            return "HIGH";
        }
        if (score >= 4.0) {
            return "MEDIUM";
        }
        return score > 0 ? "LOW" : "UNKNOWN";
    }
}
