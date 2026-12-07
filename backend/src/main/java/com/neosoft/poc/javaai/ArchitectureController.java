package com.neosoft.poc.javaai;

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

import com.neosoft.poc.common.NotFoundException;
import com.neosoft.poc.javaai.SequenceSteps.SeqStep;
import com.neosoft.poc.javaanalysis.JavaQueries;
import com.neosoft.poc.javaanalysis.JavaQueries.CallRow;
import com.neosoft.poc.llm.ChatMessage;
import com.neosoft.poc.llm.LlmCallContext;
import com.neosoft.poc.llm.LlmClient;
import com.neosoft.poc.llm.LlmException;
import com.neosoft.poc.llm.TokenBudget;
import com.neosoft.poc.uml.MermaidRenderer;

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

        // participants de la chaîne : nom simple -> fqn
        Set<String> fqns = new LinkedHashSet<>();
        fqns.add(controller);
        for (CallRow c : calls) {
            fqns.add(c.fromFqn());
            if (c.toFqn() != null) {
                fqns.add(c.toFqn());
            }
        }
        Map<String, String> byName = new LinkedHashMap<>();
        fqns.forEach(f -> byName.putIfAbsent(simple(f), f));
        fqns.forEach(f -> byName.putIfAbsent(f, f));

        Map<String, Object> res = new LinkedHashMap<>();
        if (calls.isEmpty()) {
            res.put("mermaid", det.mermaid());
            res.put("uncertain", det.uncertain());
            res.put("aiFormatted", false);
            res.put("title", ep.get("method") + " " + ep.get("path"));
            return json.valueToTree(res);
        }
        StringBuilder in = new StringBuilder("Endpoint : " + ep.get("method") + " " + ep.get("path") + " -> "
                + simple(controller) + "." + ep.get("handler") + "\nParticipants : "
                + fqns.stream().map(ArchitectureController::simple).collect(Collectors.joining(", ")) + "\nAppels :\n");
        for (CallRow c : calls) {
            in.append("- ").append(simple(c.fromFqn())).append('.').append(c.fromMethod()).append(" -> ")
                    .append(c.toFqn() == null ? "?" : simple(c.toFqn())).append('.').append(c.toMethod())
                    .append(c.resolved() ? "" : " (incertain)").append('\n');
        }
        String input = TokenBudget.pack(List.of(in.toString()), Math.max(500, budget.inputBudget() - 600)).get(0);
        SequenceSteps seq = llm.chatJson(List.of(ChatMessage.system(SYSTEM), ChatMessage.user(input)),
                SequenceSteps.class, new LlmCallContext(id, "sequence-" + endpointId));

        // paires dont tous les appels sont non résolus
        Map<String, Boolean> pairResolved = new LinkedHashMap<>();
        for (CallRow c : calls) {
            if (c.toFqn() != null) {
                pairResolved.merge(c.fromFqn() + ">" + c.toFqn(), c.resolved(), Boolean::logicalOr);
            }
        }
        Map<String, String> ids = new LinkedHashMap<>();
        StringBuilder sb = new StringBuilder("sequenceDiagram\n    actor Client\n");
        List<String> body = new ArrayList<>();
        List<String> uncertain = new ArrayList<>(det.uncertain());
        String ctrlId = MermaidRenderer.id(controller);
        Set<String> used = new LinkedHashSet<>();
        used.add(controller);
        body.add("    Client->>" + ctrlId + ": " + clean(ep.get("method") + " " + ep.get("path")));
        for (SeqStep s : seq.steps()) {
            String from = "Client".equalsIgnoreCase(s.from().trim()) ? "Client" : byName.get(s.from().trim());
            String to = "Client".equalsIgnoreCase(s.to().trim()) ? "Client" : byName.get(s.to().trim());
            if (from == null || to == null) {
                continue; // participant inventé : étape retirée
            }
            boolean unc = s.uncertain() || Boolean.FALSE.equals(pairResolved.get(from + ">" + to));
            if (!"Client".equals(from)) {
                used.add(from);
            }
            if (!"Client".equals(to)) {
                used.add(to);
            }
            String f = "Client".equals(from) ? "Client" : MermaidRenderer.id(from);
            String t = "Client".equals(to) ? "Client" : MermaidRenderer.id(to);
            body.add("    " + f + "->>" + t + ": " + clean(s.message()));
            if (unc) {
                body.add("    Note over " + t + ": incertain");
                String u = simple(from) + " -> " + simple(to) + " : " + clean(s.message());
                if (!uncertain.contains(u)) {
                    uncertain.add(u);
                }
            }
        }
        for (String p : used) {
            sb.append("    participant ").append(MermaidRenderer.id(p)).append(" as ")
                    .append(simple(p).replaceAll("[^A-Za-z0-9_ ]", "")).append('\n');
        }
        body.forEach(l -> sb.append(l).append('\n'));
        res.put("mermaid", sb.toString());
        res.put("uncertain", uncertain);
        res.put("aiFormatted", true);
        res.put("title", seq.title());
        store.put(id, "SEQUENCE", Long.toString(endpointId), json.writeValueAsString(res));
        return json.valueToTree(res);
    }

    private static String clean(String s) {
        return s.replaceAll("[;#\\r\\n]+", " ").trim();
    }

    private static String simple(String fqn) {
        int i = fqn.lastIndexOf('.');
        return i < 0 ? fqn : fqn.substring(i + 1);
    }
}
