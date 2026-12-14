package com.neosoft.neoanalyzer.ingest;

import com.neosoft.neoanalyzer.security.SecretMasker;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class IngestConfig {
    /** Les contenus de fichiers affichés passent toujours par le masquage des secrets. */
    @Bean
    public ContentMasker contentMasker() {
        return (path, text) -> SecretMasker.maskInText(text, path);
    }
}
