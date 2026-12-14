package com.neosoft.neoanalyzer.javaai;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

/** Diagramme de séquence mis en forme par l'IA ; les participants sont revérifiés côté serveur. */
public record SequenceSteps(@NotBlank String title, @NotEmpty @Valid List<SeqStep> steps) {

    public record SeqStep(@NotBlank String from, @NotBlank String to, @NotBlank String message, boolean uncertain) {
    }
}
