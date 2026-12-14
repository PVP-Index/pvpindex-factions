package com.pvpindex.factions.engine;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.BoardEntry;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.repository.BoardRepository;
import com.pvpindex.factions.data.repository.FactionRepository;
import com.pvpindex.factions.data.repository.PlayerRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerMoveEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("EnginePlayerMove")
class EnginePlayerMoveTest {

    /**
     * The module default is the subclass mock maker, which cannot stub final methods (Bukkit events)
     * or mock statics. Opt in to the inline maker for those mocks only.
     */
    private static org.mockito.MockSettings inline() {
        return org.mockito.Mockito.withSettings().mockMaker(org.mockito.MockMakers.INLINE);
    }

    private static final String FACTION_ID = "faction-1";

    @Mock private Repositories repos;
    @Mock private FactionsConfig config;
    @Mock private PlayerRepository players;
    @Mock private FactionRepository factions;
    @Mock private BoardRepository board;
    @Mock private Player player;
    @Mock private World world;
    @Mock private World otherWorld;
    @Mock private Chunk fromChunk;
    @Mock private Chunk toChunk;
    @Mock private Location from;
    @Mock private Location to;
    private PlayerMoveEvent event;

    private final UUID playerUuid = UUID.randomUUID();
    private PlayerModel playerModel;
    private FactionModel faction;
    private EnginePlayerMove engine;

    @BeforeEach
    void setUp() throws StorageException {
        when(repos.players()).thenReturn(players);
        when(repos.factions()).thenReturn(factions);
        when(repos.board()).thenReturn(board);
        when(config.isSafeZoneEnabled()).thenReturn(true);
        when(config.isWarZoneEnabled()).thenReturn(true);

        when(player.getUniqueId()).thenReturn(playerUuid);
        playerModel = new PlayerModel(playerUuid.toString());
        when(players.find(playerUuid.toString())).thenReturn(Optional.of(playerModel));

        event = org.mockito.Mockito.mock(PlayerMoveEvent.class, inline());
        when(event.getPlayer()).thenReturn(player);
        when(event.getFrom()).thenReturn(from);
        when(event.getTo()).thenReturn(to);
        when(from.getChunk()).thenReturn(fromChunk);
        when(to.getChunk()).thenReturn(toChunk);
        when(fromChunk.getWorld()).thenReturn(world);
        when(toChunk.getWorld()).thenReturn(world);
        when(world.getName()).thenReturn("world");
        when(otherWorld.getName()).thenReturn("nether");
        when(fromChunk.getX()).thenReturn(0);
        when(fromChunk.getZ()).thenReturn(0);
        when(toChunk.getX()).thenReturn(1);
        when(toChunk.getZ()).thenReturn(0);

        when(board.findByChunk(anyString(), anyInt(), anyInt())).thenReturn(Optional.empty());

        faction = new FactionModel(FACTION_ID);
        faction.setName("Gyvex");
        faction.setPowerBoost(2.0);
        when(factions.find(FACTION_ID)).thenReturn(Optional.of(faction));

        engine = new EnginePlayerMove(repos, config, Logger.getLogger("test"));
    }

    private void claimTo(final String factionId) throws StorageException {
        final BoardEntry entry = new BoardEntry(BoardEntry.buildId("world", 1, 0));
        entry.setFactionId(factionId);
        when(board.findByChunk("world", 1, 0)).thenReturn(Optional.of(entry));
    }

    private void claimFrom(final String factionId) throws StorageException {
        final BoardEntry entry = new BoardEntry(BoardEntry.buildId("world", 0, 0));
        entry.setFactionId(factionId);
        when(board.findByChunk("world", 0, 0)).thenReturn(Optional.of(entry));
    }

    private String sentText() {
        final ArgumentCaptor<Component> captor = ArgumentCaptor.forClass(Component.class);
        verify(player).sendMessage(captor.capture());
        return PlainTextComponentSerializer.plainText().serialize(captor.getValue());
    }

    @Test
    @DisplayName("moving inside the same chunk sends nothing and does no lookups")
    void sameChunkIgnored() throws StorageException {
        when(to.getChunk()).thenReturn(fromChunk);

        engine.onMove(event);

        verify(player, never()).sendMessage(any(Component.class));
        verify(players, never()).find(anyString());
    }

    @Test
    @DisplayName("crossing between worlds is ignored")
    void differentWorldIgnored() {
        when(toChunk.getWorld()).thenReturn(otherWorld);

        engine.onMove(event);

        verify(player, never()).sendMessage(any(Component.class));
    }

    @Test
    @DisplayName("players with territory titles disabled get no message")
    void titlesDisabled() throws StorageException {
        playerModel.setTerritoryTitles(false);
        claimTo(FactionModel.SAFEZONE_ID);

        engine.onMove(event);

        verify(player, never()).sendMessage(any(Component.class));
    }

    @Test
    @DisplayName("entering the safezone announces it")
    void enterSafezone() throws StorageException {
        claimTo(FactionModel.SAFEZONE_ID);

        engine.onMove(event);

        assertTrue(sentText().contains("Safezone"));
    }

    @Test
    @DisplayName("entering the warzone announces it")
    void enterWarzone() throws StorageException {
        claimTo(FactionModel.WARZONE_ID);

        engine.onMove(event);

        assertTrue(sentText().contains("Warzone"));
    }

    @Test
    @DisplayName("leaving a claim into wilderness announces Wilderness")
    void enterWilderness() throws StorageException {
        claimFrom(FACTION_ID);

        engine.onMove(event);

        assertTrue(sentText().contains("Wilderness"));
    }

    @Test
    @DisplayName("disabled safezone is treated as wilderness")
    void disabledSafezoneIsWilderness() throws StorageException {
        when(config.isSafeZoneEnabled()).thenReturn(false);
        claimFrom(FactionModel.SAFEZONE_ID);
        claimTo(FactionModel.WARZONE_ID);
        when(config.isWarZoneEnabled()).thenReturn(false);

        // Both sides resolve to wilderness, so there is no transition to announce.
        engine.onMove(event);

        verify(player, never()).sendMessage(any(Component.class));
    }

    @Test
    @DisplayName("moving between two chunks of the same territory is silent")
    void sameTerritoryAcrossChunks() throws StorageException {
        claimFrom(FACTION_ID);
        claimTo(FACTION_ID);

        engine.onMove(event);

        verify(player, never()).sendMessage(any(Component.class));
    }

    @Test
    @DisplayName("entering a faction claim shows the faction name")
    void enterClaimedTerritory() throws StorageException {
        claimTo(FACTION_ID);
        when(players.findByFactionId(FACTION_ID)).thenReturn(List.of());
        when(board.countByFactionId(FACTION_ID)).thenReturn(3);

        engine.onMove(event);

        assertTrue(sentText().contains("Gyvex"));
    }

    @Test
    @DisplayName("claimed territory with a missing faction record is announced as wilderness")
    void orphanedClaimIsWilderness() throws StorageException {
        claimTo("ghost");
        when(factions.find("ghost")).thenReturn(Optional.empty());
        claimFrom(FACTION_ID);
        // from = faction, to = orphan -> wilderness transition message
        engine.onMove(event);

        assertTrue(sentText().contains("Wilderness"));
    }

    @Test
    @DisplayName("faction claim with a known owner resolves the leader name through Bukkit")
    void claimedTerritoryLeaderLookup() throws StorageException {
        final UUID ownerUuid = UUID.randomUUID();
        faction.setOwnerId(ownerUuid.toString());
        claimTo(FACTION_ID);
        final PlayerModel member = new PlayerModel(UUID.randomUUID().toString());
        member.setPower(4.0);
        when(players.findByFactionId(FACTION_ID)).thenReturn(List.of(member));
        when(board.countByFactionId(FACTION_ID)).thenReturn(1);
        final OfflinePlayer owner = org.mockito.Mockito.mock(OfflinePlayer.class);
        when(owner.getName()).thenReturn("Steve");

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class, inline())) {
            bukkit.when(() -> Bukkit.getOfflinePlayer(ownerUuid)).thenReturn(owner);

            engine.onMove(event);
        }

        assertTrue(sentText().contains("Gyvex"));
    }

    @Test
    @DisplayName("storage failures are swallowed (logged) and nothing is sent")
    void storageFailureSwallowed() throws StorageException {
        when(players.find(anyString())).thenThrow(new StorageException("boom"));

        engine.onMove(event);

        verify(player, never()).sendMessage(any(Component.class));
    }
}
