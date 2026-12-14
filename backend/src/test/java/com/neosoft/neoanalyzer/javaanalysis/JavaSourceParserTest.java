package com.neosoft.neoanalyzer.javaanalysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Dep;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Endpoint;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Member;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Output;
import com.neosoft.neoanalyzer.javaanalysis.JavaModel.Type;

class JavaSourceParserTest {

    @TempDir static Path dir;
    static Output out;

    @BeforeAll
    static void parse() throws Exception {
        MiniProject.write(dir);
        out = new JavaSourceParser().parse(dir, JavaTestSupport.listFiles(dir));
    }

    static Type type(String fqn) {
        return out.types().stream().filter(t -> t.fqn().equals(fqn)).findFirst().orElseThrow(() -> new AssertionError(fqn));
    }

    static boolean dep(String from, String to, String kind) {
        return out.deps().contains(new Dep(from, to, kind));
    }

    @Test
    void foundTypesKindsAndLayers() {
        assertEquals("CONTROLLER", type("com.acme.shop.web.OrderController").layer());
        assertEquals("SERVICE", type("com.acme.shop.service.OrderService").layer());
        assertEquals("REPOSITORY", type("com.acme.shop.repo.OrderRepository").layer());
        assertEquals("INTERFACE", type("com.acme.shop.repo.OrderRepository").kind());
        assertEquals("ENTITY", type("com.acme.shop.model.Order").layer());
        assertEquals("CONFIG", type("com.acme.shop.Application").layer());
        assertEquals("RECORD", type("com.acme.shop.web.CreateOrderRequest").kind());
        assertEquals("DTO", type("com.acme.shop.web.CreateOrderRequest").layer());
        assertEquals("ENUM", type("com.acme.shop.model.Status").kind());
        assertEquals("INTERFACE", type("com.acme.shop.model.Auditable").kind());
        Type inner = type("com.acme.shop.model.Order.Line");
        assertEquals("Line", inner.name());
        assertEquals("com.acme.shop.model", inner.pkg());
        assertTrue(type("com.acme.shop.web.OrderController").annotations().contains("RestController"));
    }

    @Test
    void testSourcesAreExcluded() {
        assertTrue(out.types().stream().noneMatch(t -> t.fqn().endsWith("OrderServiceTest")));
    }

    @Test
    void resolvesInheritanceAndFieldDeps() {
        assertEquals("com.acme.shop.model.BaseEntity", type("com.acme.shop.model.Order").extendsFqn());
        assertEquals(List.of("com.acme.shop.model.Auditable"), type("com.acme.shop.model.Order").implementsList());
        assertEquals(List.of("JpaRepository"), type("com.acme.shop.repo.OrderRepository").implementsList());
        assertTrue(dep("com.acme.shop.model.Order", "com.acme.shop.model.BaseEntity", "EXTENDS"));
        assertTrue(dep("com.acme.shop.model.Order", "com.acme.shop.model.Auditable", "IMPLEMENTS"));
        assertTrue(dep("com.acme.shop.web.OrderController", "com.acme.shop.service.OrderService", "FIELD"));
        assertTrue(dep("com.acme.shop.service.OrderService", "com.acme.shop.repo.OrderRepository", "FIELD"));
        // argument générique d'une collection
        assertTrue(dep("com.acme.shop.model.Order", "com.acme.shop.model.Order.Line", "FIELD"));
        assertTrue(dep("com.acme.shop.model.Order", "com.acme.shop.model.Status", "FIELD"));
        // imports génériques (wildcard) et USES via signature
        assertTrue(dep("com.acme.shop.service.OrderService", "com.acme.shop.model.Order", "USES"));
        assertTrue(dep("com.acme.shop.web.OrderController", "com.acme.shop.web.CreateOrderRequest", "USES"));
    }

    @Test
    void computesCyclomaticComplexity() {
        Member place = type("com.acme.shop.service.OrderService").members().stream()
                .filter(m -> m.name().equals("place")).findFirst().orElseThrow();
        // 1 + for + if + && + else-if + || + 2 case + ternaire + catch = 10
        assertEquals(10, place.complexity());
        Member get = type("com.acme.shop.web.OrderController").members().stream()
                .filter(m -> m.name().equals("get")).findFirst().orElseThrow();
        assertEquals(3, get.complexity()); // if + ||
        assertEquals("public", get.visibility());
        assertEquals("Order", get.typeName());
    }

    @Test
    void extractsEndpointsWithPrefix() {
        Set<String> eps = out.endpoints().stream().map(e -> e.method() + " " + e.path() + " " + e.handler())
                .collect(Collectors.toSet());
        assertTrue(eps.contains("GET /api/orders list"), eps.toString());
        assertTrue(eps.contains("GET /api/orders/{id} get"), eps.toString());
        assertTrue(eps.contains("POST /api/orders create"), eps.toString());
        assertTrue(eps.contains("POST /api/orders/create create"), eps.toString());
        assertTrue(eps.contains("ANY /api/orders/any any"), eps.toString());
        assertTrue(eps.contains("GET /api/orders/multi multi"), eps.toString());
        assertTrue(eps.contains("DELETE /api/orders/multi multi"), eps.toString());
        Endpoint list = out.endpoints().stream().filter(e -> e.handler().equals("list")).findFirst().orElseThrow();
        assertEquals(14, list.line());
        assertEquals("demo/src/main/java/com/acme/shop/web/OrderController.java", list.file());
    }

    @Test
    void normalizesPaths() {
        assertEquals("/a/b", JavaSourceParser.normalizePath("/a/", "/b/"));
        assertEquals("/", JavaSourceParser.normalizePath("", ""));
        assertEquals("/x", JavaSourceParser.normalizePath("", "x"));
    }

    @Test
    void resolvesPathConstantsAndKeepsUnknownExpressions() {
        Set<String> eps = out.endpoints().stream().map(e -> e.method() + " " + e.path() + " " + e.handler())
                .collect(Collectors.toSet());
        // B5 : constante static final String du dépôt résolue, sur la méthode et en préfixe de classe
        assertTrue(eps.contains("GET /api/orders/api/users usersConst"), eps.toString());
        assertTrue(eps.contains("GET /api/orders/const constPath"), eps.toString());
        // constante introuvable : l'expression est conservée
        assertTrue(eps.contains("GET /api/orders/{Missing.USERS} usersMissing"), eps.toString());
    }

    @Test
    void staticImportAndChainedCallsDoNotTargetCurrentClass(@TempDir Path d) throws Exception {
        JavaTestSupport.write(d, "app/src/main/java/com/acme/x/Handler.java", """
                package com.acme.x;

                import static com.acme.x.MissingDefs.ok;

                public class Handler {
                    private final Other other = new Other();

                    int go(String dto) { return ok(dto); }

                    String chain() { return other.load().body(); }

                    String own(String s) { return format(s); }

                    String format(String s) { return s; }
                }
                """);
        JavaTestSupport.write(d, "app/src/main/java/com/acme/x/Other.java", """
                package com.acme.x;

                public class Other {
                    public com.acme.ext.Reply load() { return null; }
                }
                """);
        Output o = new JavaSourceParser().parse(d, JavaTestSupport.listFiles(d));
        // I17 : l'import statique non résolu ne devient pas un appel à la classe courante
        assertTrue(o.calls().stream().noneMatch(c -> c.calleeMethod().equals("ok")), o.calls().toString());
        // appel chaîné : cible inconnue, jamais rattachée
        assertTrue(o.calls().stream().noneMatch(c -> c.calleeMethod().equals("body")), o.calls().toString());
        // méthode déclarée par la classe courante : appel conservé
        assertTrue(o.calls().stream().anyMatch(c -> c.calleeMethod().equals("format")
                && "com.acme.x.Handler".equals(c.calleeFqn())), o.calls().toString());
    }

    @Test
    void explicitImportWinsOverSamePackageAndExternalTypeIsDropped(@TempDir Path d) throws Exception {
        JavaTestSupport.write(d, "app/src/main/java/com/acme/y/User.java", """
                package com.acme.y;

                import com.other.Foo;

                public class User {
                    private Foo foo;

                    public Foo getFoo() { return foo; }
                }
                """);
        JavaTestSupport.write(d, "app/src/main/java/com/acme/y/Foo.java", """
                package com.acme.y;

                public class Foo { }
                """);
        Output o = new JavaSourceParser().parse(d, JavaTestSupport.listFiles(d));
        // S15 : l'import explicite désigne un type externe, aucun dépendance au Foo du même package
        assertFalse(o.deps().stream().anyMatch(x -> x.from().equals("com.acme.y.User")
                && x.to().equals("com.acme.y.Foo")), o.deps().toString());
        assertFalse(o.deps().stream().anyMatch(x -> x.from().equals("com.acme.y.User")
                && x.to().equals("com.other.Foo")), o.deps().toString());
    }

    @Test
    void extractsCalls() {
        var calls = out.calls();
        assertTrue(calls.stream().anyMatch(c -> c.callerFqn().endsWith("OrderController") && c.callerMethod().equals("get")
                && "com.acme.shop.service.OrderService".equals(c.calleeFqn()) && c.calleeMethod().equals("find")));
        // repository Spring Data non résolvable via le solver : repli sur le type du champ, non résolu
        var save = calls.stream().filter(c -> c.calleeMethod().equals("save")).findFirst().orElseThrow();
        assertEquals("com.acme.shop.repo.OrderRepository", save.calleeFqn());
        // accesseur trivial ignoré
        assertFalse(calls.stream().anyMatch(c -> c.calleeMethod().equals("getLabel")));
        // JDK ignoré
        assertTrue(calls.stream().noneMatch(c -> c.calleeFqn() != null && c.calleeFqn().startsWith("java.")));
    }

    @Test
    void recordsParseErrorsAndContinues() {
        assertTrue(out.errors().stream().anyMatch(e -> e.file().endsWith("Broken.java")));
        assertNotNull(type("com.acme.shop.web.OrderController"));
    }
}
