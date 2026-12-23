package com.pvpindex.factions.engine;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.model.RankModel;
import com.pvpindex.factions.data.model.RaidState;
import com.pvpindex.factions.data.repository.AuditLogRepository;
import com.pvpindex.factions.data.repository.BoardRepository;
import com.pvpindex.factions.data.repository.FactionRepository;
import com.pvpindex.factions.data.repository.PlayerRepository;
import com.pvpindex.factions.data.repository.RankRepository;
import com.pvpindex.factions.data.repository.RaidStateRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("EngineChunkChange - overclaim validation")
class EngineChunkChangeOverclaimTest {

    private static final String ATTACKER_FACTION_ID = "attacker-faction";
    private static final String VICTIM_FACTION_ID = "victim-faction";

    @Mock private Repositories repos;
    @Mock private FactionsConfig config;
    @Mock private PlayerRepository players;
    @Mock private FactionRepository factions;
    @Mock private BoardRepository board;
    @Mock private RankRepository ranks;
    @Mock(mockMaker = org.mockito.MockMakers.INLINE) private RaidStateRepository raidStates;
    @Mock private AuditLogRepository audits;

    @Mock private Player player;
    @Mock private Chunk chunk;
    @Mock private World world;

    private EngineChunkChange engine;

    private final UUID playerUuid = UUID.randomUUID();

    @BeforeEach
    void setUp() throws StorageException {
        com.pvpindex.factions.UpgradeTestSupport.disable(config);
        when(repos.players()).thenReturn(players);
        when(repos.factions()).thenReturn(factions);
        when(repos.board()).thenReturn(board);
        when(repos.ranks()).thenReturn(ranks);
        when(repos.raidStates()).thenReturn(raidStates);
        when(repos.auditLogs()).thenReturn(audits);

        // Player belongs to the attacker faction
        final PlayerModel pm = new PlayerModel(playerUuid.toString());
        pm.setFactionId(ATTACKER_FACTION_ID);
        pm.setRankId("rank");
        final RankModel rank = new RankModel("rank");
        rank.setFactionId(ATTACKER_FACTION_ID);
        when(ranks.find("rank")).thenReturn(Optional.of(rank));
        when(player.getUniqueId()).thenReturn(playerUuid);
        when(players.find(playerUuid.toString())).thenReturn(Optional.of(pm));

        // Attacker faction (no relations JSON set → relationsJson is null → NEUTRAL by default)
        final FactionModel attackerFaction = new FactionModel(ATTACKER_FACTION_ID);
        attackerFaction.setName("Attackers");
        when(factions.find(ATTACKER_FACTION_ID)).thenReturn(Optional.of(attackerFaction));

        // Victim faction
        final FactionModel victimFaction = new FactionModel(VICTIM_FACTION_ID);
        victimFaction.setName("Victims");
        when(factions.find(VICTIM_FACTION_ID)).thenReturn(Optional.of(victimFaction));

        // The target chunk is owned by the victim faction
        when(chunk.getWorld()).thenReturn(world);
        when(world.getName()).thenReturn("world");
        when(chunk.getX()).thenReturn(0);
        when(chunk.getZ()).thenReturn(0);
        when(board.factionIdAt("world", 0, 0)).thenReturn(Optional.of(VICTIM_FACTION_ID));

        // Config defaults (power computation)
        when(config.getMaxLand()).thenReturn(100);
        when(config.getLandPerPower()).thenReturn(1.0);
        when(players.liveMetrics(ATTACKER_FACTION_ID, 0)).thenReturn(new PlayerRepository.FactionMetrics(1, 10, 10));
        when(players.liveMetrics(VICTIM_FACTION_ID, 0)).thenReturn(new PlayerRepository.FactionMetrics(3, 30, 30));

        engine = new EngineChunkChange(repos, config, Logger.getLogger("test"));
    }

    @Test
    @DisplayName("bulk claim and unclaim suppress individual rejection messages")
    void quietOperationsSuppressPlayerMessages() {
        when(config.isOverclaimingEnabled()).thenReturn(false);

        assertFalse(engine.claim(player, chunk, true));
        assertFalse(engine.unclaim(player, chunk, true));

        org.mockito.Mockito.verify(player, org.mockito.Mockito.never())
            .sendMessage(org.mockito.ArgumentMatchers.any(net.kyori.adventure.text.Component.class));
        org.mockito.Mockito.verify(player, org.mockito.Mockito.never())
            .sendMessage(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    @DisplayName("overclaim blocked - feature disabled in config")
    void testOverclaimBlockedWhenDisabled() throws StorageException {
        when(config.isOverclaimingEnabled()).thenReturn(false);

        assertFalse(engine.claim(player, chunk));
    }

    @Test
    @DisplayName("overclaim blocked - system zone (safezone) cannot be overclaimed")
    void testOverclaimBlockedSystemZone() throws StorageException {
        when(config.isOverclaimingEnabled()).thenReturn(true);
        when(board.factionIdAt("world", 0, 0)).thenReturn(Optional.of(FactionModel.SAFEZONE_ID));

        assertFalse(engine.claim(player, chunk));
    }

    @Test
    @DisplayName("overclaim blocked - chunk already owned by player's own faction")
    void testOverclaimBlockedOwnFaction() throws StorageException {
        when(config.isOverclaimingEnabled()).thenReturn(true);
        when(board.factionIdAt("world", 0, 0)).thenReturn(Optional.of(ATTACKER_FACTION_ID));

        assertFalse(engine.claim(player, chunk));
    }

    @Test
    @DisplayName("overclaim blocked - enemy relation required but victim relation is neutral")
    void testOverclaimBlockedEnemyRelationGuard() throws StorageException {
        when(config.isOverclaimingEnabled()).thenReturn(true);
        when(config.isOverclaimRequireEnemyRelation()).thenReturn(true);
        // Attacker faction has no relationsJson (null) → getRelation returns NEUTRAL → blocked

        assertFalse(engine.claim(player, chunk));
    }

    @Test
    @DisplayName("overclaim blocked - victim faction still has enough power")
    void testOverclaimBlockedVictimHasPower() throws StorageException {
        when(config.isOverclaimingEnabled()).thenReturn(true);
        when(config.isOverclaimRequireEnemyRelation()).thenReturn(false);

        // Victim: 3 members × 10 power → maxLand = min(100, 30/1.0) = 30; current = 30 (at capacity)
        final PlayerModel m1 = new PlayerModel(UUID.randomUUID().toString());
        m1.setPower(10.0);
        final PlayerModel m2 = new PlayerModel(UUID.randomUUID().toString());
        m2.setPower(10.0);
        final PlayerModel m3 = new PlayerModel(UUID.randomUUID().toString());
        m3.setPower(10.0);
        when(players.findIdsByFactionId(VICTIM_FACTION_ID)).thenReturn(List.of(m1.getId(), m2.getId(), m3.getId()));
        when(board.countByFactionId(VICTIM_FACTION_ID)).thenReturn(30);

        assertFalse(engine.claim(player, chunk));
        org.mockito.Mockito.verify(players).liveMetrics(VICTIM_FACTION_ID, 0);
    }

    @Test
    void recoveryBlocksAnOtherwiseValidOverclaim() throws Exception {
        when(config.isOverclaimingEnabled()).thenReturn(true);
        when(config.getRaidRecoverySeconds()).thenReturn(60);
        when(board.countByFactionId(VICTIM_FACTION_ID)).thenReturn(31);
        final RaidState state = new RaidState(VICTIM_FACTION_ID);
        state.setRecoveryUntil(System.currentTimeMillis() + 60_000);
        when(raidStates.state(VICTIM_FACTION_ID)).thenReturn(Optional.of(state));

        assertFalse(engine.claim(player, chunk, true));
        org.mockito.Mockito.verify(board, org.mockito.Mockito.never())
            .claimChunk("world", 0, 0, ATTACKER_FACTION_ID);
    }

    @Test
    void overclaimRecordsBothParticipants() throws Exception {
        when(config.isOverclaimingEnabled()).thenReturn(true);
        when(board.countByFactionId(VICTIM_FACTION_ID)).thenReturn(31);
        try (var bukkit = org.mockito.Mockito.mockStatic(Bukkit.class,
                org.mockito.Mockito.withSettings().mockMaker(org.mockito.MockMakers.INLINE))) {
            bukkit.when(Bukkit::getPluginManager).thenReturn(org.mockito.Mockito.mock(PluginManager.class));
            assertTrue(engine.claim(player, chunk, true));
        }
        org.mockito.Mockito.verify(board).claimChunk("world", 0, 0, ATTACKER_FACTION_ID);
        org.mockito.Mockito.verify(audits, org.mockito.Mockito.times(2)).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void shieldBlocksOverclaimUntilRecentRaidBypassesIt() throws Exception {
        when(config.isOverclaimingEnabled()).thenReturn(true);
        when(config.isWarShieldEnabled()).thenReturn(true);
        when(config.isShieldActivationBlockedDuringRaid()).thenReturn(true);
        when(config.getActiveRaidWindowSeconds()).thenReturn(60);
        when(board.countByFactionId(VICTIM_FACTION_ID)).thenReturn(31);
        final FactionModel victim = factions.find(VICTIM_FACTION_ID).orElseThrow();
        victim.setShieldStartHour(0);
        victim.setShieldDurationHours(24);

        assertFalse(engine.claim(player, chunk, true));
        final RaidState state = new RaidState(VICTIM_FACTION_ID);
        state.setLastHostileAt(System.currentTimeMillis());
        when(raidStates.state(VICTIM_FACTION_ID)).thenReturn(Optional.of(state));
        try (var bukkit = org.mockito.Mockito.mockStatic(Bukkit.class,
                org.mockito.Mockito.withSettings().mockMaker(org.mockito.MockMakers.INLINE))) {
            bukkit.when(Bukkit::getPluginManager).thenReturn(org.mockito.Mockito.mock(PluginManager.class));
            assertTrue(engine.claim(player, chunk, true));
        }
        org.mockito.Mockito.verify(board).claimChunk("world", 0, 0, ATTACKER_FACTION_ID);
    }
}
