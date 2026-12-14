package com.neosoft.neoanalyzer.llm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = { "LLM_BASE_URL=http://llm.test/v1", "LLM_MODEL=test-model",
		"LLM_CONTEXT_TOKENS=12345", "LLM_RETRY_BASE_MS=1" })
class HealthTest {

	@Autowired
	MockMvc mvc;

	@Test
	void healthReportsLlmConfiguration() throws Exception {
		mvc.perform(get("/api/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"))
				.andExpect(jsonPath("$.llmConfigured").value(true)).andExpect(jsonPath("$.model").value("test-model"))
				.andExpect(jsonPath("$.contextTokens").value(12345));
	}

	@Test
	void llmCallsOfUnknownAnalysisIsEmpty() throws Exception {
		mvc.perform(get("/api/analyses/987654321/llm-calls")).andExpect(status().isOk())
				.andExpect(jsonPath("$.calls").isEmpty()).andExpect(jsonPath("$.totals.count").value(0));
		mvc.perform(get("/api/llm/stats")).andExpect(status().isOk()).andExpect(jsonPath("$.count").exists());
	}

	@Test
	void unknownRouteReturnsJsonError() throws Exception {
		mvc.perform(get("/api/nope")).andExpect(status().isNotFound()).andExpect(jsonPath("$.error").exists());
	}
}
