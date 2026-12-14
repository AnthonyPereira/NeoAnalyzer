package com.neosoft.neoanalyzer.security;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ArrayCreationExpr;
import com.github.javaparser.ast.expr.ArrayInitializerExpr;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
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
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import tools.jackson.databind.json.JsonMapper;

/** E6-03, E6-04, E6-05 : règles AST (JavaParser) sur un fichier Java. */
final class JavaRules {

    /** Endpoint connu de l'analyse (table endpoints), pour croiser avec les motifs permitAll. */
    record Endpoint(String method, String path, String file, Integer line) {
    }

    /** Observations de niveau dépôt collectées pendant le scan. */
    static final class RepoFlags {
        boolean securityConfigSeen;
        boolean controllerSeen;
    }

    private static final Pattern SQL = Pattern
            .compile("(?i)\\b(select|insert\\s+into|update|delete\\s+from|from|where|values|call|exec)\\b");
    private static final Set<String> SQL_METHODS = Set.of("createQuery", "createNativeQuery", "update", "execute",
            "executeQuery", "executeUpdate", "executeLargeUpdate", "prepareStatement", "prepareCall", "batchUpdate",
            "addBatch");
    private static final Set<String> MATCHERS = Set.of("requestMatchers", "antMatchers", "mvcMatchers", "pathMatchers",
            "regexMatchers");
    private static final Pattern RANDOM_CONTEXT = Pattern.compile("(?i)token|password|otp|code|secret|key|nonce|salt");
    private static final Pattern SENSITIVE_LOG = Pattern.compile("(?i)password|pwd|cardNumber|\\bpan\\b|cvv|iban|secret|token");
    private static final Pattern SENSITIVE_LOG_LITERAL = Pattern
            .compile("(?i)(password|pwd|cardNumber|cvv|iban|secret|token|motDePasse)\\s*[=:]");
    private static final Set<String> LOG_LEVELS = Set.of("info", "debug", "warn", "error");
    private static final Set<String> WEAK_ENCODERS = Set.of("Md5PasswordEncoder", "NoOpPasswordEncoder",
            "StandardPasswordEncoder", "ShaPasswordEncoder");

    private final JavaParser parser = new JavaParser(
            new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21));
    private final JsonMapper mapper;

    JavaRules(JsonMapper mapper) {
        this.mapper = mapper;
    }

    List<ScanFinding> scan(String path, String content, List<String> lines, List<Endpoint> endpoints, RepoFlags flags) {
        List<ScanFinding> out = new ArrayList<>();
        CompilationUnit cu;
        try {
            cu = parser.parse(content).getResult().orElse(null);
        } catch (RuntimeException e) {
            return out;
        }
        if (cu == null) {
            return out;
        }
        boolean securityConfig = content.contains("EnableWebSecurity") || content.contains("SecurityFilterChain")
                || content.contains("WebSecurityConfigurerAdapter") || content.contains("ServerHttpSecurity")
                || content.contains("HttpSecurity");
        if (securityConfig) {
            flags.securityConfigSeen = true;
        }
        boolean controller = cu.findAll(TypeDeclaration.class).stream()
                .anyMatch(t -> t.isAnnotationPresent("RestController") || t.isAnnotationPresent("Controller"));
        if (controller) {
            flags.controllerSeen = true;
        }
        boolean stateless = content.contains("STATELESS");
        boolean credentials = cu.findAll(MethodCallExpr.class).stream()
                .anyMatch(c -> (c.getNameAsString().equals("allowCredentials")
                        || c.getNameAsString().equals("setAllowCredentials")) && c.getArguments().size() == 1
                        && c.getArgument(0).toString().equals("true"));
        boolean usesObjectInputStream = content.contains("ObjectInputStream");

        for (MethodCallExpr call : cu.findAll(MethodCallExpr.class)) {
            String name = call.getNameAsString();
            int line = nameLine(call);
            int end = endLine(call);
            String scope = call.getScope().map(Node::toString).orElse("");

            // E6-03 : injection SQL
            if ((SQL_METHODS.contains(name) || name.startsWith("query")) && !call.getArguments().isEmpty()) {
                int[] origin = {line};
                if (isDynamicSql(call.getArgument(0), call, origin, 0)) {
                    out.add(finding(path, lines, "SQL_INJECTION",
                            "Requête SQL construite par concaténation ou formatage (" + name + ")",
                            name.equals("createQuery") ? "HIGH" : "CRITICAL", Math.min(origin[0], line), end, "CWE-89", null));
                }
            }
            // E6-03 : commande système, désérialisation
            if (name.equals("exec") && scope.contains("Runtime") && !call.getArguments().isEmpty()
                    && !literalOnly(call.getArgument(0))) {
                out.add(finding(path, lines, "COMMAND_INJECTION",
                        "Exécution de commande système avec argument dynamique (Runtime.exec)", "CRITICAL", line, end,
                        "CWE-78", null));
            }
            if (name.equals("readObject") && !scope.isEmpty() && usesObjectInputStream) {
                out.add(finding(path, lines, "UNSAFE_DESERIALIZATION",
                        "Désérialisation Java native (ObjectInputStream.readObject)", "HIGH", line, end, "CWE-502", null));
            }

            // E6-04 : Spring Security
            if (securityConfig && name.equals("permitAll") && call.getArguments().isEmpty()) {
                permitAll(call, path, lines, endpoints, out);
            }
            boolean csrfDisabled = securityConfig && name.equals("csrf")
                    && call.getArguments().stream().anyMatch(a -> a.toString().contains("disable"));
            boolean csrfChain = name.equals("disable") && call.getScope().isPresent()
                    && call.getScope().get() instanceof MethodCallExpr m && m.getNameAsString().equals("csrf");
            if (csrfDisabled || csrfChain) {
                out.add(finding(path, lines, "CSRF_DISABLED",
                        stateless ? "Protection CSRF désactivée (API sans session, STATELESS)" : "Protection CSRF désactivée",
                        stateless ? "LOW" : "MEDIUM", line, end, "CWE-352", null));
            }
            if ((name.equals("allowedOrigins") || name.equals("allowedOriginPatterns") || name.equals("setAllowedOrigins")
                    || name.equals("setAllowedOriginPatterns"))
                    && call.getArguments().stream().anyMatch(a -> a.toString().contains("\"*\""))) {
                out.add(finding(path, lines, "CORS_PERMISSIVE",
                        credentials ? "CORS : toutes les origines autorisées avec identifiants"
                                : "CORS : toutes les origines autorisées",
                        credentials ? "HIGH" : "MEDIUM", line, end, "CWE-942", null));
            }

            // E6-05 : cryptographie
            if (name.equals("getInstance") && scope.endsWith("MessageDigest") && !call.getArguments().isEmpty()
                    && call.getArgument(0) instanceof StringLiteralExpr s
                    && s.asString().toUpperCase(Locale.ROOT).matches("MD5|SHA-?1")) {
                out.add(finding(path, lines, "WEAK_HASH", "Algorithme de hachage faible (" + s.asString() + ")", "HIGH",
                        line, end, "CWE-328", null));
            }
            if (scope.endsWith("DigestUtils") && name.toLowerCase(Locale.ROOT).matches("md5.*|sha1.*|shahex")) {
                out.add(finding(path, lines, "WEAK_HASH", "Algorithme de hachage faible (" + name + ")", "HIGH", line, end,
                        "CWE-328", null));
            }
            if (name.equals("getInstance") && scope.endsWith("Cipher") && !call.getArguments().isEmpty()
                    && call.getArgument(0) instanceof StringLiteralExpr s) {
                String t = s.asString().toUpperCase(Locale.ROOT);
                boolean ecb = t.contains("ECB") && !t.startsWith("RSA"); // RSA/ECB/OAEP : chiffrement asymétrique correct, pas faible
                if (t.matches("(?s).*(^|[^A-Z0-9])(DES|RC4|ARCFOUR)([^A-Z0-9]|$).*") || ecb || t.equals("AES")) {
                    out.add(finding(path, lines, "WEAK_CIPHER", "Chiffrement faible ou mode ECB (" + s.asString() + ")",
                            "HIGH", line, end, "CWE-327", null));
                }
            }
            if (name.equals("random") && scope.equals("Math")) {
                randomRule(call, path, lines, line, end, out);
            }
            if (LOG_LEVELS.contains(name) && scope.matches("(?i)(this\\.)?(log|logger)") && sensitiveLogArgs(call)) {
                out.add(finding(path, lines, "SENSITIVE_LOGGING", "Donnée sensible journalisée", "MEDIUM", line, end,
                        "CWE-532", null));
            }
        }

        for (ObjectCreationExpr oc : cu.findAll(ObjectCreationExpr.class)) {
            String type = oc.getType().getNameAsString();
            int line = oc.getType().getBegin().map(p -> p.line).orElse(1);
            int end = endLine(oc);
            if (type.equals("ProcessBuilder") && oc.getArguments().stream().anyMatch(a -> !literalOnly(a))) {
                out.add(finding(path, lines, "COMMAND_INJECTION",
                        "Exécution de commande système avec argument dynamique (ProcessBuilder)", "CRITICAL", line, end,
                        "CWE-78", null));
            }
            if (type.equals("Random")) {
                randomRule(oc, path, lines, line, end, out);
            }
        }
        for (ClassOrInterfaceType t : cu.findAll(ClassOrInterfaceType.class)) {
            weakEncoder(t.getNameAsString(), t, path, lines, out);
        }
        for (NameExpr n : cu.findAll(NameExpr.class)) {
            weakEncoder(n.getNameAsString(), n, path, lines, out);
        }

        for (AnnotationExpr a : cu.findAll(AnnotationExpr.class)) {
            String an = a.getNameAsString();
            int line = a.getBegin().map(p -> p.line).orElse(1);
            int end = endLine(a);
            if (an.equals("Query") && isNativeQuery(a)) {
                Expression value = annotationValue(a, "value");
                if (value != null && (value.toString().contains(":#{") || hasDynamicConcat(value))) {
                    out.add(finding(path, lines, "SQL_INJECTION", "@Query natif construit dynamiquement (concaténation ou SpEL)",
                            "HIGH", line, end, "CWE-89", null));
                }
            }
            if (an.equals("CrossOrigin")) {
                Expression origins = annotationValue(a, "origins");
                if (origins == null) {
                    origins = annotationValue(a, "value");
                }
                if (origins == null || origins.toString().contains("\"*\"")) {
                    out.add(finding(path, lines, "CROSS_ORIGIN_OPEN", "@CrossOrigin autorisant toutes les origines", "MEDIUM",
                            line, end, "CWE-942", null));
                }
            }
        }
        if (controller) {
            for (Parameter p : cu.findAll(Parameter.class)) {
                if (p.isAnnotationPresent("RequestBody") && !p.isAnnotationPresent("Valid")
                        && !p.isAnnotationPresent("Validated")) {
                    int line = p.getBegin().map(pos -> pos.line).orElse(1);
                    out.add(finding(path, lines, "MISSING_VALIDATION", "@RequestBody sans @Valid : entrée non validée", "LOW",
                            line, endLine(p), "CWE-20", null));
                }
            }
        }
        return out;
    }

    // ----------------------------------------------------------------- helpers

    private void weakEncoder(String name, Node node, String path, List<String> lines, List<ScanFinding> out) {
        if (WEAK_ENCODERS.contains(name)) {
            int line = node.getBegin().map(p -> p.line).orElse(1);
            out.add(finding(path, lines, "WEAK_PASSWORD_ENCODER", "Encodeur de mots de passe faible (" + name + ")", "HIGH",
                    line, line, "CWE-916", null));
        }
    }

    private void randomRule(Node node, String path, List<String> lines, int line, int end, List<ScanFinding> out) {
        Set<String> names = new LinkedHashSet<>();
        node.findAncestor(TypeDeclaration.class).ifPresent(t -> names.add(t.getNameAsString()));
        node.findAncestor(MethodDeclaration.class).ifPresent(m -> names.add(m.getNameAsString()));
        node.findAncestor(VariableDeclarator.class).ifPresent(v -> names.add(v.getNameAsString()));
        String context = String.join(" ", names).replaceAll("(?i)encod\\w*|decod\\w*", "");
        if (RANDOM_CONTEXT.matcher(context).find()) {
            out.add(finding(path, lines, "INSECURE_RANDOM",
                    "Générateur non cryptographique (Random/Math.random) pour une valeur sensible", "MEDIUM", line, end,
                    "CWE-330", null));
        }
    }

    private boolean sensitiveLogArgs(MethodCallExpr call) {
        boolean dynamicArg = call.getArguments().stream().anyMatch(x -> !(x instanceof StringLiteralExpr));
        for (Expression a : call.getArguments()) {
            if (a instanceof StringLiteralExpr s) {
                if (dynamicArg && SENSITIVE_LOG_LITERAL.matcher(s.asString()).find()) {
                    return true;
                }
            } else if (SENSITIVE_LOG.matcher(a.toString()).find()) {
                return true;
            }
        }
        return false;
    }

    private void permitAll(MethodCallExpr call, String path, List<String> lines, List<Endpoint> endpoints,
                           List<ScanFinding> out) {
        int line = nameLine(call);
        int end = endLine(call);
        if (call.getScope().isEmpty() || !(call.getScope().get() instanceof MethodCallExpr m)) {
            return;
        }
        String mn = m.getNameAsString();
        if (mn.equals("anyRequest") || mn.equals("anyExchange")) {
            out.add(finding(path, lines, "PERMIT_ALL_ANY",
                    "Toutes les requêtes autorisées sans authentification (anyRequest().permitAll())", "HIGH", line, end,
                    "CWE-306", null));
            return;
        }
        if (!MATCHERS.contains(mn)) {
            return;
        }
        List<String> patterns = new ArrayList<>();
        m.getArguments().forEach(a -> a.findAll(StringLiteralExpr.class).forEach(s -> patterns.add(s.asString())));
        String httpMethod = null;
        for (Expression a : m.getArguments()) {
            if (a instanceof FieldAccessExpr f && f.getScope().toString().equals("HttpMethod")) {
                httpMethod = f.getNameAsString();
            }
        }
        List<Map<String, Object>> exposed = new ArrayList<>();
        for (Endpoint e : endpoints) {
            boolean methodOk = httpMethod == null || e.method().equalsIgnoreCase(httpMethod)
                    || e.method().equals("*") || e.method().equalsIgnoreCase("ANY");
            if (methodOk && patterns.stream().anyMatch(p -> antMatches(p, e.path()))) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("method", e.method());
                o.put("path", e.path());
                o.put("file", e.file());
                o.put("line", e.line());
                exposed.add(o);
            }
        }
        boolean sensitive = patterns.stream().anyMatch(JavaRules::sensitive)
                || exposed.stream().anyMatch(o -> sensitive(String.valueOf(o.get("path"))));
        String title = patterns.isEmpty() ? "Requêtes autorisées sans authentification (motifs définis hors de l'appel)"
                : "Accès sans authentification (permitAll) : " + String.join(", ", patterns);
        String extra = null;
        try {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("patterns", patterns);
            x.put("httpMethod", httpMethod);
            x.put("endpoints", exposed);
            extra = mapper.writeValueAsString(x);
        } catch (RuntimeException ignored) {
            // extra facultatif
        }
        out.add(finding(path, lines, "PERMIT_ALL", title, sensitive ? "HIGH" : "LOW", line, end, "CWE-306", extra));
    }

    static boolean sensitive(String pattern) {
        String p = pattern.toLowerCase(Locale.ROOT);
        if (p.equals("/**") || p.equals("/*") || p.equals("**")) {
            return true;
        }
        if (p.startsWith("/actuator")) {
            return !(p.equals("/actuator/health") || p.equals("/actuator/info") || p.startsWith("/actuator/health/"));
        }
        return p.matches(".*/(admin|accounts|customers|users)(/.*)?");
    }

    static boolean antMatches(String pattern, String path) {
        if (pattern == null || path == null) {
            return false;
        }
        boolean trailing = pattern.endsWith("/**");
        String p = trailing ? pattern.substring(0, pattern.length() - 3) : pattern;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c == '*' && i + 1 < p.length() && p.charAt(i + 1) == '*') {
                sb.append(".*");
                i++;
            } else if (c == '*') {
                sb.append("[^/]*");
            } else if (c == '?') {
                sb.append("[^/]");
            } else if (c == '{') {
                sb.append("[^/]+");
                int close = p.indexOf('}', i);
                i = close < 0 ? p.length() : close;
            } else {
                sb.append(Pattern.quote(String.valueOf(c)));
            }
        }
        if (trailing) {
            sb.append("(/.*)?");
        }
        return path.replaceAll("\\{[^/}]*}", "x").matches(sb.toString());
    }

    private static boolean isNativeQuery(AnnotationExpr a) {
        Expression e = annotationValue(a, "nativeQuery");
        return e != null && e.toString().equals("true");
    }

    private static Expression annotationValue(AnnotationExpr a, String key) {
        if (a instanceof NormalAnnotationExpr n) {
            for (MemberValuePair p : n.getPairs()) {
                if (p.getNameAsString().equals(key)) {
                    return p.getValue();
                }
            }
        } else if (a instanceof SingleMemberAnnotationExpr s && key.equals("value")) {
            return s.getMemberValue();
        }
        return null;
    }

    private static boolean hasDynamicConcat(Expression e) {
        return e.findAll(BinaryExpr.class).stream().anyMatch(b -> b.getOperator() == BinaryExpr.Operator.PLUS
                && (!literalOnly(b.getLeft()) || !literalOnly(b.getRight())));
    }

    /** origin[0] reçoit la ligne de la construction de la requête quand elle est faite dans une variable. */
    private boolean isDynamicSql(Expression arg, Node call, int[] origin, int depth) {
        if (arg instanceof EnclosedExpr e) {
            return isDynamicSql(e.getInner(), call, origin, depth);
        }
        if (arg instanceof BinaryExpr b && b.getOperator() == BinaryExpr.Operator.PLUS) {
            if (hasDynamicConcat(b) && looksLikeSql(arg)) {
                origin[0] = Math.min(origin[0], arg.getBegin().map(p -> p.line).orElse(origin[0]));
                return true;
            }
            return false;
        }
        if (arg instanceof MethodCallExpr m) {
            boolean format = m.getNameAsString().equals("format") && m.getScope().map(s -> s.toString().equals("String")).orElse(false)
                    && m.getArguments().size() > 1 && m.getArguments().stream().skip(1).anyMatch(a -> !literalOnly(a));
            boolean formatted = m.getNameAsString().equals("formatted")
                    && m.getScope().map(s -> s instanceof StringLiteralExpr || s instanceof TextBlockLiteralExpr).orElse(false)
                    && m.getArguments().stream().anyMatch(a -> !literalOnly(a));
            if ((format || formatted) && looksLikeSql(arg)) {
                origin[0] = Math.min(origin[0], arg.getBegin().map(p -> p.line).orElse(origin[0]));
                return true;
            }
            return false;
        }
        if (arg instanceof NameExpr n && depth < 3) {
            Optional<MethodDeclaration> method = call.findAncestor(MethodDeclaration.class);
            Node root = method.isPresent() ? method.get() : call.findRootNode();
            for (VariableDeclarator v : root.findAll(VariableDeclarator.class)) {
                if (v.getNameAsString().equals(n.getNameAsString()) && v.getInitializer().isPresent()
                        && isDynamicSql(v.getInitializer().get(), call, origin, depth + 1)) {
                    return true;
                }
            }
            for (AssignExpr a : root.findAll(AssignExpr.class)) {
                if (a.getTarget().toString().equals(n.getNameAsString())
                        && ((a.getOperator() == AssignExpr.Operator.PLUS && !literalOnly(a.getValue()))
                                || isDynamicSql(a.getValue(), call, origin, depth + 1))) {
                    origin[0] = Math.min(origin[0], a.getBegin().map(p -> p.line).orElse(origin[0]));
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean looksLikeSql(Expression e) {
        StringBuilder sb = new StringBuilder();
        e.findAll(StringLiteralExpr.class).forEach(s -> sb.append(s.asString()).append(' '));
        e.findAll(TextBlockLiteralExpr.class).forEach(s -> sb.append(s.asString()).append(' '));
        return SQL.matcher(sb).find();
    }

    static boolean literalOnly(Expression e) {
        if (e.isLiteralExpr()) {
            return true;
        }
        if (e instanceof EnclosedExpr en) {
            return literalOnly(en.getInner());
        }
        if (e instanceof BinaryExpr b) {
            return literalOnly(b.getLeft()) && literalOnly(b.getRight());
        }
        if (e instanceof ArrayCreationExpr a) {
            return a.getInitializer().map(JavaRules::literalOnly).orElse(false);
        }
        if (e instanceof ArrayInitializerExpr ai) {
            return ai.getValues().stream().allMatch(JavaRules::literalOnly);
        }
        if (e instanceof NameExpr n) {
            return n.getNameAsString().equals(n.getNameAsString().toUpperCase(Locale.ROOT));
        }
        if (e instanceof FieldAccessExpr f) {
            return f.getNameAsString().equals(f.getNameAsString().toUpperCase(Locale.ROOT));
        }
        if (e instanceof MethodCallExpr m && (m.getNameAsString().equals("of") || m.getNameAsString().equals("asList"))) {
            return m.getArguments().stream().allMatch(JavaRules::literalOnly);
        }
        return false;
    }

    private static int nameLine(MethodCallExpr c) {
        return c.getName().getBegin().map(p -> p.line).orElse(1);
    }

    private static int endLine(Node n) {
        return n.getEnd().map(p -> p.line).orElse(1);
    }

    private ScanFinding finding(String path, List<String> lines, String rule, String title, String severity, int start,
                                int end, String cwe, String extra) {
        int last = Math.min(Math.max(start, end), start + 4);
        StringBuilder ev = new StringBuilder();
        for (int i = Math.max(start, 1); i <= last && i <= lines.size(); i++) {
            if (ev.length() > 0) {
                ev.append('\n');
            }
            ev.append(lines.get(i - 1).stripTrailing());
        }
        String evidence = Masking.maskFile(path, ev.toString());
        if (evidence.length() > 600) {
            evidence = evidence.substring(0, 600) + "…";
        }
        return new ScanFinding(rule, title, severity, path, start, Math.max(start, end), evidence, cwe, extra);
    }
}
