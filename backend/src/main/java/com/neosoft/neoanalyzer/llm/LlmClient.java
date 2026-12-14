package com.neosoft.neoanalyzer.llm;

import java.lang.reflect.RecordComponent;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.neosoft.neoanalyzer.security.SecretMasker;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Client unique du modèle (endpoint compatible OpenAI). Tout appel au modèle passe par ici :
 * contrôle du budget de tokens, reprises, validation JSON et journalisation dans llm_calls.
 */
@Service
public class LlmClient {

	private static final Logger log = LoggerFactory.getLogger(LlmClient.class);
	private static final int MAX_RETRIES = 3;
	private static final long MAX_RETRY_AFTER_MS = 60_000;
	private static final Pattern FENCE = Pattern.compile("```(?:json)?\\s*(.*?)```",
			Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

	private record Reply(String content, int promptTokens, int completionTokens, long durationMs) {
	}

	private record Parsed<T>(T value, String error) {
	}

	private record Config(RestClient http, String baseUrl, String apiKey, String model, String embeddingsModel,
			boolean jsonMode) {
	}

	private final RestClient.Builder builder;
	private final JsonMapper mapper;
	private final Validator validator;
	private final TokenBudget budget;
	private final LlmCallLog callLog;
	private final long retryBaseMs;
	private final boolean applyTimeout;
	private volatile Config config;

	@Autowired
	public LlmClient(RestClient.Builder builder, JsonMapper mapper, Validator validator, TokenBudget budget,
			LlmCallLog callLog, @Value("${LLM_BASE_URL:}") String baseUrl, @Value("${LLM_API_KEY:}") String apiKey,
			@Value("${LLM_MODEL:}") String model, @Value("${EMBEDDINGS_MODEL:}") String embeddingsModel,
			@Value("${LLM_JSON_MODE:true}") boolean jsonMode, @Value("${LLM_TIMEOUT_SECONDS:60}") int timeoutSeconds,
			@Value("${LLM_RETRY_BASE_MS:1000}") long retryBaseMs) {
		this(builder, mapper, validator, budget, callLog, baseUrl, apiKey, model, embeddingsModel, jsonMode,
				timeoutSeconds, retryBaseMs, true);
	}

	/** applyTimeout=false : conserve la fabrique de requêtes du builder (tests avec MockRestServiceServer). */
	LlmClient(RestClient.Builder builder, JsonMapper mapper, Validator validator, TokenBudget budget,
			LlmCallLog callLog, String baseUrl, String apiKey, String model, String embeddingsModel,
			boolean jsonMode, int timeoutSeconds, long retryBaseMs, boolean applyTimeout) {
		this.builder = builder;
		this.mapper = mapper.rebuild().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
		this.validator = validator;
		this.budget = budget;
		this.callLog = callLog;
		this.retryBaseMs = retryBaseMs;
		this.applyTimeout = applyTimeout;
		this.config = build(baseUrl, apiKey, model, embeddingsModel, jsonMode, timeoutSeconds);
	}

	/** Reconstruit le RestClient à partir d'un clone propre du builder ; fabrique avec délai seulement si applyTimeout. */
	private Config build(String baseUrl, String apiKey, String model, String embeddingsModel, boolean jsonMode,
			int timeoutSeconds) {
		RestClient.Builder b = builder.clone();
		if (applyTimeout) {
			JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
					HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(timeoutSeconds)).build());
			factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
			b.requestFactory(factory);
		}
		return new Config(b.build(),
				baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", ""),
				apiKey == null ? "" : apiKey.trim(),
				model == null ? "" : model.trim(),
				embeddingsModel == null ? "" : embeddingsModel.trim(),
				jsonMode);
	}

	/** Change la configuration du modèle sans redémarrer l'application. */
	public void reconfigure(String baseUrl, String apiKey, String model, String embeddingsModel, boolean jsonMode,
			int timeoutSeconds) {
		config = build(baseUrl, apiKey, model, embeddingsModel, jsonMode, timeoutSeconds);
	}

	public boolean isConfigured() {
		Config c = config;
		return !c.baseUrl().isEmpty() && !c.model().isEmpty();
	}

	public String model() {
		return config.model();
	}

	public int contextTokens() {
		return budget.contextTokens();
	}

	public boolean embeddingsAvailable() {
		Config c = config;
		return !c.baseUrl().isEmpty() && !c.embeddingsModel().isEmpty();
	}

	public String chat(List<ChatMessage> messages, LlmCallContext ctx) {
		ctx = orDefault(ctx);
		requireConfigured();
		Config c = config;
		Reply reply = complete(c, messages, false, ctx);
		record(c.model(), ctx, messages, reply, "OK", null);
		return reply.content();
	}

	public <T> T chatJson(List<ChatMessage> messages, Class<T> type, LlmCallContext ctx) {
		ctx = orDefault(ctx);
		requireConfigured();
		Config c = config;
		List<ChatMessage> sent = withSchemaInstruction(messages, type);
		Reply reply = complete(c, sent, c.jsonMode(), ctx);
		Parsed<T> parsed = parse(reply.content(), type);
		if (parsed.error() == null) {
			record(c.model(), ctx, sent, reply, "OK", null);
			return parsed.value();
		}
		record(c.model(), ctx, sent, reply, "INVALID_RETRY", parsed.error());
		List<ChatMessage> retry = buildRetryMessages(sent, reply.content(), parsed.error());
		Reply second = complete(c, retry, c.jsonMode(), ctx);
		Parsed<T> parsed2 = parse(second.content(), type);
		if (parsed2.error() == null) {
			record(c.model(), ctx, retry, second, "OK", null);
			return parsed2.value();
		}
		record(c.model(), ctx, retry, second, "INVALID", parsed2.error());
		throw new LlmException("Réponse du modèle invalide : " + parsed2.error());
	}

	public float[] embed(String text, LlmCallContext ctx) {
		Config c = config;
		if (c.baseUrl().isEmpty() || c.embeddingsModel().isEmpty()) {
			throw new LlmException("Embeddings non configurés : renseigner LLM_BASE_URL et EMBEDDINGS_MODEL dans .env");
		}
		ctx = orDefault(ctx);
		List<ChatMessage> msgs = List.of(ChatMessage.user(text));
		String excerpt = excerpt(msgs);
		int estimated = TokenBudget.estimate(msgs);
		checkBudget(c.model(), estimated, ctx, excerpt);
		Map<String, Object> body = Map.of("model", c.embeddingsModel(), "input", text);
		long start = System.currentTimeMillis();
		JsonNode json = post(c, "/embeddings", body, c.embeddingsModel(), ctx, excerpt, estimated);
		long duration = System.currentTimeMillis() - start;
		JsonNode vector = json.path("data").path(0).path("embedding");
		if (!vector.isArray() || vector.isEmpty()) {
			callLog.insert(ctx.analysisId(), ctx.purpose(), c.embeddingsModel(), estimated, null, duration, "ERROR",
					"Réponse d'embeddings illisible", excerpt);
			throw new LlmException("Réponse d'embeddings illisible");
		}
		float[] result = new float[vector.size()];
		for (int i = 0; i < result.length; i++) {
			result[i] = (float) vector.get(i).asDouble();
		}
		callLog.insert(ctx.analysisId(), ctx.purpose(), c.embeddingsModel(),
				json.path("usage").path("prompt_tokens").asInt(estimated), null, duration, "OK", null, excerpt);
		return result;
	}

	// ---------------------------------------------------------------- interne

	private void requireConfigured() {
		if (!isConfigured()) {
			throw new LlmException("IA non configurée : renseigner LLM_BASE_URL et LLM_MODEL dans .env");
		}
	}

	/** Contrôle du budget, envoi (avec reprises), lecture de la réponse. Journalise seulement les échecs. */
	private Reply complete(Config c, List<ChatMessage> messages, boolean json, LlmCallContext ctx) {
		String excerpt = excerpt(messages);
		int estimated = TokenBudget.estimate(messages);
		checkBudget(c.model(), estimated, ctx, excerpt);
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("model", c.model());
		body.put("messages", messages.stream().map(m -> Map.of("role", m.role(), "content", m.content())).toList());
		body.put("temperature", 0.1);
		body.put("max_tokens", budget.outputReserve());
		if (json) {
			body.put("response_format", Map.of("type", "json_object"));
		}
		long start = System.currentTimeMillis();
		JsonNode root = post(c, "/chat/completions", body, c.model(), ctx, excerpt, estimated);
		long duration = System.currentTimeMillis() - start;
		if ("length".equals(root.path("choices").path(0).path("finish_reason").asString(""))) {
			callLog.insert(ctx.analysisId(), ctx.purpose(), c.model(), estimated, null, duration, "ERROR",
					"Réponse coupée (finish_reason=length)", excerpt);
			throw new LlmException("Réponse du modèle coupée : limite de tokens de sortie atteinte");
		}
		JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
		if (!contentNode.isString()) {
			callLog.insert(ctx.analysisId(), ctx.purpose(), c.model(), estimated, null, duration, "ERROR",
					"Réponse du modèle illisible", excerpt);
			throw new LlmException("Réponse du modèle illisible");
		}
		String content = contentNode.asString();
		JsonNode usage = root.path("usage");
		int promptTokens = usage.path("prompt_tokens").asInt(estimated);
		int completionTokens = usage.path("completion_tokens").asInt(TokenBudget.estimate(content));
		return new Reply(content, promptTokens, completionTokens, duration);
	}

	private void checkBudget(String model, int estimated, LlmCallContext ctx, String excerpt) {
		if (estimated > budget.inputBudget()) {
			String msg = "Budget de tokens dépassé : " + estimated + " estimés pour " + budget.inputBudget()
					+ " autorisés";
			callLog.insert(ctx.analysisId(), ctx.purpose(), model, estimated, null, 0, "BUDGET_EXCEEDED", msg,
					excerpt);
			throw new TokenBudgetExceededException(msg);
		}
	}

	private static LlmCallContext orDefault(LlmCallContext ctx) {
		return ctx == null ? new LlmCallContext(null, "inconnu") : ctx;
	}

	/** POST avec 3 reprises (réseau, 5xx, 429). En cas d'échec final : ligne ERROR + LlmException. */
	private JsonNode post(Config c, String path, Object body, String modelName, LlmCallContext ctx, String excerpt,
			int estimatedTokens) {
		try {
			return postWithRetries(c, path, body, modelName, ctx, excerpt, estimatedTokens);
		}
		catch (IllegalArgumentException e) {
			// Ne jamais recopier le message ni la cause : ils peuvent contenir la clé ou l'URL configurée.
			fail(ctx, modelName, estimatedTokens, System.currentTimeMillis(), excerpt, "configuration invalide");
			throw new LlmException("Appel au modèle impossible : configuration invalide");
		}
	}

	private JsonNode postWithRetries(Config c, String path, Object body, String modelName, LlmCallContext ctx,
			String excerpt, int estimatedTokens) {
		String payload = mapper.writeValueAsString(body);
		long start = System.currentTimeMillis();
		String lastError = "erreur inconnue";
		boolean quota = false;
		for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
			long waitMs = retryBaseMs << attempt;
			try {
				RestClient.RequestBodySpec req = c.http().post().uri(c.baseUrl() + path)
						.contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON);
				if (!c.apiKey().isEmpty()) {
					req = req.header("Authorization", "Bearer " + c.apiKey());
				}
				String response = req.body(payload).retrieve().body(String.class);
				if (response == null || response.isBlank()) {
					fail(ctx, modelName, estimatedTokens, start, excerpt, "réponse vide");
					throw new LlmException("Réponse du modèle vide");
				}
				return mapper.readTree(response);
			}
			catch (RestClientResponseException e) {
				int status = e.getStatusCode().value();
				boolean retriable = status == 429 || status >= 500;
				if (!retriable) {
					fail(ctx, modelName, estimatedTokens, start, excerpt, "HTTP " + status);
					throw new LlmException("Appel au modèle refusé (HTTP " + status + ")");
				}
				quota = status == 429;
				lastError = "HTTP " + status;
				String retryAfter = e.getResponseHeaders() == null ? null
						: e.getResponseHeaders().getFirst("Retry-After");
				waitMs = retryAfterMs(retryAfter, waitMs);
			}
			catch (ResourceAccessException e) {
				quota = false;
				lastError = "erreur réseau : " + e.getClass().getSimpleName();
			}
			catch (RestClientException e) {
				fail(ctx, modelName, estimatedTokens, start, excerpt, "erreur HTTP : " + e.getClass().getSimpleName());
				throw new LlmException("Appel au modèle impossible (" + e.getClass().getSimpleName() + ")");
			}
			catch (JacksonException e) {
				fail(ctx, modelName, estimatedTokens, start, excerpt, "réponse non JSON");
				throw new LlmException("Réponse du modèle illisible");
			}
			if (attempt < MAX_RETRIES) {
				log.warn("Appel au modèle en échec ({}), reprise {}/{}", lastError, attempt + 1, MAX_RETRIES);
				try {
					sleep(waitMs);
				}
				catch (LlmException e) {
					fail(ctx, modelName, estimatedTokens, start, excerpt, "appel interrompu");
					throw e;
				}
			}
		}
		fail(ctx, modelName, estimatedTokens, start, excerpt, lastError);
		throw new LlmException(quota ? "Quota du modèle atteint (HTTP 429), réessayer plus tard"
				: "Le modèle est injoignable après " + MAX_RETRIES + " reprises (" + lastError + ")");
	}

	private void fail(LlmCallContext ctx, String modelName, int estimatedTokens, long start, String excerpt,
			String error) {
		callLog.insert(ctx.analysisId(), ctx.purpose(), modelName, estimatedTokens < 0 ? null : estimatedTokens,
				null, System.currentTimeMillis() - start, "ERROR", error, excerpt);
	}

	private static long retryAfterMs(String header, long fallback) {
		if (header == null) {
			return fallback;
		}
		try {
			return Math.min(MAX_RETRY_AFTER_MS, Math.max(0, Long.parseLong(header.trim()) * 1000));
		}
		catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static void sleep(long ms) {
		try {
			Thread.sleep(ms);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new LlmException("Appel au modèle interrompu");
		}
	}

	private void record(String model, LlmCallContext ctx, List<ChatMessage> sent, Reply reply, String status,
			String error) {
		callLog.insert(ctx.analysisId(), ctx.purpose(), model, reply.promptTokens(), reply.completionTokens(),
				reply.durationMs(), status, error, excerpt(sent));
	}

	/** 2000 premiers caractères du prompt, secrets masqués. */
	private static String excerpt(List<ChatMessage> messages) {
		String prompt = messages.stream().map(m -> m.role() + " : " + m.content())
				.collect(Collectors.joining("\n"));
		String masked = SecretMasker.maskInText(prompt);
		return masked.length() <= 2000 ? masked : masked.substring(0, 2000);
	}

	/** Relance après JSON invalide : la réponse précédente est tronquée (ou omise) pour tenir dans le budget. */
	private List<ChatMessage> buildRetryMessages(List<ChatMessage> sent, String previous, String error) {
		String ask = "Ta réponse précédente est invalide : " + error
				+ ". Réponds à nouveau uniquement avec un objet JSON valide conforme au schéma.";
		List<ChatMessage> retry = new ArrayList<>(sent);
		int room = budget.inputBudget() - TokenBudget.estimate(sent) - TokenBudget.estimate(ask) - 8;
		if (room < 20) {
			retry.add(ChatMessage.user(ask));
			return retry;
		}
		String prev = previous;
		if (TokenBudget.estimate(prev) > room) {
			prev = prev.substring(0, Math.min(prev.length(), Math.max(0, room * 3 - 40)))
					+ "\n[réponse précédente tronquée]";
		}
		retry.add(ChatMessage.assistant(prev));
		retry.add(ChatMessage.user(ask));
		return retry;
	}

	/** Coût en tokens de l'instruction de schéma ajoutée par chatJson pour ce type de sortie. */
	public int schemaInstructionTokens(Class<?> type) {
		return TokenBudget.estimate(schemaInstruction(type));
	}

	private static String schemaInstruction(Class<?> type) {
		return "Réponds uniquement avec un objet JSON valide conforme à ce schéma : " + describe(type);
	}

	private <T> List<ChatMessage> withSchemaInstruction(List<ChatMessage> messages, Class<T> type) {
		String instruction = schemaInstruction(type);
		List<ChatMessage> result = new ArrayList<>(messages);
		if (!result.isEmpty() && "system".equals(result.get(0).role())) {
			result.set(0, ChatMessage.system(result.get(0).content() + "\n\n" + instruction));
		}
		else {
			result.add(0, ChatMessage.system(instruction));
		}
		return result;
	}

	private static String describe(Class<?> type) {
		Map<String, String> fields = new LinkedHashMap<>();
		if (type.isRecord()) {
			for (RecordComponent c : type.getRecordComponents()) {
				fields.put(c.getName(), shortenName(c.getGenericType().getTypeName()));
			}
		}
		else {
			for (var f : type.getDeclaredFields()) {
				if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
					fields.put(f.getName(), shortenName(f.getGenericType().getTypeName()));
				}
			}
		}
		return fields.entrySet().stream().map(e -> "\"" + e.getKey() + "\": " + e.getValue())
				.collect(Collectors.joining(", ", "{", "}"));
	}

	private static String shortenName(String typeName) {
		return typeName.replaceAll("[\\w$]+\\.", "");
	}

	private <T> Parsed<T> parse(String content, Class<T> type) {
		String text = content.trim();
		Matcher m = FENCE.matcher(text);
		if (m.find()) {
			text = m.group(1).trim();
		}
		T value;
		try {
			value = mapper.readValue(text, type);
		}
		catch (JacksonException e) {
			String msg = e.getOriginalMessage();
			return new Parsed<>(null, "JSON illisible : " + (msg.length() > 300 ? msg.substring(0, 300) : msg));
		}
		if (value == null) {
			return new Parsed<>(null, "JSON vide");
		}
		Set<ConstraintViolation<T>> violations = validator.validate(value);
		if (!violations.isEmpty()) {
			String msg = violations.stream().map(v -> v.getPropertyPath() + " " + v.getMessage()).sorted()
					.collect(Collectors.joining(" ; "));
			return new Parsed<>(null, msg);
		}
		return new Parsed<>(value, null);
	}
}
