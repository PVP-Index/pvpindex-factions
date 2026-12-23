package com.pvpindex.factions.gui;

import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.config.GuiConfig;
import com.pvpindex.factions.config.MessagesConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.service.FactionService;
import com.pvpindex.factions.util.MsgUtil;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

/**
 * Handles /f GUI rendering and click actions.
 */
public class FactionsGuiManager implements Listener {

    private static final String ROOT = "gui.menus";

    private final Plugin plugin;
    private final GuiConfig guiConfig;
    private final Repositories repos;
    private final FactionService factionService;
    private final FactionsConfig cfg;
    private final Logger logger;
    private final Map<UUID, String> openMenus = new ConcurrentHashMap<>();
    private final Map<UUID, PlaceholderContext> contexts = new ConcurrentHashMap<>();
    private final TaskScheduler scheduler;
    private final RolePermissionsMenu permissionsMenu;

    public FactionsGuiManager(
            final Plugin plugin,
            final GuiConfig guiConfig,
            final Repositories repos,
            final FactionService factionService,
            final FactionsConfig cfg,
            final Logger logger,
            final TaskScheduler scheduler) {
        this.scheduler = scheduler;
        this.plugin = plugin;
        this.guiConfig = guiConfig;
        this.repos = repos;
        this.factionService = factionService;
        this.cfg = cfg;
        this.logger = logger;
        this.permissionsMenu = new RolePermissionsMenu(repos, scheduler, logger);
    }

    public void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getPluginManager().registerEvents(permissionsMenu, plugin);
    }

    public RolePermissionsMenu permissionsMenu() {
        return permissionsMenu;
    }

    public boolean openDefault(final Player player) {
        if (!guiConfig.isEnabled()) {
            return false;
        }
        return openMenu(player, guiConfig.getDefaultMenu());
    }

    /**
     * Open a menu. Placeholder data is loaded off the main thread (it hits the
     * database), then the inventory is built and shown on the player's thread.
     *
     * @return {@code false} when the menu is not configured
     */
    public boolean openMenu(final Player player, final String menuId) {
        final ConfigurationSection section = guiConfig.raw().getConfigurationSection(ROOT + "." + menuId);
        if (section == null) {
            return false;
        }
        if (scheduler == null) {
            showMenu(player, menuId, loadContext(player));
            return true;
        }
        scheduler.runAsync(() -> {
            final PlaceholderContext context = loadContext(player);
            scheduler.runSyncForPlayer(player, () -> {
                if (player.isOnline()) {
                    showMenu(player, menuId, context);
                }
            });
        });
        return true;
    }

    private void showMenu(final Player player, final String menuId, final PlaceholderContext context) {
        final ConfigurationSection section = guiConfig.raw().getConfigurationSection(ROOT + "." + menuId);
        if (section == null) {
            return;
        }
        final int size = normalizeSize(section.getInt("size", 54));
        final String title = render(section.getString("title", "<gold>Factions"), player, context);
        final Inventory inventory = Bukkit.createInventory(
            new MenuHolder(menuId), size, MsgUtil.toLegacy(title));
        final ConfigurationSection items = section.getConfigurationSection("items");
        if (items != null) {
            for (final String key : items.getKeys(false)) {
                final ConfigurationSection itemSection = items.getConfigurationSection(key);
                if (itemSection == null) {
                    continue;
                }
                final int slot = itemSection.getInt("slot", -1);
                if (slot < 0 || slot >= size) {
                    continue;
                }
                if (shouldHideItem(itemSection)) {
                    continue;
                }
                inventory.setItem(slot, buildItem(key, itemSection, player, context));
            }
        }
        openMenus.put(player.getUniqueId(), menuId);
        contexts.put(player.getUniqueId(), context);
        player.openInventory(inventory);
    }

    @EventHandler
    public void onClick(final InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        final InventoryHolder holder = event.getView().getTopInventory().getHolder();
        if (!(holder instanceof MenuHolder menuHolder)) {
            return;
        }
        event.setCancelled(true);
        final ConfigurationSection menu = guiConfig.raw().getConfigurationSection(ROOT + "." + menuHolder.id());
        if (menu == null) {
            return;
        }
        final ConfigurationSection items = menu.getConfigurationSection("items");
        if (items == null) {
            return;
        }
        for (final String key : items.getKeys(false)) {
            final ConfigurationSection itemSection = items.getConfigurationSection(key);
            if (itemSection == null) {
                continue;
            }
            if (itemSection.getInt("slot", -1) != event.getRawSlot()) {
                continue;
            }
            runAction(player, itemSection);
            return;
        }
    }

    @EventHandler
    public void onClose(final InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }
        if (event.getInventory().getHolder() instanceof MenuHolder) {
            openMenus.remove(player.getUniqueId());
            contexts.remove(player.getUniqueId());
        }
    }

    private void runAction(final Player player, final ConfigurationSection section) {
        final String action = section.getString("action", "NONE").toUpperCase(Locale.ROOT);
        switch (action) {
            case "RUN_COMMAND" -> {
                final String command = renderAction(section.getString("command", "f help"), player);
                player.closeInventory();
                player.performCommand(command.startsWith("/") ? command.substring(1) : command);
            }
            case "SUGGEST_COMMAND" -> {
                final String command = renderAction(section.getString("command", "/f help"), player);
                player.closeInventory();
                MsgUtil.sendKey(player, "custom.gui.suggested-command",
                    "<gray>Suggested: <yellow>{command}", "command", command);
            }
            case "OPEN_MENU" -> {
                final String target = section.getString("menu", guiConfig.getDefaultMenu());
                if (!openMenu(player, target)) {
                    MsgUtil.sendKey(player, "custom.gui.menu-not-configured",
                        "<red>Menu '{menu}' is not configured.", "menu", target);
                }
            }
            case "LANGUAGE_SET" -> {
                if (!cfg.isLanguagePlayerOverrideEnabled()) {
                    MsgUtil.sendKey(player, "language.override-disabled",
                        "<red>Player language overrides are disabled by the server.");
                    return;
                }
                final String requested = section.getString("locale", "").trim();
                final MessagesConfig messagesConfig = MsgUtil.getMessagesConfig();
                if (messagesConfig == null) {
                    MsgUtil.sendKey(player, "language.system-unavailable",
                        "<red>Language system is not available.");
                    return;
                }
                final String normalized = MessagesConfig.normalizeLocale(requested);
                if (!resolveVisibleLocales(messagesConfig).contains(normalized)) {
                    MsgUtil.sendKey(player, "language.invalid-code",
                        "<red>Unsupported language code: <white>{code}</white>.", "code", requested);
                    return;
                }
                try {
                    final PlayerModel model = repos.players().findOrCreate(player.getUniqueId().toString());
                    model.setLocale(normalized);
                    repos.players().save(model);
                    MsgUtil.sendKey(player, "language.set-success",
                        "<green>Language updated to <white>{code}</white>.", "code", normalized);
                    openMenu(player, openMenus.getOrDefault(player.getUniqueId(), guiConfig.getDefaultMenu()));
                } catch (StorageException e) {
                    MsgUtil.sendKey(player, "language.save-failed",
                        "<red>Could not save your language preference.");
                }
            }
            case "LANGUAGE_RESET" -> {
                if (!cfg.isLanguagePlayerOverrideEnabled()) {
                    MsgUtil.sendKey(player, "language.override-disabled",
                        "<red>Player language overrides are disabled by the server.");
                    return;
                }
                try {
                    final PlayerModel model = repos.players().findOrCreate(player.getUniqueId().toString());
                    model.setLocale(null);
                    repos.players().save(model);
                    MsgUtil.sendKey(player, "language.reset-success",
                        "<green>Your language has been reset to server default.");
                    openMenu(player, openMenus.getOrDefault(player.getUniqueId(), guiConfig.getDefaultMenu()));
                } catch (StorageException e) {
                    MsgUtil.sendKey(player, "language.save-failed",
                        "<red>Could not save your language preference.");
                }
            }
            case "CLOSE" -> player.closeInventory();
            case "REFRESH" -> openMenu(player, openMenus.getOrDefault(player.getUniqueId(), guiConfig.getDefaultMenu()));
            default -> {
                // no-op
            }
        }
    }

    private ItemStack buildItem(
            final String itemKey,
            final ConfigurationSection section,
            final Player player,
            final PlaceholderContext context) {
        final Material material = Material.matchMaterial(section.getString("material", "PAPER"));
        final ItemStack item = new ItemStack(material == null ? Material.PAPER : material);
        final ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            final MessagesConfig messages = MsgUtil.getMessagesConfig();
            final String msgNameKey = "gui.items." + itemKey + ".name";
            final String rawName;
            if (messages != null) {
                final String fromBundle = messages.getForSender(player, msgNameKey, null);
                rawName = fromBundle != null
                    ? fromBundle
                    : section.getString("name", "<white>Factions");
            } else {
                rawName = section.getString("name", "<white>Factions");
            }
            final String nameStr = render(rawName, player, context);
            final List<String> loreRaw;
            final String msgLoreKey = "gui.items." + itemKey + ".lore";
            if (messages != null) {
                final List<String> fromBundle = messages.getStringListForSender(
                    player, msgLoreKey, null);
                loreRaw = fromBundle != null ? fromBundle : section.getStringList("lore");
            } else {
                loreRaw = section.getStringList("lore");
            }
            meta.setDisplayName(MsgUtil.toLegacy(nameStr));
            if (!loreRaw.isEmpty()) {
                final List<String> lorePlain = new ArrayList<>();
                for (final String line : loreRaw) {
                    lorePlain.add(MsgUtil.toLegacy(render(line, player, context)));
                }
                meta.setLore(lorePlain);
            }
            if (section.getBoolean("glow", false)) {
                meta.setEnchantmentGlintOverride(true);
            }
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Placeholder values resolved once per menu open (requires database access). */
    private record PlaceholderContext(
            String factionName,
            int factionMembers,
            int factionLand,
            double factionBank,
            double power,
            String localeCurrent,
            String localeDefault,
            String localeAvailable) {
    }

    /** Resolve placeholder data. Performs database queries: never call from the main thread. */
    private PlaceholderContext loadContext(final Player player) {
        final MessagesConfig messagesConfig = MsgUtil.getMessagesConfig();
        final String localeDefault = messagesConfig == null ? "en" : messagesConfig.getDefaultLocale();
        final String localeAvailable = messagesConfig == null
            ? "en"
            : String.join(", ", messagesConfig.getAvailableLocales());
        try {
            final UUID uuid = player.getUniqueId();
            final Optional<FactionModel> factionOpt = factionService.getFactionByPlayer(uuid);
            final PlayerModel self = repos.players().find(uuid.toString()).orElse(null);
            final String factionId = factionOpt.map(FactionModel::getId).orElse("");
            final int members = factionId.isEmpty() ? 0 : repos.players().countByFactionId(factionId);
            final int land = factionId.isEmpty() ? 0 : repos.board().countByFactionId(factionId);
            final String localeCurrent = self == null || self.getLocale() == null || self.getLocale().isBlank()
                ? localeDefault
                : self.getLocale();
            return new PlaceholderContext(
                factionOpt.map(FactionModel::getName).orElse("Wilderness"),
                members,
                land,
                factionOpt.map(FactionModel::getBank).orElse(0.0D),
                self == null ? 0.0D : self.getPower(),
                localeCurrent,
                localeDefault,
                localeAvailable);
        } catch (StorageException ex) {
            logger.warning("Failed to render faction GUI placeholders for " + player.getName() + ": " + ex.getMessage());
            return new PlaceholderContext("Wilderness", 0, 0, 0.0D, 0.0D, "en", "en", "en");
        }
    }

    private String render(final String input, final Player player, final PlaceholderContext ctx) {
        return input
            .replace("{player}", player.getName())
            .replace("{faction}", ctx.factionName())
            .replace("{faction_members}", Integer.toString(ctx.factionMembers()))
            .replace("{faction_land}", Integer.toString(ctx.factionLand()))
            .replace("{faction_bank}", String.format(Locale.US, "%.2f", ctx.factionBank()))
            .replace("{power}", String.format(Locale.US, "%.2f", ctx.power()))
            .replace("{max_power}", String.format(Locale.US, "%.2f", cfg.getMaxPower()))
            .replace("{language_current}", ctx.localeCurrent())
            .replace("{language_default}", ctx.localeDefault())
            .replace("{language_available}", ctx.localeAvailable());
    }

    /** Render a click action string using the context captured when the menu was opened. */
    private String renderAction(final String input, final Player player) {
        final PlaceholderContext ctx = contexts.get(player.getUniqueId());
        return ctx == null
            ? input.replace("{player}", player.getName())
            : render(input, player, ctx);
    }

    private int normalizeSize(final int configured) {
        final int capped = Math.max(9, Math.min(54, configured));
        final int rows = (int) Math.ceil(capped / 9.0D);
        return rows * 9;
    }

    private boolean shouldHideItem(final ConfigurationSection itemSection) {
        final String action = itemSection.getString("action", "").toUpperCase(Locale.ROOT);
        if (("LANGUAGE_SET".equals(action) || "LANGUAGE_RESET".equals(action))
            && !cfg.isLanguagePlayerOverrideEnabled()) {
            return true;
        }
        if (!"LANGUAGE_SET".equals(action)) {
            return false;
        }
        final String requested = itemSection.getString("locale", "").trim();
        if (requested.isBlank()) {
            return true;
        }
        final MessagesConfig messagesConfig = MsgUtil.getMessagesConfig();
        if (messagesConfig == null) {
            return true;
        }
        final String normalized = MessagesConfig.normalizeLocale(requested);
        return !resolveVisibleLocales(messagesConfig).contains(normalized);
    }

    private Set<String> resolveVisibleLocales(final MessagesConfig messagesConfig) {
        final Set<String> available = messagesConfig.getAvailableLocales();
        final Collection<String> configured = cfg.getLanguageVisibleLocales();
        if (configured == null || configured.isEmpty()) {
            return available;
        }
        final Set<String> filtered = new LinkedHashSet<>();
        for (String raw : configured) {
            final String normalized = MessagesConfig.normalizeLocale(raw);
            if (available.contains(normalized)) {
                filtered.add(normalized);
            }
        }
        return filtered.isEmpty() ? available : filtered;
    }

    private record MenuHolder(String id) implements InventoryHolder {
        @Override
        public Inventory getInventory() {
            return Bukkit.createInventory(this, 9, "internal");
        }
    }
}
