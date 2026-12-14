package com.neosoft.neoanalyzer.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SecretMaskerTest {

	@Test
	void masksLongSecretKeepingEnds() {
		assertThat(SecretMasker.mask("sk-live-abc123def9f2")).isEqualTo("sk-****9f2");
	}

	@Test
	void masksShortSecretFully() {
		assertThat(SecretMasker.mask("abc")).isEqualTo("****");
		assertThat(SecretMasker.mask(null)).isEqualTo("****");
		assertThat(SecretMasker.mask("abcdefghijk")).isEqualTo("****");
		assertThat(SecretMasker.maskInText("x github_pat_11ABCDEFG0abcdefghijklmnop_qrstuvwx"))
				.doesNotContain("abcdefghijklmnop");
	}

	@Test
	void masksKeyValuePairs() {
		String out = SecretMasker.maskInText("spring.datasource.password=SuperSecret123\napikey: abcdefghijkl");
		assertThat(out).doesNotContain("SuperSecret123").doesNotContain("abcdefghijkl");
		assertThat(out).contains("password=Sup****123");
	}

	@Test
	void masksBearerAwsAndTokens() {
		String text = "Authorization: Bearer abcdef123456789 / AKIAIOSFODNN7EXAMPLE / sk-live-abc123def9f2 / "
				+ "ghp_abcdefghijklmnopqrstuvwxyz0123456789";
		String out = SecretMasker.maskInText(text);
		assertThat(out).doesNotContain("abcdef123456789").doesNotContain("AKIAIOSFODNN7EXAMPLE")
				.doesNotContain("sk-live-abc123def9f2").doesNotContain("ghp_abcdefghijklmnopqrstuvwxyz0123456789");
		assertThat(out).contains("sk-****9f2");
	}

	@Test
	void leavesPlainTextUntouched() {
		assertThat(SecretMasker.maskInText("public class Foo {}")).isEqualTo("public class Foo {}");
	}
}
