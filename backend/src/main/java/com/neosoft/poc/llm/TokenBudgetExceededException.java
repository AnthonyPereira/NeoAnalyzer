package com.neosoft.poc.llm;

public class TokenBudgetExceededException extends LlmException {
	public TokenBudgetExceededException(String message) {
		super(message);
	}
}
