package com.neosoft.neoanalyzer.ingest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.neosoft.neoanalyzer.ingest.FileFilter.FileInfo;

class FileFilterTest {
    @TempDir
    Path root;

    private void write(String rel, String content) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }

    private List<String> paths(String excludes) throws Exception {
        return new FileFilter(excludes).scan(root).stream().map(FileInfo::path).toList();
    }

    @Test
    void excludesDirsBinariesAndGenerated() throws Exception {
        write("src/A.java", "class A {\n}\n");
        write("node_modules/x.js", "x");
        write("target/classes/B.java", "x");
        write(".git/config", "x");
        write("web/app.min.js", "x");
        write("web/app.js.map", "{}");
        write("logo.png", "png");
        write("Foo.generated.ts", "x");
        Files.write(root.resolve("data.txt"), new byte[] {'a', 0, 'b'});
        Files.write(root.resolve("big.txt"), new byte[1024 * 1024 + 1]);
        assertEquals(List.of("src/A.java"), paths(""));
    }

    @Test
    void keepsLockfilesWithLanguage() throws Exception {
        write("package-lock.json", "{}");
        write("Dockerfile", "FROM x");
        List<FileInfo> files = new FileFilter("").scan(root);
        assertEquals("lockfile", files.stream().filter(f -> f.path().equals("package-lock.json")).findFirst().get().language());
        assertEquals("Dockerfile", files.stream().filter(f -> f.path().equals("Dockerfile")).findFirst().get().language());
    }

    @Test
    void countsLinesAndLanguage() throws Exception {
        write("A.java", "a\nb\nc");
        FileInfo f = new FileFilter("").scan(root).get(0);
        assertEquals(3, f.lines());
        assertEquals("Java", f.language());
    }

    @Test
    void customExcludes() throws Exception {
        write("docs/readme.md", "x");
        write("src/A.java", "x");
        write("src/B.java", "x");
        List<String> p = paths("docs/**, **/B.java");
        assertTrue(p.contains("src/A.java"));
        assertFalse(p.contains("src/B.java"));
        assertFalse(p.contains("docs/readme.md"));
    }
}
