package com.pvpindex.factions.mission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pvpindex.factions.command.TestDatabase;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class MissionServiceTest {
    private final String faction = UUID.randomUUID().toString();
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final Instant now = Instant.now();

    private MissionCatalog catalog() throws Exception {
        final var yaml = new YamlConfiguration();
        yaml.loadFromString("""
            schedule:
              daily-count: 1
              weekly-count: 0
            anti-abuse:
              limit-shared-ip: true
            missions:
              claim:
                type: CLAIM
                period: DAILY
                target: 3
                reward: {bank: 100}
                anti-abuse:
                  min-contributors: 2
                  member-cap: 2
                  repeat-cooldown-seconds: 3600
                  faction-wide: true
            """);
        return new MissionCatalog(yaml);
    }

    private MissionService service(final Repositories repos) throws Exception {
        final var service = new MissionService(catalog(), repos, true, Logger.getLogger("missions-test"));
        service.load(now);
        return service;
    }

    private void seed(final Repositories repos) throws Exception {
        final var model = new FactionModel(faction);
        model.setName("Test");
        model.setBank(10);
        repos.factions().save(model);
    }

    private void claim(final MissionService service, final UUID actor, final String chunk, final String ip) {
        service.record(faction, actor, MissionType.CLAIM, "world", null, true, chunk, ip, now);
    }

    @Test
    void cooperationCooldownAndSharedAddressSurviveReload() throws Exception {
        try (var db = TestDatabase.h2()) {
            final var repos = new Repositories(db.store(), db.dataSource());
            seed(repos);
            var service = service(repos);
            claim(service, first, "a", "1.1.1.1");
            claim(service, second, "a", "2.2.2.2");
            claim(service, second, "b", "1.1.1.1");
            claim(service, first, "b", "1.1.1.1");
            assertEquals(2, service.views(faction, now).get(0).progress());
            service.flush();
            service = service(new Repositories(db.store(), db.dataSource()));
            assertEquals(2, service.views(faction, now).get(0).progress());
            claim(service, second, "c", "1.1.1.1");
            assertEquals(2, service.views(faction, now).get(0).progress());
            claim(service, second, "c", "2.2.2.2");
            service.flush();
            service.flush();
            assertTrue(service.views(faction, now).get(0).rewarded());
            assertEquals(110, repos.factions().find(faction).orElseThrow().getBank());
            assertEquals(1, repos.bankTransactions().findRecentByFactionId(faction, 10, 0).size());
            service = service(new Repositories(db.store(), db.dataSource()));
            assertTrue(service.views(faction, now).get(0).rewarded());
            service.flush();
            assertEquals(110, repos.factions().find(faction).orElseThrow().getBank());
        }
    }

    @Test
    void rewardFailureRollsBackAndCanBeRetried() throws Exception {
        try (var db = TestDatabase.h2()) {
            final var repos = new Repositories(db.store(), db.dataSource());
            seed(repos);
            final var service = service(repos);
            claim(service, first, "a", "1");
            claim(service, first, "b", "1");
            claim(service, second, "c", "2");
            try (var connection = db.dataSource().getConnection(); var statement = connection.createStatement()) {
                statement.execute("DROP TABLE bank_transactions");
            }
            service.flush();
            assertFalse(service.views(faction, now).get(0).rewarded());
            assertEquals(10, repos.factions().find(faction).orElseThrow().getBank());
            assertTrue(repos.missions().active(java.util.List.of("D:missing")).isEmpty());
        }
    }

    @Test
    void pendingRewardsArePaidAfterBankingIsEnabled() throws Exception {
        try (var db = TestDatabase.h2()) {
            final var repos = new Repositories(db.store(), db.dataSource());
            seed(repos);
            final var disabled = new MissionService(catalog(), repos, false, Logger.getLogger("missions-test"));
            disabled.load(now);
            claim(disabled, first, "a", "1");
            claim(disabled, first, "b", "1");
            claim(disabled, second, "c", "2");
            disabled.flush();
            assertFalse(disabled.views(faction, now).get(0).rewarded());
            assertEquals(10, repos.factions().find(faction).orElseThrow().getBank());
            final var enabled = service(new Repositories(db.store(), db.dataSource()));
            enabled.flush();
            assertTrue(enabled.views(faction, now).get(0).rewarded());
            assertEquals(110, repos.factions().find(faction).orElseThrow().getBank());
        }
    }

    @Test
    void selectionIsStableAndDoesNotRepeat() throws Exception {
        final var yaml = new YamlConfiguration();
        yaml.loadFromString("""
            schedule: {daily-count: 2, weekly-count: 0}
            missions:
              one: {type: CLAIM, weight: 5}
              two: {type: BLOCK_BREAK, weight: 2}
              three: {type: BLOCK_PLACE, weight: 1}
            """);
        final var catalog = new MissionCatalog(yaml);
        final var period = catalog.period(MissionPeriod.Frequency.DAILY, now);
        final var selected = catalog.select(faction, period, MissionPeriod.Frequency.DAILY);
        assertEquals(2, selected.size());
        assertFalse(selected.get(0).id().equals(selected.get(1).id()));
        assertEquals(selected, catalog.select(faction, period, MissionPeriod.Frequency.DAILY));
    }

    @Test
    void scaledChainAndLeaderboardSurviveRestart() throws Exception {
        final var yaml = new YamlConfiguration();
        yaml.loadFromString("""
            schedule: {daily-count: 1, weekly-count: 0}
            scaling: {enabled: true, base-members: 1, per-extra-member: 1, max-multiplier: 3, rewards: true}
            anti-abuse: {persist-cooldowns: true}
            missions:
              bronze:
                type: CLAIM
                target: 2
                next: silver
                reward: {bank: 100}
                anti-abuse: {once-per-subject: true}
              silver:
                type: CLAIM
                target: 1
                reward: {bank: 200}
            """);
        final var catalog = new MissionCatalog(yaml);
        try (var db = TestDatabase.h2()) {
            final var repos = new Repositories(db.store(), db.dataSource());
            seed(repos);
            for (final UUID id : java.util.List.of(first, second)) {
                final var player = new com.pvpindex.factions.data.model.PlayerModel(id.toString());
                player.setFactionId(faction);
                player.setLastActivity(System.currentTimeMillis());
                repos.players().save(player);
            }
            var service = new MissionService(catalog, repos, true, Logger.getLogger("missions-test"));
            service.load(now);
            assertEquals(4, service.views(faction, now).get(0).target());
            service.record(faction, first, "Alice", MissionType.CLAIM, "world", null, true, "a", null, now);
            service.flush();
            service = new MissionService(catalog, new Repositories(db.store(), db.dataSource()), true,
                Logger.getLogger("missions-test"));
            service.load(now);
            service.record(faction, first, "Alice", MissionType.CLAIM, "world", null, true, "a", null, now);
            assertEquals(1, service.views(faction, now).get(0).progress());
            service.record(faction, first, "Alice", MissionType.CLAIM, "world", null, true, "b", null, now);
            service.record(faction, second, "Bob", MissionType.CLAIM, "world", null, true, "c", null, now);
            service.record(faction, second, "Bob", MissionType.CLAIM, "world", null, true, "d", null, now);
            assertEquals(2, service.views(faction, now).size());
            assertEquals(2, service.views(faction, now).get(1).tier());
            service.flush();
            assertEquals(210, repos.factions().find(faction).orElseThrow().getBank());
            final var leaders = service.leaderboard(faction, null, now);
            assertEquals(2, leaders.size());
            assertEquals(2, leaders.get(0).count());
            assertTrue(leaders.stream().anyMatch(leader -> leader.name().equals("Alice")));
            final var reloaded = new MissionService(catalog, new Repositories(db.store(), db.dataSource()), true,
                Logger.getLogger("missions-test"));
            reloaded.load(now);
            assertEquals(2, reloaded.views(faction, now).size());
            assertEquals(leaders, reloaded.leaderboard(faction, null, now));
        }
    }

    @Test
    void rejectsCyclicChainsAndDuplicateParents() throws Exception {
        final var yaml = new YamlConfiguration();
        yaml.loadFromString("missions: {a: {next: b}, b: {next: a}}");
        assertThrows(IllegalArgumentException.class, () -> new MissionCatalog(yaml));
        yaml.loadFromString("missions: {a: {next: c}, b: {next: c}, c: {}}");
        assertThrows(IllegalArgumentException.class, () -> new MissionCatalog(yaml));
    }

    @Test
    void distinctEnemyFactionsAreRememberedAcrossRestarts() throws Exception {
        final var yaml = new YamlConfiguration();
        yaml.loadFromString("""
            schedule: {daily-count: 1, weekly-count: 0}
            missions:
              hunt:
                type: ENEMY_KILL
                target: 2
                anti-abuse: {distinct-enemy-factions: true}
            """);
        final var catalog = new MissionCatalog(yaml);
        try (var db = TestDatabase.h2()) {
            final var repos = new Repositories(db.store(), db.dataSource());
            seed(repos);
            var service = new MissionService(catalog, repos, true, Logger.getLogger("missions-test"));
            service.load(now);
            service.record(faction, first, "Alice", MissionType.ENEMY_KILL, "world", null, false,
                "victim1", null, "enemy1", now);
            service.flush();
            service = new MissionService(catalog, new Repositories(db.store(), db.dataSource()), true,
                Logger.getLogger("missions-test"));
            service.load(now);
            service.record(faction, second, "Bob", MissionType.ENEMY_KILL, "world", null, false,
                "victim2", null, "enemy1", now);
            assertEquals(1, service.views(faction, now).get(0).progress());
            service.record(faction, second, "Bob", MissionType.ENEMY_KILL, "world", null, false,
                "victim3", null, "enemy2", now);
            assertEquals(2, service.views(faction, now).get(0).progress());
        }
    }

    @Test
    void fullSubjectStoreRejectsNewSubjectsWithoutForgettingOldOnes() throws Exception {
        final var yaml = new YamlConfiguration();
        yaml.loadFromString("""
            schedule: {daily-count: 1, weekly-count: 0}
            anti-abuse: {deduplication-capacity: 100}
            missions:
              claim:
                type: CLAIM
                target: 200
                anti-abuse: {once-per-subject: true}
            """);
        try (var db = TestDatabase.h2()) {
            final var repos = new Repositories(db.store(), db.dataSource());
            seed(repos);
            final var catalog = new MissionCatalog(yaml);
            var service = new MissionService(catalog, repos, true, Logger.getLogger("missions-test"));
            service.load(now);
            for (int i = 0; i < 101; i++) {
                claim(service, first, "chunk" + i, null);
            }
            assertEquals(100, service.views(faction, now).get(0).progress());
            service.flush();
            service = new MissionService(catalog, new Repositories(db.store(), db.dataSource()), true,
                Logger.getLogger("missions-test"));
            service.load(now);
            claim(service, first, "chunk0", null);
            assertEquals(100, service.views(faction, now).get(0).progress());
        }
    }

    @Test
    void bundledConfigurationHasValidChainsAndRoots() throws Exception {
        final var yaml = new YamlConfiguration();
        try (var stream = getClass().getResourceAsStream("/missions.yml");
             var reader = new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)) {
            yaml.load(reader);
        }
        final var catalog = new MissionCatalog(yaml);
        assertTrue(catalog.scaling());
        assertEquals(2, catalog.tier("daily_claim_silver"));
        assertEquals(3, catalog.tier("daily_claim_gold"));
        assertFalse(catalog.root("daily_claim_silver"));
    }

    @Test
    void claimMaintenanceRequiresConsecutiveSamplesAndSurvivesReload() throws Exception {
        final var yaml = new YamlConfiguration();
        yaml.loadFromString("""
            schedule: {daily-count: 1, weekly-count: 0}
            missions:
              hold:
                type: HOLD_CLAIMS
                target: 2
                minimum-claims: 2
                consecutive: true
                reward: {bank: 100}
            """);
        try (var db = TestDatabase.h2()) {
            final var repos = new Repositories(db.store(), db.dataSource());
            seed(repos);
            final var catalog = new MissionCatalog(yaml);
            var service = new MissionService(catalog, repos, true, Logger.getLogger("missions-test"));
            service.load(now);
            final var index = repos.board().index();
            index.replaceAll(java.util.Map.of("world:0:0", faction, "world:1:0", faction));
            service.sampleClaims(now);
            service.sampleClaims(now);
            assertEquals(1, service.views(faction, now).get(0).progress());
            service.flush();
            final var reloaded = new Repositories(db.store(), db.dataSource());
            service = new MissionService(catalog, reloaded, true, Logger.getLogger("missions-test"));
            service.load(now);
            reloaded.board().index().replaceAll(java.util.Map.of("world:0:0", faction));
            service.sampleClaims(now.plusSeconds(60));
            assertEquals(0, service.views(faction, now).get(0).progress());
            reloaded.board().index().replaceAll(java.util.Map.of("world:0:0", faction, "world:1:0", faction));
            service.sampleClaims(now.plusSeconds(120));
            service.sampleClaims(now.plusSeconds(180));
            assertEquals(2, service.views(faction, now).get(0).progress());
            service.flush();
            assertEquals(110, repos.factions().find(faction).orElseThrow().getBank());
        }
    }

    @Test
    void contestedRaidWinsAndLossesAreTrackedAcrossRestarts() throws Exception {
        final var yaml = new YamlConfiguration();
        yaml.loadFromString("""
            schedule: {daily-count: 1, weekly-count: 0}
            missions:
              defend: {type: RAID_DEFENSE_WIN, target: 2, reward: {bank: 100}}
            """);
        try (var db = TestDatabase.h2()) {
            final var repos = new Repositories(db.store(), db.dataSource());
            seed(repos);
            com.pvpindex.factions.service.RaidRules.missionRaidStart(repos, faction, 10);
            assertTrue(com.pvpindex.factions.service.RaidRules.missionRaidOverclaim(repos, faction, 20));
            assertFalse(com.pvpindex.factions.service.RaidRules.missionRaidOverclaim(repos, faction, 21));
            assertEquals(0, com.pvpindex.factions.service.RaidRules.missionRaidEnd(repos, faction, true));
            com.pvpindex.factions.service.RaidRules.missionRaidStart(repos, faction, 30);
            final long win = com.pvpindex.factions.service.RaidRules.missionRaidEnd(repos, faction, true);
            assertEquals(30, win);
            final var catalog = new MissionCatalog(yaml);
            var service = new MissionService(catalog, repos, true, Logger.getLogger("missions-test"));
            service.load(now);
            service.raidDefenseWin(faction, win, now);
            service.flush();
            service = new MissionService(catalog, new Repositories(db.store(), db.dataSource()), true,
                Logger.getLogger("missions-test"));
            service.load(now);
            service.raidDefenseWin(faction, win, now);
            assertEquals(1, service.views(faction, now).get(0).progress());
            service.raidDefenseWin(faction, 40, now);
            service.flush();
            assertEquals(110, repos.factions().find(faction).orElseThrow().getBank());
        }
    }

    @Test
    void oreClassificationIncludesDeepslateAndAncientDebris() {
        assertTrue(MissionListener.ore(org.bukkit.Material.DEEPSLATE_DIAMOND_ORE));
        assertTrue(MissionListener.ore(org.bukkit.Material.ANCIENT_DEBRIS));
        assertFalse(MissionListener.ore(org.bukkit.Material.STONE));
    }

    @Test
    void periodsRespectLocalResetAndWeekStart() {
        final var zone = ZoneId.of("Europe/Amsterdam");
        final var before = Instant.parse("2026-03-29T01:30:00Z");
        final var daily = MissionPeriod.at(MissionPeriod.Frequency.DAILY, before, zone, 4, DayOfWeek.MONDAY);
        assertEquals("D:2026-03-28", daily.key());
        assertEquals(Instant.parse("2026-03-29T02:00:00Z").toEpochMilli(), daily.end());
        final var weekly = MissionPeriod.at(MissionPeriod.Frequency.WEEKLY, before, zone, 4, DayOfWeek.MONDAY);
        assertEquals("W:2026-03-23", weekly.key());
    }

    @Test
    void rejectsInvalidDefinitions() throws Exception {
        final var yaml = new YamlConfiguration();
        yaml.loadFromString("missions: {bad: {type: CLAIM, target: 0}}");
        assertThrows(IllegalArgumentException.class, () -> new MissionCatalog(yaml));
    }
}
