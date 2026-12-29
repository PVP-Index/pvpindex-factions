package com.pvpindex.factions.config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

/**
 * Startup validation for {@code config.yml}, {@code roles.yml}, {@code gui.yml} and
 * {@code notifications.yml}.
 *
 * <p>The validator never throws. It returns a list of {@link Issue}s; issues that carry a
 * fallback can be applied in memory with {@link #applyFallbacks(FileConfiguration, List)} so the
 * plugin keeps running on safe defaults instead of failing. The defaults mirror the typed getters
 * in {@link FactionsConfig} and {@link NotificationsConfig}.
 */
public final class ConfigValidator {

    /** Issue severity. */
    public enum Severity { WARN, ERROR }

    /**
     * A single validation finding.
     *
     * @param file     config file name, e.g. {@code config.yml}
     * @param path     YAML path of the offending key
     * @param severity WARN for missing keys, ERROR for wrong types or bad values
     * @param message  human readable description
     * @param fallback value substituted by {@link #applyFallbacks}, or {@code null} for none
     */
    public record Issue(String file, String path, Severity severity, String message, Object fallback) {
        @Override
        public String toString() {
            return "[" + file + "] " + path + ": " + message;
        }
    }

    private static final Set<String> GUI_ACTIONS = Set.of(
        "NONE", "RUN_COMMAND", "SUGGEST_COMMAND", "OPEN_MENU", "LANGUAGE_SET", "LANGUAGE_RESET", "CLOSE", "REFRESH");
    private static final Set<String> DISPLAY_TYPES = Set.of("ACTION_BAR", "BOSS_BAR", "TITLE", "CHAT", "SCOREBOARD");

    private final Predicate<String> materialExists;

    /**
     * @param materialExists tells whether a material name is valid on the running server
     */
    public ConfigValidator(final Predicate<String> materialExists) {
        this.materialExists = materialExists;
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    public List<Issue> validateConfig(final FileConfiguration cfg) {
        final Check c = new Check("config.yml", cfg);
        for (final String key : new String[] {"max-members", "max-warps", "max-allies", "max-truces"}) {
            c.integer("factions." + key, defaultOf(key), 1, 100_000);
        }
        c.integer("factions.max-team-chests", 1, 0, 1000);
        c.string("factions.team-chest.default-name", "default");
        c.integer("factions.invites.ttl-hours", 72, 1, 24 * 365);
        c.string("factions.language.default", "en");
        for (final String b : new String[] {"allow-player-override", "command-opens-gui", "command-open-gui-after-set"}) {
            c.bool("factions.language." + b, true);
        }
        c.number("factions.power.per-player-max", 10.0, 0.0, 1_000_000.0);
        c.number("factions.power.regen-per-second", 0.1, 0.0, 1_000_000.0);
        c.number("factions.power.loss-on-death", 4.0, 0.0, 1_000_000.0);
        c.integer("factions.power.grace-period-seconds", 3600, 0, Integer.MAX_VALUE);
        c.integer("factions.power.tick-interval-seconds", 60, 1, 86_400);
        c.bool("factions.power.gain-on-kill.enabled", true);
        c.number("factions.power.gain-on-kill.amount", 2.0, 0.0, 1_000_000.0);
        c.bool("factions.power.gain-on-kill.scale.enabled", false);
        c.number("factions.power.gain-on-kill.scale.min-factor", 0.25, 0.0, 1000.0);
        c.number("factions.power.gain-on-kill.scale.max-factor", 2.0, 0.0, 1000.0);
        c.bool("factions.power.inactive-exclusion.enabled", false);
        c.integer("factions.power.inactive-exclusion.days", 7, 1, 36_500);
        c.bool("factions.power.death-streak.enabled", false);
        c.integer("factions.power.death-streak.window-seconds", 600, 1, Integer.MAX_VALUE);
        c.number("factions.power.death-streak.multiplier", 1.5, 1.0, 1000.0);
        c.bool("factions.power.buy.enabled", false);
        c.number("factions.power.buy.cost-per-point", 100.0, 0.0, Double.MAX_VALUE);
        c.number("factions.power.buy.max-per-purchase", 5.0, 0.0, 1_000_000.0);
        c.number("factions.power.constraints.min-power", 0.0, -1_000_000.0, 1_000_000.0);
        c.number("factions.power.constraints.max-power", 10.0, -1_000_000.0, 1_000_000.0);
        c.number("factions.power.constraints.max-change-per-event", 0.0, 0.0, 1_000_000.0);
        for (final String zone : new String[] {"safezone", "warzone", "own_claimed", "enemy_claimed", "wilderness"}) {
            c.number("factions.power.multipliers.zones." + zone, 1.0, 0.0, 1000.0);
        }
        c.integer("factions.map.once-radius", 3, 1, 50);
        for (final String p : new String[] {"list", "top", "economy.bank.history", "warp.list"}) {
            c.integer("factions." + p + ".page-size", 8, 1, 100);
        }
        c.integer("factions.audit.page-size", 10, 1, 100);
        c.integer("factions.land.buffer-zone", 0, 0, 100);
        c.integer("factions.land.max-per-command", 200, 1, 100_000);
        c.bool("factions.economy.enabled", true);
        c.bool("factions.protection.allies.build", true);
        c.bool("factions.protection.decorations", true);
        c.bool("factions.protection.borders.block-liquid-flow", true);
        c.bool("factions.protection.borders.block-pistons", true);
        c.bool("factions.protection.borders.block-dispensers", true);
        c.bool("factions.fly.prevent-fall-damage", true);
        c.bool("factions.power.reset-on-faction-create", false);
        c.bool("factions.protection.containers.protect-from-outsiders", true);
        c.bool("factions.protection.containers.allow-allies", false);
        c.bool("factions.protection.containers.protect-system-zones", true);
        c.number("factions.economy.cost-create", 50.0, 0.0, Double.MAX_VALUE);
        c.number("factions.economy.cost-claim", 100.0, 0.0, Double.MAX_VALUE);
        c.bool("factions.economy.tax.enabled", false);
        c.number("factions.economy.tax.rate", 0.05, 0.0, 1.0);
        c.integer("factions.economy.tax.interval-hours", 24, 1, 24 * 365);
        c.number("factions.economy.tax.min-bank-balance", 0.0, 0.0, Double.MAX_VALUE);
        c.number("factions.economy.tax.min-charge-amount", 0.01, 0.0, Double.MAX_VALUE);
        c.bool("factions.fly.enabled", true);
        for (final String flag : new String[] {"pvp", "friendly-fire", "explosions", "fire-spread", "open"}) {
            c.bool("factions.flags." + flag + ".default", false);
            c.bool("factions.flags." + flag + ".player-editable", true);
        }
        c.bool("factions.chat.show-tag", false);
        c.integer("factions.war.shield.max-duration-hours", 8, 1, 24);
        c.integer("factions.war.shield.change-cooldown-seconds", 3600, 0, Integer.MAX_VALUE);
        c.integer("factions.war.shield.activation-cooldown-seconds", 3600, 0, Integer.MAX_VALUE);
        c.integer("factions.war.shield.active-raid-window-seconds", 900, 1, Integer.MAX_VALUE);
        c.integer("factions.raids.recovery-seconds", 0, 0, Integer.MAX_VALUE);
        c.bool("factions.merge.enabled", false);
        c.bool("factions.overclaiming.enabled", false);
        c.bool("integrations.vault", true);
        c.bool("integrations.worldguard", true);
        c.bool("integrations.placeholderapi", true);
        c.bool("integrations.dynmap", true);
        final double min = cfg.getDouble("factions.power.constraints.min-power", 0.0);
        final double max = cfg.getDouble("factions.power.constraints.max-power", 10.0);
        if (min > max) {
            c.issues.add(new Issue("config.yml", "factions.power.constraints", Severity.ERROR,
                "min-power (" + min + ") is greater than max-power (" + max + "); using 0.0 and 10.0", null));
            c.fallbacks.put("factions.power.constraints.min-power", 0.0);
            c.fallbacks.put("factions.power.constraints.max-power", 10.0);
        }
        return c.finish();
    }

    public List<Issue> validateRoles(final FileConfiguration cfg) {
        final Check c = new Check("roles.yml", cfg);
        c.bool("roles.overrides.enabled", false);
        c.bool("roles.custom.enabled", true);
        c.integer("roles.custom.min-priority", 11, 1, 1000);
        c.integer("roles.custom.max-priority", 99, 1, 1000);
        c.integer("roles.custom.max-per-faction", 0, 0, 10_000);
        c.bool("roles.prefix.enabled", true);
        c.integer("roles.prefix.max-length", 32, 0, 1000);
        for (final String role : new String[] {"owner", "officer", "member"}) {
            c.string("roles.defaults." + role + ".prefix", "", true);
        }
        final int min = cfg.getInt("roles.custom.min-priority", 11);
        final int max = cfg.getInt("roles.custom.max-priority", 99);
        if (min > max) {
            c.issues.add(new Issue("roles.yml", "roles.custom", Severity.ERROR,
                "min-priority (" + min + ") is greater than max-priority (" + max + "); using 11 and 99", null));
            c.fallbacks.put("roles.custom.min-priority", 11);
            c.fallbacks.put("roles.custom.max-priority", 99);
        }
        return c.finish();
    }

    public List<Issue> validateNotifications(final FileConfiguration cfg) {
        final Check c = new Check("notifications.yml", cfg);
        c.bool("inbox.enabled", true);
        c.integer("inbox.max-per-login", 20, 1, 10_000);
        c.bool("member.notify-player-joined", true);
        c.bool("economy.tax.notify-members", true);
        c.bool("ezcountdown.enabled", true);
        c.integer("ezcountdown.announcement-duration-seconds", 8, 1, 3600);
        if (cfg.isList("ezcountdown.display-types")) {
            for (final Object o : cfg.getList("ezcountdown.display-types")) {
                final String v = String.valueOf(o).toUpperCase(Locale.ROOT);
                if (!DISPLAY_TYPES.contains(v)) {
                    c.issues.add(new Issue("notifications.yml", "ezcountdown.display-types", Severity.ERROR,
                        "unknown display type '" + o + "', valid: " + new java.util.TreeSet<>(DISPLAY_TYPES), null));
                }
            }
        } else if (cfg.contains("ezcountdown.display-types")) {
            c.issues.add(new Issue("notifications.yml", "ezcountdown.display-types", Severity.ERROR,
                "expected a list of display types; using [ACTION_BAR]", List.of("ACTION_BAR")));
            c.fallbacks.put("ezcountdown.display-types", List.of("ACTION_BAR"));
        }
        return c.finish();
    }

    public List<Issue> validateGui(final FileConfiguration cfg) {
        final Check c = new Check("gui.yml", cfg);
        c.bool("gui.enabled", true);
        c.string("gui.default-menu", "main");
        c.string("gui.language-menu", "language");
        final ConfigurationSection menus = cfg.getConfigurationSection("gui.menus");
        if (menus == null) {
            c.issues.add(new Issue("gui.yml", "gui.menus", Severity.ERROR, "no menus are defined", null));
            return c.finish();
        }
        for (final String key : new String[] {"default-menu", "language-menu"}) {
            final String target = cfg.getString("gui." + key);
            if (target != null && !menus.isConfigurationSection(target)) {
                c.issues.add(new Issue("gui.yml", "gui." + key, Severity.ERROR,
                    "references menu '" + target + "' which is not defined under gui.menus", null));
            }
        }
        for (final String id : menus.getKeys(false)) {
            validateMenu(c, menus, id);
        }
        return c.finish();
    }

    /** Logs every issue (WARN to warning, ERROR to severe). */
    public static void log(final Logger logger, final List<Issue> issues) {
        for (final Issue issue : issues) {
            final String suffix = issue.fallback() == null ? "" : " (using default: " + issue.fallback() + ")";
            if (issue.severity() == Severity.ERROR) {
                logger.severe(issue + suffix);
            } else {
                logger.warning(issue + suffix);
            }
        }
    }

    /** Writes the fallback of each issue into the in-memory configuration. */
    public static void applyFallbacks(final FileConfiguration cfg, final List<Issue> issues) {
        for (final Issue issue : issues) {
            if (issue.fallback() != null) {
                cfg.set(issue.path(), issue.fallback());
            }
        }
    }

    // -------------------------------------------------------------------------
    // GUI helpers
    // -------------------------------------------------------------------------

    private void validateMenu(final Check c, final ConfigurationSection menus, final String id) {
        final String base = "gui.menus." + id;
        final ConfigurationSection menu = menus.getConfigurationSection(id);
        if (menu == null) {
            c.issues.add(new Issue("gui.yml", base, Severity.ERROR, "menu must be a section", null));
            return;
        }
        int size = 54;
        if (menu.contains("size")) {
            if (!menu.isInt("size")) {
                c.issues.add(new Issue("gui.yml", base + ".size", Severity.ERROR, "expected an integer", null));
            } else {
                size = menu.getInt("size");
                if (size < 9 || size > 54) {
                    c.issues.add(new Issue("gui.yml", base + ".size", Severity.ERROR,
                        "must be between 9 and 54 (was " + size + "); it will be clamped", null));
                    size = Math.max(9, Math.min(54, size));
                }
            }
        }
        final ConfigurationSection items = menu.getConfigurationSection("items");
        if (items == null) {
            c.issues.add(new Issue("gui.yml", base + ".items", Severity.WARN, "menu has no items", null));
            return;
        }
        final Map<Integer, String> slots = new HashMap<>();
        for (final String itemId : items.getKeys(false)) {
            final String path = base + ".items." + itemId;
            final ConfigurationSection item = items.getConfigurationSection(itemId);
            if (item == null) {
                c.issues.add(new Issue("gui.yml", path, Severity.ERROR, "item must be a section", null));
                continue;
            }
            validateItem(c, menus, item, path, size, slots, itemId);
        }
    }

    private void validateItem(final Check c, final ConfigurationSection menus, final ConfigurationSection item,
                              final String path, final int size, final Map<Integer, String> slots,
                              final String itemId) {
        if (!item.isInt("slot")) {
            c.issues.add(new Issue("gui.yml", path + ".slot", Severity.ERROR,
                item.contains("slot") ? "expected an integer" : "missing required key; item will not be shown", null));
        } else {
            final int slot = item.getInt("slot");
            if (slot < 0 || slot >= size) {
                c.issues.add(new Issue("gui.yml", path + ".slot", Severity.ERROR,
                    "slot " + slot + " is outside the menu (0-" + (size - 1) + "); item will not be shown", null));
            } else if (slots.putIfAbsent(slot, itemId) != null) {
                c.issues.add(new Issue("gui.yml", path + ".slot", Severity.WARN,
                    "slot " + slot + " is already used by '" + slots.get(slot) + "'", null));
            }
        }
        final String material = item.getString("material");
        if (material != null && !materialExists.test(material)) {
            c.issues.add(new Issue("gui.yml", path + ".material", Severity.ERROR,
                "unknown material '" + material + "'; PAPER will be used", null));
        }
        final String action = item.getString("action");
        if (action == null) {
            return;
        }
        final String upper = action.toUpperCase(Locale.ROOT);
        if (!GUI_ACTIONS.contains(upper)) {
            c.issues.add(new Issue("gui.yml", path + ".action", Severity.ERROR,
                "unknown action '" + action + "', valid: " + new java.util.TreeSet<>(GUI_ACTIONS), null));
        } else if ("OPEN_MENU".equals(upper) && item.isString("menu") && !menus.isConfigurationSection(item.getString("menu"))) {
            c.issues.add(new Issue("gui.yml", path + ".menu", Severity.ERROR,
                "references menu '" + item.getString("menu") + "' which is not defined", null));
        } else if ("LANGUAGE_SET".equals(upper) && item.getString("locale", "").isBlank()) {
            c.issues.add(new Issue("gui.yml", path + ".locale", Severity.ERROR,
                "LANGUAGE_SET requires a locale", null));
        } else if (("RUN_COMMAND".equals(upper) || "SUGGEST_COMMAND".equals(upper))
            && item.getString("command", "").isBlank()) {
            c.issues.add(new Issue("gui.yml", path + ".command", Severity.WARN,
                upper + " has no command; a help command will be used", null));
        }
    }

    private static int defaultOf(final String key) {
        return switch (key) {
            case "max-members" -> 50;
            case "max-warps" -> 10;
            default -> 5;
        };
    }

    // -------------------------------------------------------------------------
    // Rule helper
    // -------------------------------------------------------------------------

    private static final class Check {
        private final String file;
        private final FileConfiguration cfg;
        private final List<Issue> issues = new ArrayList<>();
        private final Map<String, Object> fallbacks = new HashMap<>();

        Check(final String file, final FileConfiguration cfg) {
            this.file = file;
            this.cfg = cfg;
        }

        List<Issue> finish() {
            // Cross-check fallbacks are recorded as plain issues; attach them.
            for (int i = 0; i < issues.size(); i++) {
                final Issue issue = issues.get(i);
                if (issue.fallback() == null && fallbacks.containsKey(issue.path())) {
                    issues.set(i, new Issue(issue.file(), issue.path(), issue.severity(), issue.message(),
                        fallbacks.get(issue.path())));
                }
            }
            for (final Map.Entry<String, Object> e : fallbacks.entrySet()) {
                boolean covered = false;
                for (final Issue issue : issues) {
                    if (issue.path().equals(e.getKey())) {
                        covered = true;
                        break;
                    }
                }
                if (!covered) {
                    issues.add(new Issue(file, e.getKey(), Severity.ERROR, "inconsistent value", e.getValue()));
                }
            }
            return issues;
        }

        private boolean missing(final String path, final Object def) {
            if (!cfg.contains(path)) {
                issues.add(new Issue(file, path, Severity.WARN, "missing key", def));
                return true;
            }
            return false;
        }

        private void error(final String path, final String message, final Object def) {
            issues.add(new Issue(file, path, Severity.ERROR, message, def));
        }

        void bool(final String path, final boolean def) {
            if (!missing(path, def) && !cfg.isBoolean(path)) {
                error(path, "expected true/false but found '" + cfg.get(path) + "'", def);
            }
        }

        void integer(final String path, final int def, final int min, final int max) {
            if (missing(path, def)) {
                return;
            }
            if (!cfg.isInt(path)) {
                error(path, "expected a whole number but found '" + cfg.get(path) + "'", def);
                return;
            }
            final int v = cfg.getInt(path);
            if (v < min || v > max) {
                error(path, "value " + v + " is out of range (" + min + " to " + max + ")", def);
            }
        }

        void number(final String path, final double def, final double min, final double max) {
            if (missing(path, def)) {
                return;
            }
            if (!(cfg.get(path) instanceof Number)) {
                error(path, "expected a number but found '" + cfg.get(path) + "'", def);
                return;
            }
            final double v = cfg.getDouble(path);
            if (Double.isNaN(v) || v < min || v > max) {
                error(path, "value " + v + " is out of range (" + min + " to " + max + ")", def);
            }
        }

        void string(final String path, final String def) {
            string(path, def, false);
        }

        void string(final String path, final String def, final boolean allowBlank) {
            if (missing(path, def)) {
                return;
            }
            if (!cfg.isString(path)) {
                error(path, "expected text but found '" + cfg.get(path) + "'", def);
            } else if (!allowBlank && cfg.getString(path, "").isBlank()) {
                error(path, "must not be blank", def);
            }
        }
    }
}
