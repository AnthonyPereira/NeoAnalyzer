package com.neosoft.neoanalyzer.common;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Masquage des secrets (UI, logs, rapports, prompts de debug). */
public final class SecretMasker {

	private static final Pattern KEY_VALUE = Pattern.compile(
			"(?i)((?:password|passwd|secret|token|api[_-]?key)\\s*[=:]\\s*[\"']?)([^\\s\"',;]+)");
	private static final Pattern BEARER = Pattern.compile("(?i)(Authorization:\\s*Bearer\\s+)(\\S+)");
	private static final Pattern AWS = Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b");
	private static final Pattern SK = Pattern.compile("\\bsk-[A-Za-z0-9_-]{8,}");
	private static final Pattern GITHUB = Pattern.compile("\\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})");

	private SecretMasker() {
	}

	/** "sk-live-abc123def9f2" devient "sk-****9f2" ; moins de 12 caractères : "****". */
	public static String mask(String secret) {
		if (secret == null || secret.length() < 12) {
			return "****";
		}
		return secret.substring(0, 3) + "****" + secret.substring(secret.length() - 3);
	}

	public static String maskInText(String text) {
		if (text == null || text.isEmpty()) {
			return text;
		}
		String result = replace(KEY_VALUE, text, 2);
		result = replace(BEARER, result, 2);
		result = replace(AWS, result, 0);
		result = replace(SK, result, 0);
		return replace(GITHUB, result, 0);
	}

	private static String replace(Pattern pattern, String text, int group) {
		Matcher m = pattern.matcher(text);
		StringBuilder sb = new StringBuilder();
		while (m.find()) {
			String prefix = group == 0 ? "" : m.group(1);
			String masked = prefix + mask(m.group(group));
			m.appendReplacement(sb, Matcher.quoteReplacement(masked));
		}
		m.appendTail(sb);
		return sb.toString();
	}
}
