package com.neosoft.neoanalyzer.llm;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class LlmController {

	private final LlmClient llm;
	private final LlmCallLog callLog;

	public LlmController(LlmClient llm, LlmCallLog callLog) {
		this.llm = llm;
		this.callLog = callLog;
	}

	@GetMapping("/health")
	public Map<String, Object> health() {
		return Map.of("status", "UP", "llmConfigured", llm.isConfigured(), "model", llm.model(),
				"contextTokens", llm.contextTokens());
	}

	public record CallsResponse(List<LlmCallLog.Call> calls, LlmCallLog.Totals totals) {
	}

	@GetMapping("/analyses/{id}/llm-calls")
	public CallsResponse calls(@PathVariable long id) {
		return new CallsResponse(callLog.findByAnalysis(id), callLog.totals(id));
	}

	@GetMapping("/llm/stats")
	public LlmCallLog.Totals stats() {
		return callLog.totals(null);
	}
}
