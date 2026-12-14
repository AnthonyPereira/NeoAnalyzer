package com.neosoft.neoanalyzer.security;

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

	@Test
	void masksQuotedJsonKey() {
		assertThat(SecretMasker.maskInText("{\"password\": \"hunter22\"}", "a.json"))
				.doesNotContain("hunter22").contains("****");
	}

	@Test
	void masksJwtSecretKey() {
		assertThat(SecretMasker.maskInText("JWT_SECRET_KEY=abcd1234efgh"))
				.doesNotContain("abcd1234efgh").contains("****");
	}

	@Test
	void masksCamelCaseSecretKey() {
		assertThat(SecretMasker.maskInText("secretKey: abcd1234efgh", "a.yml"))
				.doesNotContain("abcd1234efgh").contains("****");
	}

	@Test
	void masksSecretKeyLiteral() {
		assertThat(SecretMasker.maskInText("SECRET_KEY = \"abcd1234efgh\"", "a.py"))
				.doesNotContain("abcd1234efgh").contains("****");
	}

	@Test
	void masksPrivateKeyProperty() {
		assertThat(SecretMasker.maskInText("private-key: abcd1234efgh", "a.yml"))
				.doesNotContain("abcd1234efgh").contains("****");
	}

	@Test
	void masksPwd() {
		assertThat(SecretMasker.maskInText("pwd=abcd1234efgh"))
				.doesNotContain("abcd1234efgh").contains("****");
	}

	@Test
	void masksGitlabToken() {
		assertThat(SecretMasker.maskInText("x glpat" + "-FakeFakeFakeFake1234"))
				.doesNotContain("FakeFakeFakeFake1234").contains("****");
	}

	@Test
	void masksAkiaKey() {
		assertThat(SecretMasker.maskInText("x AKIAFAKEFAKEFAKE1234"))
				.doesNotContain("FAKEFAKEFAKE1234").contains("****");
	}

	@Test
	void masksAsiaKey() {
		assertThat(SecretMasker.maskInText("x ASIAFAKEFAKEFAKE1234"))
				.doesNotContain("FAKEFAKEFAKE1234").contains("****");
	}

	@Test
	void masksJwt() {
		assertThat(SecretMasker.maskInText("x eyJfakefakefake.eyJfakefakefake.fakesignature123"))
				.doesNotContain("fakefakefake.eyJ").contains("****");
	}

	@Test
	void masksUrlCredentials() {
		assertThat(SecretMasker.maskInText("db: jdbc:postgresql://user:FakePass99@host/db"))
				.doesNotContain("FakePass99").contains("****");
	}

	@Test
	void masksWholePemBlockKeepingLines() {
		String pem = "-----BEGIN RSA " + "PRIVATE KEY-----\nFAKEFAKEFAKEFAKEFAKE\nZmFrZQ==\n-----END RSA PRIVATE KEY-----\nfin";
		String out = SecretMasker.maskInText(pem);
		assertThat(out).doesNotContain("FAKEFAKE").doesNotContain("ZmFrZQ").endsWith("-----END RSA PRIVATE KEY-----\nfin");
		assertThat(out.lines().count()).isEqualTo(pem.lines().count());
	}

	@Test
	void leavesCodeExpressionsUntouched() {
		for (String code : new String[] {"this.password = password;", "const token = this.auth.getToken();",
				"String q = \"select * from t where password = '\" + p + \"'\";", "log.info(\"token: \" + id);"}) {
			assertThat(SecretMasker.maskInText(code, "A.java")).isEqualTo(code);
			assertThat(SecretMasker.maskBroadly(code, "a.ts")).isEqualTo(code);
		}
	}

	@Test
	void masksLiteralInCode() {
		assertThat(SecretMasker.maskInText("String password = \"abcd1234efgh\";", "A.java"))
				.doesNotContain("abcd1234efgh").contains("****");
	}

	@Test
	void masksSpringDefaultInCode() {
		assertThat(SecretMasker.maskInText("@Value(\"${jwt.secret:abcd1234efgh}\")", "A.java"))
				.doesNotContain("abcd1234efgh").contains("****");
	}

	@Test
	void masksUnquotedValueInProperties() {
		assertThat(SecretMasker.maskInText("DB_PASSWORD=abcd1234efgh", "a.properties"))
				.doesNotContain("abcd1234efgh").contains("****");
	}

	@Test
	void masksWholeValueWithDelimitersInProperties() {
		assertThat(SecretMasker.maskInText("db.password=abc def,ghi;jkl*mno", "a.properties"))
				.doesNotContain("def,ghi;jkl").contains("****");
	}

	@Test
	void masksUnquotedValueInEnv() {
		assertThat(SecretMasker.maskInText("DB_PASSWORD=abcd1234efgh", ".env"))
				.doesNotContain("abcd1234efgh").contains("****");
	}

	@Test
	void masksWholeValueWithDelimitersInEnv() {
		assertThat(SecretMasker.maskInText("db.password=abc def,ghi;jkl*mno", ".env"))
				.doesNotContain("def,ghi;jkl").contains("****");
	}

	@Test
	void masksUnquotedValueInYaml() {
		assertThat(SecretMasker.maskInText("password: abcd 1234efgh", "a.yml"))
				.doesNotContain("1234efgh").contains("****");
	}

	@Test
	void masksUnquotedValueInJson() {
		assertThat(SecretMasker.maskInText("{\"token\": 1234567890123}", "a.json"))
				.doesNotContain("1234567890123").contains("****");
	}

	@Test
	void masksWholeQuotedValue() {
		assertThat(SecretMasker.maskInText("String password = \"abc def,ghi;jkl*mno\";", "A.java"))
				.doesNotContain("def,ghi;jkl").contains("****");
	}

	@Test
	void masksAssignmentInLineComment() {
		assertThat(SecretMasker.maskInText("// password = S3cretPass99", "A.java"))
				.isEqualTo("// password = S3c****s99");
		assertThat(SecretMasker.maskInText("x = 1  # password = S3cretPass99", "a.py"))
				.isEqualTo("x = 1  # password = S3c****s99");
	}

	@Test
	void masksAssignmentInStringLiteral() {
		assertThat(SecretMasker.maskInText("String cs = \"password=S3cretPass99\";", "A.java"))
				.isEqualTo("String cs = \"password=S3c****s99\";");
	}

	@Test
	void masksAssignmentInBlockComment() {
		assertThat(SecretMasker.maskInText("/*\n * password = S3cretPass99\n */", "A.java"))
				.isEqualTo("/*\n * password = S3c****s99\n */");
		assertThat(SecretMasker.maskInText("/* pwd=S3cretPass99*/ int a;", "A.java"))
				.isEqualTo("/* pwd=S3c****s99*/ int a;");
	}

	@Test
	void leavesAssignmentsBetweenCommentsAndStringsUntouched() {
		for (String code : new String[] {"this.password = password;", "String password = request.getPassword();",
				"String u = \"http://host\"; this.password = password;", "/* a */ this.password = password;",
				"// note\nString password = request.getPassword();", "char q = '\"'; this.password = password;"}) {
			assertThat(SecretMasker.maskInText(code, "A.java")).isEqualTo(code);
			assertThat(SecretMasker.maskBroadly(code, "A.java")).isEqualTo(code);
		}
	}

	@Test
	void masksSecretInSqlComment() {
		assertThat(SecretMasker.maskInText("-- password=hunter2secret", "db/init.sql")).doesNotContain("hunter2secret");
	}
}
