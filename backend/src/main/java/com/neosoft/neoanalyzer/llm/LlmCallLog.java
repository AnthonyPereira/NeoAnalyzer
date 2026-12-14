package com.neosoft.neoanalyzer.llm;

import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Journal des appels au modèle (table llm_calls). */
@Repository
public class LlmCallLog {

	public record Call(long id, String purpose, String model, Integer promptTokens, Integer completionTokens,
			Long durationMs, String status, String error, String createdAt) {
	}

	public record Totals(long count, long promptTokens, long completionTokens, long durationMs) {
	}

	private final JdbcTemplate jdbc;

	public LlmCallLog(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public void insert(Long analysisId, String purpose, String model, Integer promptTokens,
			Integer completionTokens, long durationMs, String status, String error, String promptExcerpt) {
		jdbc.update("""
				INSERT INTO llm_calls(analysis_id, purpose, model, prompt_tokens, completion_tokens, duration_ms,
				  status, error, prompt_excerpt, created_at) VALUES (?,?,?,?,?,?,?,?,?,?)""",
				analysisId, purpose, model, promptTokens, completionTokens, durationMs, status, error,
				promptExcerpt, Instant.now().toString());
	}

	public List<Call> findByAnalysis(long analysisId) {
		return jdbc.query("""
				SELECT id, purpose, model, prompt_tokens, completion_tokens, duration_ms, status, error, created_at
				FROM llm_calls WHERE analysis_id = ? ORDER BY id""", (rs, i) -> new Call(rs.getLong("id"),
				rs.getString("purpose"), rs.getString("model"), (Integer) rs.getObject("prompt_tokens"),
				(Integer) rs.getObject("completion_tokens"), (Long) rs.getObject("duration_ms"),
				rs.getString("status"), rs.getString("error"), rs.getString("created_at")), analysisId);
	}

	/** Totaux d'une analyse, ou de toutes si analysisId est null. */
	public Totals totals(Long analysisId) {
		String sql = """
				SELECT COUNT(*), COALESCE(SUM(prompt_tokens),0), COALESCE(SUM(completion_tokens),0),
				  COALESCE(SUM(duration_ms),0) FROM llm_calls""" + (analysisId == null ? "" : " WHERE analysis_id = ?");
		return jdbc.queryForObject(sql, (rs, i) -> new Totals(rs.getLong(1), rs.getLong(2), rs.getLong(3),
				rs.getLong(4)), analysisId == null ? new Object[0] : new Object[] { analysisId });
	}
}
