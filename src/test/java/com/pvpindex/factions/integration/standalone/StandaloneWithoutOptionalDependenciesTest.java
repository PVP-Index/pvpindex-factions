package com.pvpindex.factions.integration.standalone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.scheduler.TaskScheduler;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.logging.Logger;
import org.bukkit.Server;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicesManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Proves the integration entry points degrade gracefully when the optional provider classes
 * (Vault, PlaceholderAPI, WorldGuard/WorldEdit, EssentialsX, dynmap, DiscordSRV, LWC, TeamsAPI,
 * EzCountdown, EzEconomy) are not on the class path at all.
 *
 * <p>All plugin classes under test are loaded through {@link OptionalDependencyHidingClassLoader},
 * which throws {@link ClassNotFoundException} for the optional packages.
 */
@DisplayName("Standalone mode - optional provider classes absent from the class path")
class StandaloneWithoutOptionalDependenciesTest {

    private static final String INTEGRATION = "com.pvpindex.factions.integration.";

    private final Logger logger = Logger.getLogger("standalone-test");
    private OptionalDependencyHidingClassLoader loader;
    private Plugin owner;
    private Server server;
    private PluginManager pluginManager;
    private FactionsConfig config;

    @BeforeEach
    void setUp() {
        loader = new OptionalDependencyHidingClassLoader(getClass().getClassLoader());
        owner = mock(Plugin.class);
        server = mock(Server.class);
        pluginManager = mock(PluginManager.class);
        when(owner.getServer()).thenReturn(server);
        when(server.getPluginManager()).thenReturn(pluginManager);
        when(server.getServicesManager()).thenReturn(mock(ServicesManager.class));
        BukkitServerFixture.install(server);
        config = mock(FactionsConfig.class);
    }

    @AfterEach
    void tearDown() {
        BukkitServerFixture.clear();
        loader = null;
    }

    private Class<?> load(final String name) throws ClassNotFoundException {
        return Class.forName(name, true, loader);
    }

    private static Object invoke(final java.lang.reflect.Method method, final Object target, final Object... args)
            throws Exception {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception ex) {
                throw ex;
            }
            if (e.getCause() instanceof Error err) {
                throw err;
            }
            throw e;
        }
    }

    private void assertNoop(final Object result, final String simpleName) {
        assertNotNull(result);
        assertEquals(simpleName, result.getClass().getSimpleName());
        assertSame(loader, result.getClass().getClassLoader());
    }

    // ------------------------------------------------------------------ sanity

    @Test
    @DisplayName("hiding loader really hides every optional package")
    void hidingLoaderHidesOptionalClasses() {
        for (final String name : List.of(
                "net.milkbowl.vault.economy.Economy",
                "me.clip.placeholderapi.expansion.PlaceholderExpansion",
                "com.sk89q.worldguard.WorldGuard",
                "com.sk89q.worldedit.bukkit.BukkitAdapter",
                "com.earth2me.essentials.IEssentials",
                "org.dynmap.DynmapAPI",
                "com.skyblockexp.teamsapi.api.TeamsAPI",
                "com.skyblockexp.ezcountdown.api.EzCountdownApi")) {
            assertThrows(ClassNotFoundException.class, () -> load(name), name);
        }
    }

    @Test
    @DisplayName("adapter classes that need a provider cannot be linked without it (control)")
    void adaptersFailToLinkWithoutProvider() throws Exception {
        final Class<?> impl = loader.loadClass("com.pvpindex.factions.api.TeamsApiRegistrarImpl");
        assertThrows(LinkageError.class, () -> impl.getDeclaredConstructor().newInstance());
    }

    // ------------------------------------------------------------ safe-to-load

    @Test
    @DisplayName("core-facing integration classes load and initialise without any provider")
    void coreFacingClassesLoadWithoutProviders() {
        for (final String name : List.of(
                INTEGRATION + "vault.VaultEconomy",
                INTEGRATION + "essentials.EssentialsInterop",
                INTEGRATION + "essentials.NoopEssentialsInterop",
                INTEGRATION + "essentials.EssentialsInteropFactory",
                INTEGRATION + "worldguard.TerritoryGuard",
                INTEGRATION + "worldguard.NoopTerritoryGuard",
                INTEGRATION + "worldguard.TerritoryGuardFactory",
                INTEGRATION + "lwc.LwcInterop",
                INTEGRATION + "lwc.NoopLwcInterop",
                INTEGRATION + "lwc.LwcInteropFactory",
                INTEGRATION + "discordsrv.DiscordSrvNotifier",
                INTEGRATION + "discordsrv.DiscordSrvFactionListener",
                INTEGRATION + "ezcountdown.EzCountdownNotifier",
                INTEGRATION + "ezcountdown.EzCountdownSender",
                "com.pvpindex.factions.api.TeamsApiRegistrar",
                "com.pvpindex.factions.api.RoleChangeNotifier",
                "com.pvpindex.factions.api.RoleChangeNotifierHolder",
                "com.pvpindex.factions.command.TeamsCommandBridge")) {
            assertNotNull(assertDoesNotThrowLoad(name), name);
        }
    }

    private Class<?> assertDoesNotThrowLoad(final String name) {
        try {
            return load(name);
        } catch (ClassNotFoundException | LinkageError e) {
            throw new AssertionError("Failed to load " + name + " without optional deps: " + e, e);
        }
    }

    // ------------------------------------------------------------------- Vault

    @Test
    @DisplayName("VaultEconomy: no Vault plugin -> setup() false and all operations are inert")
    void vaultEconomyWithoutVaultPlugin() throws Exception {
        final Class<?> cls = load(INTEGRATION + "vault.VaultEconomy");
        final Object eco = cls.getConstructor(Logger.class).newInstance(logger);
        assertFalse((Boolean) invoke(cls.getMethod("setup"), eco));
        assertFalse((Boolean) invoke(cls.getMethod("isEnabled"), eco));
    }

    @Test
    @DisplayName("VaultEconomy: even if setup() was never called, missing Vault classes do not throw")
    void vaultEconomyWithoutSetupAndMissingClasses() throws Exception {
        final Class<?> cls = load(INTEGRATION + "vault.VaultEconomy");
        final Object eco = cls.getConstructor(Logger.class).newInstance(logger);
        assertFalse((Boolean) invoke(cls.getMethod("isEnabled"), eco));
        // Second call hits the cached "absent" state.
        assertFalse((Boolean) invoke(cls.getMethod("isEnabled"), eco));
    }

    // ---------------------------------------------------------------- Essentials

    @Test
    @DisplayName("EssentialsInteropFactory: Essentials plugin absent -> Noop interop")
    void essentialsAbsent() throws Exception {
        when(config.isEssentialsXEnabled()).thenReturn(true);
        final Class<?> cls = load(INTEGRATION + "essentials.EssentialsInteropFactory");
        final Object result = invoke(
            cls.getMethod("create", Plugin.class, FactionsConfig.class, Logger.class), null, owner, config, logger);
        assertNoop(result, "NoopEssentialsInterop");
    }

    @Test
    @DisplayName("EssentialsInteropFactory: plugin present but API classes not loadable -> Noop interop")
    void essentialsPresentButClassesMissing() throws Exception {
        when(config.isEssentialsXEnabled()).thenReturn(true);
        final Plugin fakeEssentials = mock(Plugin.class);
        when(pluginManager.getPlugin("Essentials")).thenReturn(fakeEssentials);
        final Class<?> cls = load(INTEGRATION + "essentials.EssentialsInteropFactory");
        final Object result = invoke(
            cls.getMethod("create", Plugin.class, FactionsConfig.class, Logger.class), null, owner, config, logger);
        assertNoop(result, "NoopEssentialsInterop");
    }

    // ------------------------------------------------------------- WorldGuard

    @Test
    @DisplayName("TerritoryGuardFactory: WorldGuard absent -> Noop guard")
    void worldGuardAbsent() throws Exception {
        when(config.isWorldGuardEnabled()).thenReturn(true);
        final Class<?> cls = load(INTEGRATION + "worldguard.TerritoryGuardFactory");
        final Object result = invoke(
            cls.getMethod("create", Plugin.class, FactionsConfig.class, Logger.class), null, owner, config, logger);
        assertNoop(result, "NoopTerritoryGuard");
    }

    // --------------------------------------------------------------------- LWC

    @Test
    @DisplayName("LwcInteropFactory: LWC/LWCX absent -> Noop interop")
    void lwcAbsent() throws Exception {
        when(config.isLwcEnabled()).thenReturn(true);
        final Class<?> cls = load(INTEGRATION + "lwc.LwcInteropFactory");
        final Object result = invoke(
            cls.getMethod("create", Plugin.class, FactionsConfig.class, Repositories.class,
                TaskScheduler.class, Logger.class),
            null, owner, config, mock(Repositories.class), mock(TaskScheduler.class), logger);
        assertNoop(result, "NoopLwcInterop");
    }

    // --------------------------------------------------------------- DiscordSRV

    @Test
    @DisplayName("DiscordSrvNotifier: plugin absent or main class missing -> disabled, sends are no-ops")
    void discordSrvAbsent() throws Exception {
        final Class<?> cls = load(INTEGRATION + "discordsrv.DiscordSrvNotifier");
        final Object notifier = cls.getConstructor(Logger.class, String.class).newInstance(logger, "");
        final var setup = cls.getDeclaredMethod("setup", PluginManager.class);
        setup.setAccessible(true);

        assertFalse((Boolean) invoke(setup, notifier, pluginManager));

        // Plugin "present" but DiscordSRV main class cannot be resolved.
        when(pluginManager.getPlugin("DiscordSRV")).thenReturn(mock(Plugin.class));
        assertFalse((Boolean) invoke(setup, notifier, pluginManager));

        assertFalse((Boolean) invoke(cls.getMethod("isEnabled"), notifier));
        invoke(cls.getMethod("sendMessage", String.class), notifier, "hello");
    }

    // -------------------------------------------------------------- EzCountdown

    @Test
    @DisplayName("EzCountdownNotifier: absent plugin or missing API classes -> disabled, announcements are no-ops")
    void ezCountdownAbsent() throws Exception {
        final Class<?> cls = load(INTEGRATION + "ezcountdown.EzCountdownNotifier");
        final Object notifier = cls.getConstructor(Logger.class).newInstance(logger);


        assertFalse((Boolean) invoke(cls.getMethod("setup"), notifier));

        // Plugin "present" but the EzCountdown API classes are not loadable.
        when(pluginManager.getPlugin("EzCountdown")).thenReturn(mock(Plugin.class));
        assertFalse((Boolean) invoke(cls.getMethod("setup"), notifier));
        assertFalse((Boolean) invoke(cls.getMethod("isEnabled"), notifier));
        invoke(cls.getMethod("sendAnnouncement", String.class, long.class, List.class),
            notifier, "msg", 5L, List.of("ACTION_BAR"));
    }

    // ------------------------------------------------------------------ TeamsAPI

    @Test
    @DisplayName("RoleChangeNotifierHolder works without TeamsAPI (default notifier is a no-op)")
    void roleChangeNotifierHolderStandalone() throws Exception {
        final Class<?> holder = load("com.pvpindex.factions.api.RoleChangeNotifierHolder");
        assertNotNull(invoke(holder.getMethod("getNotifier"), null));
    }
}
