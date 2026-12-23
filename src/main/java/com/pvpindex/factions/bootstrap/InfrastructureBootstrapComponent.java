package com.pvpindex.factions.bootstrap;

import com.pvpindex.factions.config.ConfigValidator;
import com.pvpindex.factions.config.DatabaseConfig;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.config.GuiConfig;
import com.pvpindex.factions.config.MessagesConfig;
import com.pvpindex.factions.config.NotificationsConfig;
import com.pvpindex.factions.data.DatabaseManager;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.integration.essentials.EssentialsInteropFactory;
import com.pvpindex.factions.integration.lwc.LwcInterop;
import com.pvpindex.factions.integration.lwc.LwcInteropFactory;
import com.pvpindex.factions.integration.lwc.NoopLwcInterop;
import com.pvpindex.factions.integration.vault.VaultEconomy;
import com.pvpindex.factions.integration.worldguard.TerritoryGuardFactory;
import com.pvpindex.factions.predefined.PredefinedConfigManager;
import com.pvpindex.factions.scheduler.BukkitTaskScheduler;
import com.pvpindex.factions.scheduler.FoliaTaskScheduler;
import com.pvpindex.factions.scheduler.PlatformDetector;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.util.MsgUtil;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Initializes config, database and foundational integrations.
 */
public final class InfrastructureBootstrapComponent extends AbstractBootstrapComponent {

    @Override
    public String name() {
        return "infrastructure";
    }

    @Override
    public boolean start(final BootstrapContext context) {
        initScheduler(context);
        if (!initConfig(context)) {
            return false;
        }
        if (!initDatabase(context)) {
            return false;
        }
        initVault(context);
        initEssentialsInterop(context);
        initTerritoryGuard(context);
        initLwcInterop(context);
        return true;
    }

    @Override
    public void stop(final BootstrapContext context) {
        context.infra().getLwcInterop().unregister();
        final DatabaseManager db = context.infra().getDatabaseManager();
        if (db != null) {
            db.close();
        }
    }

    private boolean initConfig(final BootstrapContext context) {
        context.javaPlugin().saveDefaultConfig();
        final File rolesFile = new File(context.plugin().getDataFolder(), "roles.yml");
        if (!rolesFile.exists()) {
            context.javaPlugin().saveResource("roles.yml", false);
        }
        final FileConfiguration rolesRaw = YamlConfiguration.loadConfiguration(rolesFile);
        final FactionsConfig factionsConfig = new FactionsConfig(context.plugin().getConfig(), rolesRaw);
        factionsConfig.setUpgrades(com.pvpindex.factions.service.UpgradeRules.load(context.plugin()));
        context.infra().setMissionCatalog(com.pvpindex.factions.mission.MissionCatalog.load(context.plugin()));
        context.infra().setConfig(factionsConfig);
        final File guiFile = new File(context.plugin().getDataFolder(), "gui.yml");
        if (!guiFile.exists()) {
            context.javaPlugin().saveResource("gui.yml", false);
        }
        final FileConfiguration guiRaw = YamlConfiguration.loadConfiguration(guiFile);
        context.infra().setGuiConfig(new GuiConfig(guiRaw));
        final File dbFile = new File(context.plugin().getDataFolder(), "database.yml");
        if (!dbFile.exists()) {
            context.javaPlugin().saveResource("database.yml", false);
        }
        final MessagesConfig messagesConfig = loadMessagesConfig(context);
        context.infra().setMessagesConfig(messagesConfig);
        MsgUtil.setMessagesConfig(messagesConfig);
        final FileConfiguration dbCfgRaw = YamlConfiguration.loadConfiguration(dbFile);
        context.infra().setDatabaseConfig(new DatabaseConfig(dbCfgRaw));
        final PredefinedConfigManager predefined = new PredefinedConfigManager(context.plugin().getDataFolder(), logger(context));
        predefined.initialize();
        PredefinedConfigManager.setInstance(predefined);
        context.infra().setPredefinedConfigManager(predefined);
        final File notifFile = new File(context.plugin().getDataFolder(), "notifications.yml");
        if (!notifFile.exists()) {
            context.javaPlugin().saveResource("notifications.yml", false);
        }
        final FileConfiguration notifRaw = YamlConfiguration.loadConfiguration(notifFile);
        context.infra().setNotificationsConfig(new NotificationsConfig(notifRaw));
        validateConfigs(context, rolesRaw, guiRaw, notifRaw);
        return true;
    }

    /** Reports bad values in the config files and falls back to defaults in memory; never aborts startup. */
    private void validateConfigs(final BootstrapContext context, final FileConfiguration roles,
                                 final FileConfiguration gui, final FileConfiguration notifications) {
        final ConfigValidator validator = new ConfigValidator(name -> Material.matchMaterial(name) != null);
        final FileConfiguration main = context.plugin().getConfig();
        final Logger log = logger(context);
        int total = 0;
        for (final var entry : List.of(
            Map.entry(main, validator.validateConfig(main)),
            Map.entry(roles, validator.validateRoles(roles)),
            Map.entry(gui, validator.validateGui(gui)),
            Map.entry(notifications, validator.validateNotifications(notifications)))) {
            ConfigValidator.log(log, entry.getValue());
            ConfigValidator.applyFallbacks(entry.getKey(), entry.getValue());
            total += entry.getValue().size();
        }
        if (total > 0) {
            log.warning("Config validation found " + total + " issue(s); defaults were used where possible.");
        }
    }

    private boolean initDatabase(final BootstrapContext context) {
        final DatabaseConfig dbCfg = context.infra().getDatabaseConfig();
        final DatabaseManager db = new DatabaseManager();
        db.initialize(dbCfg, context.plugin().getDataFolder(), logger(context));
        if (!db.isInitialized()) {
            logger(context).severe("Failed to initialise the database. Disabling plugin.");
            return false;
        }
        context.infra().setDatabaseManager(db);
        final Repositories repositories = new Repositories(db.getStore(), db.getDataSource());
        context.infra().setRepositories(repositories);
        try {
            repositories.board().loadIndex();
            logger(context).info("Loaded " + repositories.board().index().size() + " claims into the claim index.");
        } catch (com.github.ezframework.jaloquent.exception.StorageException e) {
            // Not fatal: board reads fall back to the database until the index is loaded.
            logger(context).log(java.util.logging.Level.WARNING,
                "Failed to load the claim index; falling back to database lookups", e);
        }
        if (context.infra().getMessagesConfig() != null) {
            context.infra().getMessagesConfig().setRepositories(context.infra().getRepositories());
        }
        return true;
    }

    private MessagesConfig loadMessagesConfig(final BootstrapContext context) {
        final File dataFolder = context.plugin().getDataFolder();
        final File messagesDir = new File(dataFolder, "messages");
        if (!messagesDir.exists()) {
            messagesDir.mkdirs();
        }
        final Set<String> shippedLocales = Set.of("en", "es", "de", "fr", "pt-BR", "zh", "ru", "ja");
        for (final String locale : shippedLocales) {
            final String name = "messages/messages_" + locale + ".yml";
            final File dest = new File(dataFolder, name);
            if (!dest.exists()) {
                context.javaPlugin().saveResource(name, false);
            }
        }

        final Map<String, FileConfiguration> bundles = new LinkedHashMap<>();
        for (final File file : messagesDir.listFiles((dir, name) -> name.startsWith("messages_") && name.endsWith(".yml"))) {
            final String raw = file.getName().substring("messages_".length(), file.getName().length() - 4);
            bundles.put(MessagesConfig.normalizeLocale(raw), YamlConfiguration.loadConfiguration(file));
        }
        final String defaultLocale = context.infra().getConfig().getDefaultLanguage();
        return new MessagesConfig(bundles, defaultLocale);
    }

    private void initVault(final BootstrapContext context) {
        final VaultEconomy vault = new VaultEconomy(logger(context));
        final boolean hooked = vault.setup();
        if (!hooked) {
            logger(context).warning("Vault not found - economy features will be disabled.");
            context.setVaultEnabled(false);
        } else {
            logger(context).info("Vault found - economy provider will be resolved on first use.");
            context.setVaultEnabled(true);
        }
        context.infra().setVaultEconomy(vault);
    }

    private void initEssentialsInterop(final BootstrapContext context) {
        final FactionsConfig cfg = context.infra().getConfig();
        context.infra().setEssentialsInterop(
            EssentialsInteropFactory.create(context.plugin(), cfg, logger(context))
        );
    }

    private void initTerritoryGuard(final BootstrapContext context) {
        final FactionsConfig cfg = context.infra().getConfig();
        context.infra().setTerritoryGuard(
            TerritoryGuardFactory.create(context.plugin(), cfg, logger(context))
        );
    }

    private void initLwcInterop(final BootstrapContext context) {
        final FactionsConfig cfg = context.infra().getConfig();
        final Repositories repos = context.infra().getRepositories();
        final TaskScheduler scheduler = context.infra().getTaskScheduler();
        final LwcInterop lwcInterop = LwcInteropFactory.create(
            context.plugin(), cfg, repos, scheduler, logger(context));
        context.infra().setLwcInterop(lwcInterop);
        lwcInterop.register(context.plugin());
        context.setLwcEnabled(!(lwcInterop instanceof NoopLwcInterop));
    }

    private void initScheduler(final BootstrapContext context) {
        final TaskScheduler scheduler = PlatformDetector.isFolia()
            ? new FoliaTaskScheduler(context.plugin())
            : new BukkitTaskScheduler(context.plugin());
        context.infra().setTaskScheduler(scheduler);
        logger(context).info("Platform scheduler: "
            + (PlatformDetector.isFolia() ? "Folia" : "Bukkit"));
    }
}
