package com.neosoft.poc.uml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.neosoft.poc.javaanalysis.JavaQueries.CallRow;
import com.neosoft.poc.uml.MermaidRenderer.ClassNode;
import com.neosoft.poc.uml.MermaidRenderer.Edge;
import com.neosoft.poc.uml.MermaidRenderer.MemberLine;
import com.neosoft.poc.uml.MermaidRenderer.PackageEdge;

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
                    class a_Base["Base"] {
                    }
                    class a_Port["Port"] {
                        <<interface>>
                    }
                    class a_model_Order["Order"] {
                        <<entity>>
                        -List~Line~ lines
                        #total(Map~String,Integer~) int
                    }
                    a_Base <|-- a_model_Order
                    a_Port <|.. a_model_Order
                    a_Base --> a_Port
                """;
        assertEquals(expected, r.mermaid());
        assertEquals("a_model_Order", r.nodes().get(2).mermaidId());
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
        assertEquals("a_b_C", MermaidRenderer.id("a.b.C"));
        assertEquals("_1x", MermaidRenderer.id("1x"));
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
                    participant a_web_Ctl as Ctl
                    participant a_svc_Svc as Svc
                    participant a_repo_Repo as Repo
                    Client->>a_web_Ctl: GET /api/o
                    a_web_Ctl->>a_svc_Svc: find()
                    a_svc_Svc->>a_repo_Repo: findById()
                    Note over a_repo_Repo: incertain
                """;
        assertEquals(expected, s.mermaid());
        assertEquals(1, s.uncertain().size());
        assertTrue(s.uncertain().get(0).contains("Svc.find -> Repo.findById"));
    }
}
