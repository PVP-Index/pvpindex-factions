package com.pvpindex.factions.engine;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.repository.BoardRepository;
import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;

/** Chunk 0 is wilderness, chunk 1 is claimed. */
class EngineBordersTest {

    private final Repositories repos = mock(Repositories.class);
    private final FactionsConfig config = mock(FactionsConfig.class);
    private final World world = mock(World.class);
    private EngineBorders engine;

    private static <T> T mockFinal(final Class<T> type) {
        return mock(type, withSettings().mockMaker(MockMakers.INLINE));
    }

    @BeforeEach
    void setUp() throws Exception {
        final BoardRepository board = mock(BoardRepository.class);
        when(repos.board()).thenReturn(board);
        when(world.getName()).thenReturn("world");
        when(board.factionIdAt("world", 0, 0)).thenReturn(Optional.empty());
        when(board.factionIdAt("world", 1, 0)).thenReturn(Optional.of("claimed"));
        when(config.isLiquidBorderProtectionEnabled()).thenReturn(true);
        when(config.isPistonBorderProtectionEnabled()).thenReturn(true);
        engine = new EngineBorders(repos, config, Logger.getLogger("test"));
    }

    private Block at(final int x) {
        final Block block = mock(Block.class);
        when(block.getWorld()).thenReturn(world);
        when(block.getX()).thenReturn(x);
        return block;
    }

    private BlockFromToEvent flow(final int from, final int to) {
        final Block source = at(from);
        final Block target = at(to);
        final BlockFromToEvent event = mockFinal(BlockFromToEvent.class);
        when(event.getBlock()).thenReturn(source);
        when(event.getToBlock()).thenReturn(target);
        engine.onLiquidFlow(event);
        return event;
    }

    @Test
    void liquidCannotFlowIntoAClaim() {
        verify(flow(15, 16)).setCancelled(true);
    }

    @Test
    void liquidFlowsOutAndWithinAClaim() {
        verify(flow(16, 15), never()).setCancelled(true);
        verify(flow(17, 18), never()).setCancelled(true);
    }

    @Test
    void liquidProtectionCanBeDisabled() {
        when(config.isLiquidBorderProtectionEnabled()).thenReturn(false);
        verify(flow(15, 16), never()).setCancelled(true);
    }

    @Test
    void pistonCannotPushBlocksIntoAClaim() {
        final Block piston = at(13);
        final Block head = at(14);
        final Block moved = at(15);
        final Block destination = at(16);
        when(piston.getRelative(BlockFace.EAST)).thenReturn(head);
        when(moved.getRelative(BlockFace.EAST)).thenReturn(destination);
        final BlockPistonExtendEvent event = mockFinal(BlockPistonExtendEvent.class);
        when(event.getBlock()).thenReturn(piston);
        when(event.getDirection()).thenReturn(BlockFace.EAST);
        when(event.getBlocks()).thenReturn(List.of(moved));
        engine.onPistonExtend(event);
        verify(event).setCancelled(true);
    }
}
