package com.pvpindex.factions.command.sub;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.CommandTestBase;
import com.pvpindex.factions.data.model.AuditLogModel;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.RaidState;
import com.pvpindex.factions.data.repository.AuditLogRepository;
import com.pvpindex.factions.data.repository.RaidStateRepository;
import com.pvpindex.factions.engine.EngineChunkChange;
import com.pvpindex.factions.service.FactionService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockMakers;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CmdRaidsTest extends CommandTestBase {
    @Mock private FactionService factions;
    @Mock private EngineChunkChange claims;
    @Mock(mockMaker = MockMakers.INLINE) private RaidStateRepository states;
    @Mock private AuditLogRepository audits;
    private final UUID viewer = UUID.randomUUID();
    private final FactionModel faction = new FactionModel("defender");
    private CmdRaids command;

    @BeforeEach
    void setUp() {
        command = new CmdRaids(factions, claims);
        when(player.getUniqueId()).thenReturn(viewer);
        when(factions.getFactionByPlayer(viewer)).thenReturn(Optional.of(faction));
        when(repos.raidStates()).thenReturn(states);
        when(repos.auditLogs()).thenReturn(audits);
    }

    @Test
    void recoveryStatusTakesPrecedenceOverDtr() throws Exception {
        final RaidState state = new RaidState("defender");
        state.setDtr(-1);
        state.setDtrUpdated(System.currentTimeMillis());
        state.setRecoveryUntil(System.currentTimeMillis() + 60_000);
        when(states.state("defender")).thenReturn(Optional.of(state));
        when(config.isDtrMode()).thenReturn(true);
        when(config.getRaidRecoverySeconds()).thenReturn(60);
        when(config.getDtrMax()).thenReturn(3.0);

        command.execute(ctx());

        verify(player).sendMessage(argThat(componentContains("Recovering")));
        verify(player).sendMessage(argThat(componentContains("remaining")));
        verify(claims, never()).computeMaxLand(faction, "defender");
    }

    @Test
    void historyRequiresOfficer() throws Exception {
        command.execute(ctx("history"));

        verify(player).sendMessage(argThat(componentContains("officers")));
        verify(audits, never()).findByFactionAndAction("defender", "raid", 10, 0);
    }

    @Test
    void historyRendersParticipantsAndLocation() throws Exception {
        final AuditLogModel entry = new AuditLogModel("event");
        entry.setAction("raid");
        entry.setDetail("Territory changed");
        entry.setRaidEvent("OVERCLAIM");
        entry.setRelatedFactionId("attacker");
        entry.setWorld("world");
        entry.setChunkX(-2);
        entry.setChunkZ(4);
        when(factions.isOfficerOrAbove(viewer)).thenReturn(true);
        when(audits.findByFactionAndAction("defender", "raid", 10, 10)).thenReturn(List.of(entry));
        when(repos.factions()).thenReturn(org.mockito.Mockito.mock(
            com.pvpindex.factions.data.repository.FactionRepository.class));

        command.execute(ctx("history", "2"));

        verify(player).sendMessage(argThat(componentContains("page 2")));
        verify(player).sendMessage(argThat(componentContains("world -2,4")));
    }

    @Test
    void invalidPageDefaultsToFirstAndStorageErrorsAreReported() throws Exception {
        when(factions.isOfficerOrAbove(viewer)).thenReturn(true);
        when(audits.findByFactionAndAction("defender", "raid", 10, 0)).thenThrow(new StorageException("offline"));

        command.execute(ctx("history", "bad"));

        verify(player).sendMessage(argThat(componentContains("Could not load")));
    }

    @Test
    void unknownActionShowsUsage() {
        command.execute(ctx("unknown"));
        verify(player).sendMessage(argThat(componentContains("Usage")));
    }
}
