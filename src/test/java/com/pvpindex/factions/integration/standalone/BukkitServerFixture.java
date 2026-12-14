package com.pvpindex.factions.integration.standalone;

import java.lang.reflect.Field;
import org.bukkit.Bukkit;
import org.bukkit.Server;

/**
 * Installs a mock {@link Server} into the static {@link Bukkit} holder (Mockito static mocking is not
 * available with the default mock maker). Always call {@link #clear()} in a finally/after block.
 */
public final class BukkitServerFixture {

    private BukkitServerFixture() {
    }

    public static void install(final Server server) {
        set(server);
    }

    public static void clear() {
        set(null);
    }

    private static void set(final Server server) {
        try {
            final Field field = Bukkit.class.getDeclaredField("server");
            field.setAccessible(true);
            field.set(null, server);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot access Bukkit.server", e);
        }
    }
}
