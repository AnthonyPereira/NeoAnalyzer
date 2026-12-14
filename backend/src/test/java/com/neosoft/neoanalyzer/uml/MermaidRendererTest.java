package com.neosoft.neoanalyzer.uml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.neosoft.neoanalyzer.javaanalysis.JavaQueries.CallRow;
import com.neosoft.neoanalyzer.uml.MermaidRenderer.ClassNode;
import com.neosoft.neoanalyzer.uml.MermaidRenderer.Edge;
import com.neosoft.neoanalyzer.uml.MermaidRenderer.MemberLine;
import com.neosoft.neoanalyzer.uml.MermaidRenderer.PackageEdge;

class MermaidRendererTest {

    static List<ClassNode> nodes() {
        return List.of(
                new ClassNode("a.Base", "Base", "CLASS", "OTHER", "a/Base.java", 3, List.of()),
                new ClassNode("a.Port", "Port", "INTERFACE", "OTHER", "a/Port.java", 3, List.of()),
                new ClassNode("a.model.Order", "Order", "CLASS", "ENTITY", "a/model/Order.java", 5, List.of(
                        new MemberLine("FIELD", "lines", "List<Line> lines", "List<Line>", "private"),
                        new MemberLine("METHOD", "getLines", "getLines()", "List<Line>", "public"),
                        new MemberLine("METHOD", "setLines", "setLines(List<Line>)", "void", "public"),
                        new MemberLine("METHOD", "total", "total(Map<String, Integer>)", "int", "protected"))));
    }

    @Test
    void classDiagramSnapshot() {
        var r = MermaidRenderer.classDiagram(nodes(), List.of(
                new Edge("a.model.Order", "a.Base", "EXTENDS"),
                new Edge("a.model.Order", "a.Port", "IMPLEMENTS"),
                new Edge("a.model.Order", "a.Base", "USES"),
                new Edge("a.Base", "a.Port", "FIELD")), true, true, 0);
        String expected = """
                classDiagram
                    class c_a_Base["Base"] {
                    }
                    class c_a_Port["Port"] {
                        <<interface>>
                    }
                    class c_a_model_Order["Order"] {
                        <<entity>>
                        -List~Line~ lines
                        #total(Map~String,Integer~) int
                    }
                    c_a_Base <|-- c_a_model_Order
                    c_a_Port <|.. c_a_model_Order
                    c_a_Base --> c_a_Port
                """;
        assertEquals(expected, r.mermaid());
        assertEquals("c_a_model_Order", r.nodes().get(2).mermaidId());
        assertEquals("a/model/Order.java", r.nodes().get(2).filePath());
    }

    @Test
    void showsAccessorsWhenAsked() {
        String m = MermaidRenderer.classDiagram(nodes(), List.of(), false, false, 0).mermaid();
        assertTrue(m.contains("+getLines() List~Line~"));
        assertTrue(m.contains("+setLines(List~Line~)"));
    }

    @Test
    void noRawGenericBracketsInLabelsOrMembers() {
        String m = MermaidRenderer.classDiagram(nodes(), List.of(), false, false, 0).mermaid();
        for (String line : m.split("\n")) {
            String l = line.trim();
            if (l.startsWith("<<") || l.contains("<|")) {
                continue;
            }
            assertFalse(l.contains("<") || l.contains(">") || l.contains("{") && !l.endsWith("{"), l);
        }
        assertEquals("c_a_b_C", MermaidRenderer.id("a.b.C"));
        assertEquals("c_1x", MermaidRenderer.id("1x"));
    }

    @Test
    void packageDiagramHighlightsCycles() {
        var r = MermaidRenderer.packageDiagram(List.of("com.x.api", "com.x.domain", "com.x.infra"), List.of(
                new PackageEdge("com.x.api", "com.x.domain", 3),
                new PackageEdge("com.x.domain", "com.x.infra", 2),
                new PackageEdge("com.x.infra", "com.x.domain", 1)),
                List.of(List.of("com.x.domain", "com.x.infra")));
        String expected = """
                flowchart LR
                    p_com_x_api["api"]
                    p_com_x_domain["domain"]
                    p_com_x_infra["infra"]
                    p_com_x_api -->|3| p_com_x_domain
                    p_com_x_domain -->|2| p_com_x_infra
                    p_com_x_infra -->|1| p_com_x_domain
                    linkStyle 1 stroke:#d32f2f,stroke-width:3px
                    linkStyle 2 stroke:#d32f2f,stroke-width:3px
                """;
        assertEquals(expected, r.mermaid());
    }

    @Test
    void sequenceMarksUncertainCalls() {
        var s = MermaidRenderer.sequence("GET", "/api/o", "a.web.Ctl", "get", List.of(
                new CallRow("a.web.Ctl", "get", "a.svc.Svc", "find", "a/web/Ctl.java", 10, true),
                new CallRow("a.svc.Svc", "find", "a.repo.Repo", "findById", "a/svc/Svc.java", 20, false)));
        String expected = """
                sequenceDiagram
                    actor Client
                    participant c_a_web_Ctl as Ctl
                    participant c_a_svc_Svc as Svc
                    participant c_a_repo_Repo as Repo
                    Client->>c_a_web_Ctl: GET /api/o
                    c_a_web_Ctl->>c_a_svc_Svc: find()
                    c_a_svc_Svc->>c_a_repo_Repo: findById()
                    Note over c_a_repo_Repo: incertain
                """;
        assertEquals(expected, s.mermaid());
        assertEquals(1, s.uncertain().size());
        assertTrue(s.uncertain().get(0).contains("Svc.find -> Repo.findById"));
    }

    @Test
    void idsAreDeduplicatedOnCollision() {
        var r = MermaidRenderer.classDiagram(List.of(
                new ClassNode("a.b_C", "C", "CLASS", "OTHER", "x", 1, List.of()),
                new ClassNode("a.b.C", "C", "CLASS", "OTHER", "y", 1, List.of())), List.of(), true, false, 0);
        assertEquals("c_a_b_C", r.nodes().get(0).mermaidId());
        assertEquals("c_a_b_C_2", r.nodes().get(1).mermaidId());
    }

    @Test
    void sequenceNeverDrawsUnknownCalleeButListsIt() {
        var s = MermaidRenderer.sequence("GET", "/x", "a.Ctl", "get", List.of(
                new CallRow("a.Ctl", "get", null, "ok", "a/Ctl.java", 3, false)));
        assertFalse(s.mermaid().contains("ok()"));
        assertFalse(s.mermaid().contains("->>c_a_Ctl: ok"));
        assertEquals(1, s.uncertain().size());
    }

    @Test
    void sequenceDiamondStaysBounded() {
        java.util.ArrayList<CallRow> calls = new java.util.ArrayList<>();
        calls.add(new CallRow("a.Ctl", "get", "a.L0", "m", "f", 1, true));
        for (int i = 0; i < 4; i++) {
            calls.add(new CallRow("a.L" + i, "m", "a.L" + (i + 1) + "A", "m", "f", 1, true));
            calls.add(new CallRow("a.L" + i, "m", "a.L" + (i + 1) + "B", "m", "f", 2, true));
            calls.add(new CallRow("a.L" + (i + 1) + "A", "m", "a.L" + (i + 1), "m", "f", 1, true));
            calls.add(new CallRow("a.L" + (i + 1) + "B", "m", "a.L" + (i + 1), "m", "f", 1, true));
        }
        var s = MermaidRenderer.sequence("GET", "/x", "a.Ctl", "get", calls);
        assertTrue(s.mermaid().split("\n").length < 100);
        assertFalse(s.mermaid().contains("tronqué"));
    }

    @Test
    void sequenceIsCappedWithTruncationNote() {
        java.util.ArrayList<CallRow> calls = new java.util.ArrayList<>();
        for (int i = 0; i < 400; i++) {
            calls.add(new CallRow("a.Ctl", "get", "a.T" + i, "m", "f", i, true));
        }
        var s = MermaidRenderer.sequence("GET", "/x", "a.Ctl", "get", calls);
        assertTrue(s.mermaid().contains("diagramme tronqué"));
        assertTrue(s.mermaid().split("\n").length < 800);
    }

    @Test
    void interfaceJumpDoesNotConsumeDepth() {
        // I18 : chaîne Ctl -> A -> B -> C -> D -> Port (interface) -> Impl -> Final à la limite de profondeur
        java.util.ArrayList<CallRow> calls = new java.util.ArrayList<>();
        String[] chain = { "a.Ctl", "a.A", "a.B", "a.C", "a.D" };
        for (int i = 0; i < chain.length - 1; i++) {
            calls.add(new CallRow(chain[i], "m", chain[i + 1], "m", "f", i + 1, true));
        }
        calls.add(new CallRow("a.D", "m", "a.Port", "m", "f", 5, true));
        // saut interface -> implémentation généré par JavaQueries.callChain (non résolu, même méthode)
        calls.add(new CallRow("a.Port", "m", "a.Impl", "m", "f", 5, false));
        calls.add(new CallRow("a.Impl", "m", "a.Final", "m", "f", 6, true));
        var s = MermaidRenderer.sequence("GET", "/x", "a.Ctl", "m", calls);
        assertTrue(s.mermaid().contains("c_a_Port->>c_a_Impl"), s.mermaid());
        assertTrue(s.mermaid().contains("c_a_Impl->>c_a_Final"), s.mermaid());
    }

    @Test
    void packageDiagramIgnoresEdgesToUnknownPackages() {
        var r = MermaidRenderer.packageDiagram(List.of("x.a", "x.b"), List.of(
                new PackageEdge("x.a", "x.b", 1), new PackageEdge("x.a", "", 2)), List.of());
        assertFalse(r.mermaid().contains("-->|2|"));
    }
}
