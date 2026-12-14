package com.neosoft.neoanalyzer.inventory;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Fiche de profil d'un dépôt déduite par l'IA (E2-04), avec résumé détaillé (E2-10). */
public record RepoProfile(
        @NotBlank String summary,          // 3 phrases maximum
        @NotBlank @Size(max = 3000) String detailedSummary, // E2-10 : 1 à 2 paragraphes, 200 mots maximum, ou « indéterminé »
        @NotBlank String domain,
        @NotNull List<String> keyFeatures,
        @NotNull @Pattern(regexp = "HIGH|MEDIUM|LOW") String confidence,
        @NotNull List<String> evidence) {

    /** Vrai si le modèle a répondu « indéterminé » (casse, accents et ponctuation ignorés). */
    public static boolean isUndetermined(String text) {
        if (text == null) {
            return false;
        }
        String s = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replaceAll("[\\p{Punct}\\s«»]", "").toLowerCase(Locale.ROOT);
        return s.equals("indetermine");
    }

    /** Résumé détaillé exploitable, ou null (analyse antérieure à E2-10 ou « indéterminé »). */
    public String usableDetailedSummary() {
        return detailedSummary == null || detailedSummary.isBlank() || isUndetermined(detailedSummary) ? null : detailedSummary;
    }
}
