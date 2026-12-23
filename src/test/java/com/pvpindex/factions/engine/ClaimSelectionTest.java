package com.pvpindex.factions.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ClaimSelectionTest {
    @Test
    void shapesAndLimits() {
        assertEquals(1, ClaimSelection.select("one", 9, 100).size());
        assertEquals(9, ClaimSelection.select("square", 1, 100).size());
        final var circle = ClaimSelection.select("circle", 2, 100);
        assertEquals(13, circle.size());
        assertFalse(circle.contains(new ClaimSelection.Offset(2, 2)));
        assertTrue(circle.contains(new ClaimSelection.Offset(0, 0)));
        assertEquals(3, ClaimSelection.select("square", Integer.MAX_VALUE, 3).size());
        assertEquals(9, ClaimSelection.select("fill", 20, 100).size());
    }
}
