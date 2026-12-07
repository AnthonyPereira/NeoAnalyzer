package com.neosoft.poc.ingest;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.web.client.RestClient;

@Configuration
public class IngestConfig {
    /** Implémentation par défaut : identité. */
    @Bean
    @ConditionalOnMissingBean(ContentMasker.class)
    public ContentMasker contentMasker() {
        return text -> text;
    }

    /** Spring Boot 4 ne fournit plus RestClient.Builder sans le starter restclient (absent du pom figé). */
    @Bean
    @Scope("prototype")
    @ConditionalOnMissingBean(RestClient.Builder.class)
    public RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }
}
