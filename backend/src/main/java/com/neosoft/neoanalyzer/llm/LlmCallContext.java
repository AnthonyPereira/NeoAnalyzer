package com.neosoft.neoanalyzer.llm;

/** Contexte de journalisation d'un appel : analyse liée (peut être null) et objet de l'appel. */
public record LlmCallContext(Long analysisId, String purpose) {
}
