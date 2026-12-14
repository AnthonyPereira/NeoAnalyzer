package com.neosoft.neoanalyzer.security;

/** Constat produit par une règle déterministe, avant insertion dans la table findings. */
public record ScanFinding(String rule, String title, String severity, String filePath, Integer startLine,
                          Integer endLine, String evidence, String cwe, String extra) {

    public ScanFinding(String rule, String title, String severity, String filePath, int line, String evidence,
                       String cwe) {
        this(rule, title, severity, filePath, line, line, evidence, cwe, null);
    }
}
