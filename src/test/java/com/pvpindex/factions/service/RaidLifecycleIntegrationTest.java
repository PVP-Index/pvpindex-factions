package com.pvpindex.factions.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.command.TestDatabase;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.service.PowerService.Request;
import com.pvpindex.factions.service.PowerService.Source;
import com.pvpindex.factions.service.PowerService.ZoneContext;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RaidLifecycleIntegrationTest {
    @Test
    void dtrFreezeRecoveryAndHistorySurviveRepositoryReload() throws Exception {
        try (TestDatabase database = TestDatabase.h2()) {
            final var repos = database.repositories();
            final String defender = UUID.randomUUID().toString();
            final String attacker = UUID.randomUUID().toString();
            final String playerId = UUID.randomUUID().toString();
            final FactionModel faction = new FactionModel(defender);
            faction.setName("Defenders");
            repos.factions().save(faction);
            final PlayerModel player = new PlayerModel(playerId);
            player.setFactionId(defender);
            player.setPower(5);
            repos.players().save(player);
            final FactionsConfig config = mock(FactionsConfig.class);
        com.pvpindex.factions.UpgradeTestSupport.disable(config);
            when(config.isDtrMode()).thenReturn(true);
            when(config.getDtrMax()).thenReturn(3.0);
            when(config.getDtrLoss()).thenReturn(1.0);
            when(config.getDtrFreezeSeconds()).thenReturn(60);
            when(config.getDtrRegenPerHour()).thenReturn(1.0);
            when(config.isPowerSourceRegenOnlineEnabled()).thenReturn(true);
            when(config.getPowerSourceRegenOnlineAmount()).thenReturn(1.0);
            when(config.getPowerMax()).thenReturn(10.0);
            when(config.getActiveRaidWindowSeconds()).thenReturn(30);
            final long now = System.currentTimeMillis();
            for (int i = 0; i < 3; i++) {
                RaidRules.onDeath(repos, config, defender, now);
            }
            assertTrue(RaidRules.dtrRaidable(repos, config, defender, now));
            final var power = new PowerServiceImpl(repos, config);
            final var result = power.apply(new Request(playerId, Source.REGEN_ONLINE, 0,
                "system", "", "world", ZoneContext.OWN_CLAIMED, false));
            assertEquals("FACTION_FROZEN", result.reasonCode());
            RaidRules.noteOpponent(repos, defender, attacker);
            ShieldRules.markHostile(repos, defender, now);
            RaidRules.recordEvent(repos, defender, attacker, "OVERCLAIM", "world", 12, -9, "Territory changed");
            RaidRules.startRecovery(repos, defender, now + 120_000);

            final var reloaded = new com.pvpindex.factions.data.Repositories(database.store(), database.dataSource());
            assertTrue(RaidRules.inRecovery(reloaded, defender, now));
            assertTrue(ShieldRules.raidActive(reloaded, config, defender, now));
            assertEquals(attacker, reloaded.raidStates().state(defender).orElseThrow().getOpponentId());
            assertEquals(defender, reloaded.auditLogs()
                .findByFactionAndAction(attacker, "raid", 10, 0).get(0).getRelatedFactionId());
            RaidRules.finishRecovery(reloaded, defender, now + 120_000);
            assertFalse(RaidRules.inRecovery(reloaded, defender, now));
        }
    }
}
