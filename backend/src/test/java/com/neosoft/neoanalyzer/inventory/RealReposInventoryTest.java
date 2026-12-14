package com.neosoft.neoanalyzer.inventory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import com.neosoft.neoanalyzer.inventory.StackDetector.Detection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Vérification réelle sur les clones locaux (ignorée si absents). */
class RealReposInventoryTest {

    private static final Path GT = Path.of(System.getenv().getOrDefault("NEOANALYZER_GT_DIR", "../workspace/gt"));
    private static final Set<String> EXCLUDED = Set.of(".git", "node_modules", "target", "build", "dist", ".angular");

    static boolean hasEcommerce() {
        return Files.isDirectory(GT.resolve("ecommerce"));
    }

    static boolean hasBankflow() {
        return Files.isDirectory(GT.resolve("bankflow"));
    }

    @Test
    @EnabledIf("hasEcommerce")
    void ecommerce() throws Exception {
        check("ecommerce");
    }

    @Test
    @EnabledIf("hasBankflow")
    void bankflow() throws Exception {
        check("bankflow");
    }

    private void check(String repo) throws Exception {
        Path root = GT.resolve(repo);
        List<String> files;
        try (Stream<Path> s = Files.walk(root)) {
            files = s.filter(Files::isRegularFile)
                    .filter(p -> root.relativize(p).getNameCount() > 0
                            && java.util.stream.StreamSupport.stream(root.relativize(p).spliterator(), false)
                                    .noneMatch(e -> EXCLUDED.contains(e.toString())))
                    .map(p -> root.relativize(p).toString().replace('\\', '/')).toList();
        }
        JsonMapper mapper = JsonMapper.builder().build();
        Detection d = new StackDetector(mapper).detect(root, files);
        System.out.println("=== " + repo + " : " + files.size() + " fichiers");
        d.stack().stream().filter(s -> !s.kind().equals("CICD")).forEach(s -> System.out.println(
                "  " + s.kind() + " " + s.name() + " " + s.version() + "  (" + s.sourceFile() + ":" + s.sourceLine() + ")"));
        System.out.println("  CICD : " + d.stack().stream().filter(s -> s.kind().equals("CICD")).map(s -> s.name() + "@" + s.sourceFile()).toList());
        long maven = d.dependencies().stream().filter(x -> x.ecosystem().equals("Maven")).count();
        long npm = d.dependencies().stream().filter(x -> x.ecosystem().equals("npm")).count();
        long unresolved = d.dependencies().stream().filter(x -> x.ecosystem().equals("Maven") && x.version() == null).count();
        System.out.println("  dépendances Maven=" + maven + " (sans version=" + unresolved + ") npm=" + npm);
        new EolChecker(RestClient.builder(), mapper).check(d.stack()).forEach(c -> System.out.println(
                "  EOL " + c.product() + " " + c.version() + " -> " + c.status() + " " + c.eolDate()));
        assertTrue(d.stack().stream().anyMatch(s -> s.name().equals("Spring Boot")), "Spring Boot");
        assertTrue(d.stack().stream().anyMatch(s -> s.name().equals("Angular")), "Angular");
        assertTrue(maven > 0, "dépendances Maven");
        assertTrue(npm > 0, "dépendances npm");
    }
}
