package com.neosoft.neoanalyzer.llm;

/** Erreur propre liée au modèle ; le message est en français. */
public class LlmException extends RuntimeException {
	public LlmException(String message) {
		super(message);
	}

	public LlmException(String message, Throwable cause) {
		super(message, cause);
	}
}
