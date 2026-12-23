package com.pvpindex.factions.mission;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

/** Validated, immutable mission definitions. */
public final class MissionCatalog {
    public record Definition(String id, String name, String description, Material icon, MissionType type,
            MissionPeriod.Frequency frequency,
            long target, double reward, int weight, int contributors, long memberCap, int cooldownSeconds,
            boolean factionCooldown, boolean ownTerritory, Set<String> worlds, Set<Material> materials,
            String next, boolean scale, boolean oncePerSubject, boolean distinctEnemyFactions,
            int minimumClaims, boolean consecutive) {
        public boolean matches(final MissionType action, final String world, final Material material,
                final boolean own) {
            return type == action && (worlds.isEmpty() || worlds.contains(world))
                && (materials.isEmpty() || material != null && materials.contains(material)) && (!ownTerritory || own);
        }
    }

    private final Map<String, Definition> definitions = new HashMap<>();
    private final Set<MissionType> used = java.util.EnumSet.noneOf(MissionType.class);
    private final Set<MissionType> territorial = java.util.EnumSet.noneOf(MissionType.class);
    private final ZoneId zone;
    private final int hour;
    private final DayOfWeek weekStart;
    private final int dailyCount;
    private final int weeklyCount;
    private final int flushSeconds;
    private final int retentionDays;
    private final int dedupeCapacity;
    private final int minAgeHours;
    private final int maxContributors;
    private final boolean sharedIp;
    private final boolean rejectSameIpKills;
    private final boolean enabled;
    private final Set<org.bukkit.GameMode> gameModes;
    private final Map<String, Integer> tiers = new HashMap<>();
    private final boolean scaling;
    private final boolean scaleRewards;
    private final boolean persistCooldowns;
    private final int baseMembers;
    private final int activeDays;
    private final int refreshSeconds;
    private final double perMember;
    private final double maxMultiplier;

    public MissionCatalog(final YamlConfiguration yaml) {
        enabled = yaml.getBoolean("enabled", true);
        scaling = yaml.getBoolean("scaling.enabled", false);
        scaleRewards = yaml.getBoolean("scaling.rewards", false);
        persistCooldowns = yaml.getBoolean("anti-abuse.persist-cooldowns", true);
        baseMembers = bounded(yaml.getInt("scaling.base-members", 3), 1, 100000, "base-members");
        activeDays = bounded(yaml.getInt("scaling.active-days", 7), 1, 365, "active-days");
        refreshSeconds = bounded(yaml.getInt("scaling.refresh-seconds", 300), 30, 86400, "refresh-seconds");
        perMember = yaml.getDouble("scaling.per-extra-member", 0.15);
        maxMultiplier = yaml.getDouble("scaling.max-multiplier", 3);
        if (!Double.isFinite(perMember) || perMember < 0 || !Double.isFinite(maxMultiplier)
                || maxMultiplier < 1 || maxMultiplier > 100) {
            throw new IllegalArgumentException("Invalid mission scaling");
        }
        final var modes = java.util.EnumSet.noneOf(org.bukkit.GameMode.class);
        for (final String mode : yaml.getStringList("anti-abuse.allowed-game-modes")) {
            modes.add(org.bukkit.GameMode.valueOf(mode.toUpperCase(Locale.ROOT)));
        }
        gameModes = Set.copyOf(modes);
        zone = ZoneId.of(yaml.getString("schedule.timezone", "UTC"));
        hour = bounded(yaml.getInt("schedule.reset-hour", 0), 0, 23, "reset-hour");
        weekStart = DayOfWeek.valueOf(yaml.getString("schedule.week-start", "MONDAY").toUpperCase(Locale.ROOT));
        dailyCount = bounded(yaml.getInt("schedule.daily-count", 3), 0, 100, "daily-count");
        weeklyCount = bounded(yaml.getInt("schedule.weekly-count", 2), 0, 100, "weekly-count");
        flushSeconds = bounded(yaml.getInt("persistence.flush-seconds", 30), 1, 3600, "flush-seconds");
        retentionDays = bounded(yaml.getInt("persistence.retention-days", 30), 1, 3650, "retention-days");
        dedupeCapacity = bounded(yaml.getInt("anti-abuse.deduplication-capacity", 100000), 100, 10000000,
            "deduplication-capacity");
        minAgeHours = bounded(yaml.getInt("anti-abuse.minimum-account-age-hours", 0), 0, 87600, "account age");
        maxContributors = bounded(yaml.getInt("anti-abuse.max-contributors", 1000), 1, 100000, "max-contributors");
        sharedIp = yaml.getBoolean("anti-abuse.limit-shared-ip", false);
        rejectSameIpKills = yaml.getBoolean("anti-abuse.reject-same-ip-kills", true);
        final ConfigurationSection section = yaml.getConfigurationSection("missions");
        if (section == null) {
            return;
        }
        for (final String id : section.getKeys(false)) {
            if (!id.matches("[a-z0-9_-]{1,48}")) {
                throw new IllegalArgumentException("Invalid mission ID: " + id);
            }
            final ConfigurationSection item = section.getConfigurationSection(id);
            if (item == null || !item.getBoolean("enabled", true)) {
                continue;
            }
            final long target = item.getLong("target", 100);
            final double reward = item.getDouble("reward.bank", 0);
            final long cap = item.getLong("anti-abuse.member-cap", 0);
            if (target < 1 || target > 1_000_000_000L || !Double.isFinite(reward) || reward < 0
                    || cap < 0 || cap > target) {
                throw new IllegalArgumentException("Invalid target, reward or member cap for " + id);
            }
            final Set<Material> materials = new java.util.HashSet<>();
            for (final String name : item.getStringList("materials")) {
                final Material material = Material.matchMaterial(name);
                if (material == null || org.bukkit.Bukkit.getServer() != null && !material.isBlock()) {
                    throw new IllegalArgumentException("Invalid block material " + name + " for " + id);
                }
                materials.add(material);
            }
            final Material icon = Material.matchMaterial(item.getString("icon", "PAPER"));
            if (icon == null || icon == Material.AIR || icon == Material.CAVE_AIR || icon == Material.VOID_AIR
                    || org.bukkit.Bukkit.getServer() != null && !icon.isItem()) {
                throw new IllegalArgumentException("Invalid mission icon for " + id);
            }
            definitions.put(id, new Definition(id, item.getString("name", id), item.getString("description", ""), icon,
                MissionType.valueOf(item.getString("type", "CLAIM").toUpperCase(Locale.ROOT)),
                MissionPeriod.Frequency.valueOf(item.getString("period", "DAILY").toUpperCase(Locale.ROOT)),
                target, reward, bounded(item.getInt("weight", 1), 1, 10000, "weight"),
                bounded(item.getInt("anti-abuse.min-contributors", 1), 1, maxContributors, "min-contributors"),
                cap, bounded(item.getInt("anti-abuse.repeat-cooldown-seconds", 0), 0, 31536000, "cooldown"),
                item.getBoolean("anti-abuse.faction-wide", true), item.getBoolean("own-territory", false),
                Set.copyOf(item.getStringList("worlds")), Set.copyOf(materials),
                item.getString("next", ""), item.getBoolean("scaling", true),
                item.getBoolean("anti-abuse.once-per-subject", false),
                item.getBoolean("anti-abuse.distinct-enemy-factions", false),
                bounded(item.getInt("minimum-claims", 1), 1, 1000000000, "minimum-claims"),
                item.getBoolean("consecutive", false)));
            final Definition definition = definitions.get(id);
            if (definition.distinctEnemyFactions() && definition.type() != MissionType.ENEMY_KILL) {
                throw new IllegalArgumentException("Distinct enemy factions requires ENEMY_KILL: " + id);
            }
            if (definition.type().system() && (!definition.worlds().isEmpty()
                    || definition.contributors() != 1 || definition.memberCap() != 0)) {
                throw new IllegalArgumentException("System mission cannot use worlds or member limits: " + id);
            }
            used.add(definition.type());
            if (definition.ownTerritory()) {
                territorial.add(definition.type());
            }
        }
        validateChains();
    }

    private void validateChains() {
        final Map<String, String> parents = new HashMap<>();
        for (final Definition def : definitions.values()) {
            if (def.next().isEmpty()) {
                continue;
            }
            final Definition next = definitions.get(def.next());
            if (next == null || next.frequency() != def.frequency()
                    || parents.putIfAbsent(next.id(), def.id()) != null) {
                throw new IllegalArgumentException("Invalid next mission for " + def.id());
            }
        }
        for (final Definition def : definitions.values()) {
            final Set<String> visited = new java.util.HashSet<>();
            String current = def.id();
            int tier = 1;
            while (parents.containsKey(current)) {
                if (!visited.add(current)) {
                    throw new IllegalArgumentException("Mission chain contains a cycle");
                }
                current = parents.get(current);
                tier++;
            }
            tiers.put(def.id(), tier);
        }
    }

    public int tier(final String id) { return tiers.getOrDefault(id, 1); }
    public boolean root(final String id) { return tier(id) == 1; }
    public boolean persistCooldowns() { return persistCooldowns; }
    public boolean scaling() { return scaling; }
    public int activeDays() { return activeDays; }
    public int refreshSeconds() { return refreshSeconds; }

    public double multiplier(final Definition def, final int active) {
        return !scaling || !def.scale() ? 1
            : Math.min(maxMultiplier, 1 + Math.max(0, active - baseMembers) * perMember);
    }

    public double rewardMultiplier(final double multiplier) { return scaleRewards ? multiplier : 1; }

    private static int bounded(final int value, final int min, final int max, final String name) {
        if (value < min || value > max) {
            throw new IllegalArgumentException("Invalid mission setting " + name);
        }
        return value;
    }

    public static MissionCatalog load(final Plugin plugin) {
        final var file = new java.io.File(plugin.getDataFolder(), "missions.yml");
        if (!file.exists()) {
            plugin.saveResource("missions.yml", false);
        }
        final var yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (java.io.IOException | org.bukkit.configuration.InvalidConfigurationException e) {
            throw new IllegalStateException("Could not read missions.yml", e);
        }
        return new MissionCatalog(yaml);
    }

    public boolean uses(final MissionType type) { return used.contains(type); }
    public boolean needsTerritory(final MissionType type) { return territorial.contains(type); }
    public boolean allows(final org.bukkit.GameMode mode) { return gameModes.isEmpty() || gameModes.contains(mode); }
    public boolean enabled() { return enabled; }
    public int flushSeconds() { return flushSeconds; }
    public int retentionDays() { return retentionDays; }
    public int dedupeCapacity() { return dedupeCapacity; }
    public int minAgeHours() { return minAgeHours; }
    public int maxContributors() { return maxContributors; }
    public boolean sharedIp() { return sharedIp; }
    public boolean rejectSameIpKills() { return rejectSameIpKills; }
    public Definition definition(final String id) { return definitions.get(id); }

    public MissionPeriod period(final MissionPeriod.Frequency frequency, final Instant now) {
        return MissionPeriod.at(frequency, now, zone, hour, weekStart);
    }

    /** Weighted selection without replacement, stable for a faction and period. */
    public List<Definition> select(final String faction, final MissionPeriod period,
            final MissionPeriod.Frequency frequency) {
        final List<Definition> pool = new ArrayList<>(definitions.values().stream()
            .filter(d -> d.frequency() == frequency && root(d.id()))
            .sorted(java.util.Comparator.comparing(Definition::id)).toList());
        final Random random = new Random((faction + ":" + period.key()).hashCode());
        final List<Definition> selected = new ArrayList<>();
        final int count = frequency == MissionPeriod.Frequency.DAILY ? dailyCount : weeklyCount;
        while (!pool.isEmpty() && selected.size() < count) {
            final int total = pool.stream().mapToInt(Definition::weight).sum();
            int choice = random.nextInt(total);
            for (int i = 0; i < pool.size(); i++) {
                choice -= pool.get(i).weight();
                if (choice < 0) {
                    selected.add(pool.remove(i));
                    break;
                }
            }
        }
        return List.copyOf(selected);
    }
}
