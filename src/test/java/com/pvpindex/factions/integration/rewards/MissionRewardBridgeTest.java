package com.pvpindex.factions.integration.rewards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.scheduler.TaskScheduler;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MissionRewardBridgeTest {
    @TempDir
    Path folder;

    @Test
    void validatesAndRendersArguments() {
        assertEquals("points give Alex_2 12", MissionRewardBridge.render(
            "points give {player} {amount}", "Alex_2", 12, "default"));
        assertFalse(MissionRewardBridge.validTemplate("points give {player} {unknown}"));
        assertFalse(MissionRewardBridge.validTemplate("say hello"));
        assertFalse(MissionRewardBridge.validTemplate("say {player}\nstop"));
        assertThrows(IllegalArgumentException.class, () -> MissionRewardBridge.render(
            "points give {player} {amount}", "Alex;op", 1, "default"));
        assertThrows(IllegalArgumentException.class, () -> MissionRewardBridge.render(
            "points give {player} {amount}", "Alex", 0, "default"));
    }

    @Test
    void bundledProfilesRenderSafely() throws Exception {
        try (var stream = getClass().getResourceAsStream("/integrations.yml")) {
            org.junit.jupiter.api.Assertions.assertNotNull(stream);
            final var config = new org.bukkit.configuration.file.YamlConfiguration();
            config.load(new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8));
            final var profiles = config.getConfigurationSection("mission-rewards");
            org.junit.jupiter.api.Assertions.assertNotNull(profiles);
            assertEquals("quests admin moddata start {player} {value}", profiles.getString("Quests.command"));
            for (final String key : profiles.getKeys(false)) {
                final String command = profiles.getString(key + ".command");
                final String value = profiles.getString(key + ".value", "default");
                org.junit.jupiter.api.Assertions.assertTrue(MissionRewardBridge.validTemplate(command));
                org.junit.jupiter.api.Assertions.assertFalse(MissionRewardBridge.render(command, "Alex", 1, value)
                    .contains("{"));
            }
        }
    }

    @Test
    void existingConfigCanEnableNewBundledProfileWithoutOverwritingOtherSettings() throws Exception {
        Files.writeString(folder.resolve("integrations.yml"), """
            mission-rewards:
              EcoArmor:
                enabled: true
                value: "set:guard"
            """);
        final Plugin plugin = mock(Plugin.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        final TaskScheduler scheduler = mock(TaskScheduler.class);
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(scheduler).runSync(any());
        final var gateway = mock(MissionRewardBridge.Gateway.class);
        when(gateway.onlineName(any())).thenReturn("Alex");
        when(gateway.enabled("EcoArmor")).thenReturn(true);
        final var bridge = new MissionRewardBridge(plugin, scheduler, gateway);
        bridge.completed("miner", UUID.randomUUID());
        org.mockito.Mockito.verify(gateway).dispatch("ecoarmor give Alex set:guard");
        org.mockito.Mockito.verify(gateway, org.mockito.Mockito.times(1)).dispatch(any());
    }

    @Test
    void dispatchesOnlyMatchingEnabledProvidersForOnlinePlayers() throws Exception {
        Files.writeString(folder.resolve("integrations.yml"), """
            mission-rewards:
              points:
                enabled: true
                plugin: PlayerPoints
                command: "points give {player} {amount}"
                amount: 12
                missions: [miner]
              missing:
                enabled: true
                plugin: mcMMO
                command: "addlevels {player} mining {amount}"
            """);
        final Plugin plugin = mock(Plugin.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        final TaskScheduler scheduler = mock(TaskScheduler.class);
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(scheduler).runSync(any());
        final var gateway = mock(MissionRewardBridge.Gateway.class);
        final var bridge = new MissionRewardBridge(plugin, scheduler, gateway);
        final UUID id = UUID.randomUUID();
        when(gateway.onlineName(id)).thenReturn("Alex");
        when(gateway.enabled("PlayerPoints")).thenReturn(true);
        bridge.completed("miner", id);
        bridge.completed("other", id);
        when(gateway.onlineName(id)).thenReturn(null);
        bridge.completed("miner", id);
        org.mockito.Mockito.verify(gateway).dispatch("points give Alex 12");
        org.mockito.Mockito.verify(gateway, org.mockito.Mockito.times(1)).dispatch(any());
    }
}
