package com.neosoft.neoanalyzer.llm;

public class TokenBudgetExceededException extends LlmException {
	public TokenBudgetExceededException(String message) {
		super(message);
	}
}
