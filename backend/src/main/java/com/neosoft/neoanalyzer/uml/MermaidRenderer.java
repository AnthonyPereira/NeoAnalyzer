package com.neosoft.neoanalyzer.uml;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.neosoft.neoanalyzer.javaanalysis.JavaQueries.CallRow;

/** Générateur Mermaid déterministe : aucune IA, tout vient des tables de l'analyse. */
public final class MermaidRenderer {

    private MermaidRenderer() {
    }

    public record MemberLine(String kind, String name, String signature, String typeName, String visibility) {
    }

    public record ClassNode(String fqn, String name, String kind, String layer, String filePath, int line,
                            List<MemberLine> members) {
    }

    public record Edge(String from, String to, String kind) {
    }

    public record NodeRef(String mermaidId, String fqn, String filePath, Integer line) {
    }

    public record PackageEdge(String from, String to, int weight) {
    }

    public record Rendered(String mermaid, List<NodeRef> nodes) {
    }

    private static final Pattern ACCESSOR = Pattern.compile("^(get|set|is)[A-Z].*");

    /** Identifiant Mermaid sûr (préfixe c_). */
    public static String id(String fqn) {
        return "c_" + fqn.replaceAll("[^A-Za-z0-9_]", "_");
    }

    /** Attribue des identifiants uniques : suffixe numérique en cas de collision après assainissement. */
    static final class Ids {
        private final Map<String, String> byKey = new LinkedHashMap<>();
        private final Set<String> used = new HashSet<>();
        private final String prefix;

        Ids(String prefix) {
            this.prefix = prefix;
        }

        String of(String key) {
            return byKey.computeIfAbsent(key, k -> {
                String base = prefix + k.replaceAll("[^A-Za-z0-9_]", "_");
                String cand = base;
                for (int i = 2; !used.add(cand); i++) {
                    cand = base + "_" + i;
                }
                return cand;
            });
        }
    }

    /** Type Java -> type Mermaid : génériques avec ~, aucun caractère <>{}" . */
    static String type(String t) {
        if (t == null) {
            return "";
        }
        String s = t.replaceAll("\\?\\s+(extends|super)\\s+", "").replace("?", "Object")
                .replace("...", "[]").replace('<', '~').replace('>', '~').replaceAll("[{}\"]", "")
                .replaceAll(",\\s+", ",").trim();
        return s;
    }

    static String visibility(String v) {
        if (v == null) {
            return "~";
        }
        return switch (v) {
            case "public" -> "+";
            case "private" -> "-";
            case "protected" -> "#";
            default -> "~";
        };
    }

    private static String stereotype(ClassNode c) {
        if ("ENUM".equals(c.kind())) {
            return "enum";
        }
        return switch (c.layer() == null ? "" : c.layer()) {
            case "ENTITY" -> "entity";
            case "SERVICE" -> "service";
            case "CONTROLLER" -> "controller";
            case "REPOSITORY" -> "repository";
            default -> switch (c.kind()) {
                case "INTERFACE" -> "interface";
                case "RECORD" -> "record";
                case "ANNOTATION" -> "annotation";
                default -> null;
            };
        };
    }

    static boolean isAccessor(MemberLine m) {
        if (!"METHOD".equals(m.kind()) || !ACCESSOR.matcher(m.name()).matches()) {
            return false;
        }
        String sig = m.signature() == null ? "" : m.signature();
        boolean noArgs = sig.endsWith("()");
        return m.name().startsWith("set") ? !noArgs && !sig.contains(",") : noArgs;
    }

    private static String memberText(MemberLine m) {
        String vis = visibility(m.visibility());
        return switch (m.kind()) {
            case "FIELD" -> vis + type(m.typeName()) + " " + m.name();
            case "CONSTRUCTOR" -> vis + type(m.signature());
            default -> vis + type(m.signature()) + (m.typeName() == null || m.typeName().equals("void")
                    ? "" : " " + type(m.typeName()));
        };
    }

    public static Rendered classDiagram(List<ClassNode> nodes, List<Edge> edges, boolean hideAccessors,
                                        boolean showUses, int maxMembers) {
        StringBuilder sb = new StringBuilder("classDiagram\n");
        List<NodeRef> refs = new ArrayList<>();
        Set<String> present = new HashSet<>();
        nodes.forEach(n -> present.add(n.fqn()));
        Ids ids = new Ids("c_");
        for (ClassNode n : nodes) {
            String mid = ids.of(n.fqn());
            refs.add(new NodeRef(mid, n.fqn(), n.filePath(), n.line()));
            sb.append("    class ").append(mid).append("[\"").append(type(n.name()).replace('~', ' ').trim()).append("\"] {\n");
            String st = stereotype(n);
            if (st != null) {
                sb.append("        <<").append(st).append(">>\n");
            }
            List<MemberLine> shown = new ArrayList<>();
            n.members().stream().filter(m -> "FIELD".equals(m.kind())).forEach(shown::add);
            n.members().stream().filter(m -> !"FIELD".equals(m.kind()))
                    .filter(m -> !(hideAccessors && isAccessor(m))).forEach(shown::add);
            int count = 0;
            for (MemberLine m : shown) {
                if (maxMembers > 0 && count++ >= maxMembers) {
                    sb.append("        ...\n");
                    break;
                }
                sb.append("        ").append(memberText(m)).append('\n');
            }
            sb.append("    }\n");
        }
        Set<String> seen = new LinkedHashSet<>();
        Set<String> strong = new HashSet<>();
        for (Edge e : edges) {
            if (present.contains(e.from()) && present.contains(e.to()) && !"USES".equals(e.kind())) {
                strong.add(e.from() + ">" + e.to());
            }
        }
        for (Edge e : edges) {
            if (!present.contains(e.from()) || !present.contains(e.to()) || e.from().equals(e.to())) {
                continue;
            }
            String f = ids.of(e.from());
            String t = ids.of(e.to());
            String line = switch (e.kind()) {
                case "EXTENDS" -> t + " <|-- " + f;
                case "IMPLEMENTS" -> interfaceToInterface(nodes, e) ? t + " <|-- " + f : t + " <|.. " + f;
                case "FIELD" -> f + " --> " + t;
                case "USES" -> showUses && !strong.contains(e.from() + ">" + e.to()) ? f + " ..> " + t : null;
                default -> null;
            };
            if (line != null && seen.add(line)) {
                sb.append("    ").append(line).append('\n');
            }
        }
        return new Rendered(sb.toString(), refs);
    }

    private static boolean interfaceToInterface(List<ClassNode> nodes, Edge e) {
        boolean from = false;
        boolean to = false;
        for (ClassNode n : nodes) {
            if (n.fqn().equals(e.from())) {
                from = "INTERFACE".equals(n.kind());
            }
            if (n.fqn().equals(e.to())) {
                to = "INTERFACE".equals(n.kind());
            }
        }
        return from && to;
    }

    /** Préfixe commun (par segments) d'une liste de packages. */
    static String commonPrefix(List<String> pkgs) {
        if (pkgs.isEmpty()) {
            return "";
        }
        String[] base = pkgs.get(0).split("\\.");
        int n = base.length;
        for (String p : pkgs) {
            String[] s = p.split("\\.");
            int k = 0;
            while (k < n && k < s.length && base[k].equals(s[k])) {
                k++;
            }
            n = k;
        }
        // on garde au moins un segment par package
        for (String p : pkgs) {
            n = Math.min(n, p.split("\\.").length - 1);
        }
        n = Math.max(n, 0);
        return String.join(".", java.util.Arrays.copyOf(base, n));
    }

    public static Rendered packageDiagram(List<String> packages, List<PackageEdge> allEdges, List<List<String>> sccs) {
        Set<String> known = new HashSet<>(packages);
        List<PackageEdge> edges = allEdges.stream().filter(e -> known.contains(e.from()) && known.contains(e.to())).toList();
        String prefix = commonPrefix(packages);
        Map<String, Integer> sccOf = new LinkedHashMap<>();
        for (int i = 0; i < sccs.size(); i++) {
            for (String p : sccs.get(i)) {
                sccOf.put(p, i);
            }
        }
        Ids ids = new Ids("p_");
        StringBuilder sb = new StringBuilder("flowchart LR\n");
        List<NodeRef> refs = new ArrayList<>();
        for (String p : packages) {
            String label = prefix.isEmpty() ? p : p.substring(prefix.length() + 1);
            sb.append("    ").append(ids.of(p)).append("[\"").append(label.isEmpty() ? p : label).append("\"]\n");
            refs.add(new NodeRef(ids.of(p), p, null, null));
        }
        List<Integer> red = new ArrayList<>();
        int idx = 0;
        for (PackageEdge e : edges) {
            sb.append("    ").append(ids.of(e.from())).append(" -->|").append(e.weight()).append("| ")
                    .append(ids.of(e.to())).append('\n');
            Integer a = sccOf.get(e.from());
            if (a != null && a.equals(sccOf.get(e.to()))) {
                red.add(idx);
            }
            idx++;
        }
        for (int i : red) {
            sb.append("    linkStyle ").append(i).append(" stroke:#d32f2f,stroke-width:3px\n");
        }
        return new Rendered(sb.toString(), refs);
    }

    public record Sequence(String mermaid, List<String> uncertain) {
    }

    private static String shortenName(String fqn) {
        int i = fqn.lastIndexOf('.');
        return i < 0 ? fqn : fqn.substring(i + 1);
    }

    static final int MAX_SEQUENCE_LINES = 300;

    public static Sequence sequence(String httpMethod, String path, String controller, String handler,
                                    List<CallRow> calls) {
        Map<String, List<CallRow>> byCaller = new LinkedHashMap<>();
        for (CallRow c : calls) {
            byCaller.computeIfAbsent(c.fromFqn() + "#" + c.fromMethod(), k -> new ArrayList<>()).add(c);
        }
        Ids ids = new Ids("c_");
        Set<String> participants = new LinkedHashSet<>();
        participants.add(controller);
        for (CallRow c : calls) {
            participants.add(c.fromFqn());
            if (c.toFqn() != null) {
                participants.add(c.toFqn());
            }
        }
        StringBuilder sb = new StringBuilder("sequenceDiagram\n");
        sb.append("    actor Client\n");
        for (String p : participants) {
            sb.append("    participant ").append(ids.of(p)).append(" as ").append(shortenName(p).replaceAll("[^A-Za-z0-9_ ]", "")).append('\n');
        }
        List<String> uncertain = new ArrayList<>();
        sb.append("    Client->>").append(ids.of(controller)).append(": ").append(httpMethod).append(' ')
                .append(path.replaceAll("[;#]", "")).append('\n');
        Set<String> expanded = new HashSet<>();
        expanded.add(controller + "#" + handler);
        boolean[] truncated = {false};
        emit(sb, uncertain, byCaller, ids, controller, handler, expanded, 0, truncated);
        if (truncated[0]) {
            sb.append("    Note over ").append(ids.of(controller)).append(": diagramme tronqué\n");
        }
        return new Sequence(sb.toString(), uncertain);
    }

    private static int lines(StringBuilder sb) {
        int n = 0;
        for (int i = 0; i < sb.length(); i++) {
            if (sb.charAt(i) == '\n') {
                n++;
            }
        }
        return n;
    }

    private static void emit(StringBuilder sb, List<String> uncertain, Map<String, List<CallRow>> byCaller, Ids ids,
                             String fqn, String method, Set<String> expanded, int depth, boolean[] truncated) {
        if (depth >= com.neosoft.neoanalyzer.javaanalysis.JavaQueries.MAX_CHAIN_DEPTH) {
            return;
        }
        for (CallRow c : byCaller.getOrDefault(fqn + "#" + method, List.of())) {
            if (!c.resolved()) {
                uncertain.add(shortenName(c.fromFqn()) + "." + c.fromMethod() + " -> "
                        + (c.toFqn() == null ? "?" : shortenName(c.toFqn())) + "." + c.toMethod()
                        + (c.filePath() != null ? " (" + c.filePath() + ":" + c.line() + ")" : ""));
            }
            if (c.toFqn() == null) {
                continue; // cible inconnue : jamais dessinée, seulement listée dans uncertain
            }
            if (truncated[0] || lines(sb) >= MAX_SEQUENCE_LINES) {
                truncated[0] = true;
                return;
            }
            sb.append("    ").append(ids.of(c.fromFqn())).append("->>").append(ids.of(c.toFqn())).append(": ")
                    .append(c.toMethod().replaceAll("[^A-Za-z0-9_$]", "")).append("()\n");
            if (!c.resolved()) {
                sb.append("    Note over ").append(ids.of(c.toFqn())).append(": incertain\n");
            }
            if (expanded.add(c.toFqn() + "#" + c.toMethod())) {
                // I18 : le saut interface -> implémentation ne consomme pas de profondeur
                boolean jump = !c.resolved() && c.fromMethod().equals(c.toMethod());
                emit(sb, uncertain, byCaller, ids, c.toFqn(), c.toMethod(), expanded, jump ? depth : depth + 1,
                        truncated);
            }
        }
    }
}
