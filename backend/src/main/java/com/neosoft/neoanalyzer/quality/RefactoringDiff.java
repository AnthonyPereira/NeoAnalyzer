package com.neosoft.neoanalyzer.quality;

import jakarta.validation.constraints.NotBlank;

/** Diff proposé (jamais appliqué) et notes de l'IA. */
public record RefactoringDiff(@NotBlank String diff, @NotBlank String notes) {
}
