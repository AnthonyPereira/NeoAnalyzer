package com.neosoft.neoanalyzer.javaai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.neosoft.neoanalyzer.javaai.ArchitectureSummary.AttentionPoint;
import com.neosoft.neoanalyzer.javaai.ArchitectureSummary.Flow;
import com.neosoft.neoanalyzer.javaai.ArchitectureSummary.Module;
import com.neosoft.neoanalyzer.javaai.ArchitectureSummary.SourceRef;
import com.neosoft.neoanalyzer.llm.ChatMessage;
import com.neosoft.neoanalyzer.llm.LlmCallContext;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.llm.MapReduce;
import com.neosoft.neoanalyzer.llm.TokenBudget;
import com.neosoft.neoanalyzer.pipeline.AnalysisContext;
import com.neosoft.neoanalyzer.pipeline.AnalysisStep;
import com.neosoft.neoanalyzer.pipeline.StepSkippedException;

import tools.jackson.databind.json.JsonMapper;

/** E3-06 : résumé d'architecture en map (un lot de packages) puis reduce (synthèse). Structure issue du parsing. */
@Component
public class ArchitectureSummaryStep implements AnalysisStep {

    private static final Logger log = LoggerFactory.getLogger(ArchitectureSummaryStep.class);
    static final String KIND = "ARCHITECTURE_SUMMARY";
    /** Réserve de tokens pour les consignes et le schéma ajoutés au prompt. */
    static final int PROMPT_MARGIN = 800;
    static final int MAX_TYPES_PER_PACKAGE = 40;
    static final int MAX_CYCLES = 15;

    private static final String SYSTEM_MAP = """
            Tu es un architecte logiciel Java. On te fournit des blocs décrivant des packages (types, endpoints, \
            dépendances) extraits automatiquement par analyse statique. Pour CHAQUE package fourni, résume sa \
            responsabilité en une ou deux phrases en français, liste ses types clés (noms simples) et cite des sources. \
            Une source est {"filePath": "chemin exact tel que fourni", "line": numéro}. Cite UNIQUEMENT des fichiers \
            présents dans les blocs, n'invente jamais de fichier ni de classe. Format : {"packages":[{"packageName":"...",\
            "responsibility":"...","keyTypes":["..."],"sources":[{"filePath":"...","line":1}]}]}.""";

    private static final String SYSTEM_MERGE = """
            Tu es un architecte logiciel Java. On te fournit des résumés de packages déjà produits, trop nombreux \
            pour la synthèse finale. Fusionne-les par préfixe commun de nom de package (module) : pour chaque \
            groupe, produis UNE entrée avec "packageName" = préfixe commun du groupe, une "responsibility" \
            consolidée de une à deux phrases en français, quelques "keyTypes" représentatifs (tous packages du \
            groupe confondus) et au plus 3 "sources" reprises telles quelles des résumés du groupe. Ne résume pas \
            chaque package un par un : l'objectif est de réduire le volume. Cite UNIQUEMENT des fichiers présents \
            dans les résumés fournis, n'invente jamais de fichier ni de classe. Format : \
            {"packages":[{"packageName":"...","responsibility":"...","keyTypes":["..."],\
            "sources":[{"filePath":"...","line":1}]}]}.""";

    private static final String SYSTEM_REDUCE = """
            Tu es un architecte logiciel Java. À partir des résumés de packages, des technologies détectées et des \
            cycles de dépendances (faits issus de l'analyse statique), produis une synthèse d'architecture en français : \
            "style" (ex. architecture en couches, hexagonale, monolithe modulaire), "overview" (3 à 6 phrases), \
            "modules" [{"name","responsibility","sources":[{"filePath","line"}]}], "flows" (flux principaux, \
            [{"name","description","sources"}]), "technologies" (liste de chaînes), "attentionPoints" (points de \
            vigilance, [{"text","sources"}]). Cite UNIQUEMENT des fichiers présents dans les résumés fournis. Si tu ne \
            peux pas citer de source pour un élément, laisse "sources" vide. N'invente rien.""";

    private final JdbcTemplate jdbc;
    private final LlmClient llm;
    private final TokenBudget budget;
    private final MapReduce mapReduce;
    private final AiStore store;
    private final JsonMapper json;

    public ArchitectureSummaryStep(JdbcTemplate jdbc, LlmClient llm, TokenBudget budget, MapReduce mapReduce,
            AiStore store, JsonMapper json) {
        this.jdbc = jdbc;
        this.llm = llm;
        this.budget = budget;
        this.mapReduce = mapReduce;
        this.store = store;
        this.json = json;
    }

    @Override
    public String name() {
        return "Résumé d'architecture (IA)";
    }

    @Override
    public int order() {
        return 400;
    }

    @Override
    public void run(AnalysisContext ctx) {
        if (!llm.isConfigured()) {
            throw new StepSkippedException("IA non configurée");
        }
        long id = ctx.analysisId();
        List<String> blocks = packageBlocks(id);
        if (blocks.isEmpty()) {
            throw new StepSkippedException("Aucun type Java à résumer");
        }
        int chunkBudget = Math.max(500, budget.inputBudget() - PROMPT_MARGIN
                - llm.schemaInstructionTokens(PackageBatchSummary.class));
        List<String> batches = TokenBudget.pack(blocks, chunkBudget);
        LlmCallContext map = new LlmCallContext(id, "architecture-map");
        List<PackageSummary> summaries = mapReduce.run(batches, b -> consolidate(SYSTEM_MAP, b, map),
                lists -> lists.stream().flatMap(List::stream).toList());

        String extra = stackAndCycles(id);
        int reduceBudget = Math.max(500, budget.inputBudget() - PROMPT_MARGIN
                - llm.schemaInstructionTokens(ArchitectureSummary.class));
        for (int i = 0; i < 4; i++) {
            if (TokenBudget.estimate(reduceInput(summaries, extra)) <= reduceBudget) {
                break;
            }
            List<String> chunks = TokenBudget.pack(summaries.stream().map(ArchitectureSummaryStep::summaryBlock).toList(),
                    chunkBudget);
            if (chunks.size() <= 1) {
                break;
            }
            LlmCallContext mid = new LlmCallContext(id, "architecture-reduce-intermediaire");
            summaries = mapReduce.run(chunks, c -> consolidate(SYSTEM_MERGE, c, mid),
                    lists -> lists.stream().flatMap(List::stream).toList());
        }
        int dropped = 0;
        while (summaries.size() > 1 && TokenBudget.estimate(reduceInput(summaries, extra)) > reduceBudget) {
            summaries = summaries.subList(0, summaries.size() - 1);
            dropped++;
        }
        String input = TokenBudget.pack(List.of(reduceInput(summaries, extra)), reduceBudget).get(0);
        ArchitectureSummary result = llm.chatJson(
                List.of(ChatMessage.system(SYSTEM_REDUCE), ChatMessage.user(input)), ArchitectureSummary.class,
                new LlmCallContext(id, "architecture-reduce"));
        store.put(id, KIND, "", json.writeValueAsString(verified(id, result, technologies(id), dropped)));
        log.info("Analyse {} : résumé d'architecture produit ({} lots)", id, batches.size());
    }

    private List<PackageSummary> consolidate(String system, String chunk, LlmCallContext ctx) {
        return llm.chatJson(List.of(ChatMessage.system(system), ChatMessage.user(chunk)), PackageBatchSummary.class, ctx)
                .packages();
    }

    // ------------------------------------------------------------------ données déterministes

    List<String> packageBlocks(long id) {
        record T(String pkg, String line) {
        }
        List<T> types = jdbc.query("""
                SELECT coalesce(package, ''), name, kind, layer, annotations, fan_in, fan_out, file_path, start_line
                FROM java_types WHERE analysis_id = ? ORDER BY coalesce(package, ''), coalesce(fan_in, 0) DESC, name""",
                (rs, i) -> new T(rs.getString(1), "- " + rs.getString(2) + " (" + rs.getString(3) + ", "
                        + rs.getString(4) + ")" + annotations(rs.getString(5)) + " fan-in=" + rs.getInt(6) + " fan-out="
                        + rs.getInt(7) + " — " + rs.getString(8) + ":" + rs.getInt(9)), id);
        Map<String, List<String>> byPkg = new TreeMap<>();
        for (T t : types) {
            byPkg.computeIfAbsent(t.pkg(), k -> new ArrayList<>()).add(t.line());
        }
        Map<String, List<String>> endpoints = new LinkedHashMap<>();
        jdbc.query("""
                SELECT t.package, e.http_method, e.path, t.name, e.method_name, e.file_path, e.line
                FROM endpoints e JOIN java_types t ON t.analysis_id = e.analysis_id AND t.fqn = e.controller_fqn
                WHERE e.analysis_id = ? ORDER BY e.id""", rs -> {
            endpoints.computeIfAbsent(nz(rs.getString(1)), k -> new ArrayList<>()).add("- " + rs.getString(2) + " "
                    + rs.getString(3) + " → " + rs.getString(4) + "." + rs.getString(5) + " — " + rs.getString(6) + ":"
                    + rs.getInt(7));
        }, id);
        Map<String, List<String>> deps = new LinkedHashMap<>();
        jdbc.query("SELECT from_pkg, to_pkg, weight FROM java_package_deps WHERE analysis_id = ? ORDER BY from_pkg, weight DESC",
                rs -> {
                    deps.computeIfAbsent(nz(rs.getString(1)), k -> new ArrayList<>())
                            .add(rs.getString(2) + " (" + rs.getInt(3) + ")");
                }, id);
        List<String> blocks = new ArrayList<>();
        byPkg.forEach((pkg, lines) -> {
            StringBuilder sb = new StringBuilder("## Package ").append(pkg.isEmpty() ? "(défaut)" : pkg).append('\n');
            sb.append("Types (").append(lines.size()).append(") :\n");
            lines.stream().limit(MAX_TYPES_PER_PACKAGE).forEach(l -> sb.append(l).append('\n'));
            if (lines.size() > MAX_TYPES_PER_PACKAGE) {
                sb.append("- … ").append(lines.size() - MAX_TYPES_PER_PACKAGE).append(" autres types\n");
            }
            List<String> eps = endpoints.get(pkg);
            if (eps != null) {
                sb.append("Endpoints :\n");
                eps.stream().limit(30).forEach(l -> sb.append(l).append('\n'));
            }
            List<String> d = deps.get(pkg);
            if (d != null) {
                sb.append("Dépend de : ").append(String.join(", ", d)).append('\n');
            }
            blocks.add(sb.toString().stripTrailing());
        });
        return blocks;
    }

    private String annotations(String raw) {
        List<String> l = new ArrayList<>();
        if (raw != null && !raw.isBlank()) {
            try {
                l = json.readValue(raw, new tools.jackson.core.type.TypeReference<List<String>>() {
                });
            } catch (RuntimeException e) {
                // annotations illisibles : ignorées
            }
        }
        return l.isEmpty() ? "" : " " + l.stream().limit(4).map(a -> "@" + a).collect(Collectors.joining(" "));
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    List<String> technologies(long id) {
        return jdbc.query("SELECT name, version FROM repo_stack WHERE analysis_id = ? ORDER BY id",
                (rs, i) -> rs.getString(1) + (rs.getString(2) == null || rs.getString(2).isBlank() ? ""
                        : " " + rs.getString(2)), id).stream().distinct().toList();
    }

    private String stackAndCycles(long id) {
        StringBuilder sb = new StringBuilder();
        List<String> tech = technologies(id);
        if (!tech.isEmpty()) {
            sb.append("Technologies détectées : ").append(String.join(", ", tech)).append('\n');
        }
        List<String> cycles = jdbc.queryForList("SELECT level || ' : ' || path FROM java_cycles WHERE analysis_id = ? LIMIT "
                + MAX_CYCLES, String.class, id);
        if (!cycles.isEmpty()) {
            sb.append("Cycles de dépendances :\n");
            cycles.forEach(c -> sb.append("- ").append(c).append('\n'));
        }
        return sb.toString();
    }

    static String summaryBlock(PackageSummary s) {
        return "## Package " + s.packageName() + "\n" + s.responsibility() + "\nTypes clés : "
                + String.join(", ", s.keyTypes()) + "\nSources : "
                + s.sources().stream().map(r -> r.filePath() + (r.line() == null ? "" : ":" + r.line()))
                        .collect(Collectors.joining(", "));
    }

    private static String reduceInput(List<PackageSummary> summaries, String extra) {
        return summaries.stream().map(ArchitectureSummaryStep::summaryBlock).collect(Collectors.joining("\n\n"))
                + "\n\n" + extra;
    }

    // ------------------------------------------------------------------ vérification des sources

    /** Retire les sources inexistantes ; un élément sans aucune source valide reste, marqué unsourced. */
    Map<String, Object> verified(long id, ArchitectureSummary s, List<String> deterministicTech, int dropped) {
        SourceVerifier v = new SourceVerifier(jdbc, id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("style", s.style());
        out.put("overview", s.overview());
        out.put("modules", s.modules().stream().map(m -> item(v, "name", m.name(), "responsibility",
                m.responsibility(), m.sources())).toList());
        out.put("flows", s.flows().stream().map(f -> item(v, "name", f.name(), "description", f.description(),
                f.sources())).toList());
        out.put("technologies", deterministicTech.isEmpty() ? s.technologies() : deterministicTech);
        List<Map<String, Object>> points = new java.util.ArrayList<>(s.attentionPoints().stream()
                .map(a -> item(v, "text", a.text(), null, null, a.sources())).toList());
        if (dropped > 0) {
            Map<String, Object> partial = new LinkedHashMap<>();
            partial.put("text", "Synthèse partielle : " + dropped + " packages non pris en compte (budget)");
            partial.put("sources", List.of());
            partial.put("unsourced", false);
            points.add(partial);
        }
        out.put("attentionPoints", points);
        out.put("aiGenerated", true);
        return out;
    }

    private Map<String, Object> item(SourceVerifier v, String k1, String v1, String k2, String v2,
            List<SourceRef> sources) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(k1, v1);
        if (k2 != null) {
            m.put(k2, v2);
        }
        List<SourceRef> ok = v.verifyAll(sources);
        m.put("sources", ok);
        m.put("unsourced", ok.isEmpty());
        return m;
    }
}
