package com.pvpindex.factions.command.sub;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.command.CommandTestBase;
import com.pvpindex.factions.gui.UpgradeMenu;
import com.pvpindex.factions.service.UpgradeService;
import com.pvpindex.factions.service.UpgradeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.mockito.Mock;
import org.mockito.MockMakers;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CmdUpgradesTest extends CommandTestBase {
    @Mock(mockMaker = MockMakers.INLINE) private UpgradeMenu menu;
    @Mock(mockMaker = MockMakers.INLINE) private UpgradeService service;
    private CmdUpgrades command;

    @BeforeEach
    void setUp() {
        command = new CmdUpgrades(menu, service);
    }

    @Test
    void opensMenu() {
        command.execute(ctx());
        verify(menu).open(player);
        verifyNoInteractions(service);
    }

    @Test
    void buysRequestedType() throws Exception {
        when(service.purchase(player.getUniqueId(), UpgradeType.CLAIMS, -1))
            .thenReturn(UpgradeService.Result.SUCCESS);
        command.execute(ctx("buy", "claims"));
        verify(service).purchase(player.getUniqueId(), UpgradeType.CLAIMS, -1);
    }

    @Test
    void rejectsUnknownOrExtraArguments() {
        command.execute(ctx("buy", "unknown"));
        command.execute(ctx("buy", "power", "extra"));
        verifyNoInteractions(service, menu);
    }
}
