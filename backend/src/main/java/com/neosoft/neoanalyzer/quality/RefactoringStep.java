package com.neosoft.neoanalyzer.quality;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record RefactoringStep(@Min(1) int order, @NotBlank String action, @NotBlank String detail) {
}
