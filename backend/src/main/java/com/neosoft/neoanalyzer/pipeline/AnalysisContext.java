package com.neosoft.neoanalyzer.pipeline;

import java.nio.file.Path;
import java.util.List;

/** Contexte transmis à chaque étape ; files = chemins relatifs retenus ('/'). */
public record AnalysisContext(long analysisId, long repoId, String repoFullName, String repoName,
                              Path repoDir, String commitSha, List<String> files) {
}
