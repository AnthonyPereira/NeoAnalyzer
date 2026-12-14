package com.neosoft.neoanalyzer.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class TokenBudgetTest {

	@Test
	void estimateRoundsUp() {
		assertThat(TokenBudget.estimate("")).isZero();
		assertThat(TokenBudget.estimate("abc")).isEqualTo(1);
		assertThat(TokenBudget.estimate("abcd")).isEqualTo(2);
		assertThat(TokenBudget.estimate(List.of(ChatMessage.user("abc"), ChatMessage.system("abcdef"))))
				.isEqualTo(1 + 4 + 2 + 4);
	}

	@Test
	void inputBudgetKeepsReserveAndMargin() {
		assertThat(new TokenBudget(10_000, 1_000).inputBudget()).isEqualTo(8_000);
	}

	@Test
	void packGroupsItemsUnderBudget() {
		List<String> items = List.of("a".repeat(30), "b".repeat(30), "c".repeat(30));
		List<String> chunks = TokenBudget.pack(items, 25);
		assertThat(chunks).hasSize(2);
		assertThat(chunks).allSatisfy(c -> assertThat(TokenBudget.estimate(c)).isLessThanOrEqualTo(25));
		assertThat(TokenBudget.pack(items, 1000)).hasSize(1);
	}

	@Test
	void packTruncatesOversizedItem() {
		List<String> chunks = TokenBudget.pack(List.of("x".repeat(1000)), 50);
		assertThat(chunks).hasSize(1);
		assertThat(chunks.get(0)).endsWith("[tronqué]");
		assertThat(TokenBudget.estimate(chunks.get(0))).isLessThanOrEqualTo(50);
	}
}
