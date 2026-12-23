package com.pvpindex.factions.competition;

import com.pvpindex.factions.scheduler.TaskScheduler;
import java.lang.reflect.Proxy;
import java.util.logging.Level;
import org.bukkit.plugin.Plugin;

/** Optional EzSeasons API adapter. All EzSeasons types are resolved from its service class loader. */
public final class EzSeasonsHook {
    private static final String API = "com.skyblockexp.lifesteal.seasons.api.SeasonsApi";
    private static final String INTEGRATION = "com.skyblockexp.lifesteal.seasons.api.SeasonsIntegration";
    private Object api;
    private Object integration;
    private Class<?> integrationType;

    public void start(final Plugin plugin, final CompetitionService service, final TaskScheduler scheduler) {
        final Plugin provider = plugin.getServer().getPluginManager().getPlugin("EzSeasons");
        if (provider == null || !provider.isEnabled() || !service.config().externalSync()) {
            return;
        }
        try {
            final ClassLoader loader = provider.getClass().getClassLoader();
            final Class<?> apiType = Class.forName(API, true, loader);
            integrationType = Class.forName(INTEGRATION, true, loader);
            final var registration = plugin.getServer().getServicesManager().getRegistration(apiType);
            if (registration == null) {
                plugin.getLogger().warning("EzSeasons API service is unavailable.");
                return;
            }
            api = registration.getProvider();
            integration = Proxy.newProxyInstance(loader, new Class<?>[] {integrationType}, (proxy, method, args) -> {
                return switch (method.getName()) {
                    case "onSeasonReset" -> {
                        final long reset = (Long) args[1];
                        scheduler.runAsync(() -> service.rollover(System.currentTimeMillis(), reset));
                        yield null;
                    }
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "PvPIndexFactions EzSeasons integration";
                    default -> null;
                };
            });
            final boolean registered = (Boolean) apiType.getMethod("registerIntegration", integrationType)
                .invoke(api, integration);
            if (registered) {
                plugin.getLogger().info("Competition linked to EzSeasons.");
            } else {
                integration = null;
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Could not link EzSeasons; standalone seasons remain active", e);
        }
    }

    public void stop(final Plugin plugin) {
        if (api == null || integration == null) {
            return;
        }
        try {
            final Class<?> apiType = Class.forName(API, true, api.getClass().getClassLoader());
            apiType.getMethod("unregisterIntegration", integrationType).invoke(api, integration);
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Could not unregister EzSeasons integration", e);
        } finally {
            api = null;
            integration = null;
        }
    }
}
