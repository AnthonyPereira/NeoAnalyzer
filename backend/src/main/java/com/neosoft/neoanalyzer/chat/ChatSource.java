package com.neosoft.neoanalyzer.chat;

/**
 * Source d'une réponse : type CODE, FICHE ou FINDING.
 * category : "QUALITY" (constat qualité), "SECURITY" (constat sécurité) ou null.
 * excerptNumber : numéro [n] de l'extrait envoyé au modèle, ou null hors réponse du modèle.
 */
public record ChatSource(String type, String label, Long analysisId, String filePath, Integer line, String category,
                         Integer excerptNumber) {

    public ChatSource(String type, String label, Long analysisId, String filePath, Integer line) {
        this(type, label, analysisId, filePath, line, null, null);
    }
}
