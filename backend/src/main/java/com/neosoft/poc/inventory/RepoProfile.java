package com.neosoft.poc.inventory;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Fiche de profil d'un dépôt déduite par l'IA (E2-04). */
public record RepoProfile(
        @NotBlank String summary,          // 3 phrases maximum
        @NotBlank String domain,
        @NotNull List<String> keyFeatures,
        @NotNull @Pattern(regexp = "HIGH|MEDIUM|LOW") String confidence,
        @NotNull List<String> evidence) {
}
