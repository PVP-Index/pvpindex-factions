package com.pvpindex.factions.command.sub.power;


import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;


import com.pvpindex.factions.command.CommandTestBase;
import com.pvpindex.factions.integration.vault.VaultEconomy;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.repository.PlayerRepository;
import com.pvpindex.factions.data.repository.PowerHistoryRepository;
import com.pvpindex.factions.service.PowerService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import com.pvpindex.factions.command.StorageTest;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;


@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("CmdPower - /f power")
class CmdPowerTest extends CommandTestBase {


    @Mock private VaultEconomy vaultEconomy;
    @Mock private PowerService powerService;
    @Mock private PlayerRepository players;
    @Mock private PowerHistoryRepository history;


    private CmdPower cmd;


    @BeforeEach
    void setUp() {
        cmd = new CmdPower(vaultEconomy, config, repos, powerService);
    }


    @StorageTest
    @DisplayName("perform - shows power and regeneration")
    void testShowsPower() throws Exception {
        final UUID id = UUID.randomUUID();
        final PlayerModel member = new PlayerModel(id.toString());
        member.setPower(7);
        when(player.getUniqueId()).thenReturn(id);
        when(repos.players()).thenReturn(players);
        when(players.find(id.toString())).thenReturn(Optional.of(member));
        when(repos.powerHistory()).thenReturn(history);
        cmd.execute(ctx());


        verify(player).sendMessage(argThat(componentContains("Power")));
        verify(player).sendMessage(argThat(componentContains("online")));
    }
}
