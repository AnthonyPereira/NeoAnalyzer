package com.neosoft.neoanalyzer.javaai;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

/** Réponse de l'étape map : un résumé par package du lot. */
public record PackageBatchSummary(@NotEmpty @Valid List<PackageSummary> packages) {
}
