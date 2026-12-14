package com.pvpindex.factions.bootstrap;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.config.NotificationsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.integration.standalone.BukkitServerFixture;
import com.pvpindex.factions.registry.EngineRegistry;
import com.pvpindex.factions.registry.InfraRegistry;
import com.pvpindex.factions.registry.ServiceRegistry;
import java.util.logging.Logger;
import org.bukkit.Server;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("OptionalHooksBootstrapComponent - runs standalone with no optional plugins installed")
class OptionalHooksBootstrapComponentTest {

    private Plugin plugin;
    private Server server;
    private PluginManager pluginManager;
    private InfraRegistry infra;
    private FactionsConfig config;
    private NotificationsConfig notifications;
    private BootstrapContext context;

    @BeforeEach
    void setUp() {
        plugin = mock(Plugin.class);
        server = mock(Server.class);
        pluginManager = mock(PluginManager.class);
        infra = mock(InfraRegistry.class);
        config = mock(FactionsConfig.class);
        notifications = mock(NotificationsConfig.class);

        when(plugin.getServer()).thenReturn(server);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("optional-hooks-test"));
        when(server.getPluginManager()).thenReturn(pluginManager);
        BukkitServerFixture.install(server);
        when(infra.getConfig()).thenReturn(config);
        when(infra.getNotificationsConfig()).thenReturn(notifications);
        when(infra.getRepositories()).thenReturn(mock(Repositories.class));
        // Every optional integration is enabled in config, but no provider plugin is installed.
        when(config.isBstatsEnabled()).thenReturn(false);
        when(config.isDiscordSrvEnabled()).thenReturn(true);
        when(notifications.isEzCountdownEnabled()).thenReturn(true);

        context = new BootstrapContext(plugin, infra, mock(ServiceRegistry.class), mock(EngineRegistry.class));
    }

    @AfterEach
    void tearDown() {
        BukkitServerFixture.clear();
    }

    @Test
    @DisplayName("start() succeeds and leaves every optional hook disabled")
    void startWithoutAnyOptionalPlugin() {
        final OptionalHooksBootstrapComponent component = new OptionalHooksBootstrapComponent();
        assertTrue(component.start(context), "optional hooks must never block startup");

        assertFalse(context.isPlaceholderApiEnabled());
        assertFalse(context.isDynmapEnabled());
        assertFalse(context.isEzCountdownEnabled());
        assertFalse(context.isDiscordSrvEnabled());
        // The (no-op) EzCountdown notifier is still provided so callers never see null.
        verify(infra).setEzCountdownNotifier(any());
        verify(infra, never()).setDiscordSrvNotifier(any());
        verify(pluginManager, never()).registerEvents(any(), any());
        assertNotNull(component.name());
    }

    @Test
    @DisplayName("stop() is safe when nothing was started")
    void stopWithoutStart() {
        new OptionalHooksBootstrapComponent().stop(context);
    }
}
