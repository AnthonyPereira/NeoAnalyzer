package com.neosoft.neoanalyzer.inventory;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Détection déterministe de la stack, des dépendances directes et du CI/CD à partir des fichiers (E2-01 à E2-03). */
@Component
public class StackDetector {

    private static final Logger log = LoggerFactory.getLogger(StackDetector.class);
    private static final long MAX_BYTES = 3L * 1024 * 1024;
    private static final Pattern PROP = Pattern.compile("\\$\\{([^}]+)}");
    private static final String BOOT = "Spring Boot";

    public record StackItem(String kind, String name, String version, String sourceFile, Integer sourceLine) {
    }

    public record Dependency(String ecosystem, String name, String version, String scope, boolean direct,
                             String sourceFile, Integer sourceLine) {
    }

    public record Detection(List<StackItem> stack, List<Dependency> dependencies) {
    }

    private final JsonMapper mapper;

    public StackDetector(JsonMapper mapper) {
        this.mapper = mapper;
    }

    // ---------------------------------------------------------------- accumulateur

    private static final class Acc {
        final Map<String, StackItem> stack = new LinkedHashMap<>();
        final List<Dependency> deps = new ArrayList<>();

        void stack(String kind, String name, String version, String file, Integer line) {
            String key = kind + "|" + name + ("CICD".equals(kind) ? "|" + file : "");
            StackItem old = stack.get(key);
            if (old == null || (old.version() == null && version != null)) {
                stack.put(key, new StackItem(kind, name, version, file, line));
            }
        }

        void dep(String eco, String name, String version, String scope, String file, Integer line) {
            deps.add(new Dependency(eco, name, version, scope, true, file, line));
        }
    }

    // ---------------------------------------------------------------- point d'entrée

    /** files = chemins relatifs ('/') des fichiers retenus ; dir = racine du dépôt. */
    public Detection detect(Path dir, List<String> files) {
        List<String> sorted = files.stream().sorted(
                Comparator.comparingInt((String f) -> f.split("/").length).thenComparing(f -> f)).toList();
        Acc acc = new Acc();
        List<PomInfo> poms = new ArrayList<>();
        for (String f : sorted) {
            String base = f.substring(f.lastIndexOf('/') + 1);
            String lower = base.toLowerCase(Locale.ROOT);
            try {
                if (detectCicd(acc, dir, f, base, lower)) {
                    continue;
                }
                switch (base) {
                    case "pom.xml" -> {
                        PomInfo p = parsePom(f, read(dir, f));
                        if (p != null) {
                            poms.add(p);
                        }
                    }
                    case "build.gradle", "build.gradle.kts" -> gradle(acc, f, read(dir, f));
                    case "package.json" -> packageJson(acc, dir, files, f, read(dir, f));
                    case "requirements.txt" -> requirements(acc, f, read(dir, f));
                    case "pyproject.toml" -> pyproject(acc, f, read(dir, f));
                    case "composer.json" -> composer(acc, f, read(dir, f));
                    case "CMakeLists.txt" -> cmake(acc, f, read(dir, f));
                    case "Makefile" -> acc.stack("BUILD", "Make", null, f, 1);
                    case "angular.json" -> acc.stack("FRAMEWORK", "Angular", null, f, 1);
                    case "ProjectVersion.txt" -> {
                        if (f.endsWith("ProjectSettings/ProjectVersion.txt")) {
                            unity(acc, f, read(dir, f));
                        }
                    }
                    default -> {
                        if (lower.endsWith(".csproj")) {
                            csproj(acc, f, read(dir, f));
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("Fichier {} ignoré pour l'inventaire : {}", f, e.toString());
            }
        }
        maven(acc, poms);
        return new Detection(new ArrayList<>(acc.stack.values()), acc.deps);
    }

    private static String read(Path dir, String rel) throws Exception {
        Path p = dir.resolve(rel);
        if (Files.size(p) > MAX_BYTES) {
            return "";
        }
        String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        return text.startsWith("﻿") ? text.substring(1) : text;
    }

    static Integer lineOf(String content, String needle) {
        if (content == null || needle == null) {
            return null;
        }
        String[] lines = content.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains(needle)) {
                return i + 1;
            }
        }
        return null;
    }

    static String cleanVersion(String spec) {
        if (spec == null) {
            return null;
        }
        String s = spec.trim();
        if (s.isEmpty() || s.contains(":") || s.contains("/") || s.equals("*") || s.equals("latest")) {
            return null;
        }
        s = s.split("\\|\\|")[0].trim();
        Matcher m = Pattern.compile("(\\d+(?:\\.\\d+){0,2}(?:[-+][\\w.]+)?)").matcher(s);
        return m.find() ? m.group(1) : null;
    }

    // ---------------------------------------------------------------- CI/CD

    /** Retourne true si le fichier est un fichier CI/CD (déjà enregistré). */
    private boolean detectCicd(Acc acc, Path dir, String f, String base, String lower) throws Exception {
        String name = null;
        if (base.startsWith("Dockerfile") || lower.endsWith(".dockerfile")) {
            name = "Docker";
        } else if (lower.matches("(docker-)?compose(\\..*)?\\.ya?ml") || lower.matches("docker-compose.*\\.ya?ml")) {
            name = "Docker Compose";
        } else if (f.matches("(.*/)?\\.github/workflows/[^/]+\\.ya?ml")) {
            name = "GitHub Actions";
        } else if (base.equals(".gitlab-ci.yml")) {
            name = "GitLab CI";
        } else if (base.equals("Jenkinsfile")) {
            name = "Jenkins";
        } else if (lower.endsWith(".sh") && read(dir, f).toLowerCase(Locale.ROOT).contains("deploy")) {
            name = "Script de déploiement";
        }
        if (name == null) {
            return false;
        }
        acc.stack("CICD", name, null, f, 1);
        return true;
    }

    // ---------------------------------------------------------------- Maven

    private record RawDep(String group, String artifact, String version, String scope, int line) {
        String name() {
            return group + ":" + artifact;
        }
    }

    private static final class PomInfo {
        String path;
        String dir;
        String content;
        String groupId, artifactId, version;
        String parentGroup, parentArtifact, parentVersion;
        int parentLine = 1;
        final Map<String, String> props = new LinkedHashMap<>();
        final List<RawDep> deps = new ArrayList<>();
        final Map<String, RawDep> managed = new LinkedHashMap<>();
        final List<RawDep> plugins = new ArrayList<>();
        List<PomInfo> ancestors = List.of();

        List<PomInfo> chain() {
            List<PomInfo> c = new ArrayList<>();
            c.add(this);
            c.addAll(ancestors);
            return c;
        }
    }

    private static final List<String> ITEM_PATHS = List.of("project/dependencies/dependency",
            "project/dependencyManagement/dependencies/dependency", "project/build/plugins/plugin",
            "project/build/pluginManagement/plugins/plugin");

    private static boolean isItem(String path) {
        return ITEM_PATHS.contains(path);
    }

    private static boolean isItemField(String path) {
        int i = path.lastIndexOf('/');
        return i > 0 && isItem(path.substring(0, i));
    }

    private PomInfo parsePom(String path, String xml) {
        PomInfo p = new PomInfo();
        p.path = path;
        p.dir = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
        p.content = xml;
        try {
            XMLInputFactory f = XMLInputFactory.newInstance();
            f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            XMLStreamReader r = f.createXMLStreamReader(new StringReader(xml));
            Deque<String> stack = new ArrayDeque<>();
            Map<String, String> cur = new LinkedHashMap<>();
            int curLine = 0;
            StringBuilder text = new StringBuilder();
            while (r.hasNext()) {
                int ev = r.next();
                if (ev == XMLStreamConstants.START_ELEMENT) {
                    stack.addLast(r.getLocalName());
                    text.setLength(0);
                    String cp = String.join("/", stack);
                    if (cp.equals("project/parent")) {
                        p.parentLine = r.getLocation().getLineNumber();
                    }
                    if (isItem(cp)) {
                        cur.clear();
                        curLine = r.getLocation().getLineNumber();
                    }
                } else if (ev == XMLStreamConstants.CHARACTERS || ev == XMLStreamConstants.CDATA) {
                    text.append(r.getText());
                } else if (ev == XMLStreamConstants.END_ELEMENT) {
                    String cp = String.join("/", stack);
                    String val = text.toString().trim();
                    String leaf = stack.peekLast();
                    switch (cp) {
                        case "project/groupId" -> p.groupId = val;
                        case "project/artifactId" -> p.artifactId = val;
                        case "project/version" -> p.version = val;
                        case "project/parent/groupId" -> p.parentGroup = val;
                        case "project/parent/artifactId" -> p.parentArtifact = val;
                        case "project/parent/version" -> p.parentVersion = val;
                        default -> {
                            if (cp.startsWith("project/properties/") && cp.split("/").length == 3) {
                                p.props.put(leaf, val);
                            } else if (isItemField(cp)) {
                                cur.put(leaf, val);
                            } else if (isItem(cp) && cur.get("artifactId") != null) {
                                String g = cur.get("groupId") != null ? cur.get("groupId") : "org.apache.maven.plugins";
                                RawDep d = new RawDep(g, cur.get("artifactId"), cur.get("version"), cur.get("scope"), curLine);
                                if (cp.equals("project/dependencies/dependency")) {
                                    p.deps.add(d);
                                } else if (cp.equals("project/dependencyManagement/dependencies/dependency")) {
                                    p.managed.put(d.name(), d);
                                } else {
                                    p.plugins.add(d);
                                }
                            }
                        }
                    }
                    stack.removeLast();
                    text.setLength(0);
                }
            }
            return p;
        } catch (Exception e) {
            log.warn("pom illisible {} : {}", path, e.toString());
            return null;
        }
    }

    private void maven(Acc acc, List<PomInfo> poms) {
        for (PomInfo p : poms) {
            List<PomInfo> anc = new ArrayList<>();
            for (PomInfo o : poms) {
                if (o != p && (o.dir.isEmpty() ? !p.dir.isEmpty() : p.dir.startsWith(o.dir + "/"))) {
                    anc.add(o);
                }
            }
            anc.sort(Comparator.comparingInt((PomInfo o) -> o.dir.length()).reversed());
            for (PomInfo o : poms) {
                if (o != p && !anc.contains(o) && p.parentArtifact != null && p.parentArtifact.equals(o.artifactId)
                        && (p.parentGroup == null || p.parentGroup.equals(o.groupId))) {
                    anc.add(o);
                }
            }
            p.ancestors = anc;
        }
        for (PomInfo p : poms) {
            try {
                acc.stack("BUILD", "Maven", null, p.path, 1);
                StackItem boot = springBoot(p);
                if (boot != null) {
                    acc.stack("FRAMEWORK", BOOT, boot.version(), boot.sourceFile(), boot.sourceLine());
                }
                for (String key : List.of("maven.compiler.release", "java.version", "maven.compiler.source",
                        "maven.compiler.target")) {
                    String v = resolve(p, "${" + key + "}");
                    if (v != null) {
                        PomInfo owner = p.chain().stream().filter(c -> c.props.containsKey(key)).findFirst().orElse(p);
                        acc.stack("RUNTIME", "Java", normalizeJava(v), owner.path, lineOf(owner.content, "<" + key + ">"));
                        break;
                    }
                }
                for (RawDep d : p.deps) {
                    String version = d.version() != null ? resolve(p, d.version()) : managedVersion(p, d.name());
                    boolean bootDep = "org.springframework.boot".equals(d.group());
                    if (version == null && d.version() == null && boot != null && bootDep) {
                        version = boot.version();
                    }
                    if (boot == null && bootDep) {
                        // pas de parent/BOM Spring Boot : on déduit la version d'un starter à version explicite
                        acc.stack("FRAMEWORK", BOOT, d.artifact().startsWith("spring-boot-starter") ? version : null, p.path, d.line());
                    }
                    acc.dep("Maven", d.name(), version, d.scope() == null ? "compile" : d.scope(), p.path, d.line());
                    classifyJava(acc, d.group(), d.artifact(), version, p.path, d.line());
                }
            } catch (Exception e) {
                log.warn("pom ignoré {} : {}", p.path, e.toString());
            }
        }
    }

    private StackItem springBoot(PomInfo p) {
        for (PomInfo c : p.chain()) {
            if ("org.springframework.boot".equals(c.parentGroup) && "spring-boot-starter-parent".equals(c.parentArtifact)) {
                String v = resolve(p, c.parentVersion);
                if (v != null) {
                    return new StackItem("FRAMEWORK", BOOT, v, c.path, c.parentLine);
                }
            }
            RawDep bom = c.managed.get("org.springframework.boot:spring-boot-dependencies");
            if (bom != null && resolve(p, bom.version()) != null) {
                return new StackItem("FRAMEWORK", BOOT, resolve(p, bom.version()), c.path, bom.line());
            }
            for (RawDep pl : c.plugins) {
                if ("spring-boot-maven-plugin".equals(pl.artifact()) && resolve(p, pl.version()) != null) {
                    return new StackItem("FRAMEWORK", BOOT, resolve(p, pl.version()), c.path, pl.line());
                }
            }
        }
        return null;
    }

    private String managedVersion(PomInfo p, String name) {
        for (PomInfo c : p.chain()) {
            RawDep m = c.managed.get(name);
            if (m != null && m.version() != null) {
                return resolve(p, m.version());
            }
        }
        return null;
    }

    private String resolve(PomInfo p, String raw) {
        if (raw == null) {
            return null;
        }
        String v = raw.trim();
        for (int i = 0; i < 6 && v.contains("${"); i++) {
            Matcher m = PROP.matcher(v);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                String val = lookup(p, m.group(1));
                if (val == null) {
                    return null;
                }
                m.appendReplacement(sb, Matcher.quoteReplacement(val));
            }
            m.appendTail(sb);
            v = sb.toString();
        }
        return v.isEmpty() || v.contains("${") ? null : v;
    }

    private String lookup(PomInfo p, String key) {
        for (PomInfo c : p.chain()) {
            if (c.props.containsKey(key)) {
                return c.props.get(key);
            }
        }
        return switch (key) {
            case "project.version", "pom.version", "version" -> p.version != null ? p.version : p.parentVersion;
            case "project.parent.version" -> p.parentVersion;
            case "project.groupId" -> p.groupId != null ? p.groupId : p.parentGroup;
            default -> null;
        };
    }

    static String normalizeJava(String v) {
        String s = v.trim();
        return s.startsWith("1.") ? s.substring(2) : s;
    }

    /** Classification commune Maven/Gradle : frameworks et bases de données. */
    private void classifyJava(Acc acc, String g, String a, String version, String file, Integer line) {
        String al = a.toLowerCase(Locale.ROOT);
        if (al.startsWith("spring-boot-starter-security") || al.startsWith("spring-security")) {
            acc.stack("FRAMEWORK", "Spring Security", version, file, line);
        }
        if (al.equals("spring-boot-starter-data-jpa") || al.equals("spring-data-jpa")) {
            acc.stack("FRAMEWORK", "Spring Data JPA", version, file, line);
        }
        String db = database(al, g == null ? "" : g.toLowerCase(Locale.ROOT));
        if (db != null) {
            acc.stack("DATABASE", db, version, file, line);
        }
    }

    private static String database(String artifact, String group) {
        if (artifact.contains("postgresql") || artifact.equals("pg") || artifact.contains("psycopg") || artifact.contains("npgsql")) {
            return "PostgreSQL";
        } else if (artifact.contains("mysql")) {
            return "MySQL";
        } else if (artifact.contains("mariadb")) {
            return "MariaDB";
        } else if (artifact.equals("h2") || group.equals("com.h2database")) {
            return "H2";
        } else if (artifact.contains("mongo")) {
            return "MongoDB";
        } else if (artifact.startsWith("ojdbc") || group.startsWith("com.oracle") || artifact.contains("oracle")) {
            return "Oracle";
        } else if (artifact.contains("sqlite")) {
            return "SQLite";
        }
        return null;
    }

    // ---------------------------------------------------------------- Gradle

    private static final Pattern GRADLE_DEP = Pattern.compile(
            "(implementation|api|compileOnly|runtimeOnly|testImplementation|testRuntimeOnly|annotationProcessor|developmentOnly)"
                    + "\\s*\\(?\\s*[\"']([^:\"']+):([^:\"']+)(?::([^\"']+))?[\"']");
    private static final Pattern GRADLE_BOOT = Pattern.compile(
            "[\"']org\\.springframework\\.boot[\"']\\)?\\s*version\\s*\\(?[\"']([^\"']+)[\"']");
    private static final Pattern GRADLE_JAVA = Pattern.compile(
            "JavaLanguageVersion\\.of\\((\\d+)\\)|(?:sourceCompatibility|targetCompatibility)\\s*=?\\s*[\"']?(?:JavaVersion\\.VERSION_)?([\\d._]+)");

    private void gradle(Acc acc, String f, String content) {
        acc.stack("BUILD", "Gradle", null, f, 1);
        String[] lines = content.split("\n", -1);
        String boot = null;
        for (int i = 0; i < lines.length; i++) {
            Matcher m = GRADLE_BOOT.matcher(lines[i]);
            if (m.find()) {
                boot = m.group(1);
                acc.stack("FRAMEWORK", BOOT, boot, f, i + 1);
            }
            Matcher j = GRADLE_JAVA.matcher(lines[i]);
            if (j.find()) {
                String v = j.group(1) != null ? j.group(1) : j.group(2).replace('_', '.');
                acc.stack("RUNTIME", "Java", normalizeJava(v), f, i + 1);
            }
        }
        for (int i = 0; i < lines.length; i++) {
            Matcher m = GRADLE_DEP.matcher(lines[i]);
            if (m.find()) {
                String g = m.group(2);
                String a = m.group(3);
                String v = m.group(4);
                if (v != null && v.contains("$")) {
                    v = null;
                }
                if (v == null && "org.springframework.boot".equals(g)) {
                    v = boot;
                }
                String scope = m.group(1).startsWith("test") ? "test" : m.group(1);
                acc.dep("Maven", g + ":" + a, v, scope, f, i + 1);
                classifyJava(acc, g, a, v, f, i + 1);
            }
        }
    }

    // ---------------------------------------------------------------- npm

    private void packageJson(Acc acc, Path dir, List<String> files, String f, String content) throws Exception {
        JsonNode root = mapper.readTree(content);
        acc.stack("BUILD", "npm", null, f, 1);
        String lockPath = (f.contains("/") ? f.substring(0, f.lastIndexOf('/') + 1) : "") + "package-lock.json";
        JsonNode lock = null;
        if (files.contains(lockPath)) {
            try {
                lock = mapper.readTree(read(dir, lockPath));
            } catch (Exception e) {
                log.warn("package-lock illisible {} : {}", lockPath, e.toString());
            }
        }
        String node = text(root.path("engines").path("node"));
        if (node != null && cleanVersion(node) != null) {
            acc.stack("RUNTIME", "Node.js", cleanVersion(node), f, lineOf(content, "\"node\""));
        }
        for (String section : List.of("dependencies", "devDependencies")) {
            JsonNode deps = root.path(section);
            if (!deps.isObject()) {
                continue;
            }
            Integer sectionLine = lineOf(content, "\"" + section + "\"");
            for (Map.Entry<String, JsonNode> e : deps.properties()) {
                String name = e.getKey();
                String version = cleanVersion(text(e.getValue()));
                if (lock != null) {
                    String exact = text(lock.path("packages").path("node_modules/" + name).path("version"));
                    if (exact == null) {
                        exact = text(lock.path("dependencies").path(name).path("version"));
                    }
                    if (exact != null) {
                        version = exact;
                    }
                }
                Integer line = lineAfter(content, "\"" + name + "\"", sectionLine);
                acc.dep("npm", name, version, section.equals("devDependencies") ? "dev" : "runtime", f, line);
                switch (name) {
                    case "@angular/core" -> acc.stack("FRAMEWORK", "Angular", version, f, line);
                    case "react" -> acc.stack("FRAMEWORK", "React", version, f, line);
                    case "vue" -> acc.stack("FRAMEWORK", "Vue", version, f, line);
                    default -> {
                        String db = name.startsWith("@") ? null : database(name.toLowerCase(Locale.ROOT), "");
                        if (db != null) {
                            acc.stack("DATABASE", db, version, f, line);
                        }
                    }
                }
            }
        }
    }

    private static Integer lineAfter(String content, String needle, Integer from) {
        String[] lines = content.split("\n", -1);
        for (int i = from == null ? 0 : from - 1; i < lines.length; i++) {
            if (lines[i].contains(needle)) {
                return i + 1;
            }
        }
        return from;
    }

    private static String text(JsonNode n) {
        return n == null || n.isMissingNode() || n.isNull() || !n.isString() ? null : n.asString();
    }

    // ---------------------------------------------------------------- Python

    private static final Pattern REQ = Pattern.compile(
            "^([A-Za-z0-9_.\\-]+)\\s*(?:\\[[^]]*])?\\s*((?:==|>=|<=|~=|!=|>|<)\\s*[^\\s;,#]+(?:\\s*,\\s*[^\\s;#]+)*)?");

    private void requirements(Acc acc, String f, String content) {
        acc.stack("BUILD", "pip", null, f, 1);
        String[] lines = content.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i].trim();
            if (l.isEmpty() || l.startsWith("#") || l.startsWith("-")) {
                continue;
            }
            pyRequirement(acc, l, f, i + 1, null);
        }
    }

    private void pyRequirement(Acc acc, String req, String f, int line, String scope) {
        Matcher m = REQ.matcher(req);
        if (!m.find()) {
            return;
        }
        String name = m.group(1).toLowerCase(Locale.ROOT);
        String spec = m.group(2);
        String v = spec == null || spec.startsWith("!") ? null : cleanVersion(spec);
        acc.dep("PyPI", name, v, scope, f, line);
        switch (name) {
            case "django" -> acc.stack("FRAMEWORK", "Django", v, f, line);
            case "flask" -> acc.stack("FRAMEWORK", "Flask", v, f, line);
            case "fastapi" -> acc.stack("FRAMEWORK", "FastAPI", v, f, line);
            default -> {
                String db = database(name, "");
                if (db != null) {
                    acc.stack("DATABASE", db, v, f, line);
                }
            }
        }
    }

    private void pyproject(Acc acc, String f, String content) {
        String[] lines = content.split("\n", -1);
        acc.stack("BUILD", content.contains("[tool.poetry") ? "Poetry" : "pip", null, f, 1);
        String section = "";
        boolean inArray = false;
        Pattern poetryLine = Pattern.compile("^([A-Za-z0-9_.\\-]+)\\s*=\\s*(?:\"([^\"]*)\"|\\{.*version\\s*=\\s*\"([^\"]*)\".*})");
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i].trim();
            if (!inArray && l.startsWith("[")) {
                section = l;
                continue;
            }
            if (section.equals("[tool.poetry.dependencies]") || section.equals("[tool.poetry.group.dev.dependencies]")
                    || section.equals("[tool.poetry.dev-dependencies]")) {
                Matcher m = poetryLine.matcher(l);
                if (m.find()) {
                    String name = m.group(1);
                    String v = cleanVersion(m.group(2) != null ? m.group(2) : m.group(3));
                    if (name.equals("python")) {
                        acc.stack("RUNTIME", "Python", v, f, i + 1);
                    } else {
                        pyRequirement(acc, name + (v == null ? "" : "==" + v), f, i + 1,
                                section.contains("dev") ? "dev" : null);
                    }
                }
            } else if (section.equals("[project]")) {
                if (l.startsWith("dependencies") && l.contains("[")) {
                    inArray = true;
                    l = l.substring(l.indexOf('[') + 1);
                }
                if (inArray) {
                    Matcher q = Pattern.compile("\"([^\"]+)\"").matcher(l);
                    while (q.find()) {
                        pyRequirement(acc, q.group(1), f, i + 1, null);
                    }
                    if (l.contains("]")) {
                        inArray = false;
                    }
                }
                Matcher rp = Pattern.compile("^requires-python\\s*=\\s*\"([^\"]+)\"").matcher(l);
                if (rp.find()) {
                    acc.stack("RUNTIME", "Python", cleanVersion(rp.group(1)), f, i + 1);
                }
            }
        }
    }

    // ---------------------------------------------------------------- .NET, PHP, C/C++, Unity

    private void csproj(Acc acc, String f, String content) {
        acc.stack("BUILD", ".NET SDK", null, f, 1);
        Matcher tf = Pattern.compile("<TargetFrameworks?>([^<]+)</TargetFrameworks?>").matcher(content);
        if (tf.find()) {
            for (String t : tf.group(1).split(";")) {
                Matcher m = Pattern.compile("^net(?:coreapp)?(\\d+\\.\\d+|\\d+)$").matcher(t.trim());
                if (m.find()) {
                    acc.stack("RUNTIME", ".NET", m.group(1), f, lineOf(content, "<TargetFramework"));
                    break;
                }
            }
        }
        Matcher pr = Pattern.compile("<PackageReference\\s+Include=\"([^\"]+)\"(?:\\s+Version=\"([^\"]+)\")?").matcher(content);
        while (pr.find()) {
            int line = content.substring(0, pr.start()).split("\n", -1).length;
            acc.dep("NuGet", pr.group(1), pr.group(2), null, f, line);
        }
    }

    private void composer(Acc acc, String f, String content) throws Exception {
        JsonNode root = mapper.readTree(content);
        acc.stack("BUILD", "Composer", null, f, 1);
        for (String section : List.of("require", "require-dev")) {
            JsonNode deps = root.path(section);
            if (!deps.isObject()) {
                continue;
            }
            for (Map.Entry<String, JsonNode> e : deps.properties()) {
                String name = e.getKey();
                String v = cleanVersion(text(e.getValue()));
                Integer line = lineOf(content, "\"" + name + "\"");
                if (name.equals("php")) {
                    acc.stack("RUNTIME", "PHP", v, f, line);
                    continue;
                }
                if (name.startsWith("ext-")) {
                    continue;
                }
                acc.dep("Packagist", name, v, section.equals("require-dev") ? "dev" : null, f, line);
                if (name.equals("laravel/framework")) {
                    acc.stack("FRAMEWORK", "Laravel", v, f, line);
                } else if (name.startsWith("symfony/")) {
                    boolean core = name.equals("symfony/framework-bundle") || name.equals("symfony/symfony");
                    acc.stack("FRAMEWORK", "Symfony", core ? v : null, f, line);
                }
            }
        }
    }

    private void cmake(Acc acc, String f, String content) {
        Matcher m = Pattern.compile("cmake_minimum_required\\s*\\(\\s*VERSION\\s+([\\d.]+)", Pattern.CASE_INSENSITIVE).matcher(content);
        String v = m.find() ? m.group(1) : null;
        acc.stack("BUILD", "CMake", v, f, v == null ? 1 : lineOf(content, "cmake_minimum_required"));
    }

    private void unity(Acc acc, String f, String content) {
        Matcher m = Pattern.compile("m_EditorVersion:\\s*(\\S+)").matcher(content);
        if (m.find()) {
            acc.stack("FRAMEWORK", "Unity", m.group(1), f, lineOf(content, "m_EditorVersion"));
        }
    }
}
