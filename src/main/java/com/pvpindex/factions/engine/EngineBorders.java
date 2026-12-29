package com.pvpindex.factions.engine;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.plugin.Plugin;

/**
 * Stops machines and liquids reaching across a territory border into claimed land.
 * Anything moving within one owner's land, or out into the wilderness, is unaffected.
 */
public class EngineBorders implements Listener {

    private final Repositories repos;
    private final FactionsConfig config;
    private final Logger logger;

    public EngineBorders(final Repositories repos, final FactionsConfig config, final Logger logger) {
        this.repos = repos;
        this.config = config;
        this.logger = logger;
    }

    public void register(final Plugin plugin) {
        org.bukkit.Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    /** Water and lava poured just outside a claim must not flow in. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLiquidFlow(final BlockFromToEvent event) {
        if (config.isLiquidBorderProtectionEnabled() && entersForeignClaim(event.getBlock(), event.getToBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDispense(final BlockDispenseEvent event) {
        if (config.isDispenserBorderProtectionEnabled()
                && event.getBlock().getBlockData() instanceof Directional dispenser
                && entersForeignClaim(event.getBlock(), event.getBlock().getRelative(dispenser.getFacing()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(final BlockPistonExtendEvent event) {
        final Block piston = event.getBlock();
        if (config.isPistonBorderProtectionEnabled()
                && (entersForeignClaim(piston, piston.getRelative(event.getDirection()))
                    || crosses(piston, event.getBlocks(), event.getDirection()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(final BlockPistonRetractEvent event) {
        final Block piston = event.getBlock();
        final BlockFace facing = piston.getBlockData() instanceof Directional directional
            ? directional.getFacing() : event.getDirection();
        if (config.isPistonBorderProtectionEnabled()
                && crosses(piston, event.getBlocks(), facing.getOppositeFace())) {
            event.setCancelled(true);
        }
    }

    /** Whether any moved block starts or ends in a claim the piston's owner does not hold. */
    private boolean crosses(final Block piston, final List<Block> moved, final BlockFace movement) {
        for (final Block block : moved) {
            if (entersForeignClaim(piston, block) || entersForeignClaim(piston, block.getRelative(movement))) {
                return true;
            }
        }
        return false;
    }

    private boolean entersForeignClaim(final Block source, final Block target) {
        if (source.getX() >> 4 == target.getX() >> 4 && source.getZ() >> 4 == target.getZ() >> 4) {
            return false;
        }
        try {
            final String targetOwner = owner(target);
            return targetOwner != null && !Objects.equals(owner(source), targetOwner);
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to check border protection", e);
            return true;
        }
    }

    private String owner(final Block block) throws StorageException {
        return repos.board().factionIdAt(block.getWorld().getName(), block.getX() >> 4, block.getZ() >> 4).orElse(null);
    }
}
