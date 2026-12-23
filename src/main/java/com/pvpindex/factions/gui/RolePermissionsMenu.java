package com.pvpindex.factions.gui;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.RankModel;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.service.RolePermission;
import com.pvpindex.factions.util.MsgUtil;
import java.util.List;
 import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Owner-only editor for build and land permissions. */
public final class RolePermissionsMenu implements Listener {
    private final Repositories repos;
    private final TaskScheduler scheduler;
    private final Logger logger;
    public RolePermissionsMenu(final Repositories repos, final TaskScheduler scheduler, final Logger logger) {
        this.repos = repos;
        this.scheduler = scheduler;
        this.logger = logger;
    }

    private record Holder(String factionId, String rankId, int page) implements InventoryHolder {
        @Override
        public Inventory getInventory() {
            return null;
        }
    }

    private String ownedFaction(final Player player) throws StorageException {
        final var member = repos.players().find(player.getUniqueId().toString()).orElse(null);
        if (member == null || !member.isInFaction()) {
            return null;
        }
        final FactionModel faction = repos.factions().find(member.getFactionId()).orElse(null);
        return faction != null && faction.isOwner(player.getUniqueId()) ? faction.getId() : null;
    }

    public void open(final Player player) {
        show(player, null, 0);
    }

    private void show(final Player player, final String rankId, final int page) {
        try {
            final String factionId = ownedFaction(player);
            if (factionId == null) {
                MsgUtil.sendKey(player, "general.must-be-owner", "<red>Only the faction owner can do that.</red>");
                return;
            }
            final List<RankModel> ranks = repos.ranks().findByFactionId(factionId);
            final RankModel selected = ranks.stream().filter(r -> r.getId().equals(rankId)).findFirst().orElse(null);
            if (rankId != null && selected == null) {
                return;
            }
            final Holder holder = new Holder(factionId, rankId, page);
            final Inventory inventory = Bukkit.createInventory(holder, 54, MsgUtil.toLegacy(selected == null
                ? MsgUtil.message(player, "permissions.title", "Faction roles")
                : MsgUtil.message(player, "permissions.editor-title", "Role permissions")));
            if (selected == null) {
                final int start = Math.min(Math.max(0, page) * 45, Math.max(0, ((ranks.size() - 1) / 45) * 45));
                for (int i = start; i < ranks.size() && i < start + 45; i++) {
                    inventory.setItem(i - start, item(Material.NAME_TAG, ranks.get(i).getName()));
                }
                if (start > 0) {
                    inventory.setItem(45, item(Material.ARROW, label(player, "previous", "Previous")));
                }
                if (start + 45 < ranks.size()) {
                    inventory.setItem(53, item(Material.ARROW, label(player, "next", "Next")));
                }
            } else {
                if (!selected.isOwner()) {
                    for (final RolePermission permission : RolePermission.values()) {
                        if (permission == RolePermission.UPGRADE && !selected.isOfficerOrAbove()) {
                            continue;
                        }
                        final boolean enabled = permission.enabled(selected.getPermissions());
                        inventory.setItem(permission.ordinal(), item(enabled ? Material.LIME_DYE : Material.GRAY_DYE,
                            label(player, permission.name().toLowerCase(java.util.Locale.ROOT), permission.name())
                                + " - " + label(player, enabled ? "enabled" : "disabled", enabled ? "enabled" : "disabled")));
                    }
                } else {
                    inventory.setItem(22, item(Material.SHIELD, label(player, "owner", "Owner permissions are always enabled")));
                }
                inventory.setItem(45, item(Material.ARROW, label(player, "back", "Back")));
            }
            player.openInventory(inventory);
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to open role permissions", e);
        }
    }

    private String label(final Player player, final String key, final String fallback) {
        return MsgUtil.message(player, "permissions." + key, fallback);
    }

    private ItemStack item(final Material material, final String name) {
        final ItemStack stack = new ItemStack(material);
        final ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(MsgUtil.toLegacy(name));
        stack.setItemMeta(meta);
        return stack;
    }

    @EventHandler
    public void onDrag(final InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClick(final InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || event.getRawSlot() < 0
                || event.getRawSlot() >= 54 || !event.isLeftClick()) {
            return;
        }
        try {
            if (!holder.factionId().equals(ownedFaction(player))) {
                player.closeInventory();
                return;
            }
            final int slot = event.getRawSlot();
            if (holder.rankId() == null) {
                final List<RankModel> ranks = repos.ranks().findByFactionId(holder.factionId());
                final int index = holder.page() * 45 + slot;
                if (slot < 45 && index < ranks.size()) {
                    final String id = ranks.get(index).getId();
                    scheduler.runSyncForPlayer(player, () -> show(player, id, holder.page()));
                } else if (slot == 45 && holder.page() > 0) {
                    scheduler.runSyncForPlayer(player, () -> show(player, null, holder.page() - 1));
                } else if (slot == 53 && (holder.page() + 1) * 45 < ranks.size()) {
                    scheduler.runSyncForPlayer(player, () -> show(player, null, holder.page() + 1));
                }
                return;
            }
            if (slot == 45) {
                scheduler.runSyncForPlayer(player, () -> show(player, null, holder.page()));
                return;
            }
            final RankModel rank = repos.ranks().find(holder.rankId()).orElse(null);
            if (rank == null || rank.isOwner() || !holder.factionId().equals(rank.getFactionId())
                    || slot >= RolePermission.values().length) {
                return;
            }
            if (RolePermission.values()[slot] == RolePermission.UPGRADE && !rank.isOfficerOrAbove()) {
                return;
            }
            rank.setPermissions(RolePermission.values()[slot].toggle(rank.getPermissions()));
            repos.ranks().save(rank);
            scheduler.runSyncForPlayer(player, () -> show(player, holder.rankId(), holder.page()));
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Failed to update role permissions for " + player.getUniqueId(), e);
            MsgUtil.sendKey(player, "permissions.save-failed", "<red>Could not update role permissions.</red>");
        }
    }
}
