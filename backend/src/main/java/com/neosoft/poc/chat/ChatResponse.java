package com.neosoft.poc.chat;

import java.util.List;

/** Réponse du chat : kind = FACT | DEDUCTION | NOT_FOUND. */
public record ChatResponse(String answer, String kind, List<ChatSource> sources, long durationMs) {
}
