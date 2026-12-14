package com.neosoft.neoanalyzer.javaai;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/** Résumé d'architecture produit par l'IA (étape reduce). Les sources sont vérifiées après coup. */
public record ArchitectureSummary(@NotBlank String style, @NotBlank String overview,
        @NotEmpty @Valid List<Module> modules, @NotNull @Valid List<Flow> flows,
        @NotNull List<String> technologies, @NotNull @Valid List<AttentionPoint> attentionPoints) {

    public record SourceRef(@NotBlank String filePath, Integer line) {
    }

    public record Module(@NotBlank String name, @NotBlank String responsibility,
            @NotNull @Valid List<SourceRef> sources) {
    }

    public record Flow(@NotBlank String name, @NotBlank String description, @NotNull @Valid List<SourceRef> sources) {
    }

    public record AttentionPoint(@NotBlank String text, @NotNull @Valid List<SourceRef> sources) {
    }
}
