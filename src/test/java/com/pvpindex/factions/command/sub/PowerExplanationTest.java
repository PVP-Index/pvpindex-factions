package com.pvpindex.factions.command.sub;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.command.CommandTestBase;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.RaidState;
import com.pvpindex.factions.data.repository.RaidStateRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockMakers;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PowerExplanationTest extends CommandTestBase {
    @Mock(mockMaker = MockMakers.INLINE) private RaidStateRepository states;

    @Test
    void showsCapacityFreezeAndRecovery() throws Exception {
        final FactionModel faction = new FactionModel("faction");
        final RaidState state = new RaidState("faction");
        state.setFreezeUntil(System.currentTimeMillis() + 60_000);
        state.setRecoveryUntil(System.currentTimeMillis() + 120_000);
        when(config.getFactionFreezeSeconds()).thenReturn(60);
        when(config.getRaidRecoverySeconds()).thenReturn(120);
        when(config.getLandPerPower()).thenReturn(2.0);
        when(config.getMaxLand()).thenReturn(100);
        when(repos.raidStates()).thenReturn(states);
        when(states.state("faction")).thenReturn(Optional.of(state));

        final var lines = PowerExplanation.faction(ctx(), faction, 15, 3);

        assertTrue(lines.stream().anyMatch(line -> line.contains("7")));
        assertTrue(lines.stream().anyMatch(line -> line.contains("frozen")));
        assertTrue(lines.stream().anyMatch(line -> line.contains("recovery")));
    }

    @Test
    void dtrUsesMemberCapacityAndHourlyRecovery() throws Exception {
        final FactionModel faction = new FactionModel("faction");
        when(config.isDtrMode()).thenReturn(true);
        when(config.getDtrMax()).thenReturn(3.0);
        when(config.getDtrLandPerMember()).thenReturn(10);
        when(config.getMaxLand()).thenReturn(25);
        when(config.getDtrRegenPerHour()).thenReturn(0.5);
        when(repos.raidStates()).thenReturn(states);

        final var lines = PowerExplanation.faction(ctx(), faction, 100, 4);

        assertTrue(lines.stream().anyMatch(line -> line.contains("25")));
        assertTrue(lines.stream().anyMatch(line -> line.contains("3.00")));
        assertTrue(PowerExplanation.regeneration(ctx()).contains("0.50"));
    }
}
