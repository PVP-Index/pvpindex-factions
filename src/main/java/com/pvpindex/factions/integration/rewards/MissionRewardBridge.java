package com.pvpindex.factions.integration.rewards;

import com.pvpindex.factions.scheduler.TaskScheduler;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

/** Optional console-command adapters for external mission rewards. */
public final class MissionRewardBridge {
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.:-]{0,63}");

    private record Profile(String plugin, String command, String value, int amount, List<String> missions) { }

    interface Gateway {
        String onlineName(UUID id);
        boolean enabled(String plugin);
        void dispatch(String command);
    }

    private static final class BukkitGateway implements Gateway {
        public String onlineName(final UUID id) {
            final var player = Bukkit.getPlayer(id);
            return player != null && player.isOnline() ? player.getName() : null;
        }
        public boolean enabled(final String plugin) {
            return Bukkit.getPluginManager().isPluginEnabled(plugin);
        }
        public void dispatch(final String command) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
        }
    }

    private final List<Profile> profiles;
    private final TaskScheduler scheduler;
    private final Gateway gateway;
    private final java.util.logging.Logger log;

    public MissionRewardBridge(final Plugin plugin, final TaskScheduler scheduler) {
        this(plugin, scheduler, new BukkitGateway());
    }

    MissionRewardBridge(final Plugin plugin, final TaskScheduler scheduler, final Gateway gateway) {
        this.scheduler = scheduler;
        this.gateway = gateway;
        this.log = plugin.getLogger();
        final File file = new File(plugin.getDataFolder(), "integrations.yml");
        if (!file.exists()) {
            plugin.saveResource("integrations.yml", false);
        }
        final var config = YamlConfiguration.loadConfiguration(file);
        final var bundled = new YamlConfiguration();
        try (var defaults = MissionRewardBridge.class.getResourceAsStream("/integrations.yml")) {
            if (defaults != null) {
                bundled.load(new java.io.InputStreamReader(defaults, java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (java.io.IOException | org.bukkit.configuration.InvalidConfigurationException e) {
            log.warning("Could not read bundled integration profiles: " + e.getMessage());
        }
        final var section = config.getConfigurationSection("mission-rewards");
        final var defaults = bundled.getConfigurationSection("mission-rewards");
        final var keys = new java.util.LinkedHashSet<String>();
        if (section != null) {
            keys.addAll(section.getKeys(false));
        }
        if (defaults != null) {
            keys.addAll(defaults.getKeys(false));
        }
        final List<Profile> loaded = new ArrayList<>();
        for (final String key : keys) {
            final var item = section == null ? null : section.getConfigurationSection(key);
            final var fallback = defaults == null ? null : defaults.getConfigurationSection(key);
            if (item == null || !item.getBoolean("enabled", false)) {
                continue;
            }
            final String command = item.getString("command",
                fallback == null ? "" : fallback.getString("command", ""));
            final String value = item.getString("value",
                fallback == null ? "default" : fallback.getString("value", "default"));
            final String provider = item.getString("plugin",
                fallback == null ? key : fallback.getString("plugin", key));
            final int amount = item.getInt("amount", fallback == null ? 1 : fallback.getInt("amount", 1));
            if (!TOKEN.matcher(provider).matches() || !TOKEN.matcher(value).matches()
                    || !validTemplate(command) || amount < 1 || amount > 1000000) {
                log.warning("Invalid mission reward profile: " + key);
                continue;
            }
            loaded.add(new Profile(provider, command, value, amount, item.getStringList("missions")));
        }
        profiles = List.copyOf(loaded);
    }

    static boolean validTemplate(final String command) {
        if (command.isBlank() || command.startsWith("/") || command.contains("\n") || command.contains("\r")
                || !command.contains("{player}")) {
            return false;
        }
        final String stripped = command.replace("{player}", "").replace("{amount}", "").replace("{value}", "");
        return !stripped.contains("{") && !stripped.contains("}");
    }

    static String render(final String template, final String player, final int amount, final String value) {
        if (!NAME.matcher(player).matches() || !TOKEN.matcher(value).matches() || amount < 1
                || !validTemplate(template)) {
            throw new IllegalArgumentException("Invalid reward arguments");
        }
        return template.replace("{player}", player).replace("{amount}", Integer.toString(amount))
            .replace("{value}", value);
    }

    /** Dispatch only after the mission transaction has committed. Offline recipients are skipped. */
    public void completed(final String mission, final UUID recipient) {
        if (profiles.isEmpty() || recipient == null) {
            return;
        }
        scheduler.runSync(() -> {
            final String player = gateway.onlineName(recipient);
            if (player == null || !NAME.matcher(player).matches()) {
                return;
            }
            for (final Profile profile : profiles) {
                if (!profile.missions().isEmpty() && !profile.missions().contains(mission)
                        || !gateway.enabled(profile.plugin())) {
                    continue;
                }
                final String command = render(profile.command(), player, profile.amount(), profile.value());
                try {
                    gateway.dispatch(command);
                } catch (RuntimeException e) {
                    log.warning("Faction mission reward failed for " + profile.plugin() + ": "
                        + e.getMessage());
                }
            }
        });
    }
}
