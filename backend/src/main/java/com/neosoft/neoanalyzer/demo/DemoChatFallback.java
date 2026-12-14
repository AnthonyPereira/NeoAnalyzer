package com.neosoft.neoanalyzer.demo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.neosoft.neoanalyzer.chat.ChatResponse;
import com.neosoft.neoanalyzer.chat.ChatService;
import com.neosoft.neoanalyzer.chat.ChatSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * E10-02 : mode démo. Le chat attend le modèle au plus N secondes ; sinon, une réponse enregistrée est rejouée.
 * Hors mode démo, délègue simplement à {@link ChatService}.
 */
@Component
public class DemoChatFallback {

    public static final String NO_ANSWER = "Le modèle ne répond pas et aucune réponse enregistrée n'existe pour cette question.";
    private static final Logger log = LoggerFactory.getLogger(DemoChatFallback.class);

    public record Entry(String question, String analysisRepo, String answer, String kind, List<ChatSource> sources) {
    }

    private final ChatService service;
    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;
    private final boolean demoMode;
    private final int timeoutSeconds;
    private final boolean record;
    private final Path file;
    private final ExecutorService executor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "demo-chat");
        t.setDaemon(true);
        return t;
    });

    public DemoChatFallback(ChatService service, JdbcTemplate jdbc, JsonMapper mapper,
                            @Value("${NEOANALYZER_DEMO_MODE:false}") boolean demoMode,
                            @Value("${NEOANALYZER_CHAT_TIMEOUT_SECONDS:20}") int timeoutSeconds,
                            @Value("${NEOANALYZER_DEMO_RECORD:false}") boolean record,
                            @Value("${NEOANALYZER_DEMO_FILE:../demo/chat-answers.json}") String file) {
        this.service = service;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.demoMode = demoMode;
        this.timeoutSeconds = timeoutSeconds;
        this.record = record;
        this.file = Path.of(file);
    }

    @jakarta.annotation.PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public ChatResponse ask(String question, Long analysisId) {
        if (!demoMode) {
            return recordIfNeeded(question, analysisId, service.ask(question, analysisId));
        }
        Future<ChatResponse> f = executor.submit(() -> service.ask(question, analysisId));
        try {
            return recordIfNeeded(question, analysisId, f.get(timeoutSeconds, TimeUnit.SECONDS));
        } catch (TimeoutException e) {
            f.cancel(true);
            log.warn("Mode démo : le chat dépasse {} s, réponse enregistrée recherchée", timeoutSeconds);
        } catch (ExecutionException e) {
            log.warn("Mode démo : erreur du chat ({}), réponse enregistrée recherchée", e.getCause() == null ? e : e.getCause().toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return recorded(question, analysisId);
    }

    private ChatResponse recorded(String question, Long analysisId) {
        String key = normalize(question);
        String repo = repoOf(analysisId);
        for (Entry e : load()) {
            if (key.equals(normalize(e.question())) && repo.equals(e.analysisRepo())) {
                return new ChatResponse(e.answer(), e.kind(), refreshSources(e.sources(), resolveAnalysisId(analysisId, repo)), 0, true);
            }
        }
        return new ChatResponse(NO_ANSWER, "NOT_FOUND", List.of(), 0, false);
    }

    /** Rejoue uniquement si l'entrée correspond au dépôt de l'analyse demandée ; recalcule l'analysisId des sources. */
    private Long resolveAnalysisId(Long analysisId, String repo) {
        if (analysisId != null) {
            return analysisId;
        }
        if ("*".equals(repo)) {
            return null;
        }
        List<Long> l = jdbc.queryForList("SELECT a.id FROM analyses a JOIN repos r ON r.id = a.repo_id"
                + " WHERE r.name = ? AND a.status = 'DONE' ORDER BY a.id DESC LIMIT 1", Long.class, repo);
        return l.isEmpty() ? null : l.get(0);
    }

    private List<ChatSource> refreshSources(List<ChatSource> sources, Long resolvedAnalysisId) {
        if (sources == null) {
            return List.of();
        }
        if (resolvedAnalysisId == null) {
            return sources;
        }
        return sources.stream()
                .map(s -> new ChatSource(s.type(), s.label(), resolvedAnalysisId, s.filePath(), s.line(), s.category(), s.excerptNumber()))
                .toList();
    }

    private ChatResponse recordIfNeeded(String question, Long analysisId, ChatResponse r) {
        if (record && r != null && !"NOT_FOUND".equals(r.kind()) && r.sources() != null && !r.sources().isEmpty()) {
            try {
                synchronized (this) {
                    String repo = repoOf(analysisId);
                    String key = normalize(question);
                    if (Files.isRegularFile(file) && !parses()) {
                        log.warn("{} illisible : réponse non enregistrée (fichier conservé)", file);
                        return r;
                    }
                    List<Entry> all = new ArrayList<>(load());
                    all.removeIf(e -> key.equals(normalize(e.question())) && repo.equals(e.analysisRepo()));
                    all.add(new Entry(question, repo, r.answer(), r.kind(), r.sources()));
                    if (file.getParent() != null) {
                        Files.createDirectories(file.getParent());
                    }
                    Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                    Files.writeString(tmp, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(all) + "\n",
                            StandardCharsets.UTF_8);
                    Files.move(tmp, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException | RuntimeException e) {
                log.warn("Enregistrement de la réponse de démo impossible : {}", e.getMessage());
            }
        }
        return r;
    }

    private boolean parses() {
        try {
            mapper.readValue(Files.readString(file, StandardCharsets.UTF_8), new TypeReference<List<Entry>>() { });
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    synchronized List<Entry> load() {
        try {
            if (!Files.isRegularFile(file)) {
                return List.of();
            }
            List<Entry> l = mapper.readValue(Files.readString(file, StandardCharsets.UTF_8), new TypeReference<List<Entry>>() { });
            return l == null ? List.of() : l;
        } catch (IOException | RuntimeException e) {
            log.warn("Lecture de {} impossible : {}", file, e.getMessage());
            return List.of();
        }
    }

    private String repoOf(Long analysisId) {
        if (analysisId == null) {
            return "*";
        }
        List<String> l = jdbc.queryForList(
                "SELECT r.name FROM analyses a JOIN repos r ON r.id = a.repo_id WHERE a.id = ?", String.class, analysisId);
        return l.isEmpty() ? "*" : l.get(0);
    }

    /** Minuscules, sans accents ni ponctuation, espaces réduits. */
    public static String normalize(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }
}
