package com.neosoft.neoanalyzer.javaanalysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class DuplicationDetectorTest {

    private static String block(String prefix) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            sb.append("        total = total + computeSomething(").append(i).append(", \"value-").append(i).append("\");\n");
        }
        return "package x;\nimport java.util.List;\n// " + prefix + "\npublic class " + prefix + " {\n    void m() {\n"
                + sb + "    }\n}\n";
    }

    @Test
    void findsOneMergedBlockPerPair() {
        List<DuplicationDetector.Duplicate> d = DuplicationDetector.detect(
                Map.of("A.java", block("A"), "B.java", block("B")), 8);
        assertEquals(1, d.size());
        assertEquals("A.java", d.get(0).a().file());
        assertEquals("B.java", d.get(0).b().file());
        assertEquals(5, d.get(0).a().start());
        assertEquals(17, d.get(0).a().end());
        assertEquals(13, d.get(0).lines());
    }

    @Test
    void ignoresShortBlocksAndTrivialLines() {
        String braces = "class A {\n" + "}\n".repeat(20);
        assertTrue(DuplicationDetector.detect(Map.of("A.java", braces, "B.java", braces), 8).isEmpty());
        assertTrue(DuplicationDetector.detect(Map.of("A.java", block("A"), "B.java", block("B")), 14).isEmpty());
    }
}
