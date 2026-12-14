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

    @Test
    void plantedVulnRequiresMatchingRuleOrCwe() {
        // règle identique
        assertTrue(BenchTask.matchesPlanted("SQL_INJECTION", "CWE-89", "SQL_INJECTION", "CWE-89"));
        // règle identique, ordre des mots différent
        assertTrue(BenchTask.matchesPlanted("HARDCODED_SECRET", "CWE-798", "SECRET_HARDCODED", null));
        // CWE correspondant malgré une règle voisine
        assertTrue(BenchTask.matchesPlanted("WEAK_PASSWORD_HASH", "CWE-328", "WEAK_HASH", "cwe-328"));
        // constat voisin sans rapport : non détecté
        assertFalse(BenchTask.matchesPlanted("SQL_INJECTION", "CWE-89", "GOD_CLASS", "CWE-200"));
        assertFalse(BenchTask.matchesPlanted("SQL_INJECTION", "CWE-89", "SECRET_HARDCODED", "CWE-798"));
        assertFalse(BenchTask.matchesPlanted("SQL_INJECTION", "CWE-89", null, null));
    }
}
