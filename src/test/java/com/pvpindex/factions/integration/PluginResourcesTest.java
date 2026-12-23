package com.pvpindex.factions.integration;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class PluginResourcesTest {
    @Test
    void pluginDescriptorIsValid() throws Exception {
        try (var stream = getClass().getResourceAsStream("/plugin.yml")) {
            assertNotNull(stream);
            final var config = new YamlConfiguration();
            config.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
            assertTrue(config.contains("permissions.factions.cmd.voice"));
            assertTrue(config.getStringList("softdepend").contains("voicechat"));
        }
    }

    @Test
    void allRewardProfilesAreValidAndDisabledByDefault() throws Exception {
        try (var stream = getClass().getResourceAsStream("/integrations.yml")) {
            assertNotNull(stream);
            final var config = new YamlConfiguration();
            config.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
            final var profiles = config.getConfigurationSection("mission-rewards");
            assertNotNull(profiles);
            assertTrue(profiles.getKeys(false).size() >= 20);
            for (final String key : profiles.getKeys(false)) {
                assertTrue(!profiles.getBoolean(key + ".enabled"));
                assertNotNull(profiles.getString(key + ".command"));
            }
        }
    }
}
