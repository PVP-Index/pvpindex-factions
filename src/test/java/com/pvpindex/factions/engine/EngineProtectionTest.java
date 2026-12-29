package com.pvpindex.factions.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.FactionFlag;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.model.RankModel;
import com.pvpindex.factions.data.repository.RankRepository;
import com.pvpindex.factions.data.repository.BoardRepository;
import com.pvpindex.factions.data.repository.FactionRepository;
import com.pvpindex.factions.data.repository.PlayerRepository;
import com.pvpindex.factions.integration.worldguard.TerritoryGuard;
import com.pvpindex.factions.service.FlagService;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("EngineProtection")
class EngineProtectionTest {

    /**
     * The module default is the subclass mock maker, which cannot stub final methods (Bukkit events)
     * or mock statics. Opt in to the inline maker for those mocks only.
     */
    private static org.mockito.MockSettings inline() {
        return org.mockito.Mockito.withSettings().mockMaker(org.mockito.MockMakers.INLINE);
    }

    private static final Logger LOGGER = Logger.getLogger("test");
    private static final String MY_FACTION = "my-faction";
    private static final String OTHER_FACTION = "other-faction";
    private static final String WORLD = "world";

    @Mock private Repositories repos;
    @Mock private FactionsConfig config;
    @Mock private FlagService flagService;
    @Mock private PlayerRepository players;
    @Mock private FactionRepository factions;
    @Mock private BoardRepository board;
    @Mock private RankRepository ranks;

    @Mock private Player player;
    @Mock private Block block;
    @Mock private Chunk chunk;
    @Mock private World world;

    private final UUID playerUuid = UUID.randomUUID();
    private PlayerModel playerModel;
    private FactionModel myFaction;
    private FactionModel otherFaction;
    private EngineProtection engine;

    @BeforeEach
    void setUp() throws StorageException {
        when(repos.players()).thenReturn(players);
        when(repos.factions()).thenReturn(factions);
        when(repos.board()).thenReturn(board);
        when(config.isSafeZoneEnabled()).thenReturn(true);
        when(config.isWarZoneEnabled()).thenReturn(true);
        // Mirror the shipped defaults.
        when(config.isAllyBuildEnabled()).thenReturn(true);
        when(config.isContainerProtectionEnabled()).thenReturn(true);
        when(config.isSystemZoneContainerProtectionEnabled()).thenReturn(true);
        when(config.isDecorationProtectionEnabled()).thenReturn(true);

        when(player.getUniqueId()).thenReturn(playerUuid);
        when(block.getChunk()).thenReturn(chunk);
        when(block.getX()).thenReturn(48);
        when(block.getZ()).thenReturn(64);
        when(block.getWorld()).thenReturn(world);
        when(chunk.getWorld()).thenReturn(world);
        when(chunk.getX()).thenReturn(3);
        when(chunk.getZ()).thenReturn(4);
        when(world.getName()).thenReturn(WORLD);

        playerModel = new PlayerModel(playerUuid.toString());
        playerModel.setFactionId(MY_FACTION);
        playerModel.setRankId("rank");
        final RankModel rank = new RankModel("rank");
        rank.setFactionId(MY_FACTION);
        when(repos.ranks()).thenReturn(ranks);
        when(ranks.find("rank")).thenReturn(Optional.of(rank));
        when(players.find(playerUuid.toString())).thenReturn(Optional.of(playerModel));

        myFaction = new FactionModel(MY_FACTION);
        otherFaction = new FactionModel(OTHER_FACTION);
        when(factions.find(MY_FACTION)).thenReturn(Optional.of(myFaction));
        when(factions.find(OTHER_FACTION)).thenReturn(Optional.of(otherFaction));

        when(board.factionIdAt(anyString(), anyInt(), anyInt())).thenReturn(Optional.empty());

        engine = new EngineProtection(repos, config, flagService, null, LOGGER);
    }

    @Test
    void buildPermissionCanBeDisabled() throws StorageException {
        final RankModel rank = new RankModel("rank");
        rank.setFactionId(MY_FACTION);
        rank.setPermissions(2);
        when(ranks.find("rank")).thenReturn(Optional.of(rank));
        claim(MY_FACTION);
        assertFalse(breakAllowed());
    }

    private void claim(final String factionId) throws StorageException {
        when(board.factionIdAt(WORLD, 3, 4)).thenReturn(Optional.of(factionId));
    }

    private BlockBreakEvent breakEvent() {
        final BlockBreakEvent event = org.mockito.Mockito.mock(BlockBreakEvent.class, inline());
        when(event.getPlayer()).thenReturn(player);
        when(event.getBlock()).thenReturn(block);
        return event;
    }

    private BlockPlaceEvent placeEvent() {
        final BlockPlaceEvent event = org.mockito.Mockito.mock(BlockPlaceEvent.class, inline());
        when(event.getPlayer()).thenReturn(player);
        when(event.getBlock()).thenReturn(block);
        return event;
    }

    private boolean breakAllowed() {
        final BlockBreakEvent event = breakEvent();
        engine.onBlockBreak(event);
        try {
            verify(event, never()).setCancelled(true);
            return true;
        } catch (AssertionError denied) {
            return false;
        }
    }

    private void relate(final String relationsJson) {
        myFaction.setRelationsJson(relationsJson);
    }

    /** Both factions declare each other allies. */
    private void ally() {
        relate("{\"" + OTHER_FACTION + "\":\"ALLY\"}");
        otherFaction.setRelationsJson("{\"" + MY_FACTION + "\":\"ALLY\"}");
    }

    private void placeChest() {
        when(block.getState()).thenReturn(org.mockito.Mockito.mock(org.bukkit.block.Container.class));
    }

    private boolean openAllowed() {
        final var event = org.mockito.Mockito.mock(org.bukkit.event.player.PlayerInteractEvent.class, inline());
        when(event.getAction()).thenReturn(org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK);
        when(event.getClickedBlock()).thenReturn(block);
        when(event.getPlayer()).thenReturn(player);
        engine.onContainerAccess(event);
        return org.mockito.Mockito.mockingDetails(event).getInvocations().stream()
            .noneMatch(i -> i.getMethod().getName().equals("setCancelled"));
    }

    @Nested
    @DisplayName("containers and alliances")
    class Containers {

        @Test
        void oneSidedAllyGrantsNothing() throws StorageException {
            claim(OTHER_FACTION);
            relate("{\"" + OTHER_FACTION + "\":\"ALLY\"}");
            placeChest();
            assertFalse(breakAllowed());
            assertFalse(openAllowed());
        }

        @Test
        void outsidersCannotOpenClaimedContainers() throws StorageException {
            claim(OTHER_FACTION);
            placeChest();
            assertFalse(openAllowed());
            playerModel.setFactionId(null);
            assertFalse(openAllowed());
        }

        @Test
        void wildernessAndOwnContainersOpen() throws StorageException {
            placeChest();
            assertTrue(openAllowed());
            claim(MY_FACTION);
            assertTrue(openAllowed());
        }

        @Test
        void alliesMayBuildButNotUseContainersByDefault() throws StorageException {
            claim(OTHER_FACTION);
            ally();
            assertTrue(breakAllowed());
            placeChest();
            assertFalse(openAllowed());
            assertFalse(breakAllowed());
        }

        @Test
        void alliesUseContainersWhenEnabled() throws StorageException {
            when(config.isAllyContainerAccessEnabled()).thenReturn(true);
            claim(OTHER_FACTION);
            ally();
            placeChest();
            assertTrue(openAllowed());
            assertTrue(breakAllowed());
        }

        @Test
        void allyBuildingCanBeDisabled() throws StorageException {
            when(config.isAllyBuildEnabled()).thenReturn(false);
            claim(OTHER_FACTION);
            ally();
            assertFalse(breakAllowed());
        }

        @Test
        void outsiderProtectionCanBeDisabled() throws StorageException {
            when(config.isContainerProtectionEnabled()).thenReturn(false);
            claim(OTHER_FACTION);
            placeChest();
            assertTrue(openAllowed());
            assertFalse(breakAllowed());
        }

        @Test
        void systemZoneContainersAreClosedUnlessConfigured() throws StorageException {
            claim(FactionModel.SAFEZONE_ID);
            placeChest();
            assertFalse(openAllowed());
            when(config.isSystemZoneContainerProtectionEnabled()).thenReturn(false);
            assertTrue(openAllowed());
        }

        @Test
        void outsidersCannotUseBucketsInClaims() throws StorageException {
            claim(OTHER_FACTION);
            final var event = org.mockito.Mockito.mock(
                org.bukkit.event.player.PlayerBucketEmptyEvent.class, inline());
            when(event.getPlayer()).thenReturn(player);
            when(event.getBlock()).thenReturn(block);
            engine.onBucketEmpty(event);
            verify(event).setCancelled(true);
        }

        @Test
        void outsidersCannotStripArmorStands() throws StorageException {
            claim(OTHER_FACTION);
            final var stand = org.mockito.Mockito.mock(org.bukkit.entity.ArmorStand.class);
            final var location = org.mockito.Mockito.mock(Location.class);
            when(location.getBlock()).thenReturn(block);
            when(stand.getLocation()).thenReturn(location);
            final var event = org.mockito.Mockito.mock(
                org.bukkit.event.player.PlayerArmorStandManipulateEvent.class, inline());
            when(event.getPlayer()).thenReturn(player);
            when(event.getRightClicked()).thenReturn(stand);
            engine.onArmorStandManipulate(event);
            verify(event).setCancelled(true);
        }

        @Test
        void outsidersCannotUseStorageMinecarts() throws StorageException {
            claim(OTHER_FACTION);
            final var cart = org.mockito.Mockito.mock(org.bukkit.entity.minecart.StorageMinecart.class);
            final var location = org.mockito.Mockito.mock(Location.class);
            when(location.getChunk()).thenReturn(chunk);
            when(cart.getLocation()).thenReturn(location);
            final var event = org.mockito.Mockito.mock(
                org.bukkit.event.player.PlayerInteractEntityEvent.class, inline());
            when(event.getPlayer()).thenReturn(player);
            when(event.getRightClicked()).thenReturn(cart);
            engine.onStorageEntityAccess(event);
            verify(event).setCancelled(true);
        }
    }

    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("block break / place by relation")
    class BlockModification {

        @Test
        @DisplayName("wilderness is open to everyone, even factionless players")
        void wildernessAllowed() {
            assertTrue(breakAllowed());
        }

        @Test
        void wildernessDoesNotLookUpPlayer() throws StorageException {
            assertTrue(breakAllowed());
            verify(players, never()).find(anyString());
        }

        @Test
        @DisplayName("own territory is allowed")
        void ownTerritoryAllowed() throws StorageException {
            claim(MY_FACTION);
            assertTrue(breakAllowed());
        }

        @Test
        @DisplayName("ally territory is allowed")
        void allyTerritoryAllowed() throws StorageException {
            claim(OTHER_FACTION);
            ally();
            assertTrue(breakAllowed());
        }

        @Test
        @DisplayName("enemy territory is denied and the player is told")
        void enemyTerritoryDenied() throws StorageException {
            claim(OTHER_FACTION);
            relate("{\"" + OTHER_FACTION + "\":\"ENEMY\"}");
            final BlockBreakEvent event = breakEvent();
            engine.onBlockBreak(event);
            verify(event).setCancelled(true);
            verify(player).sendMessage(any(Component.class));
        }

        @Test
        @DisplayName("neutral (no relation entry) territory is denied")
        void neutralTerritoryDenied() throws StorageException {
            claim(OTHER_FACTION);
            assertFalse(breakAllowed());
        }

        @Test
        @DisplayName("truce territory is denied (only ALLY may build)")
        void truceTerritoryDenied() throws StorageException {
            claim(OTHER_FACTION);
            relate("{\"" + OTHER_FACTION + "\":\"TRUCE\"}");
            assertFalse(breakAllowed());
        }

        @Test
        @DisplayName("garbage relation value falls back to neutral (denied)")
        void invalidRelationDenied() throws StorageException {
            claim(OTHER_FACTION);
            relate("{\"" + OTHER_FACTION + "\":\"BOGUS\"}");
            assertFalse(breakAllowed());
        }

        @Test
        @DisplayName("safezone is denied even for faction members")
        void safezoneDenied() throws StorageException {
            claim(FactionModel.SAFEZONE_ID);
            assertFalse(breakAllowed());
        }

        @Test
        @DisplayName("warzone is denied even for faction members")
        void warzoneDenied() throws StorageException {
            claim(FactionModel.WARZONE_ID);
            assertFalse(breakAllowed());
        }

        @Test
        @DisplayName("factionless player cannot build in any claimed land")
        void factionlessDenied() throws StorageException {
            playerModel.setFactionId(null);
            claim(OTHER_FACTION);
            assertFalse(breakAllowed());
        }

        @Test
        @DisplayName("unknown player record is denied in claimed land")
        void unknownPlayerDenied() throws StorageException {
            when(players.find(playerUuid.toString())).thenReturn(Optional.empty());
            claim(MY_FACTION);
            assertFalse(breakAllowed());
        }

        @Test
        @DisplayName("claim owned by a deleted faction is denied")
        void missingOwnerFactionDenied() throws StorageException {
            claim("ghost");
            when(factions.find("ghost")).thenReturn(Optional.empty());
            assertFalse(breakAllowed());
        }

        @Test
        @DisplayName("factions.bypass allows building in enemy land")
        void bypassPermission() throws StorageException {
            claim(OTHER_FACTION);
            when(player.hasPermission("factions.bypass")).thenReturn(true);
            assertTrue(breakAllowed());
        }

        @Test
        @DisplayName("factions.bypass allows building in the safezone")
        void bypassPermissionSafezone() throws StorageException {
            claim(FactionModel.SAFEZONE_ID);
            when(player.hasPermission("factions.bypass")).thenReturn(true);
            assertTrue(breakAllowed());
        }

        @Test
        @DisplayName("admin override mode allows building in enemy land")
        void overrideMode() throws StorageException {
            claim(OTHER_FACTION);
            playerModel.setOverriding(true);
            assertTrue(breakAllowed());
        }

        @Test
        @DisplayName("disabled safezone no longer blocks non-members by itself")
        void safezoneDisabledFallsThroughToMembership() throws StorageException {
            when(config.isSafeZoneEnabled()).thenReturn(false);
            claim(FactionModel.SAFEZONE_ID);
            // Falls through to the faction check: the zone faction has no record -> denied.
            when(factions.find(FactionModel.SAFEZONE_ID)).thenReturn(Optional.empty());
            assertFalse(breakAllowed());
        }

        @Test
        @DisplayName("storage failure fails safe (denied)")
        void storageFailureDenied() throws StorageException {
            when(board.factionIdAt(anyString(), anyInt(), anyInt()))
                .thenThrow(new StorageException("boom"));
            assertFalse(breakAllowed());
        }

        @Test
        @DisplayName("placing a block is denied in enemy land with the place message")
        void placeDeniedInEnemyLand() throws StorageException {
            claim(OTHER_FACTION);
            final BlockPlaceEvent event = placeEvent();
            engine.onBlockPlace(event);
            verify(event).setCancelled(true);
            verify(player).sendMessage(any(Component.class));
        }

        @Test
        @DisplayName("placing a block is allowed in own land")
        void placeAllowedInOwnLand() throws StorageException {
            claim(MY_FACTION);
            final BlockPlaceEvent event = placeEvent();
            engine.onBlockPlace(event);
            verify(event, never()).setCancelled(true);
        }
    }

    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("PvP")
    class Pvp {

        @Mock private Player victim;
        @Mock private Location victimLocation;
        private final UUID victimUuid = UUID.randomUUID();
        private PlayerModel victimModel;

        @BeforeEach
        void setUpVictim() throws StorageException {
            when(victim.getUniqueId()).thenReturn(victimUuid);
            when(victim.getLocation()).thenReturn(victimLocation);
            when(victimLocation.getChunk()).thenReturn(chunk);
            victimModel = new PlayerModel(victimUuid.toString());
            victimModel.setFactionId(OTHER_FACTION);
            when(players.find(victimUuid.toString())).thenReturn(Optional.of(victimModel));
            when(flagService.getFlag(any(FactionModel.class), any(FactionFlag.class))).thenReturn(true);
        }

        private EntityDamageByEntityEvent hit() {
            final EntityDamageByEntityEvent event = org.mockito.Mockito.mock(EntityDamageByEntityEvent.class, inline());
            when(event.getDamager()).thenReturn(player);
            when(event.getEntity()).thenReturn(victim);
            return event;
        }

        @Test
        @DisplayName("wilderness PvP follows server rules")
        void wildernessAllowed() {
            final EntityDamageByEntityEvent event = hit();
            engine.onPvp(event);
            verify(event, never()).setCancelled(true);
        }

        @Test
        @DisplayName("non-player damage is ignored")
        void nonPlayerIgnored() {
            final EntityDamageByEntityEvent event = org.mockito.Mockito.mock(EntityDamageByEntityEvent.class, inline());
            when(event.getDamager()).thenReturn(org.mockito.Mockito.mock(org.bukkit.entity.Zombie.class));
            when(event.getEntity()).thenReturn(victim);
            engine.onPvp(event);
            verify(event, never()).setCancelled(true);
        }

        @Test
        void playerProjectileRespectsSafezone() throws StorageException {
            claim(FactionModel.SAFEZONE_ID);
            final var projectile = org.mockito.Mockito.mock(org.bukkit.entity.Projectile.class);
            when(projectile.getShooter()).thenReturn(player);
            final EntityDamageByEntityEvent event = hit();
            when(event.getDamager()).thenReturn(projectile);
            engine.onPvp(event);
            verify(event).setCancelled(true);
        }

        @Test
        void nonPlayerProjectileIsIgnored() {
            final var projectile = org.mockito.Mockito.mock(org.bukkit.entity.Projectile.class);
            final EntityDamageByEntityEvent event = hit();
            when(event.getDamager()).thenReturn(projectile);
            engine.onPvp(event);
            verify(event, never()).setCancelled(true);
        }

        @Test
        @DisplayName("PvP is cancelled in the safezone")
        void safezoneCancelled() throws StorageException {
            claim(FactionModel.SAFEZONE_ID);
            final EntityDamageByEntityEvent event = hit();
            engine.onPvp(event);
            verify(event).setCancelled(true);
            verify(player).sendMessage(any(Component.class));
        }

        @Test
        @DisplayName("PvP is allowed in the warzone")
        void warzoneAllowed() throws StorageException {
            claim(FactionModel.WARZONE_ID);
            final EntityDamageByEntityEvent event = hit();
            engine.onPvp(event);
            verify(event, never()).setCancelled(true);
        }

        @Test
        @DisplayName("PvP is cancelled in territory whose PvP flag is off")
        void pvpFlagOffCancelled() throws StorageException {
            claim(OTHER_FACTION);
            when(flagService.getFlag(otherFaction, FactionFlag.PVP)).thenReturn(false);
            final EntityDamageByEntityEvent event = hit();
            engine.onPvp(event);
            verify(event).setCancelled(true);
        }

        @Test
        @DisplayName("PvP is allowed in territory whose PvP flag is on")
        void pvpFlagOnAllowed() throws StorageException {
            claim(OTHER_FACTION);
            final EntityDamageByEntityEvent event = hit();
            engine.onPvp(event);
            verify(event, never()).setCancelled(true);
        }

        @Test
        @DisplayName("factions.bypass attacker skips all checks")
        void bypassSkipsChecks() throws StorageException {
            claim(FactionModel.SAFEZONE_ID);
            when(player.hasPermission("factions.bypass")).thenReturn(true);
            final EntityDamageByEntityEvent event = hit();
            engine.onPvp(event);
            verify(event, never()).setCancelled(true);
        }

        @Test
        @DisplayName("friendly fire off cancels same-faction hits, even in wilderness")
        void friendlyFireOff() throws StorageException {
            victimModel.setFactionId(MY_FACTION);
            when(flagService.getFlag(myFaction, FactionFlag.FRIENDLY_FIRE)).thenReturn(false);
            final EntityDamageByEntityEvent event = hit();
            engine.onPvp(event);
            verify(event).setCancelled(true);
            verify(player).sendMessage(any(Component.class));
        }

        @Test
        @DisplayName("friendly fire on allows same-faction hits")
        void friendlyFireOn() throws StorageException {
            victimModel.setFactionId(MY_FACTION);
            when(flagService.getFlag(myFaction, FactionFlag.FRIENDLY_FIRE)).thenReturn(true);
            final EntityDamageByEntityEvent event = hit();
            engine.onPvp(event);
            verify(event, never()).setCancelled(true);
        }

        @Test
        @DisplayName("storage failure does not cancel (logged only)")
        void storageFailureLogged() throws StorageException {
            when(players.find(anyString())).thenThrow(new StorageException("boom"));
            final EntityDamageByEntityEvent event = hit();
            engine.onPvp(event);
            verify(event, never()).setCancelled(true);
        }
    }

    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("explosions and fire")
    class ExplosionsAndFire {

        @Mock private Block wildBlock;
        @Mock private Chunk wildChunk;

        @BeforeEach
        void setUpWild() {
            when(wildBlock.getChunk()).thenReturn(wildChunk);
            when(wildBlock.getWorld()).thenReturn(world);
            when(wildBlock.getX()).thenReturn(1600);
            when(wildBlock.getZ()).thenReturn(1600);
            when(wildChunk.getWorld()).thenReturn(world);
            when(wildChunk.getX()).thenReturn(100);
            when(wildChunk.getZ()).thenReturn(100);
        }

        private EntityExplodeEvent explode(final List<Block> blocks) {
            final EntityExplodeEvent event = org.mockito.Mockito.mock(EntityExplodeEvent.class, inline());
            when(event.blockList()).thenReturn(blocks);
            return event;
        }

        @Test
        @DisplayName("blocks in the safezone are removed from the explosion, wilderness blocks stay")
        void safezoneBlocksProtected() throws StorageException {
            claim(FactionModel.SAFEZONE_ID);
            final List<Block> blocks = new ArrayList<>(List.of(block, wildBlock));
            engine.onEntityExplode(explode(blocks));
            assertEquals(List.of(wildBlock), blocks);
        }

        @Test
        @DisplayName("warzone blocks are protected from block explosions too")
        void warzoneBlockExplosion() throws StorageException {
            claim(FactionModel.WARZONE_ID);
            final BlockExplodeEvent event = org.mockito.Mockito.mock(BlockExplodeEvent.class, inline());
            final List<Block> blocks = new ArrayList<>(List.of(block));
            when(event.blockList()).thenReturn(blocks);
            engine.onBlockExplode(event);
            assertTrue(blocks.isEmpty());
        }

        @Test
        @DisplayName("faction land with explosions flag off is protected")
        void explosionsFlagOff() throws StorageException {
            claim(OTHER_FACTION);
            when(flagService.getFlag(otherFaction, FactionFlag.EXPLOSIONS)).thenReturn(false);
            final List<Block> blocks = new ArrayList<>(List.of(block));
            engine.onEntityExplode(explode(blocks));
            assertTrue(blocks.isEmpty());
        }

        @Test
        void explosionChecksEachFactionFlagOnce() throws StorageException {
            claim(OTHER_FACTION);
            when(flagService.getFlag(otherFaction, FactionFlag.EXPLOSIONS)).thenReturn(false);
            final List<Block> blocks = new ArrayList<>(List.of(block, block, block));
            engine.onEntityExplode(explode(blocks));
            assertTrue(blocks.isEmpty());
            verify(factions).find(OTHER_FACTION);
            verify(board).factionIdAt(WORLD, 3, 4);
            verify(flagService).getFlag(otherFaction, FactionFlag.EXPLOSIONS);
        }

        @Test
        @DisplayName("faction land with explosions flag on is not protected")
        void explosionsFlagOn() throws StorageException {
            claim(OTHER_FACTION);
            when(flagService.getFlag(otherFaction, FactionFlag.EXPLOSIONS)).thenReturn(true);
            final List<Block> blocks = new ArrayList<>(List.of(block));
            engine.onEntityExplode(explode(blocks));
            assertEquals(List.of(block), blocks);
        }

        @Test
        @DisplayName("storage failure protects the block")
        void storageFailureProtects() throws StorageException {
            when(board.factionIdAt(anyString(), anyInt(), anyInt()))
                .thenThrow(new StorageException("boom"));
            final List<Block> blocks = new ArrayList<>(List.of(block));
            engine.onEntityExplode(explode(blocks));
            assertTrue(blocks.isEmpty());
        }

        private BlockSpreadEvent spread(final Material sourceType) {
            final Block source = org.mockito.Mockito.mock(Block.class);
            when(source.getType()).thenReturn(sourceType);
            when(source.getChunk()).thenReturn(chunk);
            final BlockSpreadEvent event = org.mockito.Mockito.mock(BlockSpreadEvent.class, inline());
            when(event.getSource()).thenReturn(source);
            return event;
        }

        @Test
        @DisplayName("fire does not spread in territory whose fire-spread flag is off")
        void fireSpreadFlagOff() throws StorageException {
            claim(OTHER_FACTION);
            when(flagService.getFlag(otherFaction, FactionFlag.FIRE_SPREAD)).thenReturn(false);
            final BlockSpreadEvent event = spread(Material.FIRE);
            engine.onBlockSpread(event);
            verify(event).setCancelled(true);
        }

        @Test
        @DisplayName("fire spreads when the flag is on")
        void fireSpreadFlagOn() throws StorageException {
            claim(OTHER_FACTION);
            when(flagService.getFlag(otherFaction, FactionFlag.FIRE_SPREAD)).thenReturn(true);
            final BlockSpreadEvent event = spread(Material.FIRE);
            engine.onBlockSpread(event);
            verify(event, never()).setCancelled(true);
        }

        @Test
        @DisplayName("non-fire spread (e.g. grass) is ignored")
        void nonFireIgnored() throws StorageException {
            claim(OTHER_FACTION);
            final BlockSpreadEvent event = spread(Material.GRASS_BLOCK);
            engine.onBlockSpread(event);
            verify(event, never()).setCancelled(true);
        }

        @Test
        @DisplayName("fire in safezone/warzone is not touched by the flag check")
        void zonesIgnoredForFire() throws StorageException {
            claim(FactionModel.SAFEZONE_ID);
            final BlockSpreadEvent event = spread(Material.FIRE);
            engine.onBlockSpread(event);
            verify(event, never()).setCancelled(true);
        }
    }

    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("WorldGuard sync mode")
    class WorldGuardSync {

        @Mock private TerritoryGuard guard;
        @Mock private Location blockLocation;

        @BeforeEach
        void setUpGuard() {
            when(guard.syncsBuildProtection()).thenReturn(true);
            when(block.getLocation()).thenReturn(blockLocation);
            engine = new EngineProtection(repos, config, flagService, guard, LOGGER);
        }

        @Test
        @DisplayName("faction-region blocks are left to WorldGuard (our handler allows)")
        void factionRegionLeftToWorldGuard() throws StorageException {
            when(guard.isFactionRegion(blockLocation)).thenReturn(true);
            claim(OTHER_FACTION); // would be denied by the DB path
            assertTrue(breakAllowed());
        }

        @Test
        @DisplayName("outside faction regions the DB check still applies")
        void outsideRegionFallsBackToDatabase() throws StorageException {
            when(guard.isFactionRegion(blockLocation)).thenReturn(false);
            claim(OTHER_FACTION);
            assertFalse(breakAllowed());
        }

        @Test
        @DisplayName("bypass permission short-circuits")
        void bypass() throws StorageException {
            when(player.hasPermission("factions.bypass")).thenReturn(true);
            claim(OTHER_FACTION);
            assertTrue(breakAllowed());
        }

        @Test
        @DisplayName("ally unlock restores a WG-cancelled break in allied land")
        void allyUnlock() throws StorageException {
            when(guard.isFactionRegion(blockLocation)).thenReturn(true);
            claim(OTHER_FACTION);
            ally();
            final BlockBreakEvent event = breakEvent();
            when(event.isCancelled()).thenReturn(true);
            engine.onBlockBreakAllyUnlock(event);
            verify(event).setCancelled(false);
        }

        @Test
        @DisplayName("ally unlock does not restore a break in enemy land")
        void enemyNotUnlocked() throws StorageException {
            when(guard.isFactionRegion(blockLocation)).thenReturn(true);
            claim(OTHER_FACTION);
            relate("{\"" + OTHER_FACTION + "\":\"ENEMY\"}");
            final BlockBreakEvent event = breakEvent();
            when(event.isCancelled()).thenReturn(true);
            engine.onBlockBreakAllyUnlock(event);
            verify(event, never()).setCancelled(false);
        }

        @Test
        @DisplayName("ally unlock never frees the safezone for ordinary players")
        void safezoneNotUnlocked() throws StorageException {
            when(guard.isFactionRegion(blockLocation)).thenReturn(true);
            claim(FactionModel.SAFEZONE_ID);
            final BlockPlaceEvent event = placeEvent();
            when(event.isCancelled()).thenReturn(true);
            engine.onBlockPlaceAllyUnlock(event);
            verify(event, never()).setCancelled(eq(false));
        }

        @Test
        @DisplayName("override-mode admins are unlocked in faction regions")
        void overrideUnlocked() throws StorageException {
            when(guard.isFactionRegion(blockLocation)).thenReturn(true);
            playerModel.setOverriding(true);
            claim(OTHER_FACTION);
            final BlockPlaceEvent event = placeEvent();
            when(event.isCancelled()).thenReturn(true);
            engine.onBlockPlaceAllyUnlock(event);
            verify(event).setCancelled(false);
        }

        @Test
        @DisplayName("events not cancelled by WG are left untouched")
        void notCancelledIgnored() {
            final BlockBreakEvent event = breakEvent();
            when(event.isCancelled()).thenReturn(false);
            engine.onBlockBreakAllyUnlock(event);
            verify(event, never()).setCancelled(false);
        }

        @Test
        @DisplayName("unlock handlers are inert when WG sync is off")
        void inertWithoutSync() throws StorageException {
            engine = new EngineProtection(repos, config, flagService, null, LOGGER);
            final BlockBreakEvent event = breakEvent();
            when(event.isCancelled()).thenReturn(true);
            engine.onBlockBreakAllyUnlock(event);
            verify(event, never()).setCancelled(false);
        }
    }
}
