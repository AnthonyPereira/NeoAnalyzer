package com.neosoft.neoanalyzer.javaai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.neosoft.neoanalyzer.web.NotFoundException;
import com.neosoft.neoanalyzer.javaai.SequenceSteps.SeqStep;
import com.neosoft.neoanalyzer.javaanalysis.JavaQueries;
import com.neosoft.neoanalyzer.javaanalysis.JavaQueries.CallRow;
import com.neosoft.neoanalyzer.llm.ChatMessage;
import com.neosoft.neoanalyzer.llm.LlmCallContext;
import com.neosoft.neoanalyzer.llm.LlmClient;
import com.neosoft.neoanalyzer.llm.LlmException;
import com.neosoft.neoanalyzer.llm.TokenBudget;
import com.neosoft.neoanalyzer.uml.MermaidRenderer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Résumé d'architecture (E3-06) et diagramme de séquence mis en forme par l'IA (E4-03). */
@RestController
public class ArchitectureController {

    private static final String SYSTEM = """
            Tu mets en forme un diagramme de séquence à partir d'une chaîne d'appels extraite par analyse statique. \
            Donne un titre court en français et la liste ordonnée des étapes {"from","to","message","uncertain"}. \
            "from" et "to" doivent être des participants fournis (nom simple) ou "Client" ; "message" décrit l'action \
            en quelques mots. N'ajoute aucun participant et aucun appel absent de la chaîne. Mets "uncertain": true \
            pour les appels marqués incertains. Format : {"title":"...","steps":[{"from":"...","to":"...",\
            "message":"...","uncertain":false}]}.""";

    private final AiStore store;
    private final JsonMapper json;
    private final JavaQueries q;
    private final LlmClient llm;
    private final TokenBudget budget;

    public ArchitectureController(AiStore store, JsonMapper json, JavaQueries q, LlmClient llm, TokenBudget budget) {
        this.store = store;
        this.json = json;
        this.q = q;
        this.llm = llm;
        this.budget = budget;
    }

    @GetMapping("/api/analyses/{id}/architecture")
    public JsonNode architecture(@PathVariable long id) {
        String raw = store.get(id, ArchitectureSummaryStep.KIND, "");
        if (raw == null) {
            throw new NotFoundException("Résumé d'architecture non disponible (IA non configurée ou analyse en cours)");
        }
        return json.readTree(raw);
    }

    @GetMapping(value = "/api/analyses/{id}/uml/sequence/{endpointId}", params = "ai=true")
    public JsonNode sequenceAi(@PathVariable long id, @PathVariable long endpointId) {
        q.requireAnalysis(id);
        Map<String, Object> ep = q.endpoint(id, endpointId);
        if (!llm.isConfigured()) {
            throw new LlmException("IA non configurée : renseigner LLM_BASE_URL et LLM_MODEL dans .env");
        }
        String cached = store.get(id, "SEQUENCE", Long.toString(endpointId));
        if (cached != null) {
            return json.readTree(cached);
        }
        String controller = (String) ep.get("controller");
        List<CallRow> calls = q.callChain(id, controller, (String) ep.get("handler"));
        MermaidRenderer.Sequence det = MermaidRenderer.sequence((String) ep.get("method"), (String) ep.get("path"),
                controller, (String) ep.get("handler"), calls);

        // participants de la chaîne, identifiés par fqn
        Set<String> fqns = new LinkedHashSet<>();
        fqns.add(controller);
        for (CallRow c : calls) {
            fqns.add(c.fromFqn());
            if (c.toFqn() != null) {
                fqns.add(c.toFqn());
            }
        }
        Map<String, Object> res = new LinkedHashMap<>();
        if (calls.isEmpty()) {
            return deterministic(det, ep);
        }
        StringBuilder in = new StringBuilder("Endpoint : " + ep.get("method") + " " + ep.get("path") + " -> "
                + controller + "." + ep.get("handler") + "\nParticipants (utilise exactement ces identifiants "
                + "qualifiés, ou \"Client\") : " + String.join(", ", fqns) + "\nAppels :\n");
        for (CallRow c : calls) {
            in.append("- ").append(c.fromFqn()).append('.').append(c.fromMethod()).append(" -> ")
                    .append(c.toFqn() == null ? "?" : c.toFqn()).append('.').append(c.toMethod())
                    .append(c.resolved() ? "" : " (incertain)").append('\n');
        }
        String input = TokenBudget.pack(List.of(in.toString()), Math.max(500, budget.inputBudget() - 600)).get(0);
        SequenceSteps seq = llm.chatJson(List.of(ChatMessage.system(SYSTEM), ChatMessage.user(input)),
                SequenceSteps.class, new LlmCallContext(id, "sequence-" + endpointId));

        // paires autorisées : appels de la chaîne, Client -> contrôleur, et retours inverses
        Set<String> allowed = new java.util.HashSet<>();
        Map<String, Boolean> pairResolved = new LinkedHashMap<>();
        for (CallRow c : calls) {
            if (c.toFqn() != null) {
                String k = c.fromFqn() + ">" + c.toFqn();
                allowed.add(k);
                allowed.add(c.toFqn() + ">" + c.fromFqn());
                pairResolved.merge(k, c.resolved(), Boolean::logicalOr);
            }
        }
        allowed.add("Client>" + controller);
        allowed.add(controller + ">Client");

        record Kept(String from, String to, String message, boolean uncertain) {
        }
        List<Kept> kept = new ArrayList<>();
        for (SeqStep s : seq.steps()) {
            String from = resolve(s.from(), fqns);
            String to = resolve(s.to(), fqns);
            if (from == null || to == null || !allowed.contains(from + ">" + to)) {
                continue; // participant inventé, ambigu ou paire absente de la chaîne : étape retirée
            }
            Boolean fwd = pairResolved.get(from + ">" + to);
            Boolean back = pairResolved.get(to + ">" + from);
            boolean unresolvedOnly = fwd != null ? !fwd : (back != null && !back);
            kept.add(new Kept(from, to, clean(s.message()), s.uncertain() || unresolvedOnly));
        }
        if (kept.isEmpty()) {
            return deterministic(det, ep); // rien de fiable : diagramme déterministe, non mis en cache
        }

        Set<String> used = new LinkedHashSet<>();
        used.add(controller);
        kept.forEach(k -> {
            if (!"Client".equals(k.from())) {
                used.add(k.from());
            }
            if (!"Client".equals(k.to())) {
                used.add(k.to());
            }
        });
        Map<String, Integer> simpleCount = new LinkedHashMap<>();
        used.forEach(u -> simpleCount.merge(shortenName(u), 1, Integer::sum));
        StringBuilder sb = new StringBuilder("sequenceDiagram\n    actor Client\n");
        int n = 0;
        for (String p : used) {
            n++;
            String alias = (simpleCount.get(shortenName(p)) > 1 ? p : shortenName(p)).replaceAll("[^A-Za-z0-9_ ]", "_").trim();
            sb.append("    participant ").append(MermaidRenderer.id(p)).append(" as ")
                    .append(alias.isEmpty() ? "P" + n : alias).append('\n');
        }
        List<String> uncertain = new ArrayList<>(det.uncertain());
        sb.append("    Client->>").append(MermaidRenderer.id(controller)).append(": ")
                .append(clean(ep.get("method") + " " + ep.get("path"))).append('\n');
        for (Kept k : kept) {
            String f = "Client".equals(k.from()) ? "Client" : MermaidRenderer.id(k.from());
            String t = "Client".equals(k.to()) ? "Client" : MermaidRenderer.id(k.to());
            sb.append("    ").append(f).append("->>").append(t).append(": ").append(k.message()).append('\n');
            if (k.uncertain()) {
                sb.append("    Note over ").append(t).append(": incertain\n");
                String u = shortenName(k.from()) + " -> " + shortenName(k.to()) + " : " + k.message();
                if (!uncertain.contains(u)) {
                    uncertain.add(u);
                }
            }
        }
        res.put("mermaid", sb.toString());
        res.put("uncertain", uncertain);
        res.put("aiFormatted", true);
        res.put("title", clean(seq.title()));
        store.put(id, "SEQUENCE", Long.toString(endpointId), json.writeValueAsString(res));
        return json.valueToTree(res);
    }

    private JsonNode deterministic(MermaidRenderer.Sequence det, Map<String, Object> ep) {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("mermaid", det.mermaid());
        res.put("uncertain", det.uncertain());
        res.put("aiFormatted", false);
        res.put("title", ep.get("method") + " " + ep.get("path"));
        return json.valueToTree(res);
    }

    /** Participant par fqn exact, ou par nom simple s'il est unique dans la chaîne ; jamais de rattachement ambigu. */
    private static String resolve(String name, Set<String> fqns) {
        String n = name == null ? "" : name.trim();
        if ("Client".equalsIgnoreCase(n)) {
            return "Client";
        }
        if (fqns.contains(n)) {
            return n;
        }
        List<String> m = fqns.stream().filter(f -> shortenName(f).equals(n)).toList();
        return m.size() == 1 ? m.get(0) : null;
    }

    static String clean(String s) {
        String t = s == null ? "" : s.replaceAll("[\\p{Cntrl}\\u2028\\u2029;#<>]", "").trim();
        if (t.length() > 120) {
            t = t.substring(0, 120).trim();
        }
        return t.isEmpty() ? "appel" : t;
    }

    private static String shortenName(String fqn) {
        int i = fqn.lastIndexOf('.');
        return i < 0 ? fqn : fqn.substring(i + 1);
    }
}
