package com.pvpindex.factions.integration.voice;

import com.pvpindex.factions.event.FactionDisbandEvent;
import com.pvpindex.factions.event.FactionJoinEvent;
import com.pvpindex.factions.event.FactionLeaveEvent;
import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

/** Opt-in, password-protected Simple Voice Chat groups. No audio is intercepted. */
public final class FactionVoice implements VoicechatPlugin, Listener {
    public enum Result { JOINED, LEFT, UNAVAILABLE, OTHER_GROUP }

    private final Map<String, UUID> groups = new HashMap<>();
    private final java.util.Set<UUID> owned = new java.util.HashSet<>();
    private volatile VoicechatServerApi api;

    public static FactionVoice start(final Plugin plugin) {
        final var service = Bukkit.getServicesManager().load(BukkitVoicechatService.class);
        if (service == null) {
            return null;
        }
        final var voice = new FactionVoice();
        service.registerPlugin(voice);
        Bukkit.getPluginManager().registerEvents(voice, plugin);
        return voice;
    }

    @Override
    public String getPluginId() {
        return "pvpindex_factions";
    }

    @Override
    public void initialize(final VoicechatApi voiceApi) {
        if (voiceApi instanceof VoicechatServerApi server) {
            api = server;
        }
    }

    public synchronized Result toggle(final UUID player, final String faction, final String name) {
        final var server = api;
        final var connection = server == null ? null : server.getConnectionOf(player);
        if (connection == null || !connection.isConnected()) {
            return Result.UNAVAILABLE;
        }
        final UUID id = groups.get(faction);
        final Group current = connection.getGroup();
        if (current != null) {
            if (current.getId().equals(id)) {
                connection.setGroup(null);
                return Result.LEFT;
            }
            return Result.OTHER_GROUP;
        }
        Group group = id == null ? null : server.getGroup(id);
        if (group == null) {
            group = server.groupBuilder().setName("Faction " + name).setPassword(UUID.randomUUID().toString())
                .setHidden(true).setPersistent(false).setType(Group.Type.ISOLATED).build();
            final UUID previous = groups.put(faction, group.getId());
            if (previous != null) {
                owned.remove(previous);
            }
            owned.add(group.getId());
        }
        connection.setGroup(group);
        return Result.JOINED;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public synchronized void onJoin(final FactionJoinEvent event) {
        final var server = api;
        if (server == null) {
            return;
        }
        final var connection = server.getConnectionOf(event.getPlayerUUID());
        final var group = connection == null ? null : connection.getGroup();
        if (group != null && owned.contains(group.getId())
                && !group.getId().equals(groups.get(event.getFaction().getId()))) {
            connection.setGroup(null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public synchronized void onLeave(final FactionLeaveEvent event) {
        final var server = api;
        if (server == null) {
            return;
        }
        final var connection = server.getConnectionOf(event.getPlayerUUID());
        final var group = connection == null ? null : connection.getGroup();
        if (group != null && group.getId().equals(groups.get(event.getFaction().getId()))) {
            connection.setGroup(null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public synchronized void onDisband(final FactionDisbandEvent event) {
        final UUID id = groups.remove(event.getFaction().getId());
        if (id != null) {
            owned.remove(id);
            if (api != null) {
                api.removeGroup(id);
            }
        }
    }

    public synchronized void stop() {
        if (api != null) {
            groups.values().forEach(api::removeGroup);
        }
        groups.clear();
        owned.clear();
        org.bukkit.event.HandlerList.unregisterAll(this);
        api = null;
    }
}
