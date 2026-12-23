package com.pvpindex.factions.competition;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

/** Immutable settings loaded once per plugin start or reload. */
public record CompetitionConfig(boolean enabled, long seasonMillis, boolean resetPoints, boolean endWars,
        boolean externalSync, long captureScore, long holdScore, long warWinScore, long killSeasonScore,
        long warDuration, long acceptDuration, long warCooldown, long killCooldown, int killScore,
        int captureWarScore, int maxKillPairs, long captureCooldown, List<Double> rewards, List<Point> points) {

    public record Point(String id, String world, int x, int z, int radius, int seconds, int minimum,
                        long captureReward, long holdReward, int holdSeconds) {
    }

    public static CompetitionConfig load(final Plugin plugin) {
        final File file = new File(plugin.getDataFolder(), "competition.yml");
        if (!file.exists()) {
            plugin.saveResource("competition.yml", false);
        }
        final var yaml = YamlConfiguration.loadConfiguration(file);
        final var points = new ArrayList<Point>();
        final var section = yaml.getConfigurationSection("points");
        if (section != null) {
            for (final String raw : section.getKeys(false)) {
                final String id = raw.toLowerCase(Locale.ROOT);
                final var p = section.getConfigurationSection(raw);
                if (p == null || !id.matches("[a-z0-9_-]{1,32}") || p.getString("world", "").isBlank()) {
                    continue;
                }
                points.add(new Point(id, p.getString("world", ""), p.getInt("chunk-x"), p.getInt("chunk-z"),
                    clamp(p.getInt("radius-chunks", 0), 0, 8),
                    clamp(p.getInt("capture-seconds", 60), 1, 86400),
                    clamp(p.getInt("minimum-players", 1), 1, 1000),
                    Math.max(0, p.getLong("capture-points", yaml.getLong("seasons.scoring.capture", 10))),
                    Math.max(0, p.getLong("hold-points", yaml.getLong("seasons.scoring.hold", 1))),
                    clamp(p.getInt("hold-interval-seconds", 60), 1, 86400)));
            }
        }
        return new CompetitionConfig(yaml.getBoolean("enabled", true),
            days(yaml.getInt("seasons.days", 30)), yaml.getBoolean("seasons.reset-point-owners", true),
            yaml.getBoolean("seasons.end-wars", true), yaml.getBoolean("ezseasons.sync-resets", true),
            positive(yaml.getLong("seasons.scoring.capture", 10)),
            positive(yaml.getLong("seasons.scoring.hold", 1)),
            positive(yaml.getLong("seasons.scoring.war-win", 50)),
            positive(yaml.getLong("seasons.scoring.kill", 1)),
            days(yaml.getInt("wars.duration-days", 7)),
            hours(yaml.getInt("wars.accept-hours", 24)),
            hours(yaml.getInt("wars.pair-cooldown-hours", 24)),
            hours(Math.max(0, yaml.getInt("wars.kill-cooldown-hours", 1))),
            clamp(yaml.getInt("wars.kill-score", 1), 0, 10000),
            clamp(yaml.getInt("wars.capture-score", 5), 0, 10000),
            clamp(yaml.getInt("wars.max-kill-pairs", 2048), 1, 100000),
            hours(clamp(yaml.getInt("wars.capture-score-cooldown-hours", 1), 0, 87600)),
            yaml.getDoubleList("seasons.bank-rewards").stream()
                .map(v -> Double.isFinite(v) ? Math.max(0, v) : 0.0).toList(), List.copyOf(points));
    }

    private static int clamp(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static long clamp(final long value, final long min, final long max) {
        return Math.max(min, Math.min(max, value));
    }

    private static long positive(final long value) { return clamp(value, 0, 1000000); }
    private static long days(final int value) { return clamp(value, 1, 3650) * 86400000L; }
    private static long hours(final int value) { return clamp(value, 0, 87600) * 3600000L; }
}
