package com.neosoft.neoanalyzer.javaai;

import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Lecture / écriture de la table ai_results (une ligne par analyse, kind et clé). */
@Component
public class AiStore {

    private final JdbcTemplate jdbc;

    public AiStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void put(long analysisId, String kind, String itemKey, String json) {
        jdbc.update("""
                INSERT INTO ai_results(analysis_id, kind, item_key, json, created_at) VALUES (?,?,?,?,?)
                ON CONFLICT(analysis_id, kind, item_key) DO UPDATE SET json = excluded.json, created_at = excluded.created_at""",
                analysisId, kind, itemKey, json, Instant.now().toString());
    }

    public String get(long analysisId, String kind, String itemKey) {
        List<String> l = jdbc.queryForList("SELECT json FROM ai_results WHERE analysis_id = ? AND kind = ? AND item_key = ?",
                String.class, analysisId, kind, itemKey);
        return l.isEmpty() ? null : l.get(0);
    }
}
