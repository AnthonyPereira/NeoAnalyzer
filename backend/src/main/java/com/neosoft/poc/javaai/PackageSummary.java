package com.neosoft.poc.javaai;

import java.util.List;

import com.neosoft.poc.javaai.ArchitectureSummary.SourceRef;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Résumé d'un package (étape map). */
public record PackageSummary(@NotBlank String packageName, @NotBlank String responsibility,
        @NotNull List<String> keyTypes, @NotNull @Valid List<SourceRef> sources) {
}
