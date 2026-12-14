package com.neosoft.neoanalyzer.javaanalysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class GraphAlgorithmsTest {

    @Test
    void tarjanFindsSimpleCycle() {
        Map<String, Set<String>> g = Map.of("A", Set.of("B"), "B", Set.of("A"));
        List<List<String>> sccs = GraphAlgorithms.sccs(g);
        assertEquals(List.of(List.of("A", "B")), sccs);
        assertEquals(List.of("A", "B", "A"), GraphAlgorithms.cycleIn(g, sccs.get(0)));
    }

    @Test
    void acyclicGraphAndSelfLoopGiveNoCycle() {
        assertTrue(GraphAlgorithms.sccs(Map.of("A", Set.of("B"), "B", Set.of("C"))).isEmpty());
        assertTrue(GraphAlgorithms.sccs(Map.of("A", Set.of("A"))).isEmpty());
    }

    @Test
    void tarjanFindsSeparateComponentsAndLongCycle() {
        Map<String, Set<String>> g = Map.of("A", Set.of("B"), "B", Set.of("C"), "C", Set.of("A", "D"),
                "D", Set.of("E"), "E", Set.of("D"), "F", Set.of("A"));
        List<List<String>> sccs = GraphAlgorithms.sccs(g);
        assertEquals(List.of(List.of("A", "B", "C"), List.of("D", "E")), sccs);
        assertEquals(List.of("A", "B", "C", "A"), GraphAlgorithms.cycleIn(g, sccs.get(0)));
    }
}
