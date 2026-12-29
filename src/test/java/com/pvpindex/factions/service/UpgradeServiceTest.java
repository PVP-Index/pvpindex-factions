package com.pvpindex.factions.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.TestDatabase;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.model.RankModel;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class UpgradeServiceTest {
    private final UUID owner = UUID.randomUUID();
    private final UUID officer = UUID.randomUUID();
    private final String factionId = UUID.randomUUID().toString();

    private FactionsConfig config() throws Exception {
        final var yaml = new YamlConfiguration();
        yaml.loadFromString("""
            enabled: true
            upgrades:
              power:
                levels:
                  - {price: 100, bonus: 5}
                  - {price: 200, bonus: 10}
              regeneration:
                levels:
                  - {price: 50, bonus: 25}
              claims:
                levels:
                  - {price: 50, bonus: 3}
              members:
                levels:
                  - {price: 50, bonus: 2}
            """);
        final var config = new FactionsConfig(new YamlConfiguration());
        config.setUpgrades(new UpgradeRules(yaml));
        return config;
    }

    private RankModel seed(final Repositories repos) throws Exception {
        final var faction = new FactionModel(factionId);
        faction.setName("Test");
        faction.setOwnerId(owner.toString());
        faction.setBank(500);
        repos.factions().save(faction);
        final var ownerModel = new PlayerModel(owner.toString());
        ownerModel.setFactionId(factionId);
        repos.players().save(ownerModel);
        final var rank = new RankModel(UUID.randomUUID().toString());
        rank.setFactionId(factionId);
        rank.setName("Officer");
        rank.setPriority(RankModel.PRIORITY_OFFICER);
        rank.setPermissions(7);
        repos.ranks().save(rank);
        final var officerModel = new PlayerModel(officer.toString());
        officerModel.setFactionId(factionId);
        officerModel.setRankId(rank.getId());
        repos.players().save(officerModel);
        return rank;
    }

    @Test
    void purchaseChecksPermissionsCostsAndPersists() throws Exception {
        try (var db = TestDatabase.h2()) {
            final var repos = db.repositories();
            final var config = config();
            final var rank = seed(repos);
            final var service = new UpgradeService(repos, config);
            assertEquals(UpgradeService.Result.FORBIDDEN, service.purchase(officer, UpgradeType.POWER, 0));
            rank.setPermissions(RolePermission.UPGRADE.toggle(rank.getPermissions()));
            repos.ranks().save(rank);
            assertEquals(UpgradeService.Result.SUCCESS, service.purchase(officer, UpgradeType.POWER, 0));
            assertEquals(UpgradeService.Result.STALE, service.purchase(owner, UpgradeType.POWER, 0));
            assertEquals(UpgradeService.Result.SUCCESS, service.purchase(owner, UpgradeType.CLAIMS, 0));
            assertEquals(350, repos.factions().find(factionId).orElseThrow().getBank());
            assertEquals(5, config.upgrades().power(factionId));
            assertEquals(13, config.upgrades().claims(factionId, 10, 100));
            assertEquals(10, config.upgrades().claims(factionId, 10, 10));
            final var reloaded = new Repositories(db.store(), db.dataSource());
            final var stored = reloaded.upgrades().find(factionId).orElseThrow();
            assertEquals(1, stored.getUpgradeLevel(UpgradeType.POWER));
            assertEquals(1, stored.getUpgradeLevel(UpgradeType.CLAIMS));
            assertEquals(2, reloaded.bankTransactions().findRecentByFactionId(factionId, 10, 0).size());
        }
    }

    @Test
    void concurrentClicksChargeOnlyOnce() throws Exception {
        try (var db = TestDatabase.h2(); var executor = Executors.newFixedThreadPool(2)) {
            final var repos = db.repositories();
            final var config = config();
            seed(repos);
            final var service = new UpgradeService(repos, config);
            final var first = executor.submit(() -> service.purchase(owner, UpgradeType.POWER, 0));
            final var second = executor.submit(() -> service.purchase(owner, UpgradeType.POWER, 0));
            final var results = java.util.List.of(first.get(), second.get());
            assertTrue(results.contains(UpgradeService.Result.SUCCESS));
            assertTrue(results.contains(UpgradeService.Result.STALE));
            assertEquals(400, repos.factions().find(factionId).orElseThrow().getBank());
        }
    }

    @Test
    void failedBankRecordRollsBackPurchase() throws Exception {
        try (var db = TestDatabase.h2()) {
            final var repos = db.repositories();
            final var config = config();
            seed(repos);
            try (var connection = db.dataSource().getConnection(); var statement = connection.createStatement()) {
                statement.execute("DROP TABLE bank_transactions");
            }
            final var service = new UpgradeService(repos, config);
            assertThrows(StorageException.class, () -> service.purchase(owner, UpgradeType.POWER, 0));
            assertEquals(500, repos.factions().find(factionId).orElseThrow().getBank());
            assertFalse(repos.upgrades().find(factionId).isPresent());
            assertEquals(0, config.upgrades().power(factionId));
        }
    }

    @Test
    void catalogValidatesAndAppliesBonuses() throws Exception {
        final var config = config();
        final var stored = new com.pvpindex.factions.data.model.FactionUpgradeModel(factionId);
        stored.setUpgradeLevel(UpgradeType.REGENERATION, 1);
        stored.setUpgradeLevel(UpgradeType.MEMBERS, 1);
        config.upgrades().update(stored);
        assertEquals(1.25, config.upgrades().regenerationMultiplier(factionId));
        assertEquals(12, config.upgrades().members(factionId, 10));
        assertEquals(0, config.upgrades().members(factionId, 0));
        config.upgrades().remove(factionId);
        assertEquals(1, config.upgrades().regenerationMultiplier(factionId));
        final var bad = new YamlConfiguration();
        bad.loadFromString("enabled: true\nupgrades:\n  claims:\n    levels: [{price: -1, bonus: 2}]");
        assertThrows(IllegalArgumentException.class, () -> new UpgradeRules(bad));
    }
    @Test
    void mergeKeepsHighestLevelsAndDisbandRemovesThem() throws Exception {
        try (var db = TestDatabase.h2(); var bukkit = org.mockito.Mockito.mockStatic(org.bukkit.Bukkit.class,
                org.mockito.Mockito.withSettings().mockMaker(org.mockito.MockMakers.INLINE))) {
            final var repos = db.repositories();
            final var config = config();
            seed(repos);
            final String targetId = UUID.randomUUID().toString();
            final var target = new FactionModel(targetId);
            target.setName("Target");
            repos.factions().save(target);
            final var rank = new RankModel(UUID.randomUUID().toString());
            rank.setName(RankModel.RANK_MEMBER);
            rank.setFactionId(targetId);
            repos.ranks().save(rank);
            final var sourceLevels = new com.pvpindex.factions.data.model.FactionUpgradeModel(factionId);
            sourceLevels.setUpgradeLevel(UpgradeType.POWER, 2);
            sourceLevels.setUpgradeLevel(UpgradeType.CLAIMS, 1);
            repos.upgrades().save(sourceLevels);
            final var targetLevels = new com.pvpindex.factions.data.model.FactionUpgradeModel(targetId);
            targetLevels.setUpgradeLevel(UpgradeType.POWER, 1);
            targetLevels.setUpgradeLevel(UpgradeType.MEMBERS, 1);
            repos.upgrades().save(targetLevels);
            config.upgrades().update(sourceLevels);
            config.upgrades().update(targetLevels);
            for (final String owned : new String[] {factionId, targetId}) {
                final var chest = new com.pvpindex.factions.data.model.TeamChestModel(UUID.randomUUID().toString());
                chest.setFactionId(owned);
                chest.setName("default");
                chest.setContents(owned);
                repos.teamChests().save(chest);
            }
            bukkit.when(org.bukkit.Bukkit::getPluginManager)
                .thenReturn(org.mockito.Mockito.mock(org.bukkit.plugin.PluginManager.class));
            final var factions = new FactionServiceImpl(null, repos, config, java.util.logging.Logger.getAnonymousLogger());
            assertTrue(factions.mergeFaction(factionId, targetId, owner));
            final var merged = repos.upgrades().find(targetId).orElseThrow();
            assertEquals(2, merged.getUpgradeLevel(UpgradeType.POWER));
            assertEquals(factionId, repos.teamChests()
                .findByFactionIdAndName(targetId, "default-2").orElseThrow().getContents());
            assertEquals(2, repos.teamChests().findByFactionId(targetId).size());
            assertTrue(repos.teamChests().findByFactionId(factionId).isEmpty());
            assertEquals(1, merged.getUpgradeLevel(UpgradeType.CLAIMS));
            assertEquals(1, merged.getUpgradeLevel(UpgradeType.MEMBERS));
            assertFalse(repos.upgrades().find(factionId).isPresent());
            assertEquals(0, config.upgrades().power(factionId));
            assertTrue(factions.disbandFaction(targetId));
            assertFalse(repos.upgrades().find(targetId).isPresent());
            assertEquals(0, config.upgrades().power(targetId));
        }
    }

    @Test
    void dtrUsesCachedBonusesAndRespectsFreeze() throws Exception {
        final var yaml = new YamlConfiguration();
        yaml.set("factions.raids.mode", "DTR");
        yaml.set("factions.raids.dtr.max", 3);
        yaml.set("factions.raids.dtr.regen-per-hour", 1);
        final var config = new FactionsConfig(yaml);
        config.setUpgrades(config().upgrades());
        final var levels = new com.pvpindex.factions.data.model.FactionUpgradeModel(factionId);
        levels.setUpgradeLevel(UpgradeType.POWER, 1);
        levels.setUpgradeLevel(UpgradeType.REGENERATION, 1);
        config.upgrades().update(levels);
        final long now = System.currentTimeMillis();
        final var raid = new com.pvpindex.factions.data.model.RaidState(factionId);
        raid.setDtrUpdated(now - 3_600_000);
        raid.setDtr(0);
        assertEquals(1.25, RaidRules.dtr(raid, config, now), 0.00001);
        assertEquals(8, RaidRules.dtr(null, config, now, factionId));
        raid.setFreezeUntil(now + 60_000);
        assertEquals(0, RaidRules.dtr(raid, config, now));
    }

    @Test
    void cachedLookupsHandleManyFactions() throws Exception {
        final var rules = config().upgrades();
        for (int i = 0; i < 10_000; i++) {
            final var levels = new com.pvpindex.factions.data.model.FactionUpgradeModel("f" + i);
            levels.setUpgradeLevel(UpgradeType.POWER, 1);
            rules.update(levels);
        }
        double total = 0;
        for (int i = 0; i < 1_000_000; i++) {
            total += rules.power("f" + (i % 10_000));
        }
        assertEquals(5_000_000, total);
    }

    @Test
    void rejectsMaxLevelInsufficientFundsAndChangedFaction() throws Exception {
        try (var db = TestDatabase.h2()) {
            final var repos = db.repositories();
            final var config = config();
            seed(repos);
            final var service = new UpgradeService(repos, config);
            assertEquals(UpgradeService.Result.STALE, service.purchase(owner, UpgradeType.POWER, 0, "other"));
            assertEquals(UpgradeService.Result.SUCCESS, service.purchase(owner, UpgradeType.POWER, 0));
            assertEquals(UpgradeService.Result.SUCCESS, service.purchase(owner, UpgradeType.POWER, 1));
            assertEquals(UpgradeService.Result.MAX_LEVEL, service.purchase(owner, UpgradeType.POWER, 2));
            final var faction = repos.factions().find(factionId).orElseThrow();
            faction.setBank(0);
            repos.factions().save(faction);
            assertEquals(UpgradeService.Result.INSUFFICIENT_FUNDS, service.purchase(owner, UpgradeType.CLAIMS, 0));
            assertEquals(2, config.upgrades().level(factionId, UpgradeType.POWER));
        }
    }

    @Test
    void mergeRespectsCombinedMemberLimit() throws Exception {
        try (var db = TestDatabase.h2()) {
            final var repos = db.repositories();
            final var yaml = new YamlConfiguration();
            yaml.set("factions.max-members", 1);
            final var config = new FactionsConfig(yaml);
            config.setUpgrades(config().upgrades());
            seed(repos);
            final String targetId = UUID.randomUUID().toString();
            final var target = new FactionModel(targetId);
            target.setName("Target");
            repos.factions().save(target);
            final var rank = new RankModel(UUID.randomUUID().toString());
            rank.setName(RankModel.RANK_MEMBER);
            rank.setFactionId(targetId);
            repos.ranks().save(rank);
            final var factions = new FactionServiceImpl(null, repos, config, java.util.logging.Logger.getAnonymousLogger());
            assertFalse(factions.mergeFaction(factionId, targetId, owner));
            assertTrue(repos.factions().find(factionId).isPresent());
        }
    }

}
