package com.neosoft.neoanalyzer.javaanalysis;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Composantes fortement connexes (Tarjan, itératif) et extraction d'un cycle explicite. */
public final class GraphAlgorithms {
    private GraphAlgorithms() {
    }

    /** Composantes fortement connexes de taille > 1, chacune triée. Les boucles sur soi-même sont ignorées. */
    public static List<List<String>> sccs(Map<String, ? extends Set<String>> adj) {
        Set<String> nodes = new TreeSet<>(adj.keySet());
        adj.values().forEach(nodes::addAll);
        Map<String, Integer> index = new HashMap<>();
        Map<String, Integer> low = new HashMap<>();
        Set<String> onStack = new HashSet<>();
        Deque<String> stack = new ArrayDeque<>();
        List<List<String>> result = new ArrayList<>();
        int[] counter = {0};
        for (String root : nodes) {
            if (index.containsKey(root)) {
                continue;
            }
            Deque<Object[]> work = new ArrayDeque<>(); // {node, iterator}
            index.put(root, counter[0]);
            low.put(root, counter[0]++);
            stack.push(root);
            onStack.add(root);
            work.push(new Object[] {root, succ(adj, root).iterator()});
            while (!work.isEmpty()) {
                Object[] top = work.peek();
                String v = (String) top[0];
                @SuppressWarnings("unchecked")
                java.util.Iterator<String> it = (java.util.Iterator<String>) top[1];
                if (it.hasNext()) {
                    String w = it.next();
                    if (!index.containsKey(w)) {
                        index.put(w, counter[0]);
                        low.put(w, counter[0]++);
                        stack.push(w);
                        onStack.add(w);
                        work.push(new Object[] {w, succ(adj, w).iterator()});
                    } else if (onStack.contains(w)) {
                        low.put(v, Math.min(low.get(v), index.get(w)));
                    }
                } else {
                    work.pop();
                    if (!work.isEmpty()) {
                        String parent = (String) work.peek()[0];
                        low.put(parent, Math.min(low.get(parent), low.get(v)));
                    }
                    if (low.get(v).equals(index.get(v))) {
                        List<String> comp = new ArrayList<>();
                        String w;
                        do {
                            w = stack.pop();
                            onStack.remove(w);
                            comp.add(w);
                        } while (!w.equals(v));
                        if (comp.size() > 1) {
                            Collections.sort(comp);
                            result.add(comp);
                        }
                    }
                }
            }
        }
        result.sort((a, b) -> a.get(0).compareTo(b.get(0)));
        return result;
    }

    private static Set<String> succ(Map<String, ? extends Set<String>> adj, String n) {
        Set<String> s = adj.get(n);
        return s == null ? Set.of() : s;
    }

    /** Chemin fermé le plus court passant par le plus petit noeud de la composante : [a, b, ..., a]. */
    public static List<String> cycleIn(Map<String, ? extends Set<String>> adj, List<String> scc) {
        Set<String> members = new HashSet<>(scc);
        String start = scc.get(0);
        Map<String, String> prev = new HashMap<>();
        Deque<String> q = new ArrayDeque<>();
        q.add(start);
        Set<String> seen = new LinkedHashSet<>();
        seen.add(start);
        while (!q.isEmpty()) {
            String v = q.poll();
            for (String w : succ(adj, v)) {
                if (!members.contains(w)) {
                    continue;
                }
                if (w.equals(start)) {
                    List<String> path = new ArrayList<>();
                    for (String x = v; x != null; x = prev.get(x)) {
                        path.add(x);
                    }
                    Collections.reverse(path);
                    path.add(start);
                    return path;
                }
                if (seen.add(w)) {
                    prev.put(w, v);
                    q.add(w);
                }
            }
        }
        return List.of(start, start);
    }
}
