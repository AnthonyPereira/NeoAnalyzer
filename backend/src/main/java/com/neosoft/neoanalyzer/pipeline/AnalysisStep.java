package com.neosoft.neoanalyzer.pipeline;

/** Tout bean Spring qui l'implémente est exécuté automatiquement par le pipeline. */
public interface AnalysisStep {
    /** Libellé affiché, en français. */
    String name();

    /** Ordre d'exécution. */
    int order();

    void run(AnalysisContext ctx) throws Exception;
}
