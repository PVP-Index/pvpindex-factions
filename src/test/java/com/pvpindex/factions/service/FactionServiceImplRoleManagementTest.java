package com.pvpindex.factions.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.config.DatabaseConfig;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.DatabaseManager;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import java.io.File;
import java.lang.reflect.Field;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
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
@DisplayName("FactionServiceImpl role management")
class FactionServiceImplRoleManagementTest {

    @TempDir
    File tempDir;

    @Mock private FileConfiguration fileCfg;
    @Mock private Plugin plugin;
    @Mock private FactionsConfig config;
    @Mock private Server server;
    @Mock private PluginManager pluginManager;
    @Mock private OfflinePlayer offlinePlayer;

    private DatabaseManager dbManager;
    private Repositories repos;
    private FactionServiceImpl service;
    private UUID ownerId;
    private UUID memberId;

    @BeforeEach
    void setUp() throws Exception {
        com.pvpindex.factions.UpgradeTestSupport.disable(config);
        lenient().when(fileCfg.getString("type", "h2")).thenReturn("h2");
        lenient().when(fileCfg.getString("h2.file", "data/factions")).thenReturn("factions");
        dbManager = new DatabaseManager();
        dbManager.initialize(new DatabaseConfig(fileCfg), tempDir, Logger.getLogger("test"));
        repos = new Repositories(dbManager.getStore());
        setBukkitServer(server);
        lenient().when(server.getPluginManager()).thenReturn(pluginManager);
        lenient().when(server.getOfflinePlayer(org.mockito.ArgumentMatchers.any(UUID.class))).thenReturn(offlinePlayer);
        lenient().when(offlinePlayer.getName()).thenReturn("TestPlayer");
        lenient().when(config.isCustomRolesEnabled()).thenReturn(true);
        lenient().when(config.isRoleFactionOverridesEnabled()).thenReturn(true);
        lenient().when(config.getMinCustomRolePriority()).thenReturn(11);
        lenient().when(config.getMaxCustomRolePriority()).thenReturn(99);
        lenient().when(config.getMaxCustomRolesPerFaction()).thenReturn(0);
        lenient().when(config.isRolePrefixesEnabled()).thenReturn(true);
        lenient().when(config.getMaxRolePrefixLength()).thenReturn(32);
        service = new FactionServiceImpl(plugin, repos, config, Logger.getLogger("test"));

        ownerId = UUID.randomUUID();
        memberId = UUID.randomUUID();
        final Optional<FactionModel> created = service.createFaction("Roles", ownerId);
        assertTrue(created.isPresent());
        assertTrue(service.joinFaction(created.get().getId(), memberId));
    }

    @AfterEach
    void tearDown() throws Exception {
        setBukkitServer(null);
        if (dbManager != null && dbManager.isInitialized()) {
            dbManager.close();
        }
    }

    @Test
    @DisplayName("raid freeze blocks roster changes until the deadline expires")
    void raidFreezeLocksRoster() throws Exception {
        final String factionId = service.getFactionByPlayer(ownerId).orElseThrow().getId();
        when(config.isRaidAntiAbuseEnabled()).thenReturn(true);
        when(config.isRaidRosterLockEnabled()).thenReturn(true);
        when(config.getFactionFreezeSeconds()).thenReturn(60);
        RaidRules.onDeath(repos, config, factionId, System.currentTimeMillis());
        final UUID newcomer = UUID.randomUUID();

        assertFalse(service.joinFaction(factionId, newcomer));
        assertFalse(service.removeMember(factionId, memberId));
        assertFalse(service.kickMember(ownerId, memberId));
        assertFalse(service.mergeFaction(factionId, "another-faction", ownerId));
        assertEquals(factionId, repos.players().find(memberId.toString()).orElseThrow().getFactionId());

        final var state = repos.raidStates().state(factionId).orElseThrow();
        state.setFreezeUntil(1);
        repos.raidStates().save(state);
        assertTrue(service.removeMember(factionId, memberId));
        assertTrue(service.joinFaction(factionId, newcomer));
    }

    @Test
    @DisplayName("a blocked invite remains available until the roster unlocks")
    void inviteSurvivesRaidFreeze() throws Exception {
        final String factionId = service.getFactionByPlayer(ownerId).orElseThrow().getId();
        final UUID invitee = UUID.randomUUID();
        final InviteServiceImpl invites = new InviteServiceImpl(service, repos, config, Logger.getLogger("test"));
        assertTrue(invites.sendInvite(factionId, ownerId, invitee));
        when(config.isRaidAntiAbuseEnabled()).thenReturn(true);
        when(config.isRaidRosterLockEnabled()).thenReturn(true);
        when(config.getFactionFreezeSeconds()).thenReturn(60);
        RaidRules.onDeath(repos, config, factionId, System.currentTimeMillis());

        assertTrue(invites.acceptInvite(factionId, invitee).isEmpty());
        assertTrue(repos.invitations().findByFactionAndInvitee(factionId, invitee.toString()).isPresent());
        final var state = repos.raidStates().state(factionId).orElseThrow();
        state.setFreezeUntil(1);
        repos.raidStates().save(state);
        assertTrue(invites.acceptInvite(factionId, invitee).isPresent());
        assertTrue(repos.invitations().findByFactionAndInvitee(factionId, invitee.toString()).isEmpty());
    }

    @Test
    @DisplayName("create+assign+delete role happy path with in-use guard")
    void createAssignDeleteRoleLifecycle() throws Exception {
        assertEquals(CreateRoleResult.SUCCESS, service.createRole(ownerId, "Scout", 30, "<gray>[S]</gray>"));
        assertTrue(service.assignRole(ownerId, memberId, "Scout"));

        final PlayerModel member = repos.players().find(memberId.toString()).orElseThrow();
        final String scoutRankId = member.getRankId();
        assertTrue(scoutRankId != null && !scoutRankId.isBlank());

        assertFalse(service.deleteRole(ownerId, "Scout"));

        final String factionId = service.getFactionByPlayer(ownerId).orElseThrow().getId();
        final String memberRankId = repos.ranks().findDefaultRank(factionId).orElseThrow().getId();
        member.setRankId(memberRankId);
        repos.players().save(member);
        assertTrue(service.deleteRole(ownerId, "Scout"));
    }

    @Test
    @DisplayName("kicking a member announces that they left")
    void kickFiresLeaveEvent() {
        assertTrue(service.kickMember(ownerId, memberId));

        org.mockito.Mockito.verify(pluginManager).callEvent(org.mockito.ArgumentMatchers.argThat(
            event -> event instanceof com.pvpindex.factions.event.FactionLeaveEvent leave
                && leave.getPlayerUUID().equals(memberId)));
    }

    @Test
    @DisplayName("creating a faction keeps the founder's power unless configured otherwise")
    void creationKeepsPower() throws Exception {
        for (final boolean reset : new boolean[] {false, true}) {
            when(config.isPowerResetOnFactionCreate()).thenReturn(reset);
            final UUID founder = UUID.randomUUID();
            final PlayerModel model = repos.players().findOrCreate(founder.toString());
            model.setPower(7.0);
            model.setPowerBoost(3.0);
            repos.players().save(model);

            assertTrue(service.createFaction("Founded" + reset, founder).isPresent());

            final PlayerModel after = repos.players().find(founder.toString()).orElseThrow();
            assertEquals(reset ? 0.0 : 7.0, after.getPower());
            assertEquals(reset ? 0.0 : 3.0, after.getPowerBoost());
        }
    }

    @Test
    @DisplayName("protected core roles cannot be renamed")
    void protectedRoleRenameBlocked() {
        assertFalse(service.renameRole(ownerId, "Owner", "Boss"));
    }

    @Test
    @DisplayName("priority bounds enforced for custom roles")
    void priorityBoundsEnforced() {
        assertEquals(CreateRoleResult.PRIORITY_OUT_OF_RANGE, service.createRole(ownerId, "TooLow", 10, null));
        assertEquals(CreateRoleResult.PRIORITY_OUT_OF_RANGE, service.createRole(ownerId, "TooHigh", 100, null));
        assertEquals(CreateRoleResult.SUCCESS, service.createRole(ownerId, "Valid", 60, null));
        assertEquals(4, service.listRoles(ownerId).size());
    }

    private static void setBukkitServer(final Server newServer) throws Exception {
        final Field field = Bukkit.class.getDeclaredField("server");
        field.setAccessible(true);
        field.set(null, newServer);
    }
}
