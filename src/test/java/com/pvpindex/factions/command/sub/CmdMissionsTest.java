package com.pvpindex.factions.command.sub;

import static org.mockito.Mockito.verify;

import com.pvpindex.factions.command.CommandTestBase;
import com.pvpindex.factions.gui.MissionMenu;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.mockito.MockMakers;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CmdMissionsTest extends CommandTestBase {
    @Test
    void opensMissionMenu() {
        final var menu = org.mockito.Mockito.mock(MissionMenu.class,
            org.mockito.Mockito.withSettings().mockMaker(MockMakers.INLINE));
        new CmdMissions(menu).execute(ctx());
        verify(menu).open(player);
    }
}
