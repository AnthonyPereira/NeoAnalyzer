package com.neosoft.neoanalyzer.security;

import java.util.BitSet;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Masquage des secrets (UI, logs, rapports, prompts de debug) et liste unique des motifs de secrets.
 * Sur du code source, seuls les littéraux de chaîne, les affectations écrites dans un commentaire ou dans une
 * chaîne et les formats reconnaissables sont masqués ;
 * ailleurs (configuration, texte libre), la valeur affectée à une clé sensible est masquée.
 */
public final class SecretMasker {

	public static final Pattern AWS = Pattern.compile("\\b(?:AKIA|ASIA)[0-9A-Z]{16}\\b");
	public static final Pattern SK = Pattern.compile("\\bsk-[A-Za-z0-9_-]{16,}");
	private static final Pattern SK_SHORT = Pattern.compile("\\bsk-[A-Za-z0-9_-]{8,}");
	public static final Pattern GITHUB = Pattern.compile("\\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})");
	public static final Pattern GITLAB = Pattern.compile("\\bglpat-[A-Za-z0-9_-]{16,}");
	public static final Pattern JWT = Pattern
			.compile("\\beyJ[A-Za-z0-9_-]{10,}\\.eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}");
	/** Groupe 1 : mot de passe. */
	public static final Pattern URL_CREDS = Pattern
			.compile("[a-zA-Z][a-zA-Z0-9+.-]{0,30}://[^\\s/:@'\"]*:([^\\s/@'\"]+)@");

	private static final String SENSITIVE_WORDS =
			"password|passwd|pwd|secret|token|api[_-]?key|apikey|access[_-]?key|private[_-]?key|credentials?";
	/** Groupe 1 : clé, 2 : séparateur, 3 : guillemet ouvrant éventuel ; la valeur suit (voir {@link #findValueEnd}). */
	public static final Pattern KEY_VALUE = compileKeyValue(SENSITIVE_WORDS);
	/** Masquage élargi (plus large que la détection) : key, auth, signature, bearer. */
	private static final Pattern WIDE_KEY_VALUE = compileKeyValue(SENSITIVE_WORDS + "|key|auth|signature|bearer");

	private static final Pattern PEM = Pattern.compile(
			"(-----BEGIN (?:[A-Z]+ )*PRIVATE KEY(?: BLOCK)?-----)"
					+ "((?:\\s++|\\\\[nr]|[\"'+]|(?:Proc-Type|DEK-Info|Comment|Version):[^\\n\\\\]*+|[A-Za-z0-9+/=]++)*+)");
	/** Suite base64 du corps d'une clé ; groupe 1 : séquence \n littérale qui la précède. */
	private static final Pattern PEM_MATERIAL = Pattern.compile("(\\\\[nr])?+[A-Za-z0-9+/=]++");
	private static final Pattern AUTH_HEADER = Pattern.compile(
			"(?i)(authorization[\"']?\\s*[:=,]\\s*[\"']?(?:Bearer|Basic)\\s+)([^\\s\"',;]+)");
	private static final Pattern BEARER = Pattern.compile("(?i)(\\bBearer\\s+)([A-Za-z0-9._~+/=-]{8,})");
	private static final Pattern SPRING_DEFAULT = Pattern.compile(
			"(?i)\\$\\{[\\w.-]{0,80}?(?:" + SENSITIVE_WORDS + ")[\\w.-]{0,80}:([^}\\n\"]+)}");
	private static final Pattern QUERY_PARAM = Pattern.compile(
			"(?i)[?&;](?:password|pwd|secret|token|api_?key|access_token)=([^&;\\s\"']+)");

	private static final Pattern ALREADY_MASKED = Pattern.compile("\\*{4}|[^*]{3}\\*{4}[^*]{3}");
	private static final Pattern STRUCTURE_ONLY = Pattern.compile("[\\[\\]{}()|>+-]+");
	/** Ce qui suit un guillemet fermant dans une concaténation : ce n'est pas un littéral. */
	private static final Pattern CONCATENATION = Pattern.compile("(?:\\s+[+,).?:]|[,);]|[\"']\\s*[+,)]|\\+.*\\+$).*");
	private static final Pattern INTERPOLATION = Pattern.compile("\\$\\{[^}]*}");

	private static final Pattern CODE_FILE = Pattern.compile(
			".*\\.(java|kt|scala|groovy|ts|tsx|js|jsx|mjs|cjs|py|cs|go|rs|php|rb|swift|c|h|cpp|hpp|sql)");
	/** Langages où # ouvre un commentaire (et où // n'en ouvre pas, sauf en PHP). */
	private static final Pattern HASH_COMMENT_FILE = Pattern.compile(".*\\.(py|rb|php)");
	private static final Pattern LINE_CONFIG_FILE = Pattern
			.compile("(.*\\.(properties|env|yml|yaml|conf|cfg|ini))|((.*/)?\\.env(\\..*)?)");
	private static final Pattern LINE_PREFIX = Pattern.compile("\\s*(?:-\\s+|export\\s+)?[\"']?");

	private SecretMasker() {
	}

	/** "sk-live-abc123def9f2" devient "sk-****9f2" ; moins de 12 caractères : "****". */
	public static String mask(String secret) {
		if (secret == null || secret.length() < 12) {
			return "****";
		}
		return secret.substring(0, 3) + "****" + secret.substring(secret.length() - 3);
	}

	/** Masquage d'un texte dont l'origine est inconnue (traité comme de la configuration). */
	public static String maskInText(String text) {
		return maskInText(text, null);
	}

	/** Masquage d'un contenu de fichier ; le chemin détermine s'il s'agit de code ou de configuration. */
	public static String maskInText(String text, String path) {
		return applyPatterns(text, path, KEY_VALUE);
	}

	/** Comme {@link #maskInText(String, String)} avec une liste de clés élargie (preuves du scanner). */
	public static String maskBroadly(String text, String path) {
		return applyPatterns(text, path, WIDE_KEY_VALUE);
	}

	public static boolean isMasked(String value) {
		return ALREADY_MASKED.matcher(value).matches();
	}

	public static boolean isCodeFile(String path) {
		return path != null && CODE_FILE.matcher(path.toLowerCase(Locale.ROOT)).matches();
	}

	/** Vrai si la "valeur" capturée est en réalité du code (concaténation, interpolation). */
	public static boolean isExpression(String value) {
		return CONCATENATION.matcher(value).matches() || INTERPOLATION.matcher(value).matches();
	}

	/**
	 * Fin (exclue) de la valeur qui suit une correspondance de {@link #KEY_VALUE} : guillemet fermant, fin de ligne
	 * en configuration, sinon premier délimiteur.
	 */
	public static int findValueEnd(String text, Matcher kv, String path) {
		int start = kv.end();
		int eol = text.indexOf('\n', start);
		if (eol < 0) {
			eol = text.length();
		}
		String quote = kv.group(3);
		if (quote != null) {
			char closing = quote.charAt(quote.length() - 1);
			for (int i = start; i < eol; i++) {
				char c = text.charAt(i);
				if (quote.length() == 2 && text.startsWith(quote, i)) {
					return i;
				}
				if (quote.length() == 1 && c == '\\') {
					i++;
				} else if (quote.length() == 1 && c == closing) {
					return i;
				}
			}
			return trimEnd(text, start, eol);
		}
		String lowerPath = path == null ? "" : path.toLowerCase(Locale.ROOT);
		boolean lineConfig = LINE_CONFIG_FILE.matcher(lowerPath).matches();
		boolean assignmentLine = !isCodeFile(path) && kv.group(2).equals("=")
				&& LINE_PREFIX.matcher(text.substring(text.lastIndexOf('\n', kv.start()) + 1, kv.start())).matches();
		if (lineConfig || assignmentLine) {
			if (lowerPath.endsWith(".yml") || lowerPath.endsWith(".yaml")) {
				int comment = text.indexOf(" #", start);
				if (comment >= 0 && comment < eol) {
					eol = comment;
				}
			}
			return trimEnd(text, start, eol);
		}
		int end = start;
		while (end < eol && !Character.isWhitespace(text.charAt(end)) && "\"',;".indexOf(text.charAt(end)) < 0) {
			end++;
		}
		return end;
	}

	private static Pattern compileKeyValue(String words) {
		// préfixe et suffixe de clé bornés : pas de backtracking quadratique
		return Pattern.compile("(?i)(?<![\\w.\\-])([\\w.\\-]{0,80}?(?:" + words + ")[\\w.\\-]{0,80})(?:\\\\?[\"'])?[ \\t]*"
				+ "(?::[ \\t]*string[ \\t]*(?==))?(:=|=|:)(?:\\s*(\\\\?[\"'`])|[ \\t]*)");
	}

	private static int trimEnd(String text, int start, int end) {
		while (end > start && Character.isWhitespace(text.charAt(end - 1))) {
			end--;
		}
		return end;
	}

	private static String applyPatterns(String text, String path, Pattern keyValue) {
		if (text == null || text.isEmpty()) {
			return text;
		}
		String result = maskPrivateKeys(text);
		result = replace(URL_CREDS, result, 1);
		result = replace(AUTH_HEADER, result, 2);
		result = replace(BEARER, result, 2);
		result = replace(SPRING_DEFAULT, result, 1);
		result = replace(QUERY_PARAM, result, 1);
		result = maskKeyValues(result, path, keyValue);
		for (Pattern p : new Pattern[] {AWS, SK_SHORT, GITHUB, GITLAB, JWT}) {
			result = replace(p, result, 0);
		}
		return result;
	}

	/** Le corps du bloc est remplacé suite par suite : la numérotation des lignes est conservée. */
	private static String maskPrivateKeys(String text) {
		Matcher m = PEM.matcher(text);
		StringBuilder sb = new StringBuilder();
		while (m.find()) {
			String body = PEM_MATERIAL.matcher(m.group(2)).replaceAll("$1****");
			m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + body));
		}
		m.appendTail(sb);
		return sb.toString();
	}

	private static String maskKeyValues(String text, String path, Pattern keyValue) {
		boolean code = isCodeFile(path);
		BitSet inText = code ? findCommentAndStringContent(text, path) : null;
		Matcher m = keyValue.matcher(text);
		StringBuilder sb = new StringBuilder();
		int last = 0;
		int from = 0;
		while (from <= text.length() && m.find(from)) {
			from = m.end();
			int start = m.end();
			boolean unquotedInCode = code && m.group(3) == null;
			// hors commentaire et chaîne, une valeur sans guillemet est une expression de code
			if (unquotedInCode && !inText.get(start)) {
				continue;
			}
			int end = findValueEnd(text, m, path);
			if (unquotedInCode) {
				// ne pas déborder sur la fin du commentaire ou de la chaîne
				end = Math.min(end, inText.nextClearBit(start));
			}
			String value = text.substring(start, end);
			if (value.isEmpty() || isMasked(value) || STRUCTURE_ONLY.matcher(value).matches()
					|| (code && isExpression(value))) {
				continue;
			}
			sb.append(text, last, start).append(mask(value));
			last = end;
			from = end;
		}
		return sb.append(text, last, text.length()).toString();
	}

	/** Positions situées à l'intérieur d'un commentaire ou d'un littéral de chaîne (délimiteurs exclus). */
	private static BitSet findCommentAndStringContent(String text, String path) {
		String lowerPath = path.toLowerCase(Locale.ROOT);
		boolean hashComments = HASH_COMMENT_FILE.matcher(lowerPath).matches();
		boolean slashComments = !hashComments || lowerPath.endsWith(".php");
		boolean dashComments = lowerPath.endsWith(".sql");
		BitSet content = new BitSet(text.length());
		int i = 0;
		while (i < text.length()) {
			char c = text.charAt(i);
			int start;
			int end;
			int next;
			if ((slashComments && text.startsWith("//", i)) || (hashComments && c == '#')) {
				start = i + (c == '#' ? 1 : 2);
				end = text.indexOf('\n', start);
				end = end < 0 ? text.length() : end;
				next = end;
			} else if (dashComments && text.startsWith("--", i)) {
				start = i + 2;
				end = text.indexOf('\n', start);
				end = end < 0 ? text.length() : end;
				next = end;
			} else if (slashComments && text.startsWith("/*", i)) {
				start = i + 2;
				end = text.indexOf("*/", start);
				end = end < 0 ? text.length() : end;
				next = end + 2;
			} else if (c == '"' || c == '\'' || c == '`') {
				String triple = String.valueOf(c).repeat(3);
				String closing = text.startsWith(triple, i) ? triple : String.valueOf(c);
				start = i + closing.length();
				end = start;
				// seuls les littéraux ` et triples s'étendent sur plusieurs lignes
				boolean multiline = c == '`' || closing.length() == 3;
				while (end < text.length() && !text.startsWith(closing, end)
						&& (multiline || text.charAt(end) != '\n')) {
					end += text.charAt(end) == '\\' ? 2 : 1;
				}
				end = Math.min(end, text.length());
				next = text.startsWith(closing, end) ? end + closing.length() : end;
			} else {
				i++;
				continue;
			}
			content.set(start, Math.max(start, end));
			i = next;
		}
		return content;
	}

	private static String replace(Pattern pattern, String text, int group) {
		Matcher m = pattern.matcher(text);
		StringBuilder sb = new StringBuilder();
		int last = 0;
		while (m.find()) {
			String value = m.group(group);
			if (isMasked(value)) {
				continue;
			}
			sb.append(text, last, m.start(group)).append(mask(value));
			last = m.end(group);
		}
		return sb.append(text, last, text.length()).toString();
	}
}
