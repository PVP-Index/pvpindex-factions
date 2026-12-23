package com.pvpindex.factions.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pvpindex.factions.data.model.FactionModel;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ShieldRulesTest {
    @Test
    void overnightWindowUsesStartingWeekday() {
        final FactionModel faction = new FactionModel("faction");
        faction.setShieldStartHour(22);
        faction.setShieldDurationHours(4);
        faction.setShieldDays(ShieldRules.days("mon"));
        assertTrue(faction.isShieldActive(Instant.parse("2026-12-21T23:00:00Z").toEpochMilli()));
        assertTrue(faction.isShieldActive(Instant.parse("2026-12-22T01:59:00Z").toEpochMilli()));
        assertFalse(faction.isShieldActive(Instant.parse("2026-12-22T02:00:00Z").toEpochMilli()));
        assertFalse(faction.isShieldActive(Instant.parse("2026-12-22T23:00:00Z").toEpochMilli()));
    }

    @Test
    void validatesDaysAndCooldown() {
        assertEquals(127, ShieldRules.days("all"));
        assertEquals(5, ShieldRules.days("mon,wed"));
        assertThrows(IllegalArgumentException.class, () -> ShieldRules.days("mon,invalid"));
        assertEquals(500, ShieldRules.cooldownRemaining(1000, 1, 1500));
        assertEquals(0, ShieldRules.cooldownRemaining(1000, 1, 2000));
        assertTrue(ShieldRules.validSpacing(127, 8, 3600));
        assertFalse(ShieldRules.validSpacing(127, 24, 1));
        assertTrue(ShieldRules.validSpacing(1, 24, 3600));
        assertFalse(ShieldRules.validSpacing(5, 24, 86_401));
    }
}
