package com.pvpindex.factions.gui;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.service.UpgradeService;
import com.pvpindex.factions.service.UpgradeType;
import com.pvpindex.factions.util.MsgUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.EnumMap;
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

/** Displays the next purchase and rechecks it when clicked. */
public final class UpgradeMenu implements Listener {
    private final Repositories repos;
    private final FactionsConfig config;
    private final UpgradeService service;
    private final TaskScheduler scheduler;
    private final Logger logger;

    public UpgradeMenu(final Repositories repos, final FactionsConfig config, final UpgradeService service,
            final TaskScheduler scheduler, final Logger logger) {
        this.repos = repos;
        this.config = config;
        this.service = service;
        this.scheduler = scheduler;
        this.logger = logger;
    }

    private record Holder(String faction, Map<UpgradeType, Integer> levels) implements InventoryHolder {
        @Override
        public Inventory getInventory() { return null; }
    }

    public void open(final Player player) {
        try {
            if (!config.upgrades().enabled()) {
                message(player, UpgradeService.Result.DISABLED);
                return;
            }
            final var member = repos.players().find(player.getUniqueId().toString()).orElse(null);
            if (member == null || !member.isInFaction()) {
                message(player, UpgradeService.Result.NO_FACTION);
                return;
            }
            final String id = member.getFactionId();
            final Map<UpgradeType, Integer> levels = new EnumMap<>(UpgradeType.class);
            for (final var type : UpgradeType.values()) {
                levels.put(type, config.upgrades().level(id, type));
            }
            final var holder = new Holder(id, Map.copyOf(levels));
            final Inventory inventory = Bukkit.createInventory(holder, 27,
                MsgUtil.toLegacy(MsgUtil.message(player, "upgrades.title", "Faction upgrades")));
            final Material[] icons = {
                Material.NETHER_STAR, Material.CLOCK, Material.GRASS_BLOCK, Material.PLAYER_HEAD
            };
            for (final var type : UpgradeType.values()) {
                final int level = levels.get(type);
                final var entries = config.upgrades().levels(type);
                final ItemStack item = new ItemStack(icons[type.ordinal()]);
                final var meta = item.getItemMeta();
                final String name = MsgUtil.message(player, "upgrades." + type.name().toLowerCase(Locale.ROOT),
                    type.name());
                meta.setDisplayName(MsgUtil.toLegacy("<gold>" + name));
                final List<String> lore = new ArrayList<>();
                lore.add(MsgUtil.toLegacy(MsgUtil.replace(MsgUtil.message(player, "upgrades.level",
                    "<gray>Level <white>{level}/{max}"), "level", "" + level, "max", "" + entries.size())));
                if (level < entries.size()) {
                    final var next = entries.get(level);
                    final double bonus = config.isDtrMode() && type == UpgradeType.POWER ? next.dtrBonus() : next.bonus();
                    lore.add(MsgUtil.toLegacy(MsgUtil.replace(MsgUtil.message(player, "upgrades.next",
                        "<gray>Next bonus <white>{bonus}"), "bonus", formatBonus(type, bonus))));
                    lore.add(MsgUtil.toLegacy(MsgUtil.replace(MsgUtil.message(player, "upgrades.price",
                        "<gray>Price <white>{price}"), "price", String.format(Locale.ROOT, "%.2f", next.price()))));
                    lore.add(MsgUtil.toLegacy(MsgUtil.message(player, "upgrades.click", "<yellow>Click to purchase")));
                } else {
                    lore.add(MsgUtil.toLegacy(MsgUtil.message(player, "upgrades.max", "<green>Maximum level")));
                }
                meta.setLore(lore);
                item.setItemMeta(meta);
                inventory.setItem(10 + type.ordinal() * 2, item);
            }
            player.openInventory(inventory);
        } catch (StorageException e) {
            logger.log(Level.WARNING, "Could not open faction upgrades", e);
            MsgUtil.sendKey(player, "upgrades.failed", "<red>Could not process the upgrade.");
        }
    }

    private static String formatBonus(final UpgradeType type, final double bonus) {
        final String value = java.math.BigDecimal.valueOf(bonus).stripTrailingZeros().toPlainString();
        return "+" + value + (type == UpgradeType.REGENERATION ? "%" : "");
    }

    public static void message(final Player player, final UpgradeService.Result result) {
        final String fallback = switch (result) {
            case SUCCESS -> "<green>Faction upgrade purchased.";
            case BANK_DISABLED -> "<red>Faction banks are disabled.";
            case DISABLED -> "<red>Faction upgrades are disabled.";
            case NO_FACTION -> "<red>You must belong to a faction.";
            case FORBIDDEN -> "<red>Your role cannot purchase upgrades.";
            case MAX_LEVEL -> "<yellow>This upgrade is already at maximum level.";
            case STALE -> "<yellow>Faction upgrades changed. Please try again.";
            case INSUFFICIENT_FUNDS -> "<red>The faction bank has insufficient funds.";
        };
        MsgUtil.sendKey(player, "upgrades.result." + result.name().toLowerCase(Locale.ROOT), fallback);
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
        if (!(event.getWhoClicked() instanceof Player player) || !event.isLeftClick()) {
            return;
        }
        final int slot = event.getRawSlot();
        for (final var type : UpgradeType.values()) {
            if (slot != 10 + type.ordinal() * 2) {
                continue;
            }
            try {
                message(player, service.purchase(player.getUniqueId(), type, holder.levels().get(type), holder.faction()));
            } catch (StorageException e) {
                logger.log(Level.WARNING, "Could not purchase faction upgrade", e);
                MsgUtil.sendKey(player, "upgrades.failed", "<red>Could not process the upgrade.");
            }
            scheduler.runSyncForPlayer(player, () -> open(player));
            return;
        }
    }
}
