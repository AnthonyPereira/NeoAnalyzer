package com.neosoft.neoanalyzer.demo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BenchTaskTest {

    @Test
    void toleranceIsTenLines() {
        assertTrue(BenchTask.near(100, 90));
        assertTrue(BenchTask.near(100, 110));
        assertTrue(BenchTask.near(100, 100));
        assertFalse(BenchTask.near(100, 111));
        assertFalse(BenchTask.near(100, 89));
    }
}
