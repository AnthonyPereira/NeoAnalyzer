package com.neosoft.neoanalyzer.ingest;

/** Masque les secrets d'un contenu avant affichage. Branché sur SecretMasker à la fusion. */
@FunctionalInterface
public interface ContentMasker {
    String mask(String path, String text);
}
