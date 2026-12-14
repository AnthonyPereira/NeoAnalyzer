package com.neosoft.neoanalyzer.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EnvFileTest {

    @TempDir
    Path dir;

    private EnvFile envFile(String name) {
        return new EnvFile(dir.resolve(name).toString());
    }

    @Test
    void replacesLineAndKeepsCommentsAndOtherLines() throws Exception {
        Path file = dir.resolve("a.env");
        Files.writeString(file, "# commentaire\nGITHUB_TOKEN=old\nAUTRE=x\n");
        new EnvFile(file.toString()).update(Map.of("GITHUB_TOKEN", "new"));
        List<String> lines = Files.readAllLines(file);
        assertThat(lines).containsExactly("# commentaire", "GITHUB_TOKEN=new", "AUTRE=x");
    }

    @Test
    void addsMissingKeysAtEnd() throws Exception {
        Path file = dir.resolve("b.env");
        Files.writeString(file, "A=1\n");
        new EnvFile(file.toString()).update(Map.of("B", "2"));
        List<String> lines = Files.readAllLines(file);
        assertThat(lines).containsExactly("A=1", "B=2");
    }

    @Test
    void createsMissingFile() throws Exception {
        Path file = dir.resolve("c.env");
        new EnvFile(file.toString()).update(Map.of("LLM_MODEL", "standard"));
        assertThat(file).exists();
        assertThat(Files.readAllLines(file)).containsExactly("LLM_MODEL=standard");
    }

    @Test
    void refusesNewlineInValue() throws Exception {
        Path file = dir.resolve("d.env");
        Files.writeString(file, "A=1\n");
        Map<String, String> values = new LinkedHashMap<>();
        values.put("A", "gardé");
        values.put("GITHUB_TOKEN", "abc\ndef");
        assertThatThrownBy(() -> new EnvFile(file.toString()).update(values))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("GITHUB_TOKEN");
        // rien n'a été modifié
        assertThat(Files.readAllLines(file)).containsExactly("A=1");
    }

    @Test
    void doublesBackslashesForPropertiesReading() throws Exception {
        Path file = dir.resolve("e.env");
        new EnvFile(file.toString()).update(Map.of("LLM_BASE_URL", "http://h\\x"));
        assertThat(Files.readString(file)).contains("LLM_BASE_URL=http://h\\\\x\n");
    }

    @Test
    void replacesKeyWithSpacesAroundEquals() throws Exception {
        Path file = dir.resolve("f.env");
        Files.writeString(file, "GITHUB_TOKEN = old\n");
        new EnvFile(file.toString()).update(Map.of("GITHUB_TOKEN", "new"));
        assertThat(Files.readAllLines(file)).containsExactly("GITHUB_TOKEN=new");
    }

    @Test
    void writtenValuesAreReadableByProperties() throws Exception {
        Path file = dir.resolve("g.env");
        new EnvFile(file.toString()).update(Map.of("LLM_MODEL", "modèle-éàü"));
        java.util.Properties props = new java.util.Properties();
        try (var in = Files.newInputStream(file)) {
            props.load(in);
        }
        assertThat(props.getProperty("LLM_MODEL")).isEqualTo("modèle-éàü");
    }

    @Test
    void keepsOnlyFirstOccurrenceOfDuplicatedKey() throws Exception {
        Path file = dir.resolve("h.env");
        Files.writeString(file, "# commentaire\nGITHUB_TOKEN=premier\nAUTRE=x\nGITHUB_TOKEN=second\n");
        new EnvFile(file.toString()).update(Map.of("GITHUB_TOKEN", "nouveau"));
        List<String> lines = Files.readAllLines(file);
        assertThat(lines).containsExactly("# commentaire", "GITHUB_TOKEN=nouveau", "AUTRE=x");
    }

    @Test
    void preservesWindows1252BytesOfUnmodifiedLines() throws Exception {
        // commentaire encodé en Windows-1252 : l'apostrophe typographique est l'octet 0x92
        Path file = dir.resolve("i.env");
        Files.write(file, new byte[] {'#', ' ', 'c', 'o', 'm', 'm', (byte) 0x92, '\n', 'A', '=', '1', '\n'});
        new EnvFile(file.toString()).update(Map.of("A", "2"));
        byte[] bytes = Files.readAllBytes(file);
        assertThat(bytes[6]).isEqualTo((byte) 0x92); // octet du commentaire non modifié conservé
        assertThat(new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1))
                .contains("\nA=2\n");
    }
}
