package com.neosoft.neoanalyzer.ingest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.neosoft.neoanalyzer.ingest.FileFilter.FileInfo;

/** Test réseau réel : activé uniquement avec -Dnetwork=true. */
@Tag("network")
@EnabledIfSystemProperty(named = "network", matches = "true")
class ClonerNetworkTest {
    @Test
    void clonesEcommerce() throws Exception {
        Cloner cloner = new Cloner(System.getenv().getOrDefault("GITHUB_TOKEN", ""));
        String url = "https://github.com/AnthonyPereira/ecommerce.git";
        Path dir = Files.createTempDirectory("neoanalyzer-net").resolve("ecommerce");
        try {
            String sha = cloner.clone(url, "master", dir, true);
            System.out.println("NETWORK sha=" + sha);
            assertFalse(sha.isBlank());
            assertTrue(sha.equals(cloner.remoteSha(url, "master")));
            List<FileInfo> files = new FileFilter("").scan(dir);
            System.out.println("NETWORK files=" + files.size());
            assertTrue(files.stream().anyMatch(f -> f.path().endsWith(".java")));
            assertTrue(files.stream().noneMatch(f -> f.path().contains("node_modules")));
        } finally {
            Cloner.deleteRecursively(dir.getParent());
        }
    }
}
