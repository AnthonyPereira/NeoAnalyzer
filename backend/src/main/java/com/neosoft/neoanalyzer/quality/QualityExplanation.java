package com.neosoft.neoanalyzer.quality;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

/** Explication IA d'un constat de conception (E5-02) et plan de refactorisation (E5-03). */
public record QualityExplanation(@NotBlank String explanation, @NotBlank String consequence,
        @NotBlank String principle, @NotEmpty @Valid List<RefactoringStep> steps) {
}
