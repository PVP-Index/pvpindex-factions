package com.pvpindex.factions.config;

import com.pvpindex.factions.FactionFlag;
import java.util.List;
import org.bukkit.configuration.file.FileConfiguration;

/**
 * Typed wrapper around the Bukkit {@link FileConfiguration} for {@code config.yml}.
 *
 * <p>Instantiated in {@code PvPIndexFactions#onEnable()} and re-created on
 * {@code /fa reload}.
 */
public class FactionsConfig {

    private com.pvpindex.factions.service.UpgradeRules upgrades =
        new com.pvpindex.factions.service.UpgradeRules(null);

    public com.pvpindex.factions.service.UpgradeRules upgrades() { return upgrades; }

    public double factionPowerBonus(final String id) {
        return isDtrMode() ? 0 : upgrades.power(id);
    }

    public void setUpgrades(final com.pvpindex.factions.service.UpgradeRules rules) { upgrades = rules; }

    private final FileConfiguration cfg;
    private final FileConfiguration rolesCfg;

    public FactionsConfig(final FileConfiguration cfg) {
        this(cfg, cfg);
    }

    public FactionsConfig(final FileConfiguration cfg, final FileConfiguration rolesCfg) {
        this.cfg = cfg;
        this.rolesCfg = rolesCfg;
    }

    public boolean isDtrMode() {
        return "DTR".equalsIgnoreCase(cfg.getString("factions.raids.mode", "POWER"));
    }

    public int getFactionFreezeSeconds() {
        return Math.max(0, cfg.getInt("factions.raids.freeze-seconds", 0));
    }

    public double getDtrMax() {
        return Math.max(0.1, cfg.getDouble("factions.raids.dtr.max", 3.0));
    }

    public double getDtrLoss() {
        return Math.max(0, cfg.getDouble("factions.raids.dtr.loss-per-death", 1.0));
    }

    public double getDtrRegenPerHour() {
        return Math.max(0, cfg.getDouble("factions.raids.dtr.regen-per-hour", 1.0));
    }

    public int getDtrFreezeSeconds() {
        return Math.max(0, cfg.getInt("factions.raids.dtr.freeze-seconds", 1800));
    }

    public int getDtrLandPerMember() {
        return Math.max(1, cfg.getInt("factions.raids.dtr.land-per-member", 10));
    }

    public boolean isRaidAntiAbuseEnabled() {
        return cfg.getBoolean("factions.raids.anti-abuse.enabled", true);
    }

    public int getRepeatKillCooldownSeconds() {
        return Math.max(0, cfg.getInt("factions.raids.anti-abuse.repeat-kill-cooldown-seconds", 300));
    }

    public boolean isRaidRosterLockEnabled() {
        return cfg.getBoolean("factions.raids.anti-abuse.lock-roster-during-freeze", true);
    }

    public boolean isRaidEnemyKillsOnly() {
        return cfg.getBoolean("factions.raids.enemy-player-kills-only", true);
    }

    public int getRaidHistoryRetentionDays() {
        return Math.max(0, cfg.getInt("factions.raids.history-retention-days", 30));
    }

    public int getRaidRecoverySeconds() {
        return Math.max(0, cfg.getInt("factions.raids.recovery-seconds", 0));
    }

    public int getShieldChangeCooldownSeconds() {
        return Math.max(0, cfg.getInt("factions.war.shield.change-cooldown-seconds", 0));
    }

    public int getShieldActivationCooldownSeconds() {
        return Math.max(0, cfg.getInt("factions.war.shield.activation-cooldown-seconds", 0));
    }

    public boolean isShieldChangeBlockedDuringRaid() {
        return cfg.getBoolean("factions.war.shield.block-changes-during-raid", true);
    }

    public int getActiveRaidWindowSeconds() {
        return Math.max(1, cfg.getInt("factions.war.shield.active-raid-window-seconds", 900));
    }

    public boolean isShieldActivationBlockedDuringRaid() {
        return cfg.getBoolean("factions.war.shield.block-activation-during-raid", true);
    }

    // -------------------------------------------------------------------------
    // Faction limits
    // -------------------------------------------------------------------------

    public int getMaxMembers() {
        return cfg.getInt("factions.max-members", 50);
    }

    public int getMaxWarps() {
        return cfg.getInt("factions.max-warps", 10);
    }

    public int getMaxTeamChests() {
        return cfg.getInt("factions.max-team-chests", 1);
    }

    public String getDefaultTeamChestName() {
        return cfg.getString("factions.team-chest.default-name", "default");
    }

    public int getMaxAllies() {
        return cfg.getInt("factions.max-allies", 5);
    }

    public int getMaxTruces() {
        return cfg.getInt("factions.max-truces", 5);
    }

    public int getInviteTtlHours() {
        return cfg.getInt("factions.invites.ttl-hours", 72);
    }

    public String getDefaultLanguage() {
        return cfg.getString("factions.language.default", "en");
    }

    public boolean isLanguagePlayerOverrideEnabled() {
        return cfg.getBoolean("factions.language.allow-player-override", true);
    }

    public boolean isLanguageCommandOpensGui() {
        return cfg.getBoolean("factions.language.command-opens-gui", true);
    }

    public boolean isLanguageCommandOpensGuiAfterSet() {
        return cfg.getBoolean("factions.language.command-open-gui-after-set", true);
    }

    public List<String> getLanguageVisibleLocales() {
        return cfg.getStringList("factions.language.visible-locales");
    }

    // -------------------------------------------------------------------------
    // Power
    // -------------------------------------------------------------------------

    public double getPowerPerPlayerMax() {
        return cfg.getDouble("factions.power.per-player-max", 10.0);
    }

    /** Alias for {@link #getPowerPerPlayerMax()} - max power per player. */
    public double getMaxPower() {
        return getPowerPerPlayerMax();
    }

    public double getPowerRegenPerSecond() {
        return cfg.getDouble("factions.power.regen-per-second", 0.1);
    }

    /** Power regenerated per tick cycle (every 60 s) for an online player. */
    public double getPowerRegenOnline() {
        return cfg.getDouble("factions.power.regen-online", getPowerRegenPerSecond() * 60);
    }

    /** Power regenerated per tick cycle (every 60 s) for an offline player. */
    public double getPowerRegenOffline() {
        return cfg.getDouble("factions.power.regen-offline", getPowerRegenPerSecond() * 30);
    }

    public double getPowerLossOnDeath() {
        return cfg.getDouble("factions.power.loss-on-death", 4.0);
    }

    public long getPowerGracePeriodSeconds() {
        return cfg.getLong("factions.power.grace-period-seconds", 3600);
    }

    public boolean isPowerHistoryRecordRegen() {
        return cfg.getBoolean("factions.power.history.record-regeneration", true);
    }

    public int getPowerHistoryRetentionDays() {
        return Math.max(0, cfg.getInt("factions.power.history.retention-days", 0));
    }

    public int getPowerTickIntervalSeconds() {
        return cfg.getInt("factions.power.tick-interval-seconds", 60);
    }

    public boolean isPowerGainOnKillEnabled() {
        return cfg.getBoolean("factions.power.gain-on-kill.enabled", true);
    }

    public double getPowerGainOnKill() {
        return cfg.getDouble("factions.power.gain-on-kill.amount", 2.0);
    }

    // -------------------------------------------------------------------------
    // Kill scaling (F3)
    // -------------------------------------------------------------------------

    public boolean isKillScaleEnabled() {
        return cfg.getBoolean("factions.power.gain-on-kill.scale.enabled", false);
    }

    public double getKillScaleMinFactor() {
        return cfg.getDouble("factions.power.gain-on-kill.scale.min-factor", 0.25);
    }

    public double getKillScaleMaxFactor() {
        return cfg.getDouble("factions.power.gain-on-kill.scale.max-factor", 2.0);
    }

    // -------------------------------------------------------------------------
    // Inactive member exclusion (F1)
    // -------------------------------------------------------------------------

    public boolean isPowerInactiveExclusionEnabled() {
        return cfg.getBoolean("factions.power.inactive-exclusion.enabled", false);
    }

    public int getPowerInactiveDays() {
        return cfg.getInt("factions.power.inactive-exclusion.days", 7);
    }

    // -------------------------------------------------------------------------
    // Death streak multiplier (F2)
    // -------------------------------------------------------------------------

    public boolean isDeathStreakEnabled() {
        return cfg.getBoolean("factions.power.death-streak.enabled", false);
    }

    public int getDeathStreakWindowSeconds() {
        return cfg.getInt("factions.power.death-streak.window-seconds", 600);
    }

    public double getDeathStreakMultiplier() {
        return cfg.getDouble("factions.power.death-streak.multiplier", 1.5);
    }

    public boolean isPowerBuyEnabled() {
        return cfg.getBoolean("factions.power.buy.enabled", false);
    }

    public double getPowerBuyCostPerPoint() {
        return cfg.getDouble("factions.power.buy.cost-per-point", 100.0);
    }

    public double getPowerBuyMaxPerPurchase() {
        return cfg.getDouble("factions.power.buy.max-per-purchase", 5.0);
    }

    public boolean isPowerSourceRegenOnlineEnabled() {
        return cfg.getBoolean("factions.power.sources.regen-online.enabled", true);
    }

    public boolean isPowerSourceRegenOfflineEnabled() {
        return cfg.getBoolean("factions.power.sources.regen-offline.enabled", true);
    }

    public boolean isPowerSourceDeathLossEnabled() {
        return cfg.getBoolean("factions.power.sources.death-loss.enabled", true);
    }

    public boolean isPowerSourceKillGainEnabled() {
        return cfg.getBoolean("factions.power.sources.kill-gain.enabled", true);
    }

    public boolean isPowerSourceBuyEnabled() {
        return cfg.getBoolean("factions.power.sources.buy.enabled", true);
    }

    public double getPowerSourceRegenOnlineAmount() {
        return cfg.getDouble("factions.power.sources.regen-online.amount", getPowerRegenOnline());
    }

    public double getPowerSourceRegenOfflineAmount() {
        return cfg.getDouble("factions.power.sources.regen-offline.amount", getPowerRegenOffline());
    }

    public double getPowerSourceDeathLossAmount() {
        return cfg.getDouble("factions.power.sources.death-loss.amount", getPowerLossOnDeath());
    }

    public double getPowerSourceKillGainAmount() {
        return cfg.getDouble("factions.power.sources.kill-gain.amount", getPowerGainOnKill());
    }

    public double getPowerMin() {
        return cfg.getDouble("factions.power.constraints.min-power", 0.0);
    }

    public double getPowerMax() {
        return cfg.getDouble("factions.power.constraints.max-power", getMaxPower());
    }

    public double getPowerMaxChangePerEvent() {
        return cfg.getDouble("factions.power.constraints.max-change-per-event", 0.0);
    }

    public double getPowerWorldMultiplier(final String world) {
        if (world == null || world.isBlank()) {
            return 1.0;
        }
        return cfg.getDouble("factions.power.multipliers.worlds." + world, 1.0);
    }

    public double getPowerZoneMultiplier(final String zoneKey) {
        return cfg.getDouble("factions.power.multipliers.zones." + zoneKey, 1.0);
    }

    public boolean isPowerFreezeBlocksAutomatic() {
        return cfg.getBoolean("factions.power.freeze.blocks-automatic", true);
    }

    public boolean isPowerFreezeBlocksRegen() {
        return cfg.getBoolean("factions.power.freeze.blocks-regen", true);
    }

    public boolean isPowerFreezeAllowAdminBypass() {
        return cfg.getBoolean("factions.power.freeze.allow-admin-bypass", true);
    }

    public boolean isPowerNotifyActor() {
        return cfg.getBoolean("factions.power.notifications.actor", true);
    }

    public boolean isPowerNotifyFaction() {
        return cfg.getBoolean("factions.power.notifications.faction", false);
    }

    public boolean isPowerNotifyStaff() {
        return cfg.getBoolean("factions.power.notifications.staff", false);
    }

    // -------------------------------------------------------------------------
    // Land
    // -------------------------------------------------------------------------

    public int getLandBufferZone() {
        return cfg.getInt("factions.land.buffer-zone", 0);
    }

    public int getLandMaxPerCommand() {
        return cfg.getInt("factions.land.max-per-command", 200);
    }

    /** Chunks of land granted per unit of power. */
    public double getLandPerPower() {
        return cfg.getDouble("factions.land.per-power", 1.0);
    }

    /** Hard ceiling on how many chunks a single faction may ever claim. */
    public int getMaxLand() {
        return cfg.getInt("factions.land.max", 500);
    }

    public int getMapOnceRadius() {
        return cfg.getInt("factions.map.once-radius", 3);
    }

    public int getListPageSize() {
        return cfg.getInt("factions.list.page-size", 8);
    }

    public int getTopPageSize() {
        return cfg.getInt("factions.top.page-size", 8);
    }

    public boolean isInfoShowAllies() {
        return cfg.getBoolean("factions.info.relations.show-allies", true);
    }

    public boolean isInfoShowTruces() {
        return cfg.getBoolean("factions.info.relations.show-truces", false);
    }

    public boolean isInfoShowNeutrals() {
        return cfg.getBoolean("factions.info.relations.show-neutrals", false);
    }

    public boolean isInfoShowEnemies() {
        return cfg.getBoolean("factions.info.relations.show-enemies", false);
    }

    public int getBankHistoryPageSize() {
        return cfg.getInt("factions.bank.history.page-size", 8);
    }

    public int getWarpListPageSize() {
        return cfg.getInt("factions.warp.list.page-size", 8);
    }

    public int getAuditPageSize() {
        return cfg.getInt("factions.audit.page-size", 10);
    }

    // -------------------------------------------------------------------------
    // Roles
    // -------------------------------------------------------------------------

    public boolean isCustomRolesEnabled() {
        return rolesCfg.getBoolean("roles.custom.enabled", true);
    }

    public boolean isRoleFactionOverridesEnabled() {
        return rolesCfg.getBoolean("roles.overrides.enabled", false);
    }

    public int getMinCustomRolePriority() {
        return rolesCfg.getInt("roles.custom.min-priority", RankDefaults.MIN_CUSTOM_PRIORITY);
    }

    public int getMaxCustomRolePriority() {
        return rolesCfg.getInt("roles.custom.max-priority", RankDefaults.MAX_CUSTOM_PRIORITY);
    }

    public int getMaxCustomRolesPerFaction() {
        return rolesCfg.getInt("roles.custom.max-per-faction", 0);
    }

    public boolean isRolePrefixesEnabled() {
        return rolesCfg.getBoolean("roles.prefix.enabled", true);
    }

    public int getMaxRolePrefixLength() {
        return rolesCfg.getInt("roles.prefix.max-length", 32);
    }

    public String getDefaultOwnerRolePrefix() {
        return rolesCfg.getString("roles.defaults.owner.prefix", "");
    }

    public String getDefaultOfficerRolePrefix() {
        return rolesCfg.getString("roles.defaults.officer.prefix", "");
    }

    public String getDefaultMemberRolePrefix() {
        return rolesCfg.getString("roles.defaults.member.prefix", "");
    }

    // -------------------------------------------------------------------------
    // Economy
    // -------------------------------------------------------------------------

    public boolean isEconomyEnabled() {
        return cfg.getBoolean("factions.economy.enabled", true);
    }

    public double getCostCreate() {
        return cfg.getDouble("factions.economy.cost-create", 50.0);
    }

    public double getCostClaim() {
        return cfg.getDouble("factions.economy.cost-claim", 100.0);
    }

    public boolean isTaxEnabled() {
        return cfg.getBoolean("factions.economy.tax.enabled", false);
    }

    public double getTaxRate() {
        return cfg.getDouble("factions.economy.tax.rate", 0.05);
    }

    public int getTaxIntervalHours() {
        return cfg.getInt("factions.economy.tax.interval-hours", 24);
    }

    public double getTaxMinBankBalance() {
        return cfg.getDouble("factions.economy.tax.min-bank-balance", 0.0);
    }

    public double getTaxMinChargeAmount() {
        return cfg.getDouble("factions.economy.tax.min-charge-amount", 0.01);
    }

    // -------------------------------------------------------------------------
    // Fly
    // -------------------------------------------------------------------------

    public boolean isFlyEnabled() {
        return cfg.getBoolean("factions.fly.enabled", true);
    }

    public boolean isFlyDisableOnThreat() {
        return cfg.getBoolean("factions.fly.disable-on-threat", true);
    }

    /** Whether a player whose flight is taken away is spared the resulting fall damage. */
    public boolean isFlyPreventFallDamage() {
        return cfg.getBoolean("factions.fly.prevent-fall-damage", true);
    }

    public boolean isFlyRequireOwnTerritory() {
        return cfg.getBoolean("factions.fly.require-own-territory", true);
    }

    // -------------------------------------------------------------------------
    // Chat
    // -------------------------------------------------------------------------

    public boolean isChatTagEnabled() {
        return cfg.getBoolean("factions.chat.show-tag", false);
    }

    /** Alias for {@link #isChatTagEnabled()} used by chat engines. */
    public boolean isChatFormatEnabled() {
        return isChatTagEnabled();
    }

    public String getChatTagFormat() {
        return cfg.getString("factions.chat.tag-format", "<gray>[<gold>{faction_name}</gold>]</gray> ");
    }

    // -------------------------------------------------------------------------
    // Integrations
    // -------------------------------------------------------------------------

    public boolean isVaultEnabled() {
        return cfg.getBoolean("integrations.vault", true);
    }

    /** Whether mutual allies may build in each other's claims. */
    public boolean isAllyBuildEnabled() {
        return cfg.getBoolean("factions.protection.allies.build", true);
    }

    /** Whether containers in claims are closed to players outside the owning faction. */
    public boolean isContainerProtectionEnabled() {
        return cfg.getBoolean("factions.protection.containers.protect-from-outsiders", true);
    }

    /** Whether mutual allies may open and break containers in each other's claims. */
    public boolean isAllyContainerAccessEnabled() {
        return cfg.getBoolean("factions.protection.containers.allow-allies", false);
    }

    /** Whether containers in the safezone and warzone are closed to players without bypass. */
    public boolean isSystemZoneContainerProtectionEnabled() {
        return cfg.getBoolean("factions.protection.containers.protect-system-zones", true);
    }

    /** Whether creating a faction wipes the founder's power, including bought power. */
    public boolean isPowerResetOnFactionCreate() {
        return cfg.getBoolean("factions.power.reset-on-faction-create", false);
    }

    /** Whether armor stands, item frames and paintings in claims are protected. */
    public boolean isDecorationProtectionEnabled() {
        return cfg.getBoolean("factions.protection.decorations", true);
    }

    /** Whether water and lava are stopped from flowing into a claim from outside it. */
    public boolean isLiquidBorderProtectionEnabled() {
        return cfg.getBoolean("factions.protection.borders.block-liquid-flow", true);
    }

    /** Whether pistons are stopped from moving blocks into or out of another owner's claim. */
    public boolean isPistonBorderProtectionEnabled() {
        return cfg.getBoolean("factions.protection.borders.block-pistons", true);
    }

    /** Whether dispensers are stopped from firing into another owner's claim. */
    public boolean isDispenserBorderProtectionEnabled() {
        return cfg.getBoolean("factions.protection.borders.block-dispensers", true);
    }

    /** Lowest role that may withdraw from the faction bank: {@code member}, {@code officer} or {@code owner}. */
    public String getBankWithdrawRole() {
        final String role = cfg.getString("factions.economy.bank.withdraw-role", "officer")
            .trim().toLowerCase(java.util.Locale.ROOT);
        // Anything unrecognised falls back to the restrictive default.
        return role.equals("member") || role.equals("owner") ? role : "officer";
    }

    /** Alias for {@link #isEconomyEnabled()} - whether faction banks are enabled. */
    public boolean isBankEnabled() {
        return isEconomyEnabled();
    }

    public boolean isWorldGuardEnabled() {
        return cfg.getBoolean("integrations.worldguard", true);
    }

    public boolean isWorldGuardSyncRegions() {
        return cfg.getBoolean("integrations.worldguard-sync-regions", false);
    }

    public boolean isDynmapEnabled() {
        return cfg.getBoolean("integrations.dynmap", true);
    }

    public boolean isPlaceholderApiEnabled() {
        return cfg.getBoolean("integrations.placeholderapi", true);
    }

    public boolean isEssentialsXEnabled() {
        return cfg.getBoolean("integrations.essentialsx.enabled", false);
    }

    public boolean isLwcEnabled() {
        return cfg.getBoolean("integrations.lwc.enabled", true);
    }

    public boolean isLwcRequireBuildRightsToCreate() {
        return cfg.getBoolean("integrations.lwc.require-build-rights-to-create", true);
    }

    public boolean isLwcRemoveIfNoBuildRights() {
        return cfg.getBoolean("integrations.lwc.remove-if-no-build-rights", true);
    }

    public boolean isLwcRemoveOnClaimChange() {
        return cfg.getBoolean("integrations.lwc.remove-on-claim-change", true);
    }

    public int getPlaceholderCacheSeconds() {
        return Math.max(0, cfg.getInt("placeholders.cache-seconds", 5));
    }

    public boolean isDiscordSrvEnabled() {
        return cfg.getBoolean("integrations.discordsrv.enabled", false);
    }

    public String getDiscordSrvChannelId() {
        return cfg.getString("integrations.discordsrv.channel-id", "");
    }

    public boolean isDiscordSrvFactionCreatedEnabled() {
        return cfg.getBoolean("integrations.discordsrv.events.faction-created.enabled", true);
    }

    public String getDiscordSrvFactionCreatedMessage() {
        return cfg.getString("integrations.discordsrv.events.faction-created.message",
            "**{faction}** was founded!");
    }

    public boolean isDiscordSrvFactionDisbandedEnabled() {
        return cfg.getBoolean("integrations.discordsrv.events.faction-disbanded.enabled", true);
    }

    public String getDiscordSrvFactionDisbandedMessage() {
        return cfg.getString("integrations.discordsrv.events.faction-disbanded.message",
            "**{faction}** was disbanded.");
    }

    public boolean isDiscordSrvRelationAllyEnabled() {
        return cfg.getBoolean("integrations.discordsrv.events.relation-ally.enabled", true);
    }

    public String getDiscordSrvRelationAllyMessage() {
        return cfg.getString("integrations.discordsrv.events.relation-ally.message",
            ":handshake: **{source}** and **{target}** are now allies!");
    }

    public boolean isDiscordSrvRelationTruceEnabled() {
        return cfg.getBoolean("integrations.discordsrv.events.relation-truce.enabled", true);
    }

    public String getDiscordSrvRelationTruceMessage() {
        return cfg.getString("integrations.discordsrv.events.relation-truce.message",
            ":white_flag: **{source}** and **{target}** agreed to a truce.");
    }

    public boolean isDiscordSrvRelationEnemyEnabled() {
        return cfg.getBoolean("integrations.discordsrv.events.relation-enemy.enabled", true);
    }

    public String getDiscordSrvRelationEnemyMessage() {
        return cfg.getString("integrations.discordsrv.events.relation-enemy.message",
            ":crossed_swords: **{source}** declared war on **{target}**!");
    }

    // -------------------------------------------------------------------------
    // Metrics
    // -------------------------------------------------------------------------

    public boolean isBstatsEnabled() {
        return cfg.getBoolean("factions.metrics.bstats.enabled", true);
    }

    public int getBstatsPluginId() {
        return cfg.getInt("factions.metrics.bstats.plugin-id", 31240);
    }

    // -------------------------------------------------------------------------
    // Zones
    // -------------------------------------------------------------------------

    public boolean isSafeZoneEnabled() {
        return cfg.getBoolean("factions.zones.safe-zone.enabled", true);
    }

    public boolean isWarZoneEnabled() {
        return cfg.getBoolean("factions.zones.war-zone.enabled", true);
    }

    // -------------------------------------------------------------------------
    // Overclaiming
    // -------------------------------------------------------------------------

    public boolean isOverclaimingEnabled() {
        return cfg.getBoolean("factions.overclaiming.enabled", false);
    }

    public boolean isOverclaimRequireEnemyRelation() {
        return cfg.getBoolean("factions.overclaiming.require-enemy-relation", true);
    }

    /** When {@code true}, factions with zero members online cannot have their land overclaimed. */
    public boolean isOfflineProtectionEnabled() {
        return cfg.getBoolean("factions.overclaiming.offline-protection.enabled", false);
    }

    // -------------------------------------------------------------------------
    // Raidable broadcast (F4)
    // -------------------------------------------------------------------------

    public boolean isRaidableBroadcastEnabled() {
        return cfg.getBoolean("factions.raidable.broadcast.enabled", true);
    }

    public boolean isRaidableBroadcastServerWide() {
        return cfg.getBoolean("factions.raidable.broadcast.server-wide", false);
    }

    // -------------------------------------------------------------------------
    // War shield (F6)
    // -------------------------------------------------------------------------

    public boolean isWarShieldEnabled() {
        return cfg.getBoolean("factions.war.shield.enabled", false);
    }

    public int getWarShieldMaxDurationHours() {
        return cfg.getInt("factions.war.shield.max-duration-hours", 8);
    }

    // -------------------------------------------------------------------------
    // Merge
    // -------------------------------------------------------------------------

    public boolean isMergeEnabled() {
        return cfg.getBoolean("factions.merge.enabled", false);
    }

    // -------------------------------------------------------------------------
    // Updates
    // -------------------------------------------------------------------------

    public boolean isUpdateCheckEnabled() {
        return cfg.getBoolean("factions.updates.enabled", true);
    }

    public boolean isUpdateNotifyOpsOnJoin() {
        return cfg.getBoolean("factions.updates.notify-ops-on-join", true);
    }

    public String getUpdateModrinthSlug() {
        return cfg.getString("factions.updates.modrinth-slug", "pvpindex-factions");
    }

    public String getUpdateGithubOwner() {
        return cfg.getString("factions.updates.github-owner", "PVP-Index");
    }

    public String getUpdateGithubRepo() {
        return cfg.getString("factions.updates.github-repo", "pvpindex-factions");
    }

    // -------------------------------------------------------------------------
    // Flags
    // -------------------------------------------------------------------------

    /**
     * Server-wide default for a flag.
     * Falls back to the enum's hard-coded default if no config key is set.
     */
    public boolean getFlagDefault(final FactionFlag flag) {
        return cfg.getBoolean(
                "factions.flags." + flag.getId() + ".default",
                flag.getDefaultValue());
    }

    /**
     * Whether faction officers may toggle this flag via {@code /f flag set}.
     * Defaults to {@code true}; admins can lock individual flags by setting
     * {@code player-editable: false} in config.
     */
    public boolean isFlagPlayerEditable(final FactionFlag flag) {
        return cfg.getBoolean(
                "factions.flags." + flag.getId() + ".player-editable",
                true);
    }

    private static final class RankDefaults {
        private static final int MIN_CUSTOM_PRIORITY = 11;
        private static final int MAX_CUSTOM_PRIORITY = 99;

        private RankDefaults() {
        }
    }
}
