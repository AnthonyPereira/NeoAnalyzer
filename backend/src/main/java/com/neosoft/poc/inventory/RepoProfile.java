package com.neosoft.poc.inventory;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Fiche de profil d'un dépôt déduite par l'IA (E2-04), avec résumé détaillé (E2-10). */
public record RepoProfile(
        @NotBlank String summary,          // 3 phrases maximum
        @NotBlank @Size(max = 2000) String detailedSummary, // E2-10 : 1 à 2 paragraphes, 200 mots maximum, ou « indéterminé »
        @NotBlank String domain,
        @NotNull List<String> keyFeatures,
        @NotNull @Pattern(regexp = "HIGH|MEDIUM|LOW") String confidence,
        @NotNull List<String> evidence) {
}
