package com.neosoft.neoanalyzer.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@TestPropertySource(properties = { "LLM_BASE_URL=http://llm.test/v1", "LLM_MODEL=test-model", "LLM_RETRY_BASE_MS=1" })
class LlmClientTest {

	record Answer(@NotBlank String title, int score) {
	}

	private static final String URL = "http://llm.test/v1/chat/completions";
	private static final AtomicLong IDS = new AtomicLong(System.nanoTime());

	@Autowired
	JsonMapper mapper;
	@Autowired
	Validator validator;
	@Autowired
	LlmCallLog callLog;
	@Autowired
	JdbcTemplate jdbc;

	private record Fixture(LlmClient client, MockRestServiceServer server) {
	}

	private Fixture fixture(String baseUrl, String model, int contextTokens) {
		RestClient.Builder builder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		LlmClient client = new LlmClient(builder, mapper, validator, new TokenBudget(contextTokens, 100), callLog,
				baseUrl, "sk-test-secret-key-9f2", model, "", true, 5, 1, false);
		return new Fixture(client, server);
	}

	private Fixture fixture() {
		return fixture("http://llm.test/v1", "test-model", 32000);
	}

	private static String completion(String content) {
		return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":"
				+ new JsonMapper().writeValueAsString(content)
				+ "}}],\"usage\":{\"prompt_tokens\":11,\"completion_tokens\":7}}";
	}

	private List<Map<String, Object>> rows(long analysisId) {
		return jdbc.queryForList("SELECT * FROM llm_calls WHERE analysis_id = ? ORDER BY id", analysisId);
	}

	@Test
	void chatSucceedsAndLogsCall() {
		long id = IDS.incrementAndGet();
		Fixture f = fixture();
		f.server().expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
				.andExpect(header("Authorization", "Bearer sk-test-secret-key-9f2"))
				.andRespond(withSuccess(completion("Bonjour"), MediaType.APPLICATION_JSON));

		String out = f.client().chat(List.of(ChatMessage.user("Salut, token=abcdefghijk")),
				new LlmCallContext(id, "TEST"));

		assertThat(out).isEqualTo("Bonjour");
		f.server().verify();
		List<Map<String, Object>> rows = rows(id);
		assertThat(rows).hasSize(1);
		assertThat(rows.get(0)).containsEntry("status", "OK").containsEntry("prompt_tokens", 11)
				.containsEntry("completion_tokens", 7).containsEntry("model", "test-model");
		assertThat((String) rows.get(0).get("prompt_excerpt")).doesNotContain("abcdefghijk");
	}

	@Test
	void chatJsonRetriesOnceThenSucceeds() {
		long id = IDS.incrementAndGet();
		Fixture f = fixture();
		f.server().expect(requestTo(URL)).andRespond(withSuccess(completion("pas du json"), MediaType.APPLICATION_JSON));
		f.server().expect(requestTo(URL)).andRespond(withSuccess(
				completion("```json\n{\"title\":\"ok\",\"score\":3,\"extra\":1}\n```"), MediaType.APPLICATION_JSON));

		Answer a = f.client().chatJson(List.of(ChatMessage.user("q")), Answer.class, new LlmCallContext(id, "TEST"));

		assertThat(a).isEqualTo(new Answer("ok", 3));
		assertThat(rows(id)).extracting(r -> r.get("status")).containsExactly("INVALID_RETRY", "OK");
	}

	@Test
	void retryTruncatesPreviousAnswerToStayInBudget() {
		long id = IDS.incrementAndGet();
		RestClient.Builder builder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		LlmClient client = new LlmClient(builder, mapper, validator, new TokenBudget(600, 50), callLog,
				"http://llm.test/v1", "", "test-model", "", true, 5, 1, false);
		String big = "y".repeat(3600) + "MARQUEUR_FIN";
		server.expect(requestTo(URL))
				.andRespond(withSuccess(completion("invalide " + big), MediaType.APPLICATION_JSON));
		server.expect(requestTo(URL)).andExpect(content().string(allOf(
				containsString("[réponse précédente tronquée]"), not(containsString("MARQUEUR_FIN")))))
				.andRespond(withSuccess(completion("{\"title\":\"ok\",\"score\":1}"), MediaType.APPLICATION_JSON));

		Answer a = client.chatJson(List.of(ChatMessage.user("q")), Answer.class, new LlmCallContext(id, "TEST"));

		assertThat(a.title()).isEqualTo("ok");
		server.verify();
	}

	@Test
	void exposesSchemaInstructionTokenCost() {
		Fixture f = fixture();
		assertThat(f.client().schemaInstructionTokens(Answer.class)).isGreaterThan(0);
	}

	@Test
	void truncatedFinishReasonThrowsExplicitException() {
		long id = IDS.incrementAndGet();
		Fixture f = fixture();
		f.server().expect(requestTo(URL)).andExpect(content().string(containsString("\"max_tokens\"")))
				.andRespond(withSuccess(
						"{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"{\\\"tit\"}}],"
								+ "\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":99}}",
						MediaType.APPLICATION_JSON));

		assertThatThrownBy(() -> f.client().chat(List.of(ChatMessage.user("q")), new LlmCallContext(id, "TEST")))
				.isInstanceOf(LlmException.class).hasMessageContaining("coupée");
		f.server().verify();
		assertThat(rows(id)).extracting(r -> r.get("status")).containsExactly("ERROR");
	}

	@Test
	void chatJsonFailsAfterTwoInvalidAnswers() {
		long id = IDS.incrementAndGet();
		Fixture f = fixture();
		f.server().expect(requestTo(URL)).andRespond(withSuccess(completion("{\"title\":\"\",\"score\":1}"),
				MediaType.APPLICATION_JSON));
		f.server().expect(requestTo(URL)).andRespond(withSuccess(completion("{\"score\":1}"),
				MediaType.APPLICATION_JSON));

		assertThatThrownBy(() -> f.client().chatJson(List.of(ChatMessage.user("q")), Answer.class,
				new LlmCallContext(id, "TEST"))).isInstanceOf(LlmException.class)
				.hasMessageStartingWith("Réponse du modèle invalide");
		assertThat(rows(id)).extracting(r -> r.get("status")).containsExactly("INVALID_RETRY", "INVALID");
	}

	@Test
	void retriesAfterServerError() {
		long id = IDS.incrementAndGet();
		Fixture f = fixture();
		f.server().expect(requestTo(URL)).andRespond(withServerError());
		f.server().expect(requestTo(URL)).andRespond(withSuccess(completion("ok"), MediaType.APPLICATION_JSON));

		assertThat(f.client().chat(List.of(ChatMessage.user("q")), new LlmCallContext(id, "TEST"))).isEqualTo("ok");
		f.server().verify();
		assertThat(rows(id)).extracting(r -> r.get("status")).containsExactly("OK");
	}

	@Test
	void givesUpAfterRepeatedServerErrors() {
		long id = IDS.incrementAndGet();
		Fixture f = fixture();
		for (int i = 0; i < 4; i++) {
			f.server().expect(requestTo(URL)).andRespond(withServerError());
		}

		assertThatThrownBy(() -> f.client().chat(List.of(ChatMessage.user("q")), new LlmCallContext(id, "TEST")))
				.isInstanceOf(LlmException.class);
		f.server().verify();
		assertThat(rows(id)).extracting(r -> r.get("status")).containsExactly("ERROR");
	}

	@Test
	void budgetExceededSendsNothing() {
		long id = IDS.incrementAndGet();
		Fixture f = fixture("http://llm.test/v1", "test-model", 1000);

		assertThatThrownBy(() -> f.client().chat(List.of(ChatMessage.user("x".repeat(5000))),
				new LlmCallContext(id, "TEST"))).isInstanceOf(TokenBudgetExceededException.class);
		f.server().verify();
		assertThat(rows(id)).extracting(r -> r.get("status")).containsExactly("BUDGET_EXCEEDED");
	}

	@Test
	void notConfiguredThrowsWithoutNetwork() {
		Fixture f = fixture("", "", 32000);

		assertThat(f.client().isConfigured()).isFalse();
		assertThatThrownBy(() -> f.client().chat(List.of(ChatMessage.user("q")), new LlmCallContext(null, "TEST")))
				.isInstanceOf(LlmException.class).hasMessageStartingWith("IA non configurée");
		assertThatThrownBy(() -> f.client().chatJson(List.of(ChatMessage.user("q")), Answer.class,
				new LlmCallContext(null, "TEST"))).isInstanceOf(LlmException.class);
		f.server().verify();
	}

	@Test
	void embedLogsOkAndChecksBudget() {
		long id = IDS.incrementAndGet();
		RestClient.Builder builder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		LlmClient client = new LlmClient(builder, mapper, validator, new TokenBudget(1000, 100), callLog,
				"http://llm.test/v1", "", "test-model", "embed-model", true, 5, 1, false);
		server.expect(requestTo("http://llm.test/v1/embeddings")).andRespond(withSuccess(
				"{\"data\":[{\"embedding\":[0.5,1.5]}],\"usage\":{\"prompt_tokens\":3}}",
				MediaType.APPLICATION_JSON));

		float[] v = client.embed("bonjour", new LlmCallContext(id, "EMBED"));

		assertThat(v).containsExactly(0.5f, 1.5f);
		server.verify();
		assertThat(rows(id)).extracting(r -> r.get("status")).containsExactly("OK");
		assertThat(rows(id).get(0)).containsEntry("prompt_tokens", 3).containsEntry("model", "embed-model");

		long id2 = IDS.incrementAndGet();
		assertThatThrownBy(() -> client.embed("x".repeat(5000), new LlmCallContext(id2, "EMBED")))
				.isInstanceOf(TokenBudgetExceededException.class);
		assertThat(rows(id2)).extracting(r -> r.get("status")).containsExactly("BUDGET_EXCEEDED");
	}

	@Test
	void nullContextIsAccepted() {
		Fixture f = fixture();
		f.server().expect(requestTo(URL)).andRespond(withSuccess(completion("ok"), MediaType.APPLICATION_JSON));
		assertThat(f.client().chat(List.of(ChatMessage.user("q")), null)).isEqualTo("ok");
	}
}
