package com.pvpindex.factions.gui;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.mission.MissionService;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.util.MsgUtil;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

/** Read-only, paginated faction mission progress. */
public final class MissionMenu implements Listener {
    private static final int PAGE_SIZE = 45;
    private final MissionService service;
    private final TaskScheduler scheduler;
    private final Logger log;

    private record Holder(int page, String leaderboard, List<String> missions) implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }

    public MissionMenu(final MissionService service, final TaskScheduler scheduler, final Logger log) {
        this.service = service;
        this.scheduler = scheduler;
        this.log = log;
    }

    public void open(final Player player) { open(player, 0); }

    private void open(final Player player, final int requested) {
        if (!service.catalog().enabled()) {
            MsgUtil.sendKey(player, "missions.disabled", "<red>Faction missions are disabled.");
            return;
        }
        try {
            final String faction = service.faction(player.getUniqueId());
            if (faction == null) {
                MsgUtil.sendKey(player, "missions.no-faction", "<red>You must be in a faction.");
                return;
            }
            final var views = service.views(faction, Instant.now());
            final int pages = Math.max(1, (views.size() + PAGE_SIZE - 1) / PAGE_SIZE);
            final int page = Math.max(0, Math.min(requested, pages - 1));
            final Holder holder = new Holder(page, null, new ArrayList<>());
            final Inventory inventory = Bukkit.createInventory(holder, 54,
                MsgUtil.toLegacy(MsgUtil.message(player, "missions.title", "Faction missions")));
            for (int i = page * PAGE_SIZE; i < Math.min(views.size(), (page + 1) * PAGE_SIZE); i++) {
                final var view = views.get(i);
                holder.missions().add(view.id());
                final ItemStack item = new ItemStack(view.rewarded() ? Material.LIME_DYE : view.icon());
                final var meta = item.getItemMeta();
                meta.setDisplayName(MsgUtil.toLegacy("<gold>") + view.name().replace("§", ""));
                final List<String> lore = new ArrayList<>();
                if (!view.description().isBlank()) {
                    lore.add(MsgUtil.toLegacy("<gray>") + view.description().replace("§", ""));
                }
                lore.add(line(player, "missions.tier", "Tier: {tier}").replace("{tier}", "" + view.tier()));
                if (!view.next().isEmpty()) {
                    final var next = service.catalog().definition(view.next());
                    lore.add(line(player, "missions.next-tier", "Next tier: {name}")
                        .replace("{name}", next == null ? view.next() : next.name()));
                }
                lore.add(line(player, "missions." + view.period().toLowerCase(Locale.ROOT), view.period()));
                lore.add(line(player, "missions.progress", "Progress: {progress}/{target}")
                    .replace("{progress}", "" + view.progress()).replace("{target}", "" + view.target()));
                if (view.required() == 0) {
                    lore.add(line(player, "missions.system", "Faction-wide objective"));
                } else {
                    lore.add(line(player, "missions.members", "Contributors: {count}/{required}")
                        .replace("{count}", "" + view.members()).replace("{required}", "" + view.required()));
                }
                lore.add(line(player, "missions.reward", "Bank reward: {reward}")
                    .replace("{reward}", String.format(Locale.ROOT, "%.2f", view.reward())));
                if (view.required() > 0) {
                    lore.add(line(player, "missions.leaderboard-click", "Click to view contributions"));
                }
                if (view.rewarded()) {
                    lore.add(line(player, "missions.paid", "Completed"));
                }
                meta.setLore(lore);
                item.setItemMeta(meta);
                inventory.setItem(i % PAGE_SIZE, item);
            }
            inventory.setItem(49, button(player, "missions.leaderboard", "Contribution leaderboard"));
            if (page > 0) {
                inventory.setItem(45, button(player, "missions.previous", "Previous page"));
            }
            if (page + 1 < pages) {
                inventory.setItem(53, button(player, "missions.next", "Next page"));
            }
            player.openInventory(inventory);
        } catch (StorageException e) {
            log.log(Level.WARNING, "Could not open faction missions", e);
            MsgUtil.sendKey(player, "missions.failed", "<red>Could not load faction missions.");
        }
    }

    private void leaderboard(final Player player, final String mission, final int requested) {
        try {
            final String faction = service.faction(player.getUniqueId());
            if (faction == null) {
                MsgUtil.sendKey(player, "missions.no-faction", "<red>You must be in a faction.");
                return;
            }
            final var leaders = service.leaderboard(faction, "*".equals(mission) ? null : mission, Instant.now());
            final int pages = Math.max(1, (leaders.size() + PAGE_SIZE - 1) / PAGE_SIZE);
            final int page = Math.max(0, Math.min(requested, pages - 1));
            final Inventory inventory = Bukkit.createInventory(new Holder(page, mission, List.of()), 54,
                MsgUtil.toLegacy(MsgUtil.message(player, "missions.leaderboard", "Contribution leaderboard")));
            for (int i = page * PAGE_SIZE; i < Math.min(leaders.size(), (page + 1) * PAGE_SIZE); i++) {
                final var leader = leaders.get(i);
                final var item = new ItemStack(Material.PAPER);
                final var meta = item.getItemMeta();
                final String name = leader.name().isEmpty() ? leader.player().toString() : leader.name();
                meta.setDisplayName(MsgUtil.toLegacy("<gold>") + "#" + (i + 1) + " " + name);
                meta.setLore(List.of(line(player, "missions.contributions", "Contributions: {count}")
                    .replace("{count}", "" + leader.count())));
                item.setItemMeta(meta);
                inventory.setItem(i % PAGE_SIZE, item);
            }
            inventory.setItem(45, button(player, "missions.back", "Back to missions"));
            if (page > 0) {
                inventory.setItem(48, button(player, "missions.previous", "Previous page"));
            }
            if (page + 1 < pages) {
                inventory.setItem(50, button(player, "missions.next", "Next page"));
            }
            player.openInventory(inventory);
        } catch (StorageException e) {
            log.log(Level.WARNING, "Could not open mission leaderboard", e);
            MsgUtil.sendKey(player, "missions.failed", "<red>Could not load faction missions.");
        }
    }

    private String line(final Player player, final String key, final String fallback) {
        return MsgUtil.toLegacy(MsgUtil.message(player, key, "<gray>" + fallback));
    }

    private ItemStack button(final Player player, final String key, final String fallback) {
        final var item = new ItemStack(Material.ARROW);
        final var meta = item.getItemMeta();
        meta.setDisplayName(line(player, key, fallback));
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void click(final InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) {
            return;
        }
        event.setCancelled(true);
        if (event.getWhoClicked() instanceof Player player) {
            final int slot = event.getRawSlot();
            if (holder.leaderboard() != null) {
                if (slot == 45) {
                    scheduler.runSyncForPlayer(player, () -> open(player));
                } else if (slot == 48 && holder.page() > 0 || slot == 50) {
                    scheduler.runSyncForPlayer(player, () ->
                        leaderboard(player, holder.leaderboard(), holder.page() + (slot == 48 ? -1 : 1)));
                }
            } else if (slot >= 0 && slot < holder.missions().size()) {
                final String mission = holder.missions().get(slot);
                scheduler.runSyncForPlayer(player, () -> leaderboard(player, mission, 0));
            } else if (slot == 49) {
                scheduler.runSyncForPlayer(player, () -> leaderboard(player, "*", 0));
            } else if (slot == 45 && holder.page() > 0 || slot == 53) {
                scheduler.runSyncForPlayer(player, () -> open(player, holder.page() + (slot == 45 ? -1 : 1)));
            }
        }
    }

    @EventHandler
    public void drag(final InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }
}
