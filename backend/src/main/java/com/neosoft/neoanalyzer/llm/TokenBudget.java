package com.neosoft.neoanalyzer.llm;

import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Comptage prudent des tokens (3 caractères par token) et découpage en lots. */
@Component
public final class TokenBudget {

	static final String TRUNCATED = "[tronqué]";
	private static final String SEPARATOR = "\n\n";

	/** Configuration courante, remplacée atomiquement par reconfigure. */
	private record Config(int contextTokens, int outputReserve) {
	}

	private volatile Config config;

	public TokenBudget(@Value("${LLM_CONTEXT_TOKENS:32000}") int contextTokens,
			@Value("${LLM_OUTPUT_RESERVE:4000}") int outputReserve) {
		this.config = new Config(contextTokens, outputReserve);
	}

	/** Change la fenêtre de contexte et la réserve de sortie sans redémarrer l'application. */
	public void reconfigure(int contextTokens, int outputReserve) {
		config = new Config(contextTokens, outputReserve);
	}

	public static int estimate(String text) {
		return text == null ? 0 : (text.length() + 2) / 3;
	}

	/** Contenu des messages + 4 tokens de surcharge par message. */
	public static int estimate(List<ChatMessage> messages) {
		int total = 0;
		for (ChatMessage m : messages) {
			total += estimate(m.content()) + 4;
		}
		return total;
	}

	/** Regroupe des blocs en lots sous le budget ; un bloc trop gros est tronqué. */
	public static List<String> pack(List<String> items, int maxTokensPerChunk) {
		List<String> chunks = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		for (String raw : items) {
			String item = truncate(raw, maxTokensPerChunk);
			if (current.length() > 0
					&& estimate(current + SEPARATOR + item) > maxTokensPerChunk) {
				chunks.add(current.toString());
				current.setLength(0);
			}
			if (current.length() > 0) {
				current.append(SEPARATOR);
			}
			current.append(item);
		}
		if (current.length() > 0) {
			chunks.add(current.toString());
		}
		return chunks;
	}

	private static String truncate(String item, int maxTokens) {
		if (estimate(item) <= maxTokens) {
			return item;
		}
		int keep = Math.max(0, maxTokens * 3 - TRUNCATED.length() - 1 - 2);
		return item.substring(0, Math.min(keep, item.length())) + "\n" + TRUNCATED;
	}

	public int contextTokens() {
		return config.contextTokens();
	}

	/** Contexte - réserve de sortie - marge de 10 % du contexte. */
	public int inputBudget() {
		Config c = config;
		return Math.max(0, (int) (c.contextTokens() * 0.9) - c.outputReserve());
	}

	/** Réserve de tokens pour la réponse du modèle (envoyée comme max_tokens). */
	public int outputReserve() {
		return config.outputReserve();
	}
}
