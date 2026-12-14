package com.neosoft.neoanalyzer.chat;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Sortie validée du modèle : usedSources = numéros [n] des extraits cités. */
public record ChatAnswer(
        @NotBlank String answer,
        @NotNull @Pattern(regexp = "FACT|DEDUCTION|NOT_FOUND") String kind,
        @NotNull List<Integer> usedSources) {
}
