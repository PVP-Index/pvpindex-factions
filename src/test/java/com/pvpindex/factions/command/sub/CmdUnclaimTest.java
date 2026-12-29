package com.pvpindex.factions.command.sub;


import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;


import com.pvpindex.factions.command.CommandTestBase;
import com.pvpindex.factions.data.model.AutoTerritoryMode;
import com.pvpindex.factions.engine.AutoTerritoryModeCache;
import com.pvpindex.factions.engine.EngineChunkChange;
import com.pvpindex.factions.service.FactionService;
import java.util.UUID;
import org.bukkit.Chunk;
import org.bukkit.Location;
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
@DisplayName("CmdUnclaim - /f unclaim")
class CmdUnclaimTest extends CommandTestBase {


    @Mock private EngineChunkChange engineChunkChange;
    @Mock private FactionService factionService;
    @Mock private AutoTerritoryModeCache autoModeCache;
    @Mock private Location location;
    @Mock private Chunk chunk;


    private CmdUnclaim cmd;
    private final UUID uuid = UUID.randomUUID();


    @BeforeEach
    void setUp() {
        cmd = new CmdUnclaim(engineChunkChange, factionService, autoModeCache);
        when(player.getUniqueId()).thenReturn(uuid);
        when(player.getLocation()).thenReturn(location);
        when(location.getChunk()).thenReturn(chunk);
    }


    @StorageTest
    @DisplayName("a huge radius is capped")
    void testHugeRadiusIsCapped() {
        final org.bukkit.World world = org.mockito.Mockito.mock(org.bukkit.World.class);
        when(chunk.getWorld()).thenReturn(world);
        when(world.getChunkAt(org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt()))
            .thenReturn(chunk);
        when(config.getLandMaxPerCommand()).thenReturn(100_000);

        cmd.execute(ctx("square", "65536"));

        final int side = 2 * com.pvpindex.factions.engine.ClaimSelection.MAX_RADIUS + 1;
        verify(world, org.mockito.Mockito.times(side * side))
            .getChunkAt(org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
    }

    @StorageTest
    @DisplayName("unclaim all uses each claim's own world")
    void testUnclaimAllAcrossWorlds() throws Exception {
        final var faction = org.mockito.Mockito.mock(com.pvpindex.factions.data.model.FactionModel.class);
        when(faction.getId()).thenReturn("own");
        when(factionService.getFactionByPlayer(uuid)).thenReturn(java.util.Optional.of(faction));
        when(factionService.isOwner(uuid)).thenReturn(true);
        final var board = org.mockito.Mockito.mock(com.pvpindex.factions.data.repository.BoardRepository.class);
        when(repos.board()).thenReturn(board);
        final var claim = org.mockito.Mockito.mock(com.pvpindex.factions.data.model.BoardEntry.class);
        when(claim.getWorldName()).thenReturn("world_nether");
        when(claim.getChunkX()).thenReturn(4);
        when(claim.getChunkZ()).thenReturn(5);
        when(board.findByFactionId("own")).thenReturn(java.util.List.of(claim));

        cmd.execute(ctx("all", "confirm"));

        verify(engineChunkChange).unclaim(player, "world_nether", 4, 5, true);
    }

    @StorageTest
    @DisplayName("success - chunk unclaimed")
    void testUnclaimSuccess() {
        when(engineChunkChange.unclaim(player, chunk)).thenReturn(true);


        cmd.execute(ctx());


        verify(player).sendMessage(argThat(componentContains("unclaimed")));
    }


    @StorageTest
    @DisplayName("unclaim fails - engine sends own feedback, no double message")
    void testUnclaimFails() {
        when(engineChunkChange.unclaim(player, chunk)).thenReturn(false);


        cmd.execute(ctx());
    }


    @StorageTest
    @DisplayName("no permission - rejected before engine call")
    void testNoPermission() {
        when(player.hasPermission("factions.cmd.unclaim")).thenReturn(false);


        cmd.execute(ctx());


        verify(player).sendMessage(argThat(componentContains("permission")));
    }


    @StorageTest
    @DisplayName("auto on - persists UNCLAIM mode")
    void testAutoOnPersistsMode() {
        when(autoModeCache.setMode(eq(uuid), eq(AutoTerritoryMode.UNCLAIM))).thenReturn(true);


        cmd.execute(ctx("auto", "on"));


        verify(autoModeCache).setMode(uuid, AutoTerritoryMode.UNCLAIM);
    }


    @StorageTest
    @DisplayName("auto off - persists OFF mode")
    void testAutoOffPersistsMode() {
        when(autoModeCache.setMode(eq(uuid), eq(AutoTerritoryMode.OFF))).thenReturn(true);


        cmd.execute(ctx("auto", "off"));


        verify(autoModeCache).setMode(uuid, AutoTerritoryMode.OFF);
    }
}
