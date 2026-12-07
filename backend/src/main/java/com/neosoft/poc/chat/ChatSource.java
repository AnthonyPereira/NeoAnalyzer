package com.neosoft.poc.chat;

/** Source d'une réponse : type CODE, FICHE ou FINDING. */
public record ChatSource(String type, String label, Long analysisId, String filePath, Integer line) {
}
