package com.pvpindex.factions.bootstrap;

import com.pvpindex.factions.integration.discordsrv.DiscordSrvFactionListener;
import com.pvpindex.factions.integration.discordsrv.DiscordSrvNotifier;
import com.pvpindex.factions.integration.dynmap.DynmapLayer;
import com.pvpindex.factions.integration.ezcountdown.EzCountdownNotifier;
import com.pvpindex.factions.integration.placeholderapi.FactionsPlaceholders;
import com.pvpindex.factions.integration.placeholderapi.PlaceholderCacheInvalidator;
import com.pvpindex.factions.metrics.BStatsMetricsManager;

/**
 * Initializes optional plugin hooks that should not block startup.
 */
public final class OptionalHooksBootstrapComponent extends AbstractBootstrapComponent {

    private BStatsMetricsManager metricsManager;

    @Override
    public String name() {
        return "optional-hooks";
    }

    @Override
    public void stop(final BootstrapContext context) {
        if (metricsManager != null) {
            metricsManager.stop();
        }
    }

    @Override
    public boolean start(final BootstrapContext context) {
        initBstats(context);
        initPlaceholderApi(context);
        initDynmap(context);
        initEzCountdown(context);
        initDiscordSrv(context);
        return true;
    }

    private void initBstats(final BootstrapContext context) {
        final int pluginId = context.infra().getConfig().getBstatsPluginId();
        if (!context.infra().getConfig().isBstatsEnabled()) {
            logger(context).info("bStats disabled in config.");
            return;
        }
        if (pluginId <= 0) {
            logger(context).warning("bStats enabled but plugin-id is invalid (<= 0). Skipping metrics bootstrap.");
            return;
        }

        try {
            metricsManager = new BStatsMetricsManager(
                context.plugin(),
                context.infra().getRepositories(),
                context.infra().getDatabaseConfig(),
                context.infra().getTaskScheduler(),
                logger(context)
            );
            metricsManager.start(pluginId);
            logger(context).info("bStats metrics hooked.");
        } catch (Exception e) {
            logger(context).warning("Failed to hook bStats: " + e.getMessage());
        }
    }

    private void initPlaceholderApi(final BootstrapContext context) {
        if (context.plugin().getServer().getPluginManager().getPlugin("PlaceholderAPI") == null) {
            context.setPlaceholderApiEnabled(false);
            return;
        }

        try {
            final FactionsPlaceholders placeholders = new FactionsPlaceholders(
                context.infra().getRepositories(), logger(context),
                context.infra().getConfig().getPlaceholderCacheSeconds());
            placeholders.register();
            context.plugin().getServer().getPluginManager()
                .registerEvents(new PlaceholderCacheInvalidator(placeholders), context.plugin());
            logger(context).info("PlaceholderAPI hooked.");
            context.setPlaceholderApiEnabled(true);
        } catch (LinkageError e) {
            logger(context).warning("Failed to hook PlaceholderAPI: " + e.getMessage());
            context.setPlaceholderApiEnabled(false);
        }
    }

    private void initDynmap(final BootstrapContext context) {
        final org.bukkit.plugin.Plugin dynmapPlugin =
            context.plugin().getServer().getPluginManager().getPlugin("dynmap");
        if (dynmapPlugin == null || !dynmapPlugin.isEnabled()) {
            context.setDynmapEnabled(false);
            return;
        }

        try {
            final DynmapLayer layer = new DynmapLayer(
                context.infra().getRepositories(),
                context.infra().getTaskScheduler(),
                logger(context));
            if (layer.start(context.plugin())) {
                logger(context).info("dynmap hooked - faction territory layer enabled.");
                context.setDynmapEnabled(true);
            } else {
                context.setDynmapEnabled(false);
            }
        } catch (Exception | LinkageError e) {
            logger(context).warning("Failed to hook dynmap: " + e.getMessage());
            context.setDynmapEnabled(false);
        }
    }

    private void initEzCountdown(final BootstrapContext context) {
        final EzCountdownNotifier notifier = new EzCountdownNotifier(logger(context));
        if (!context.infra().getNotificationsConfig().isEzCountdownEnabled() || !notifier.setup()) {
            logger(context).info("EzCountdown not found or disabled - faction announcements will use chat only.");
            context.infra().setEzCountdownNotifier(notifier);
            context.setEzCountdownEnabled(false);
            return;
        }
        context.infra().setEzCountdownNotifier(notifier);
        context.setEzCountdownEnabled(true);
        logger(context).info("EzCountdown hooked - faction relation announcements enabled.");
    }

    private void initDiscordSrv(final BootstrapContext context) {
        if (!context.infra().getConfig().isDiscordSrvEnabled()) {
            logger(context).info("DiscordSRV integration disabled in config.");
            context.setDiscordSrvEnabled(false);
            return;
        }
        final DiscordSrvNotifier notifier = new DiscordSrvNotifier(
            logger(context),
            context.infra().getConfig().getDiscordSrvChannelId());
        if (!notifier.setup()) {
            logger(context).info("DiscordSRV not found - faction event broadcasts disabled.");
            context.setDiscordSrvEnabled(false);
            return;
        }
        context.infra().setDiscordSrvNotifier(notifier);
        final DiscordSrvFactionListener listener =
            new DiscordSrvFactionListener(notifier, context.infra().getConfig());
        context.plugin().getServer().getPluginManager()
            .registerEvents(listener, context.plugin());
        context.setDiscordSrvEnabled(true);
        logger(context).info("DiscordSRV hooked - faction events will be posted to Discord.");
    }
}
