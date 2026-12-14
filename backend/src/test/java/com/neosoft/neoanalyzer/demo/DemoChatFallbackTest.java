package com.neosoft.neoanalyzer.demo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.neosoft.neoanalyzer.chat.ChatResponse;
import com.neosoft.neoanalyzer.chat.ChatService;
import com.neosoft.neoanalyzer.chat.ChatSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DemoChatFallbackTest {

    @TempDir Path dir;
    final JsonMapper mapper = JsonMapper.builder().build();
    final ChatService service = mock(ChatService.class);
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    DemoChatFallback fallback(boolean demo, int timeout, boolean record, Path file) {
        return new DemoChatFallback(service, jdbc, mapper, demo, timeout, record, file.toString());
    }

    Path answers() throws Exception {
        Path f = dir.resolve("chat-answers.json");
        Files.writeString(f, """
                [{"question":"Où est calculé le prix TTC ?","analysisRepo":"*","answer":"Dans CalculateProductPriceUseCase.",
                  "kind":"FACT","sources":[{"type":"CODE","label":"X","analysisId":1,"filePath":"A.java","line":3}]}]""");
        return f;
    }

    @Test
    void normalizeRemovesAccentsCaseAndPunctuation() {
        assertEquals("ou est calcule le prix ttc", DemoChatFallback.normalize("  Où est calculé le PRIX TTC ?! "));
    }

    @Test
    void timeoutReplaysRecordedAnswer() throws Exception {
        when(service.ask(anyString(), any())).thenAnswer(i -> {
            Thread.sleep(5000);
            return new ChatResponse("lent", "FACT", List.of(), 0);
        });
        ChatResponse r = fallback(true, 1, false, answers()).ask("ou est calcule le prix TTC", null);
        assertTrue(r.recorded());
        assertEquals("Dans CalculateProductPriceUseCase.", r.answer());
        assertEquals(1, r.sources().size());
    }

    @Test
    void exceptionWithoutRecordedAnswerGivesNotFound() throws Exception {
        when(service.ask(anyString(), any())).thenThrow(new IllegalStateException("boom"));
        ChatResponse r = fallback(true, 5, false, answers()).ask("Question inconnue", null);
        assertEquals("NOT_FOUND", r.kind());
        assertFalse(r.recorded());
        assertEquals(DemoChatFallback.NO_ANSWER, r.answer());
    }

    @Test
    void fastAnswerIsReturnedAsIs() throws Exception {
        when(service.ask(anyString(), any())).thenReturn(new ChatResponse("ok", "FACT", List.of(), 1));
        ChatResponse r = fallback(true, 5, false, answers()).ask("Où est calculé le prix TTC ?", null);
        assertEquals("ok", r.answer());
        assertFalse(r.recorded());
    }

    @Test
    void notDemoModeDoesNotFallBack() throws Exception {
        when(service.ask(anyString(), any())).thenThrow(new IllegalStateException("boom"));
        DemoChatFallback f = fallback(false, 1, false, answers());
        try {
            f.ask("Où est calculé le prix TTC ?", null);
            throw new AssertionError("exception attendue");
        } catch (IllegalStateException expected) {
            // comportement inchangé hors mode démo
        }
    }

    @Test
    void recordAddsThenReplacesEntry() throws Exception {
        Path f = dir.resolve("rec.json");
        when(service.ask(anyString(), any())).thenReturn(
                new ChatResponse("v1", "FACT", List.of(new ChatSource("CODE", "l", null, "B.java", 2)), 1));
        DemoChatFallback d = fallback(false, 5, true, f);
        d.ask("Quelle est la réponse ?", null);
        when(service.ask(anyString(), any())).thenReturn(new ChatResponse("v2", "FACT", List.of(new ChatSource("CODE", "l", null, "C.java", 1)), 1));
        d.ask("quelle est la reponse", null);
        List<DemoChatFallback.Entry> all = d.load();
        assertEquals(1, all.size());
        assertEquals("v2", all.get(0).answer());
        when(service.ask(anyString(), any())).thenReturn(new ChatResponse("nf", "NOT_FOUND", List.of(), 1));
        d.ask("Autre ?", null);
        assertEquals(1, d.load().size());
    }

    @Test
    void answerWithoutSourceIsNotRecorded() throws Exception {
        Path f = dir.resolve("nosrc.json");
        when(service.ask(anyString(), any())).thenReturn(new ChatResponse("x", "FACT", List.of(), 1));
        DemoChatFallback d = fallback(false, 5, true, f);
        d.ask("Sans source ?", null);
        assertFalse(Files.exists(f));
    }

    @Test
    void unparsableFileIsNotOverwritten() throws Exception {
        Path f = dir.resolve("bad.json");
        Files.writeString(f, "{ pas du json");
        when(service.ask(anyString(), any())).thenReturn(
                new ChatResponse("v", "FACT", List.of(new ChatSource("CODE", "l", null, "B.java", 2)), 1));
        fallback(false, 5, true, f).ask("Question ?", null);
        assertEquals("{ pas du json", Files.readString(f));
    }

    @Test
    void replayRequiresMatchingRepo() throws Exception {
        Path f = dir.resolve("repo.json");
        Files.writeString(f, """
                [{"question":"Où est le paiement ?","analysisRepo":"bankflow","answer":"Dans PaymentService.",
                  "kind":"FACT","sources":[{"type":"CODE","label":"P","analysisId":1,"filePath":"P.java","line":3}]}]""");
        when(service.ask(anyString(), any())).thenThrow(new IllegalStateException("boom"));
        // question connue mais dépôt différent (aucune analyse demandée) : pas de rejeu
        ChatResponse r = fallback(true, 1, false, f).ask("Où est le paiement ?", null);
        assertEquals("NOT_FOUND", r.kind());
        assertEquals(DemoChatFallback.NO_ANSWER, r.answer());
        // même question, analyse du bon dépôt : rejeu avec analysisId recalculé
        when(jdbc.queryForList(anyString(), org.mockito.ArgumentMatchers.eq(String.class), org.mockito.ArgumentMatchers.eq(7L)))
                .thenReturn(List.of("bankflow"));
        r = fallback(true, 1, false, f).ask("Où est le paiement ?", 7L);
        assertTrue(r.recorded());
        assertEquals("Dans PaymentService.", r.answer());
        assertEquals(7L, r.sources().get(0).analysisId());
    }
}
