package com.neosoft.neoanalyzer.pipeline;

/** Étape ignorée (ex. « IA non configurée ») : statut SKIPPED. */
public class StepSkippedException extends RuntimeException {
    public StepSkippedException(String message) {
        super(message);
    }
}
