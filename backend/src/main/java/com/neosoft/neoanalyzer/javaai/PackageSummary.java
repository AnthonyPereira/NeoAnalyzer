package com.neosoft.neoanalyzer.javaai;

import java.util.List;

import com.neosoft.neoanalyzer.javaai.ArchitectureSummary.SourceRef;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Résumé d'un package (étape map). */
public record PackageSummary(@NotBlank String packageName, @NotBlank String responsibility,
        @NotNull List<String> keyTypes, @NotNull @Valid List<SourceRef> sources) {
}
