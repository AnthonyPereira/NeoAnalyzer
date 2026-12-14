package com.neosoft.neoanalyzer.javaanalysis;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Modifier;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayInitializerExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.MemberValuePair;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithModifiers;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.DoStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.SwitchEntry;
import com.github.javaparser.ast.stmt.WhileStmt;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.symbolsolver.JavaSymbolSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.CombinedTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.JavaParserTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ReflectionTypeSolver;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Call;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Dep;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Endpoint;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Member;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Output;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.ParseError;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Type;

/** Parsing Java déterministe (JavaParser + symbol solver). Aucune IA. */
public class JavaSourceParser {

    private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;");
    private static final Pattern ACCESSOR = Pattern.compile("^(get|set|is)[A-Z].*");
    private static final Set<String> JAVA_LANG = Set.of("String", "Object", "Integer", "Long", "Double", "Boolean",
            "Math", "System", "StringBuilder", "Character", "Byte", "Short", "Float", "Thread", "Class", "Enum");
    private static final Set<String> LOG_NAMES = Set.of("log", "logger", "LOG", "LOGGER");
    private static final Set<String> SKIP_CALL_LAYERS = Set.of("ENTITY", "CONFIG", "DTO");
    private static final Map<String, String> MAPPINGS = Map.of("GetMapping", "GET", "PostMapping", "POST",
            "PutMapping", "PUT", "DeleteMapping", "DELETE", "PatchMapping", "PATCH");

    private final Set<String> repoTypes = new HashSet<>();
    private final Map<String, String> layerByFqn = new HashMap<>();
    private final Map<String, Entry> entryByFqn = new HashMap<>();
    private final Map<String, Optional<String>> constCache = new HashMap<>();
    private final Set<String> constResolving = new HashSet<>();
    private final List<Type> types = new ArrayList<>();
    private final Set<Dep> deps = new LinkedHashSet<>();
    private final List<Endpoint> endpoints = new ArrayList<>();
    private final List<Call> calls = new ArrayList<>();
    private final List<ParseError> errors = new ArrayList<>();

    private record Entry(String file, CompilationUnit cu, String pkg, String fqn, TypeDeclaration<?> decl) {
    }

    public static boolean isMainJava(String path) {
        return path.endsWith(".java") && !("/" + path).contains("/src/test/");
    }

    /** Racine de sources d'un fichier : dossier finissant par src/main/java, sinon parent du chemin de package. */
    static Path sourceRoot(Path repoDir, String file) {
        String s = "/" + file;
        int idx = s.indexOf("/src/main/java/");
        if (idx >= 0) {
            return repoDir.resolve(s.substring(1, idx + "/src/main/java".length()));
        }
        Path dir = repoDir.resolve(file).getParent();
        try {
            Matcher m = PACKAGE.matcher(Files.readString(repoDir.resolve(file), StandardCharsets.UTF_8));
            if (m.find()) {
                String[] segs = m.group(1).split("\\.");
                Path r = dir;
                for (int i = segs.length - 1; i >= 0; i--) {
                    if (r != null && r.getFileName() != null && r.getFileName().toString().equals(segs[i])) {
                        r = r.getParent();
                    } else {
                        return dir;
                    }
                }
                return r;
            }
        } catch (IOException e) {
            // on retombe sur le dossier du fichier
        }
        return dir;
    }

    public Output parse(Path repoDir, List<String> files) {
        List<String> javaFiles = files.stream().filter(JavaSourceParser::isMainJava).sorted().toList();
        Set<Path> roots = new LinkedHashSet<>();
        for (String f : javaFiles) {
            Path r = sourceRoot(repoDir, f);
            if (r != null) {
                roots.add(r.normalize());
            }
        }
        ParserConfiguration solverConfig = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21)
                .setCharacterEncoding(StandardCharsets.UTF_8);
        CombinedTypeSolver solver = new CombinedTypeSolver();
        solver.add(new ReflectionTypeSolver());
        for (Path r : roots) {
            if (Files.isDirectory(r)) {
                solver.add(new JavaParserTypeSolver(r, solverConfig));
            }
        }
        ParserConfiguration pc = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21)
                .setCharacterEncoding(StandardCharsets.UTF_8)
                .setSymbolResolver(new JavaSymbolSolver((TypeSolver) solver));
        JavaParser parser = new JavaParser(pc);

        // Passe 1 : parsing et inventaire des types du dépôt
        List<Entry> entries = new ArrayList<>();
        for (String f : javaFiles) {
            try {
                ParseResult<CompilationUnit> r = parser.parse(repoDir.resolve(f));
                if (!r.isSuccessful()) {
                    r.getProblems().stream().limit(3)
                            .forEach(p -> errors.add(new ParseError(f, p.getVerboseMessage())));
                }
                Optional<CompilationUnit> cuOpt = r.getResult();
                if (cuOpt.isPresent()) {
                    CompilationUnit cu = cuOpt.get();
                    String pkg = cu.getPackageDeclaration().map(d -> d.getNameAsString()).orElse("");
                    for (TypeDeclaration<?> td : cu.getTypes()) {
                        collect(f, cu, pkg, pkg, td, entries);
                    }
                }
            } catch (IOException | RuntimeException e) {
                errors.add(new ParseError(f, String.valueOf(e.getMessage())));
            }
        }

        // Passe 2 : extraction
        for (Entry e : entries) {
            try {
                buildType(e);
            } catch (RuntimeException | StackOverflowError ex) {
                errors.add(new ParseError(e.file(), "Extraction partielle de " + e.fqn() + " : " + ex));
            }
        }
        // Les couches sont connues seulement après la passe 2 de construction : appels traités ensuite
        for (Entry e : entries) {
            if (!layerByFqn.containsKey(e.fqn())) {
                continue;
            }
            try {
                extractCalls(e);
            } catch (RuntimeException | StackOverflowError ex) {
                errors.add(new ParseError(e.file(), "Appels non extraits pour " + e.fqn() + " : " + ex));
            }
        }
        deps.removeIf(d -> d.from().equals(d.to()));
        return new Output(types, new ArrayList<>(deps), endpoints, calls, errors);
    }

    private void collect(String file, CompilationUnit cu, String pkg, String prefix, TypeDeclaration<?> td,
                         List<Entry> out) {
        String fqn = prefix.isEmpty() ? td.getNameAsString() : prefix + "." + td.getNameAsString();
        if (!repoTypes.add(fqn)) {
            errors.add(new ParseError(file, "Type en doublon ignoré : " + fqn));
            return;
        }
        Entry entry = new Entry(file, cu, pkg, fqn, td);
        out.add(entry);
        entryByFqn.put(fqn, entry);
        for (BodyDeclaration<?> m : td.getMembers()) {
            if (m instanceof TypeDeclaration<?> nested) {
                collect(file, cu, pkg, fqn, nested, out);
            }
        }
    }

    // ---------------------------------------------------------------- résolution de noms

    /** Résout un nom de type tel qu'écrit dans le source vers un fqn du dépôt, sinon null. */
    String resolveName(Entry ctx, String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        String first = name;
        String rest = "";
        int dot = name.indexOf('.');
        if (dot > 0) {
            first = name.substring(0, dot);
            rest = name.substring(dot);
            if (repoTypes.contains(name)) {
                return name;
            }
        }
        String base = resolveSimple(ctx, first);
        if (base == null) {
            return null;
        }
        String full = base + rest;
        return repoTypes.contains(full) ? full : null;
    }

    private String resolveSimple(Entry ctx, String s) {
        String prefix = ctx.fqn();
        while (prefix.length() > ctx.pkg().length()) {
            if (repoTypes.contains(prefix + "." + s)) {
                return prefix + "." + s;
            }
            int i = prefix.lastIndexOf('.');
            prefix = i < 0 ? "" : prefix.substring(0, i);
        }
        // S15 : les imports explicites sont traités avant le même package ; un type externe n'est pas résolu
        for (var imp : ctx.cu().getImports()) {
            if (imp.isStatic() || imp.isAsterisk()) {
                continue;
            }
            String n = imp.getNameAsString();
            if (n.equals(s) || n.endsWith("." + s)) {
                return repoTypes.contains(n) ? n : null;
            }
        }
        String samePkg = ctx.pkg().isEmpty() ? s : ctx.pkg() + "." + s;
        if (repoTypes.contains(samePkg)) {
            return samePkg;
        }
        for (var imp : ctx.cu().getImports()) {
            if (imp.isAsterisk() && !imp.isStatic() && repoTypes.contains(imp.getNameAsString() + "." + s)) {
                return imp.getNameAsString() + "." + s;
            }
        }
        return null;
    }

    private boolean importedFromJdk(Entry ctx, String simple) {
        if (JAVA_LANG.contains(simple)) {
            return true;
        }
        for (var imp : ctx.cu().getImports()) {
            String n = imp.getNameAsString();
            if (!imp.isAsterisk() && n.endsWith("." + simple) && (n.startsWith("java.") || n.startsWith("javax."))) {
                return true;
            }
        }
        return false;
    }

    /** Types du dépôt cités dans un noeud de type (génériques et tableaux compris). */
    private Set<String> repoTypesIn(Entry ctx, Node n) {
        Set<String> res = new LinkedHashSet<>();
        if (n == null) {
            return res;
        }
        for (ClassOrInterfaceType t : n.findAll(ClassOrInterfaceType.class)) {
            String r = resolveName(ctx, t.getNameWithScope());
            if (r != null) {
                res.add(r);
            }
        }
        return res;
    }

    private void dep(String from, String to, String kind) {
        if (to != null && !from.equals(to)) {
            deps.add(new Dep(from, to, kind));
        }
    }

    // ---------------------------------------------------------------- construction des types

    private static String simpleName(String n) {
        int i = n.lastIndexOf('.');
        return i < 0 ? n : n.substring(i + 1);
    }

    private static String rawName(ClassOrInterfaceType t) {
        return t.getNameWithScope();
    }

    private void buildType(Entry e) {
        TypeDeclaration<?> td = e.decl();
        List<String> ann = td.getAnnotations().stream().map(a -> simpleName(a.getNameAsString())).toList();
        String kind;
        List<ClassOrInterfaceType> extended = List.of();
        List<ClassOrInterfaceType> implemented = List.of();
        boolean isInterface = false;
        if (td instanceof ClassOrInterfaceDeclaration c) {
            isInterface = c.isInterface();
            kind = isInterface ? "INTERFACE" : "CLASS";
            extended = c.getExtendedTypes();
            implemented = c.getImplementedTypes();
        } else if (td instanceof EnumDeclaration en) {
            kind = "ENUM";
            implemented = en.getImplementedTypes();
        } else if (td instanceof RecordDeclaration r) {
            kind = "RECORD";
            implemented = r.getImplementedTypes();
        } else {
            kind = "ANNOTATION";
        }

        String extendsFqn = null;
        List<String> impls = new ArrayList<>();
        List<String> superNames = new ArrayList<>();
        if (isInterface) {
            // convention de la vérité terrain : une interface qui étend est rangée dans « implements »
            for (ClassOrInterfaceType t : extended) {
                String r = resolveName(e, rawName(t));
                impls.add(r != null ? r : rawName(t));
                superNames.add(simpleName(rawName(t)));
                dep(e.fqn(), r, "IMPLEMENTS");
            }
        } else {
            for (ClassOrInterfaceType t : extended) {
                String r = resolveName(e, rawName(t));
                extendsFqn = r != null ? r : rawName(t);
                superNames.add(simpleName(rawName(t)));
                dep(e.fqn(), r, "EXTENDS");
            }
        }
        for (ClassOrInterfaceType t : implemented) {
            String r = resolveName(e, rawName(t));
            impls.add(r != null ? r : rawName(t));
            superNames.add(simpleName(rawName(t)));
            dep(e.fqn(), r, "IMPLEMENTS");
        }

        String layer = detectLayer(td, ann, kind, isInterface, superNames);
        layerByFqn.put(e.fqn(), layer);

        boolean implicitPublic = isInterface || "ANNOTATION".equals(kind);
        List<Member> members = new ArrayList<>();
        List<String> prefixes = new ArrayList<>();
        if ("CONTROLLER".equals(layer)) {
            prefixes = pathsOf(td.getAnnotations().stream()
                    .filter(a -> simpleName(a.getNameAsString()).equals("RequestMapping")).findFirst().orElse(null), e);
        }
        if (prefixes.isEmpty()) {
            prefixes = List.of("");
        }

        if (td instanceof RecordDeclaration r) {
            for (Parameter p : r.getParameters()) {
                members.add(new Member("FIELD", p.getNameAsString(), p.getType().asString() + " " + p.getNameAsString(),
                        p.getType().asString(), "private", false, annNames(p.getAnnotations()),
                        line(p, true), line(p, false), 0));
                for (String t : repoTypesIn(e, p.getType())) {
                    dep(e.fqn(), t, "FIELD");
                }
            }
        }
        for (BodyDeclaration<?> b : td.getMembers()) {
            if (b instanceof FieldDeclaration f) {
                for (VariableDeclarator v : f.getVariables()) {
                    members.add(new Member("FIELD", v.getNameAsString(), v.getType().asString() + " " + v.getNameAsString(),
                            v.getType().asString(), visibility(f, implicitPublic), f.isStatic() || isInterface,
                            annNames(f.getAnnotations()), line(f, true), line(f, false), 0));
                    for (String t : repoTypesIn(e, v.getType())) {
                        dep(e.fqn(), t, "FIELD");
                    }
                }
            } else if (b instanceof MethodDeclaration m) {
                members.add(new Member("METHOD", m.getNameAsString(), m.getSignature().asString(),
                        m.getType().asString(), visibility(m, implicitPublic), m.isStatic(),
                        annNames(m.getAnnotations()), line(m, true), line(m, false), computeComplexity(m)));
                for (String t : repoTypesIn(e, m.getType())) {
                    dep(e.fqn(), t, "USES");
                }
                usesOfCallable(e, m);
                if ("CONTROLLER".equals(layer)) {
                    endpointsOf(e, m, prefixes);
                }
            } else if (b instanceof ConstructorDeclaration c) {
                members.add(new Member("CONSTRUCTOR", c.getNameAsString(), c.getSignature().asString(), null,
                        visibility(c, false), false, annNames(c.getAnnotations()), line(c, true), line(c, false),
                        computeComplexity(c)));
                usesOfCallable(e, c);
            }
        }

        types.add(new Type(e.fqn(), e.pkg(), td.getNameAsString(), kind, e.file(), line(td, true), line(td, false),
                ann, extendsFqn, impls, layer, members));
    }

    private void usesOfCallable(Entry e, CallableDeclaration<?> m) {
        for (Parameter p : m.getParameters()) {
            for (String t : repoTypesIn(e, p.getType())) {
                dep(e.fqn(), t, "USES");
            }
        }
        for (ObjectCreationExpr oc : m.findAll(ObjectCreationExpr.class)) {
            for (String t : repoTypesIn(e, oc.getType())) {
                dep(e.fqn(), t, "USES");
            }
        }
    }

    private static List<String> annNames(List<AnnotationExpr> anns) {
        return anns.stream().map(a -> simpleName(a.getNameAsString())).toList();
    }

    private static int line(Node n, boolean begin) {
        return n.getRange().map(r -> begin ? r.begin.line : r.end.line).orElse(0);
    }

    private static String visibility(NodeWithModifiers<?> n, boolean implicitPublic) {
        if (n.hasModifier(Modifier.Keyword.PUBLIC)) {
            return "public";
        }
        if (n.hasModifier(Modifier.Keyword.PRIVATE)) {
            return "private";
        }
        if (n.hasModifier(Modifier.Keyword.PROTECTED)) {
            return "protected";
        }
        return implicitPublic ? "public" : "package";
    }

    private static String detectLayer(TypeDeclaration<?> td, List<String> ann, String kind, boolean isInterface,
                                List<String> superNames) {
        if (ann.contains("RestController") || ann.contains("Controller")) {
            return "CONTROLLER";
        }
        if (ann.contains("Service")) {
            return "SERVICE";
        }
        if (ann.contains("Repository")
                || (isInterface && superNames.stream().anyMatch(s -> s.endsWith("Repository")))) {
            return "REPOSITORY";
        }
        if (ann.contains("Entity") || ann.contains("Document") || ann.contains("Embeddable")) {
            return "ENTITY";
        }
        if (ann.contains("Configuration") || ann.contains("EnableWebSecurity") || ann.contains("SpringBootApplication")) {
            return "CONFIG";
        }
        String n = td.getNameAsString();
        if ("RECORD".equals(kind) || n.endsWith("Dto") || n.endsWith("DTO") || n.endsWith("Request")
                || n.endsWith("Response")) {
            return "DTO";
        }
        return "OTHER";
    }

    // ---------------------------------------------------------------- complexité

    static int computeComplexity(Node n) {
        int c = 1;
        c += n.findAll(IfStmt.class).size();
        c += n.findAll(ForStmt.class).size();
        c += n.findAll(ForEachStmt.class).size();
        c += n.findAll(WhileStmt.class).size();
        c += n.findAll(DoStmt.class).size();
        c += n.findAll(CatchClause.class).size();
        c += n.findAll(ConditionalExpr.class).size();
        c += (int) n.findAll(SwitchEntry.class).stream().filter(s -> !s.getLabels().isEmpty()).count();
        c += (int) n.findAll(BinaryExpr.class).stream()
                .filter(b -> b.getOperator() == BinaryExpr.Operator.AND || b.getOperator() == BinaryExpr.Operator.OR)
                .count();
        return c;
    }

    // ---------------------------------------------------------------- endpoints

    private void endpointsOf(Entry e, MethodDeclaration m, List<String> prefixes) {
        for (AnnotationExpr a : m.getAnnotations()) {
            String an = simpleName(a.getNameAsString());
            List<String> methods;
            if (MAPPINGS.containsKey(an)) {
                methods = List.of(MAPPINGS.get(an));
            } else if (an.equals("RequestMapping")) {
                methods = httpMethodsOf(a);
            } else {
                continue;
            }
            List<String> paths = pathsOf(a, e);
            if (paths.isEmpty()) {
                paths = List.of("");
            }
            int ln = line(a, true);
            for (String hm : methods) {
                for (String pre : prefixes) {
                    for (String p : paths) {
                        endpoints.add(new Endpoint(hm, normalizePath(pre, p), e.fqn(), m.getNameAsString(), e.file(), ln));
                    }
                }
            }
        }
    }

    static String normalizePath(String prefix, String path) {
        StringBuilder sb = new StringBuilder();
        for (String seg : (prefix + "/" + path).split("/")) {
            if (!seg.isBlank()) {
                sb.append('/').append(seg.trim());
            }
        }
        return sb.length() == 0 ? "/" : sb.toString();
    }

    private static Expression attr(AnnotationExpr a, String... names) {
        if (a instanceof SingleMemberAnnotationExpr s) {
            return Set.of(names).contains("value") ? s.getMemberValue() : null;
        }
        if (a instanceof NormalAnnotationExpr n) {
            for (MemberValuePair p : n.getPairs()) {
                for (String nm : names) {
                    if (p.getNameAsString().equals(nm)) {
                        return p.getValue();
                    }
                }
            }
        }
        return null;
    }

    private List<String> pathsOf(AnnotationExpr a, Entry ctx) {
        if (a == null) {
            return List.of();
        }
        List<String> res = new ArrayList<>();
        collectStrings(attr(a, "value", "path"), res, ctx);
        return res;
    }

    private void collectStrings(Expression e, List<String> out, Entry ctx) {
        if (e == null) {
            return;
        }
        if (e instanceof ArrayInitializerExpr arr) {
            arr.getValues().forEach(v -> collectStrings(v, out, ctx));
        } else {
            // B5 : constante du dépôt résolue, sinon expression conservée sous la forme {ApiPaths.USERS}
            String s = resolveConstString(e, ctx);
            out.add(s != null ? s : "{" + e.toString().trim() + "}");
        }
    }

    private String resolveConstString(Expression e, Entry ctx) {
        if (e instanceof StringLiteralExpr s) {
            return s.asString();
        }
        if (e instanceof TextBlockLiteralExpr t) {
            return t.asString();
        }
        if (e instanceof EnclosedExpr en) {
            return resolveConstString(en.getInner(), ctx);
        }
        if (e instanceof BinaryExpr b && b.getOperator() == BinaryExpr.Operator.PLUS) {
            String l = resolveConstString(b.getLeft(), ctx);
            String r = resolveConstString(b.getRight(), ctx);
            return l != null && r != null ? l + r : null;
        }
        if (e instanceof FieldAccessExpr fa) {
            return resolveConstantValue(fa.getScope().toString(), fa.getNameAsString(), ctx);
        }
        if (e instanceof NameExpr n) {
            return resolveConstantValue(n.getNameAsString(), null, ctx);
        }
        return null;
    }

    /** B5 : valeur d'une constante static final String du dépôt, ou null si introuvable. */
    private String resolveConstantValue(String qualifier, String field, Entry ctx) {
        if (field == null) {
            // import statique simple : USERS -> com.acme.ApiPaths.USERS
            for (var imp : ctx.cu().getImports()) {
                if (imp.isStatic() && !imp.isAsterisk()) {
                    String n = imp.getNameAsString();
                    if (n.endsWith("." + qualifier)) {
                        return resolveConstantValue(n.substring(0, n.lastIndexOf('.')), qualifier, ctx);
                    }
                }
            }
            return null;
        }
        String fqn = resolveName(ctx, qualifier);
        if (fqn == null && repoTypes.contains(qualifier)) {
            fqn = qualifier;
        }
        if (fqn == null) {
            return null;
        }
        String key = fqn + "#" + field;
        if (constCache.containsKey(key)) {
            return constCache.get(key).orElse(null);
        }
        if (!constResolving.add(key)) {
            return null; // référence circulaire entre constantes
        }
        try {
            Entry ce = entryByFqn.get(fqn);
            if (ce == null) {
                return null;
            }
            boolean implicitFinal = ce.decl() instanceof ClassOrInterfaceDeclaration c && c.isInterface();
            for (BodyDeclaration<?> m : ce.decl().getMembers()) {
                if (!(m instanceof FieldDeclaration f) || (!f.isStatic() && !implicitFinal)) {
                    continue;
                }
                for (VariableDeclarator v : f.getVariables()) {
                    if (v.getNameAsString().equals(field) && v.getInitializer().isPresent()) {
                        String val = resolveConstString(v.getInitializer().get(), ce);
                        constCache.put(key, Optional.ofNullable(val));
                        return val;
                    }
                }
            }
            return null;
        } finally {
            constResolving.remove(key);
        }
    }

    private static List<String> httpMethodsOf(AnnotationExpr a) {
        Expression v = attr(a, "method");
        List<String> res = new ArrayList<>();
        if (v instanceof ArrayInitializerExpr arr) {
            arr.getValues().forEach(x -> res.add(lastName(x)));
        } else if (v != null) {
            res.add(lastName(v));
        }
        return res.isEmpty() ? List.of("ANY") : res;
    }

    private static String lastName(Expression x) {
        if (x instanceof FieldAccessExpr f) {
            return f.getNameAsString();
        }
        if (x instanceof NameExpr n) {
            return n.getNameAsString();
        }
        return x.toString();
    }

    // ---------------------------------------------------------------- appels

    private void extractCalls(Entry e) {
        String layer = layerByFqn.get(e.fqn());
        if (SKIP_CALL_LAYERS.contains(layer)) {
            return;
        }
        TypeDeclaration<?> td = e.decl();
        Map<String, String> fieldTypes = new HashMap<>();
        Map<String, Boolean> fieldJdk = new HashMap<>();
        for (BodyDeclaration<?> b : td.getMembers()) {
            if (b instanceof FieldDeclaration f) {
                for (VariableDeclarator v : f.getVariables()) {
                    registerVar(e, v.getNameAsString(), v.getType(), fieldTypes, fieldJdk);
                }
            }
        }
        if (td instanceof RecordDeclaration r) {
            for (Parameter p : r.getParameters()) {
                registerVar(e, p.getNameAsString(), p.getType(), fieldTypes, fieldJdk);
            }
        }
        for (BodyDeclaration<?> b : td.getMembers()) {
            if (b instanceof MethodDeclaration m) {
                callsOf(e, m, m.getNameAsString(), fieldTypes, fieldJdk);
            } else if (b instanceof ConstructorDeclaration c) {
                callsOf(e, c, "<init>", fieldTypes, fieldJdk);
            }
        }
    }

    private void registerVar(Entry e, String name, com.github.javaparser.ast.type.Type t, Map<String, String> types,
                             Map<String, Boolean> jdk) {
        String r;
        // seul le type principal compte pour la portée d'un appel
        if (t instanceof ClassOrInterfaceType c) {
            r = resolveName(e, rawName(c));
            jdk.put(name, r == null && importedFromJdk(e, c.getNameAsString()));
        } else {
            r = null;
            jdk.put(name, t.isPrimitiveType() || t.isArrayType());
        }
        if (r != null) {
            types.put(name, r);
        } else {
            types.remove(name);
        }
    }

    private void callsOf(Entry e, CallableDeclaration<?> m, String methodName, Map<String, String> fieldTypes,
                         Map<String, Boolean> fieldJdk) {
        Map<String, String> vars = new HashMap<>(fieldTypes);
        Map<String, Boolean> jdk = new HashMap<>(fieldJdk);
        for (Parameter p : m.getParameters()) {
            registerVar(e, p.getNameAsString(), p.getType(), vars, jdk);
        }
        for (VariableDeclarator v : m.findAll(VariableDeclarator.class)) {
            if (!v.getType().isVarType()) {
                registerVar(e, v.getNameAsString(), v.getType(), vars, jdk);
            }
        }
        for (MethodCallExpr call : m.findAll(MethodCallExpr.class)) {
            String name = call.getNameAsString();
            int ln = call.getRange().map(r -> r.begin.line).orElse(0);
            String calleeFqn = null;
            boolean resolved = false;
            try {
                ResolvedMethodDeclaration rd = call.resolve();
                String qn = rd.declaringType().getQualifiedName();
                if (qn.startsWith("java.") || qn.startsWith("javax.") || !repoTypes.contains(qn)) {
                    continue;
                }
                calleeFqn = qn;
                resolved = true;
            } catch (RuntimeException | StackOverflowError ex) {
                // repli : type de la portée
                Optional<Expression> scope = call.getScope();
                if (scope.isEmpty() || scope.get() instanceof ThisExpr) {
                    // I17 : repli vers la classe courante seulement si elle déclare la méthode ou hérite d'un type du dépôt
                    if (declaresCallable(e.decl(), name) || inheritsRepoType(e)) {
                        calleeFqn = e.fqn();
                    } else {
                        continue; // import statique ou méthode inconnue : jamais la classe courante
                    }
                } else if (scope.get() instanceof MethodCallExpr) {
                    continue; // I17 : cible issue d'un chaînage (x.y().body()), inconnue
                } else if (scope.get() instanceof NameExpr n) {
                    String vn = n.getNameAsString();
                    if (LOG_NAMES.contains(vn)) {
                        continue;
                    }
                    if (vars.containsKey(vn)) {
                        calleeFqn = vars.get(vn);
                    } else if (Boolean.TRUE.equals(jdk.get(vn))) {
                        continue;
                    } else {
                        calleeFqn = resolveName(e, vn);
                        if (calleeFqn == null && Character.isUpperCase(vn.charAt(0))) {
                            continue; // appel statique vers une classe externe
                        }
                    }
                } else if (scope.get() instanceof FieldAccessExpr fa && fa.getScope() instanceof ThisExpr) {
                    calleeFqn = vars.get(fa.getNameAsString());
                }
            }
            if (isTrivialAccessor(call) && (calleeFqn == null || !isServiceLike(calleeFqn))) {
                continue;
            }
            if (calleeFqn != null && "DTO".equals(layerByFqn.get(calleeFqn)) && call.getArguments().isEmpty()) {
                continue; // accesseur de record / DTO
            }
            calls.add(new Call(e.fqn(), methodName, calleeFqn, name, e.file(), ln, resolved));
            dep(e.fqn(), calleeFqn, "USES");
        }
    }

    /** I17 : la classe courante déclare-t-elle un callable avec ce nom ? */
    private static boolean declaresCallable(TypeDeclaration<?> td, String name) {
        for (BodyDeclaration<?> b : td.getMembers()) {
            if (b instanceof MethodDeclaration m && m.getNameAsString().equals(name)) {
                return true;
            }
            if (b instanceof ConstructorDeclaration && name.equals("<init>")) {
                return true;
            }
        }
        return false;
    }

    /** I17 : la classe courante hérite-t-elle d'un type du dépôt (méthode potentiellement héritée) ? */
    private boolean inheritsRepoType(Entry e) {
        if (e.decl() instanceof ClassOrInterfaceDeclaration c) {
            for (ClassOrInterfaceType t : c.getExtendedTypes()) {
                if (resolveName(e, rawName(t)) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isServiceLike(String fqn) {
        String l = layerByFqn.get(fqn);
        return "SERVICE".equals(l) || "REPOSITORY".equals(l) || "CONTROLLER".equals(l);
    }

    private static boolean isTrivialAccessor(MethodCallExpr c) {
        String n = c.getNameAsString();
        if (!ACCESSOR.matcher(n).matches()) {
            return false;
        }
        int args = c.getArguments().size();
        return n.startsWith("set") ? args == 1 : args == 0;
    }
}
