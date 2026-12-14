package com.neosoft.neoanalyzer.chat;

import java.util.List;

/** Réponse du chat : kind = FACT | DEDUCTION | NOT_FOUND. */
public record ChatResponse(String answer, String kind, List<ChatSource> sources, long durationMs, boolean recorded) {

    public ChatResponse(String answer, String kind, List<ChatSource> sources, long durationMs) {
        this(answer, kind, sources, durationMs, false);
    }
}
