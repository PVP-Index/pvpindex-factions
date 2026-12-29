package com.pvpindex.factions.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** Existing servers have none of these keys, so the code defaults must be the safe ones. */
class ProtectionDefaultsTest {

    @Test
    void missingKeysUseSafeDefaults() {
        final var config = new FactionsConfig(new YamlConfiguration());
        assertTrue(config.isContainerProtectionEnabled());
        assertFalse(config.isAllyContainerAccessEnabled());
        assertTrue(config.isSystemZoneContainerProtectionEnabled());
        assertTrue(config.isAllyBuildEnabled());
        assertEquals("officer", config.getBankWithdrawRole());
    }

    @Test
    void unknownWithdrawRoleFallsBackToOfficer() {
        final var yaml = new YamlConfiguration();
        yaml.set("factions.economy.bank.withdraw-role", "everyone");
        assertEquals("officer", new FactionsConfig(yaml).getBankWithdrawRole());
    }
}
