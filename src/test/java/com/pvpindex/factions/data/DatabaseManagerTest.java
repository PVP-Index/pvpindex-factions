package com.pvpindex.factions.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.command.TestDatabase;
import com.pvpindex.factions.config.DatabaseConfig;
import com.pvpindex.factions.data.DatabaseManager.H2CompatJdbcStore;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.model.PowerHistoryModel;
import java.io.File;
import java.util.Optional;
import java.util.logging.Logger;
import org.bukkit.configuration.file.FileConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("DatabaseManager - lifecycle and driver detection")
class DatabaseManagerTest {

    @TempDir
    File tempDir;

    @Mock
    private FileConfiguration fileCfg;

    private DatabaseConfig config;
    private final Logger logger = Logger.getLogger("test");
    private DatabaseManager manager;

    @BeforeEach
    void setUp() {
        when(fileCfg.getString("type", "h2")).thenReturn("h2");
        when(fileCfg.getString("h2.file", "data/factions")).thenReturn("test/data");
        config = new DatabaseConfig(fileCfg);
        manager = new DatabaseManager();
    }

    @AfterEach
    void tearDown() {
        if (manager.isInitialized()) {
            manager.close();
        }
    }

    @Test
    @DisplayName("not initialized by default")
    void testNotInitializedByDefault() {
        assertFalse(manager.isInitialized());
    }

    @Test
    @DisplayName("initialize with H2 - isInitialized returns true")
    void testInitializeH2() {
        manager.initialize(config, tempDir, logger);

        assertTrue(manager.isInitialized());
    }

    @Test
    @DisplayName("a new database stores large team chests")
    void newDatabaseStoresLargeChests() throws Exception {
        manager.initialize(config, tempDir, logger);
        final String contents = "x".repeat(200_000);

        try (var conn = manager.getDataSource().getConnection(); var stmt = conn.createStatement()) {
            stmt.executeUpdate("INSERT INTO team_chests (id, faction_id, name, contents) VALUES ('c', 'f', 'n', '"
                + contents + "')");
            assertEquals(contents, storedContents(stmt));
        }
    }

    @Test
    @DisplayName("an existing 64 KB team chest column is widened without losing data")
    void existingChestColumnIsWidened() throws Exception {
        final String url = "jdbc:h2:file:" + new File(tempDir, "test/data").getAbsolutePath()
            + ";MODE=MySQL;NON_KEYWORDS=VALUE";
        try (var conn = java.sql.DriverManager.getConnection(url, "sa", ""); var stmt = conn.createStatement()) {
            // H2 treats TEXT as unlimited, so reproduce the MySQL limit with a sized column.
            stmt.executeUpdate("CREATE TABLE team_chests (id VARCHAR(36) NOT NULL PRIMARY KEY, faction_id VARCHAR(36)"
                + " NOT NULL, name VARCHAR(64) NOT NULL, contents VARCHAR(65535), created_at BIGINT NOT NULL DEFAULT 0)");
            stmt.executeUpdate("INSERT INTO team_chests (id, faction_id, name, contents) VALUES ('c', 'f', 'n', 'old')");
        }

        manager.initialize(config, tempDir, logger);

        try (var conn = manager.getDataSource().getConnection(); var stmt = conn.createStatement()) {
            assertEquals("old", storedContents(stmt));
            final String contents = "x".repeat(200_000);
            stmt.executeUpdate("UPDATE team_chests SET contents = '" + contents + "' WHERE id = 'c'");
            assertEquals(contents, storedContents(stmt));
        }
    }

    private static String storedContents(final java.sql.Statement stmt) throws java.sql.SQLException {
        try (var rows = stmt.executeQuery("SELECT contents FROM team_chests WHERE id = 'c'")) {
            assertTrue(rows.next());
            return rows.getString(1);
        }
    }

    @Test
    void cachedReadsAreDetachedAndInvalidatedOnSave() throws Exception {
        manager.initialize(config, tempDir, logger);
        final SqlMetricsDataSource metrics = new SqlMetricsDataSource(manager.getDataSource(), logger);
        final Repositories repos = new Repositories(new H2CompatJdbcStore(metrics), metrics);
        repos.dirtyFactions().drain();
        final PlayerModel player = new PlayerModel("player-one");
        player.setFactionId("faction-one");
        player.setPower(4);
        repos.players().save(player);
        assertEquals(java.util.Set.of("faction-one"), repos.dirtyFactions().drain().ids());
        final PlayerModel loaded = repos.players().find("player-one").orElseThrow();
        final long beforeCachedRead = metrics.executionCount();
        loaded.setPower(8);
        assertEquals(4, repos.players().find("player-one").orElseThrow().getPower());
        assertEquals(beforeCachedRead, metrics.executionCount());
        repos.players().save(loaded);
        assertEquals(java.util.Set.of("faction-one"), repos.dirtyFactions().drain().ids());
        assertEquals(8, repos.players().find("player-one").orElseThrow().getPower());
        assertEquals(8, repos.players().factionMetrics(0).get("faction-one").power());
        assertEquals(1, repos.players().findBelowPower(10).size());
        assertTrue(repos.players().findBelowPower(8).isEmpty());
        loaded.setFactionId("faction-two");
        repos.players().save(loaded);
        assertEquals(java.util.Set.of("faction-one", "faction-two"), repos.dirtyFactions().drain().ids());
        final var subset = repos.players().factionMetrics(0, java.util.Set.of("faction-two"));
        assertEquals(8, subset.get("faction-two").power());
        assertEquals(1, subset.size());
        assertEquals(8, repos.players().displayMetrics("faction-two").power());
        loaded.setPower(9);
        repos.players().save(loaded);
        assertEquals(9, repos.players().displayMetrics("faction-two").power());
        final PlayerModel another = new PlayerModel("player-two");
        another.setPower(3);
        repos.players().save(another);
        final var firstPage = repos.players().findBelowPowerPage(10, null, 1);
        assertEquals("player-one", firstPage.get(0).getId());
        final var nextPage = repos.players().findBelowPowerPage(10, firstPage.get(0).getId(), 1);
        assertEquals("player-two", nextPage.get(0).getId());
    }

    @Test
    void factionAndClaimChangesAreTrackedWithH2() throws Exception {
        manager.initialize(config, tempDir, logger);
        final Repositories repos = new Repositories(manager.getStore(), manager.getDataSource());
        repos.board().loadIndex();
        repos.dirtyFactions().drain();
        final var first = new com.pvpindex.factions.data.model.FactionModel("first");
        first.setName("First");
        final var second = new com.pvpindex.factions.data.model.FactionModel("second");
        second.setName("Second");
        repos.factions().save(first);
        repos.factions().save(second);
        assertEquals(java.util.Set.of("first", "second"), repos.dirtyFactions().drain().ids());
        assertEquals(1, repos.factions().findByIds(java.util.Set.of("first", "missing")).size());
        final var claim = new com.pvpindex.factions.data.model.BoardEntry("world:0:0");
        claim.setFactionId("first");
        repos.board().save(claim);
        assertEquals(java.util.Set.of("first"), repos.dirtyFactions().drain().ids());
        claim.setFactionId("second");
        repos.board().save(claim);
        assertEquals(java.util.Set.of("first", "second"), repos.dirtyFactions().drain().ids());
        assertEquals(claim.getId(), repos.board().findPageAfter(null, 1).get(0).getId());
        assertTrue(repos.board().findPageAfter(claim.getId(), 1).isEmpty());
        repos.board().delete(claim.getId());
        assertEquals(java.util.Set.of("second"), repos.dirtyFactions().drain().ids());
    }

    @Test
    void auditPagesAreOrderedAndFilteredInH2() throws Exception {
        manager.initialize(config, tempDir, logger);
        final Repositories repos = new Repositories(manager.getStore(), manager.getDataSource());
        for (int i = 1; i <= 3; i++) {
            final var entry = new com.pvpindex.factions.data.model.AuditLogModel("audit-" + i);
            entry.setFactionId("faction");
            entry.setAction(i == 2 ? "unclaim" : "claim");
            entry.setCreatedAt(i);
            repos.auditLogs().save(entry);
        }
        assertEquals("audit-3", repos.auditLogs().findByFaction("faction", 1, 0).get(0).getId());
        assertEquals("audit-2", repos.auditLogs().findByFaction("faction", 1, 1).get(0).getId());
        assertEquals(2, repos.auditLogs().findByFactionAndAction("faction", "CLAIM", 5, 0).size());
        assertTrue(repos.auditLogs().findByFaction("faction", 0, 0).isEmpty());
    }

    @Test
    void inboxBatchesPersistWithH2() throws Exception {
        manager.initialize(config, tempDir, logger);
        final Repositories repos = new Repositories(manager.getStore(), manager.getDataSource());
        final var first = new com.pvpindex.factions.data.model.FactionInboxEntry("inbox-one");
        first.setPlayerId("player");
        first.setMessage("First");
        first.setCreatedAt(1);
        first.setAnnouncement(true);
        final var second = new com.pvpindex.factions.data.model.FactionInboxEntry("inbox-two");
        second.setPlayerId("player");
        second.setMessage("Second");
        second.setCreatedAt(2);
        second.setAnnouncement(true);
        repos.inbox().saveBatch(java.util.List.of(first, second));
        assertEquals(2, repos.inbox().findByPlayerId("player").size());
    }

    @Test
    void activityUpdatesPreservePlayerStateAndNeverMoveBackwards() throws Exception {
        manager.initialize(config, tempDir, logger);
        final Repositories repos = new Repositories(manager.getStore(), manager.getDataSource());
        final var player = new com.pvpindex.factions.data.model.PlayerModel("activity-test");
        player.setFactionId("faction-test");
        player.setPower(7);
        repos.players().save(player);
        repos.players().find(player.getId());
        repos.players().touchActivity(java.util.Set.of(player.getId()), 200);
        repos.players().touchActivity(java.util.Set.of(player.getId()), 100);
        final var updated = repos.players().find(player.getId()).orElseThrow();
        assertEquals(200L, updated.getLastActivity());
        assertEquals(7.0, updated.getPower());
        assertEquals("faction-test", updated.getFactionId());
        assertEquals(7.0, repos.players().liveMetrics("faction-test", 150).activePower());
        assertEquals(0.0, repos.players().liveMetrics("faction-test", 250).activePower());
    }

    @Test
    void raidStatePersistsAndInvalidatesCachedMisses() throws Exception {
        manager.initialize(config, tempDir, logger);
        final Repositories repos = new Repositories(manager.getStore(), manager.getDataSource());
        assertTrue(repos.raidStates().state("faction-test").isEmpty());
        final var state = new com.pvpindex.factions.data.model.RaidState("faction-test");
        state.setDtr(-1);
        state.setDtrUpdated(123);
        state.setFreezeUntil(456);
        repos.raidStates().save(state);
        final var loaded = repos.raidStates().state("faction-test").orElseThrow();
        assertEquals(-1, loaded.getDtr(), 0.00001);
        assertEquals(456, loaded.getFreezeUntil());
        loaded.setDtr(2);
        assertEquals(-1, repos.raidStates().state("faction-test").orElseThrow().getDtr(), 0.00001);
        assertTrue(repos.raidStates().allStates().stream().anyMatch(row -> row.getId().equals("faction-test")));
        repos.raidStates().delete("faction-test");
        assertTrue(repos.raidStates().state("faction-test").isEmpty());
    }

    @Test
    void eligibleDeathsPersistDtrAndFreeze() throws Exception {
        manager.initialize(config, tempDir, logger);
        final Repositories repos = new Repositories(manager.getStore(), manager.getDataSource());
        final var raids = org.mockito.Mockito.mock(com.pvpindex.factions.config.FactionsConfig.class);
        com.pvpindex.factions.UpgradeTestSupport.disable(raids);
        when(raids.isDtrMode()).thenReturn(true);
        when(raids.isRaidAntiAbuseEnabled()).thenReturn(true);
        when(raids.isRaidRosterLockEnabled()).thenReturn(true);
        when(raids.getDtrMax()).thenReturn(3.0);
        when(raids.getDtrLoss()).thenReturn(1.0);
        when(raids.getDtrFreezeSeconds()).thenReturn(1800);
        final long now = System.currentTimeMillis();
        com.pvpindex.factions.service.RaidRules.onDeath(repos, raids, "faction-test", now);
        com.pvpindex.factions.service.RaidRules.onDeath(repos, raids, "faction-test", now);
        final var state = repos.raidStates().state("faction-test").orElseThrow();
        assertEquals(1, state.getDtr(), 0.00001);
        assertEquals(now + 1_800_000L, state.getFreezeUntil());
        assertTrue(com.pvpindex.factions.service.RaidRules.rosterLocked(repos, raids, "faction-test"));
    }

    @Test
    void raidEventsStoreBothParticipantsAndLocation() throws Exception {
        manager.initialize(config, tempDir, logger);
        final Repositories repos = new Repositories(manager.getStore(), manager.getDataSource());
        com.pvpindex.factions.service.RaidRules.recordEvent(repos, "defender", "attacker", "OVERCLAIM",
            "world", -3, 5, "Territory changed");
        final var defender = repos.auditLogs().findByFactionAndAction("defender", "raid", 10, 0).get(0);
        final var attacker = repos.auditLogs().findByFactionAndAction("attacker", "raid", 10, 0).get(0);
        assertEquals("attacker", defender.getRelatedFactionId());
        assertEquals("defender", attacker.getRelatedFactionId());
        assertEquals("OVERCLAIM", defender.getRaidEvent());
        assertEquals("world", defender.getWorld());
        assertEquals(-3, defender.getChunkX().intValue());
        assertEquals(5, defender.getChunkZ().intValue());
        com.pvpindex.factions.service.RaidRules.recordEvent(repos, "defender", null, "START",
            null, null, null, "Raid started");
        com.pvpindex.factions.service.RaidRules.noteOpponent(repos, "defender", "attacker");
        assertEquals("attacker", repos.raidStates().state("defender").orElseThrow().getOpponentId());
    }

    @Test
    void recoveryAndHostileActivitySurviveReload() throws Exception {
        manager.initialize(config, tempDir, logger);
        final Repositories repos = new Repositories(manager.getStore(), manager.getDataSource());
        final long now = System.currentTimeMillis();
        com.pvpindex.factions.service.RaidRules.startRecovery(repos, "defender", now + 60_000);
        com.pvpindex.factions.service.ShieldRules.markHostile(repos, "defender", now);
        final Repositories reloaded = new Repositories(manager.getStore(), manager.getDataSource());
        assertTrue(com.pvpindex.factions.service.RaidRules.inRecovery(reloaded, "defender", now));
        final var shields = org.mockito.Mockito.mock(com.pvpindex.factions.config.FactionsConfig.class);
        when(shields.getActiveRaidWindowSeconds()).thenReturn(10);
        assertTrue(com.pvpindex.factions.service.ShieldRules.raidActive(reloaded, shields, "defender", now));
        assertFalse(com.pvpindex.factions.service.ShieldRules.raidActive(reloaded, shields, "defender", now + 10_000));
    }

    @Test
    void sqlMetricsAndHistoryPaginationWorkWithH2() throws Exception {
        when(fileCfg.getBoolean("debug.sql-metrics.enabled", false)).thenReturn(true);
        manager.initialize(config, tempDir, logger);
        final Repositories repos = new Repositories(manager.getStore(), manager.getDataSource());
        for (int i = 1; i <= 3; i++) {
            final PowerHistoryModel entry = new PowerHistoryModel("entry-" + i);
            entry.setPlayerUuid("player");
            entry.setReason("TEST");
            entry.setDelta(1);
            entry.setPowerAfter(1);
            entry.setCreatedAt(i);
            repos.powerHistory().save(entry);
        }
        final var page = repos.powerHistory().findRecentByPlayerUuid("player", 1, 1);
        assertEquals(1, page.size());
        assertEquals("entry-2", page.get(0).getId());
        assertEquals(1, repos.powerHistory().deleteBefore(1, 10));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "pvpindex.performance", matches = "true")
    void benchmarkFactionAggregates() throws Exception {
        manager.initialize(config, tempDir, logger);
        final int players = Integer.getInteger("pvpindex.performance.players", 100_000);
        final int factions = Integer.getInteger("pvpindex.performance.factions", 10_000);
        if (players <= 0 || factions <= 0) {
            throw new IllegalArgumentException("Benchmark sizes must be positive");
        }
        try (var connection = manager.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.prepareStatement(
                    "INSERT INTO players (id, faction_id, power) VALUES (?, ?, ?)")) {
                for (int i = 0; i < players; i++) {
                    statement.setString(1, "player-" + i);
                    statement.setString(2, "faction-" + i % factions);
                    statement.setDouble(3, 5);
                    statement.addBatch();
                    if (i % 1000 == 999) {
                        statement.executeBatch();
                    }
                }
                statement.executeBatch();
                connection.commit();
            } finally {
                connection.setAutoCommit(true);
            }
        }
        final Repositories repos = new Repositories(manager.getStore(), manager.getDataSource());
        final var selected = java.util.Set.of("faction-0");
        repos.players().factionMetrics(0, selected);
        final long targetedStart = System.nanoTime();
        final var targeted = repos.players().factionMetrics(0, selected);
        final long targetedNanos = System.nanoTime() - targetedStart;
        final long fullStart = System.nanoTime();
        final var full = repos.players().factionMetrics(0);
        final long fullNanos = System.nanoTime() - fullStart;
        assertEquals(full.get("faction-0"), targeted.get("faction-0"));
        System.out.printf(java.util.Locale.ROOT,
            "Faction aggregate benchmark: %d players, %d factions, targeted %.2f ms, full %.2f ms%n",
            players, factions, targetedNanos / 1_000_000.0, fullNanos / 1_000_000.0);
    }

    @Test
    @DisplayName("getStore - returns non-null store after init")
    void testGetStoreAfterInit() {
        manager.initialize(config, tempDir, logger);

        assertNotNull(manager.getStore());
    }

    @Test
    @DisplayName("getStore - throws before init")
    void testGetStoreBeforeInit() {
        assertThrows(IllegalStateException.class, () -> manager.getStore());
    }

    @Test
    @DisplayName("close - isInitialized returns false after close")
    void testCloseAfterInit() {
        manager.initialize(config, tempDir, logger);
        manager.close();

        assertFalse(manager.isInitialized());
    }

    @Test
    @DisplayName("close - safe to call when not initialized")
    void testCloseSafe() {
        // Should not throw
        manager.close();
    }

    @Test
    @DisplayName("detectH2DriverClass - returns org.h2.Driver in test context (unshaded)")
    void testDetectH2DriverClass() {
        final String driverClass = DatabaseManager.detectH2DriverClass();

        assertEquals("org.h2.Driver", driverClass);
    }

    @Test
    @DisplayName("detectMysqlDriverClass - returns mysql driver class in test context")
    void testDetectMysqlDriverClass() {
        final String driverClass = DatabaseManager.detectMysqlDriverClass();

        assertTrue(driverClass.contains("mysql"),
            "Expected mysql driver class but got: " + driverClass);
    }

    @Test
    @DisplayName("close - double close does not throw")
    void testDoubleClose() {
        manager.initialize(config, tempDir, logger);
        manager.close();
        manager.close();
    }

    // -------------------------------------------------------------------------
    // H2CompatJdbcStore - SQL rewrite unit tests
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("H2CompatJdbcStore.h2Upsert - rewrites ON DUPLICATE KEY UPDATE to MERGE INTO")
    void testH2UpsertRewrite() {
        final String input = "INSERT INTO `factions` (`id`, `name`, `motd`) VALUES (?, ?, ?)"
            + " ON DUPLICATE KEY UPDATE `name`=VALUES(`name`), `motd`=VALUES(`motd`)";
        final String expected = "MERGE INTO `factions` (`id`, `name`, `motd`) KEY(`id`) VALUES (?, ?, ?)";

        assertEquals(expected, H2CompatJdbcStore.h2Upsert(input));
    }

    @Test
    @DisplayName("H2CompatJdbcStore.h2Upsert - leaves unrelated SQL unchanged")
    void testH2UpsertNoOp() {
        final String select = "SELECT * FROM `factions` WHERE `id` = ?";
        assertEquals(select, H2CompatJdbcStore.h2Upsert(select));

        final String insert = "INSERT INTO `factions` (`id`) VALUES (?)";
        assertEquals(insert, H2CompatJdbcStore.h2Upsert(insert));
    }

    // -------------------------------------------------------------------------
    // H2 upsert integration - regression for JdbcSQLSyntaxErrorException
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("H2 upsert - save and update FactionModel without SQL syntax error")
    void testH2UpsertIntegration() throws Exception {
        try (TestDatabase db = TestDatabase.h2()) {
            final FactionModel faction = new FactionModel("test-upsert-id");
            faction.set("name", "TestFaction");
            faction.set("created_at", System.currentTimeMillis());

            // First save - INSERT path
            db.repositories().factions().save(faction);

            // Reload and verify the row exists
            final Optional<FactionModel> loaded = db.repositories().factions().find("test-upsert-id");
            assertTrue(loaded.isPresent(), "Faction should exist after first save");
            assertEquals("TestFaction", loaded.get().getAs("name", String.class));

            // Mutate and save again - ON DUPLICATE KEY / MERGE path
            faction.set("name", "RenamedFaction");
            db.repositories().factions().save(faction);

            final Optional<FactionModel> updated = db.repositories().factions().find("test-upsert-id");
            assertTrue(updated.isPresent(), "Faction should exist after second save");
            assertEquals("RenamedFaction", updated.get().getAs("name", String.class));
        }
    }
}
