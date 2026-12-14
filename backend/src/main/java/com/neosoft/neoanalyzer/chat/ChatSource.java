package com.neosoft.neoanalyzer.chat;

/** Source d'une réponse : type CODE, FICHE ou FINDING. */
public record ChatSource(String type, String label, Long analysisId, String filePath, Integer line) {
}
