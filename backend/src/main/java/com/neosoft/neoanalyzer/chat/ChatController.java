package com.neosoft.neoanalyzer.chat;

import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** E7-02 à E7-05 : POST /api/chat et GET /api/chat/suggestions. */
@RestController
@RequestMapping("/api/chat")
public class ChatController {

    public record ChatRequest(String question, Long analysisId) {
    }

    private final com.neosoft.neoanalyzer.demo.DemoChatFallback demo;
    private final JdbcTemplate jdbc;

    public ChatController(com.neosoft.neoanalyzer.demo.DemoChatFallback demo, JdbcTemplate jdbc) {
        this.demo = demo;
        this.jdbc = jdbc;
    }

    @PostMapping
    public ChatResponse chat(@RequestBody ChatRequest req) {
        String q = req.question() == null ? "" : req.question().trim();
        if (q.isEmpty()) {
            throw new IllegalArgumentException("La question ne peut pas être vide.");
        }
        if (q.length() > 1000) {
            throw new IllegalArgumentException("La question est trop longue (1000 caractères maximum).");
        }
        return demo.ask(q, req.analysisId());
    }

    @GetMapping("/suggestions")
    public List<String> suggestions(@RequestParam(required = false) Long analysisId) {
        List<String> out = new ArrayList<>();
        if (analysisId == null) {
            out.add("Quels projets utilisent Spring Boot ?");
            out.add("Quelle application gère les paiements ?");
            out.add("Quelles applis ont une dépendance vulnérable critique ?");
            out.add("Combien de dépôts sont analysés ?");
            return out;
        }
        List<String> entity = jdbc.queryForList("""
                SELECT name FROM java_types WHERE analysis_id = ? AND kind = 'CLASS'
                ORDER BY (annotations LIKE '%Entity%') DESC, COALESCE(fan_in,0) DESC, name LIMIT 1""", String.class, analysisId);
        if (!entity.isEmpty()) {
            out.add("Où est géré(e) " + entity.get(0) + " ?");
        }
        out.add("Quels sont les endpoints exposés ?");
        out.add("Comment est organisée l'architecture ?");
        out.add("Quelles failles critiques ont été détectées ?");
        List<String> calc = jdbc.queryForList("""
                SELECT name FROM java_members WHERE analysis_id = ? AND kind = 'METHOD'
                AND (name LIKE 'calculate%' OR name LIKE 'compute%') ORDER BY name LIMIT 1""", String.class, analysisId);
        if (!calc.isEmpty()) {
            out.add("Où est calculé " + calc.get(0) + " ?");
        }
        if (out.size() < 4) {
            out.add("Quelles dépendances principales utilise ce projet ?");
        }
        return out;
    }
}
