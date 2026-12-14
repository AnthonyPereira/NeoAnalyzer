package com.neosoft.neoanalyzer.ingest;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Filtrage des fichiers d'un clone (E1-04) : exclusions, binaires, générés, trop gros. */
@Component
public class FileFilter {
    public record FileInfo(String path, String language, long sizeBytes, int lines) {
    }

    static final long MAX_SIZE = 1024 * 1024;

    private static final Set<String> EXCLUDED_DIRS = Set.of(".git", "node_modules", "target", "build", "dist", "out",
            "bin", "obj", ".angular", ".idea", ".vscode", "vendor", "Library", "Temp", "coverage", "__pycache__",
            ".gradle");

    private static final Set<String> BINARY_EXT = Set.of("png", "jpg", "jpeg", "gif", "bmp", "ico", "svg", "webp",
            "tif", "tiff", "psd", "zip", "tar", "gz", "tgz", "7z", "rar", "bz2", "xz", "exe", "dll", "so", "dylib",
            "o", "a", "lib", "class", "jar", "war", "ear", "pdb", "ttf", "otf", "woff", "woff2", "eot", "mp3",
            "mp4", "wav", "avi", "mov", "mkv", "flac", "ogg", "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "unity", "asset", "prefab", "meta", "dat", "bin", "db", "sqlite", "iso", "apk", "fbx", "mat", "anim",
            "controller", "unitypackage", "cache");

    private static final Set<String> LOCKFILES = Set.of("package-lock.json", "yarn.lock", "pnpm-lock.yaml",
            "composer.lock", "poetry.lock");

    private static final Map<String, String> LANGUAGES = Map.ofEntries(
            Map.entry("java", "Java"), Map.entry("ts", "TypeScript"), Map.entry("tsx", "TypeScript"),
            Map.entry("js", "JavaScript"), Map.entry("jsx", "JavaScript"), Map.entry("mjs", "JavaScript"),
            Map.entry("html", "HTML"), Map.entry("htm", "HTML"), Map.entry("scss", "SCSS"), Map.entry("sass", "SCSS"),
            Map.entry("css", "CSS"), Map.entry("py", "Python"), Map.entry("c", "C"), Map.entry("h", "C"),
            Map.entry("cpp", "C++"), Map.entry("cc", "C++"), Map.entry("hpp", "C++"), Map.entry("cxx", "C++"),
            Map.entry("cs", "C#"), Map.entry("php", "PHP"), Map.entry("sh", "Shell"), Map.entry("bash", "Shell"),
            Map.entry("bat", "Shell"), Map.entry("ps1", "Shell"), Map.entry("sql", "SQL"), Map.entry("xml", "XML"),
            Map.entry("yml", "YAML"), Map.entry("yaml", "YAML"), Map.entry("json", "JSON"),
            Map.entry("md", "Markdown"), Map.entry("properties", "Properties"), Map.entry("gradle", "Gradle"),
            Map.entry("kt", "Kotlin"), Map.entry("go", "Go"), Map.entry("rb", "Ruby"), Map.entry("csproj", "XML"));

    private final List<PathMatcher> extraExcludes = new ArrayList<>();

    public FileFilter(@Value("${NEOANALYZER_EXCLUDES:}") String excludes) {
        if (excludes != null) {
            Arrays.stream(excludes.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                    .forEach(g -> extraExcludes.add(FileSystems.getDefault().getPathMatcher("glob:" + g)));
        }
    }

    /** Parcourt le clone et renvoie les fichiers retenus (chemins relatifs, séparateur '/'). */
    public List<FileInfo> scan(Path root) throws IOException {
        List<FileInfo> out = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (dir.equals(root)) {
                    return FileVisitResult.CONTINUE;
                }
                Path rel = root.relativize(dir);
                if (isExcludedDir(rel) || matchesExtra(rel)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (!attrs.isRegularFile()) {
                    return FileVisitResult.CONTINUE;
                }
                Path rel = root.relativize(file);
                FileInfo info = evaluate(file, rel, attrs.size());
                if (info != null) {
                    out.add(info);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        out.sort((a, b) -> a.path().compareTo(b.path()));
        return out;
    }

    /** Répertoire exclu, sauf s'il se trouve sous src/main/<langage>/ ou src/test/<langage>/ (I22). */
    private boolean isExcludedDir(Path rel) {
        if (!EXCLUDED_DIRS.contains(rel.getFileName().toString())) {
            return false;
        }
        return !isUnderSourceTree(rel);
    }

    /** Vrai si le chemin relatif (dont le dernier segment est le dossier concerné) passe par src/main/<x>/ ou src/test/<x>/<y>/. */
    static boolean isUnderSourceTree(Path rel) {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < rel.getNameCount(); i++) {
            parts.add(rel.getName(i).toString());
        }
        int dirIndex = parts.size() - 1;
        for (int i = 0; i <= dirIndex - 3; i++) {
            if ("src".equals(parts.get(i)) && i + 1 < dirIndex
                    && ("main".equals(parts.get(i + 1)) || "test".equals(parts.get(i + 1)))) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesExtra(Path rel) {
        return extraExcludes.stream().anyMatch(m -> m.matches(rel) || m.matches(rel.getFileName()));
    }

    private FileInfo evaluate(Path file, Path rel, long size) throws IOException {
        String name = file.getFileName().toString();
        String lower = name.toLowerCase(Locale.ROOT);
        if (size > MAX_SIZE || matchesExtra(rel)) {
            return null;
        }
        if (lower.endsWith(".min.js") || lower.endsWith(".min.css") || lower.endsWith(".map")
                || lower.contains(".generated.")) {
            return null;
        }
        String ext = extension(lower);
        if (BINARY_EXT.contains(ext) || hasNullByte(file)) {
            return null;
        }
        String language = LOCKFILES.contains(lower) ? "lockfile" : languageOf(name, lower, ext);
        return new FileInfo(rel.toString().replace('\\', '/'), language, size, countLines(file));
    }

    static String extension(String lowerName) {
        int i = lowerName.lastIndexOf('.');
        return i < 0 ? "" : lowerName.substring(i + 1);
    }

    static String languageOf(String name, String lower, String ext) {
        if (name.equals("Dockerfile") || lower.startsWith("dockerfile.")) {
            return "Dockerfile";
        }
        return LANGUAGES.get(ext);
    }

    private static boolean hasNullByte(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = in.readNBytes(8192);
            for (byte b : buf) {
                if (b == 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int countLines(Path file) throws IOException {
        byte[] data = Files.readAllBytes(file);
        if (data.length == 0) {
            return 0;
        }
        int n = 0;
        for (byte b : data) {
            if (b == '\n') {
                n++;
            }
        }
        return data[data.length - 1] == '\n' ? n : n + 1;
    }
}
