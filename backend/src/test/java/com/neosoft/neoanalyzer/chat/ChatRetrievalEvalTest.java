package com.neosoft.neoanalyzer.chat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import com.neosoft.neoanalyzer.inventory.EolChecker;
import com.neosoft.neoanalyzer.inventory.InventoryStep;
import com.neosoft.neoanalyzer.javaanalysis.JavaParseStep;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** E9 : évaluation de la récupération du chat (sans modèle) sur les 20 questions de référence. */
@SpringBootTest
@EnabledIf("groundTruthPresent")
class ChatRetrievalEvalTest {

    static final Path GT = Path.of(System.getenv().getOrDefault("NEOANALYZER_GT_DIR", "../workspace/gt"));
    private static final Set<String> SKIP_DIRS = Set.of(".git", "node_modules", "target", "dist", "build", ".angular", ".idea");
    private static final Set<String> BINARY = Set.of("png", "jpg", "jpeg", "gif", "ico", "jar", "class", "docx", "odt", "xlsx", "pdf",
            "woff", "woff2", "ttf", "eot", "zip", "gz", "svg", "webp", "mp4", "lock");

    static boolean groundTruthPresent() {
        return Files.isDirectory(GT.resolve("ecommerce")) && Files.isDirectory(GT.resolve("bankflow"));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper mapper;
    @Autowired InventoryStep inventoryStep;
    @Autowired JavaParseStep javaParseStep;
    @Autowired ChatIndexStep chatIndexStep;
    @Autowired ChatService chat;
    @MockitoBean LlmClient llm;
    @MockitoBean EolChecker eol;

    private long index(String repo) throws Exception {
        Path dir = GT.resolve(repo);
        jdbc.update("INSERT INTO repos(full_name, name, source, local_path) VALUES (?, ?, 'LOCAL', ?)", "eval/" + repo, repo, dir.toString());
        long repoId = jdbc.queryForObject("SELECT max(id) FROM repos", Long.class);
        jdbc.update("INSERT INTO analyses(repo_id, status, commit_sha, local_path) VALUES (?, 'DONE', 'eval', ?)", repoId, dir.toString());
        long an = jdbc.queryForObject("SELECT max(id) FROM analyses", Long.class);
        List<String> files = new ArrayList<>();
        try (Stream<Path> s = Files.walk(dir)) {
            s.filter(Files::isRegularFile).forEach(p -> {
                Path rel = dir.relativize(p);
                for (Path part : rel) {
                    if (SKIP_DIRS.contains(part.toString())) {
                        return;
                    }
                }
                String name = p.getFileName().toString().toLowerCase();
                String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1) : "";
                try {
                    if (!BINARY.contains(ext) && Files.size(p) < 1_000_000) {
                        files.add(rel.toString().replace('\\', '/'));
                    }
                } catch (Exception ignored) {
                    // fichier illisible : ignoré
                }
            });
        }
        for (String f : files) {
            String lower = f.toLowerCase();
            jdbc.update("INSERT INTO files(analysis_id, path, language, size_bytes, lines) VALUES (?, ?, ?, 0, 0)", an, f,
                    lower.endsWith(".java") ? "Java" : "autre");
        }
        AnalysisContext ctx = new AnalysisContext(an, repoId, "eval/" + repo, repo, dir, "eval", files);
        inventoryStep.run(ctx);
        javaParseStep.run(ctx);
        chatIndexStep.run(ctx);
        return an;
    }

    @Test
    void retrievalOnReferenceQuestions() throws Exception {
        when(eol.check(any())).thenReturn(List.of());
        when(llm.isConfigured()).thenReturn(false);
        when(llm.embeddingsAvailable()).thenReturn(false);
        Map<String, Long> analyses = Map.of("ecommerce", index("ecommerce"), "bankflow", index("bankflow"));

        JsonNode questions = mapper.readTree(Files.readString(Path.of("../eval/ground_truth/questions.json")));
        StringBuilder table = new StringBuilder();
        int expectedHit = 0, hits = 0, nfExpected = 0, nfOk = 0;
        for (JsonNode q : questions) {
            String id = q.path("id").asString();
            String repo = q.path("repo").asString();
            List<String> expected = new ArrayList<>();
            q.path("expectedSources").forEach(s -> expected.add(s.path("file").asString()));
            Long an = "*".equals(repo) ? null : analyses.get(repo);
            ChatResponse r = chat.ask(q.path("question").asString(), an);
            boolean expectNotFound = expected.isEmpty();
            boolean ok;
            if (expectNotFound) {
                nfExpected++;
                ok = "NOT_FOUND".equals(r.kind());
                if (ok) {
                    nfOk++;
                }
            } else {
                expectedHit++;
                ok = r.sources().stream().anyMatch(s -> expected.stream().anyMatch(e -> "*".equals(repo)
                        ? e.startsWith(s.label() + "/") || e.equals(s.filePath())
                        : e.equals(s.filePath())));
                if (ok) {
                    hits++;
                }
            }
            String first = r.sources().isEmpty() ? "-" : (r.sources().get(0).filePath() != null ? r.sources().get(0).filePath()
                    : r.sources().get(0).label());
            table.append("| ").append(id).append(" | ").append(repo).append(" | ").append(q.path("question").asString().replace("|", "/"))
                    .append(" | ").append(expectNotFound ? "NOT_FOUND" : String.join("<br>", expected)).append(" | ")
                    .append(r.kind()).append(" | ").append(r.sources().size()).append(" | ").append(first).append(" | ")
                    .append(ok ? "OK" : "KO").append(" |\n");
        }
        String md = "# Évaluation E9 : récupération du chat (sans modèle)\n\n"
                + "Méthode : indexation de `ecommerce` et `bankflow` (parsing Java + index FTS), puis les 20 questions de "
                + "`eval/ground_truth/questions.json` via `ChatService.ask` sans modèle (`isConfigured=false`, pas d'embeddings). "
                + "Un succès = au moins un fichier attendu parmi les sources renvoyées (hit@8) ; pour les questions `*`, la source "
                + "(fiche) doit désigner un des dépôts attendus ; pour les NOT_FOUND attendus, la réponse doit être `NOT_FOUND`.\n\n"
                + "**hit@8 : " + hits + " / " + expectedHit + "** — **NOT_FOUND attendus : " + nfOk + " / " + nfExpected + "**\n\n"
                + "| ID | Dépôt | Question | Attendu | Kind | Nb sources | 1re source | Résultat |\n|---|---|---|---|---|---|---|---|\n"
                + table;
        Path out = Path.of("../eval/results/chat-retrieval.md");
        if (Boolean.getBoolean("eval.write")) {
            Files.createDirectories(out.getParent());
            Files.writeString(out, md);
        } else {
            System.out.println(md);
        }
        System.out.println("E9 chat : hit@8 " + hits + "/" + expectedHit + ", NOT_FOUND " + nfOk + "/" + nfExpected);
        assertTrue(hits + nfOk > 0);
    }
}
