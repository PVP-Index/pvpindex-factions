package com.pvpindex.factions.service;

import com.pvpindex.factions.data.model.FactionUpgradeModel;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.configuration.file.FileConfiguration;

/** Immutable catalog and a write-through cache of purchased levels. */
public final class UpgradeRules {
    public record Level(double price, double bonus, double dtrBonus) { }

    private final Map<UpgradeType, List<Level>> catalog = new EnumMap<>(UpgradeType.class);
    private final Map<String, Map<UpgradeType, Integer>> levels = new ConcurrentHashMap<>();
    private final boolean enabled;

    public UpgradeRules(final FileConfiguration config) {
        enabled = config != null && config.getBoolean("enabled", false);
        for (final UpgradeType type : UpgradeType.values()) {
            final List<Level> entries = new ArrayList<>();
            if (config != null) {
                for (final Map<?, ?> row : config.getMapList("upgrades." + type.name().toLowerCase(
                        java.util.Locale.ROOT) + ".levels")) {
                    if (!(row.get("price") instanceof Number price) || !(row.get("bonus") instanceof Number bonus)) {
                        throw new IllegalArgumentException("Invalid upgrade level for " + type);
                    }
                    final double cost = price.doubleValue();
                    final double value = bonus.doubleValue();
                    final boolean wholeNumber = type == UpgradeType.CLAIMS || type == UpgradeType.MEMBERS;
                    if (!Double.isFinite(cost) || cost < 0 || !Double.isFinite(value) || value < 0
                            || wholeNumber && (value != Math.floor(value) || value > 1_000_000)) {
                        throw new IllegalArgumentException("Invalid upgrade price or bonus for " + type);
                    }
                    final Object rawDtr = row.get("dtr-bonus");
                    if (rawDtr != null && !(rawDtr instanceof Number)) {
                        throw new IllegalArgumentException("Invalid DTR bonus for " + type);
                    }
                    final double dtr = rawDtr instanceof Number n ? n.doubleValue() : value;
                    if (!Double.isFinite(dtr) || dtr < 0) {
                        throw new IllegalArgumentException("Invalid DTR bonus for " + type);
                    }
                    entries.add(new Level(cost, value, dtr));
                }
            }
            catalog.put(type, List.copyOf(entries));
        }
    }

    public static UpgradeRules load(final org.bukkit.plugin.Plugin plugin) {
        final var file = new java.io.File(plugin.getDataFolder(), "upgrades.yml");
        if (!file.exists()) {
            plugin.saveResource("upgrades.yml", false);
        }
        final var yaml = new org.bukkit.configuration.file.YamlConfiguration();
        try {
            yaml.load(file);
        } catch (java.io.IOException | org.bukkit.configuration.InvalidConfigurationException e) {
            throw new IllegalStateException("Could not read upgrades.yml", e);
        }
        return new UpgradeRules(yaml);
    }

    public boolean enabled() { return enabled; }
    public List<Level> levels(final UpgradeType type) { return catalog.get(type); }

    public int level(final String id, final UpgradeType type) {
        final Map<UpgradeType, Integer> entry = id == null ? null : levels.get(id);
        return entry == null ? 0 : entry.getOrDefault(type, 0);
    }

    public double bonus(final String id, final UpgradeType type) {
        if (!enabled) {
            return 0;
        }
        final int level = level(id, type);
        final List<Level> entries = levels(type);
        return level <= 0 || entries.isEmpty() ? 0 : entries.get(Math.min(level, entries.size()) - 1).bonus();
    }

    public void update(final FactionUpgradeModel faction) {
        final Map<UpgradeType, Integer> entry = new EnumMap<>(UpgradeType.class);
        for (final UpgradeType type : UpgradeType.values()) {
            final int level = faction.getUpgradeLevel(type);
            if (level > 0) {
                entry.put(type, level);
            }
        }
        if (entry.isEmpty()) {
            levels.remove(faction.getId());
        } else {
            levels.put(faction.getId(), Map.copyOf(entry));
        }
    }

    public void remove(final String id) { levels.remove(id); }
    public double power(final String id) { return bonus(id, UpgradeType.POWER); }

    public double dtrPower(final String id) {
        final int level = level(id, UpgradeType.POWER);
        final var entries = levels(UpgradeType.POWER);
        return !enabled || level <= 0 || entries.isEmpty() ? 0
            : entries.get(Math.min(level, entries.size()) - 1).dtrBonus();
    }

    public double regenerationMultiplier(final String id) {
        return 1 + bonus(id, UpgradeType.REGENERATION) / 100;
    }

    public int members(final String id, final int base) {
        return membersAtLevel(base, level(id, UpgradeType.MEMBERS));
    }

    public int membersAtLevel(final int base, final int level) {
        final var entries = levels(UpgradeType.MEMBERS);
        final double extra = !enabled || level <= 0 || entries.isEmpty() ? 0
            : entries.get(Math.min(level, entries.size()) - 1).bonus();
        return base <= 0 ? base : (int) Math.min(Integer.MAX_VALUE, base + extra);
    }

    public int claims(final String id, final int base, final int maximum) {
        return (int) Math.min(maximum, Math.max(0, base) + bonus(id, UpgradeType.CLAIMS));
    }
}
