package com.pvpindex.factions.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.DirtyFactions;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.RaidState;
import com.pvpindex.factions.data.repository.RaidStateRepository;
import java.util.Optional;
import org.mockito.MockMakers;
import org.mockito.Mockito;
import org.junit.jupiter.api.Test;

class RaidRulesTest {
    @Test
    void dtrRecoversOnlyAfterFreezeAndCapsAtMaximum() {
        final FactionsConfig config = mock(FactionsConfig.class);
        com.pvpindex.factions.UpgradeTestSupport.disable(config);
        when(config.getDtrMax()).thenReturn(3.0);
        when(config.getDtrRegenPerHour()).thenReturn(1.0);
        final RaidState state = new RaidState("faction");
        state.setDtr(-1);
        state.setDtrUpdated(1000);
        state.setFreezeUntil(3_601_000);
        assertEquals(-1, RaidRules.dtr(state, config, 2_000), 0.00001);
        assertEquals(0, RaidRules.dtr(state, config, 7_201_000), 0.00001);
        assertEquals(3, RaidRules.dtr(state, config, 99_999_999), 0.00001);
        assertEquals(3, RaidRules.dtr(null, config, 0), 0.00001);
    }

    @Test
    void repeatedAndReciprocalKillsShareCooldown() {
        final KillCooldown cooldown = new KillCooldown(2);
        assertTrue(cooldown.allow("a", "b", 100, 1000));
        assertFalse(cooldown.allow("b", "a", 500, 1000));
        assertTrue(cooldown.allow("a", "b", 1100, 1000));
        assertTrue(cooldown.allow("a", "c", 1100, 1000));
        assertTrue(cooldown.allow("a", "d", 1100, 1000));
        assertTrue(cooldown.allow("a", "b", 1101, 1000));
    }

    @Test
    void deathExtendsFreezeWithoutShorteningItAndBoundsDtr() throws Exception {
        final Repositories repos = mock(Repositories.class);
        final RaidStateRepository states = Mockito.mock(RaidStateRepository.class,
            Mockito.withSettings().mockMaker(MockMakers.INLINE));
        final FactionsConfig config = mock(FactionsConfig.class);
        com.pvpindex.factions.UpgradeTestSupport.disable(config);
        final RaidState state = new RaidState("faction");
        state.setDtr(-2);
        state.setDtrUpdated(1000);
        state.setFreezeUntil(50_000);
        when(repos.raidStates()).thenReturn(states);
        when(repos.dirtyFactions()).thenReturn(new DirtyFactions());
        when(states.state("faction")).thenReturn(Optional.of(state));
        when(config.isDtrMode()).thenReturn(true);
        when(config.getDtrMax()).thenReturn(3.0);
        when(config.getDtrLoss()).thenReturn(2.0);
        when(config.getDtrFreezeSeconds()).thenReturn(10);

        RaidRules.onDeath(repos, config, "faction", 2000);

        assertEquals(-3, state.getDtr(), 0.00001);
        assertEquals(50_000, state.getFreezeUntil());
        assertEquals(2000, state.getDtrUpdated());
        verify(states).save(state);
    }

    @Test
    void disabledFreezeAvoidsStorageAndRecoveryFinishChecksDeadline() throws Exception {
        final Repositories repos = mock(Repositories.class);
        final FactionsConfig config = mock(FactionsConfig.class);
        com.pvpindex.factions.UpgradeTestSupport.disable(config);
        RaidRules.onDeath(repos, config, "faction", 1000);
        verify(repos, never()).raidStates();
        final RaidStateRepository states = Mockito.mock(RaidStateRepository.class,
            Mockito.withSettings().mockMaker(MockMakers.INLINE));
        final RaidState state = new RaidState("faction");
        state.setRecoveryUntil(5000);
        when(repos.raidStates()).thenReturn(states);
        when(states.state("faction")).thenReturn(Optional.of(state));
        RaidRules.finishRecovery(repos, "faction", 4000);
        verify(states, never()).save(state);
        RaidRules.finishRecovery(repos, "faction", 5000);
        assertEquals(0, state.getRecoveryUntil());
        verify(states).save(state);
    }
}
