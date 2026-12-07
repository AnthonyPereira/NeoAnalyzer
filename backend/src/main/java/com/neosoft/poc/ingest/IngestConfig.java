package com.neosoft.poc.ingest;

import com.neosoft.poc.common.SecretMasker;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class IngestConfig {
    /** Les contenus de fichiers affichés passent toujours par le masquage des secrets. */
    @Bean
    public ContentMasker contentMasker() {
        return SecretMasker::maskInText;
    }
}
