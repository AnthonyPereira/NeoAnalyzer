package com.neosoft.poc.llm;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.web.client.RestClient;

/** Le pom figé n'inclut pas l'autoconfiguration RestClient : on fournit le RestClient.Builder (prototype). */
@Configuration
public class RestClientConfig {

	@Bean
	@Scope("prototype")
	@ConditionalOnMissingBean
	RestClient.Builder restClientBuilder() {
		return RestClient.builder();
	}
}
