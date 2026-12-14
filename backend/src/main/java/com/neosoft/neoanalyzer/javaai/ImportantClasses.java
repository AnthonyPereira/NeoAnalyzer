package com.neosoft.neoanalyzer.javaai;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

public record ImportantClasses(@NotEmpty @Size(max = 20) List<String> fqns, @NotBlank String rationale) {
}
