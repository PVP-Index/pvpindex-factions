package com.pvpindex.factions.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.DirtyFactions;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.model.RaidState;
import com.pvpindex.factions.data.repository.BoardRepository;
import com.pvpindex.factions.data.repository.AuditLogRepository;
import com.pvpindex.factions.data.repository.RaidStateRepository;
import com.pvpindex.factions.data.repository.FactionRepository;
import com.pvpindex.factions.data.repository.PlayerRepository;
import com.pvpindex.factions.scheduler.CancelableTask;
import com.pvpindex.factions.scheduler.TaskScheduler;
import com.pvpindex.factions.service.PowerService;
import com.pvpindex.factions.service.PowerService.Request;
import com.pvpindex.factions.service.PowerService.Result;
import com.pvpindex.factions.service.PowerService.Source;
import com.pvpindex.factions.service.PowerService.ZoneContext;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("EnginePower")
class EnginePowerTest {

    /**
     * The module default is the subclass mock maker, which cannot stub final methods (Bukkit events)
     * or mock statics. Opt in to the inline maker for those mocks only.
     */
    private static org.mockito.MockSettings inline() {
        return org.mockito.Mockito.withSettings().mockMaker(org.mockito.MockMakers.INLINE);
    }

    private static final Logger LOGGER = Logger.getLogger("test");
    private static final String FACTION_ID = "faction-1";

    @Mock private Repositories repos;
    @Mock private FactionsConfig config;
    @Mock private PlayerRepository players;
    @Mock private FactionRepository factions;
    @Mock private BoardRepository board;
    @Mock private AuditLogRepository auditLogs;
    @Mock(mockMaker = org.mockito.MockMakers.INLINE) private RaidStateRepository raidStates;
    @Mock private TaskScheduler scheduler;
    @Mock private PowerService powerService;
    @Mock private CancelableTask timer;

    @Mock private Player dead;
    @Mock private Player killer;
    @Mock private World world;
    @Mock private Location deathLocation;
    @Mock private Chunk deathChunk;
    private PlayerDeathEvent deathEvent;

    private final UUID deadUuid = UUID.randomUUID();
    private final UUID killerUuid = UUID.randomUUID();
    private PlayerModel deadModel;
    private PlayerModel killerModel;
    private MockedStatic<Bukkit> bukkit;
    private EnginePower engine;

    @BeforeEach
    void setUp() throws StorageException {
        com.pvpindex.factions.UpgradeTestSupport.disable(config);
        bukkit = mockStatic(Bukkit.class, inline());

        when(repos.players()).thenReturn(players);
        when(repos.factions()).thenReturn(factions);
        when(repos.board()).thenReturn(board);
        when(repos.auditLogs()).thenReturn(auditLogs);
        when(repos.raidStates()).thenReturn(raidStates);
        when(board.factionIdAt(anyString(), anyInt(), anyInt())).thenReturn(Optional.empty());

        // Run scheduled work inline.
        doAnswer(inv -> {
            inv.<Runnable>getArgument(0).run();
            return null;
        }).when(scheduler).runAsync(any(Runnable.class));
        doAnswer(inv -> {
            inv.<Runnable>getArgument(0).run();
            return null;
        }).when(scheduler).runSync(any(Runnable.class));

        doAnswer(inv -> {
            inv.<Runnable>getArgument(1).run();
            return null;
        }).when(scheduler).runSyncForPlayer(any(Player.class), any(Runnable.class));
        when(config.getPowerGracePeriodSeconds()).thenReturn(0L);
        when(config.getPowerLossOnDeath()).thenReturn(4.0);
        when(config.getPowerSourceDeathLossAmount()).thenReturn(4.0);
        when(config.getMaxPower()).thenReturn(10.0);
        when(config.isPowerSourceRegenOfflineEnabled()).thenReturn(true);
        when(config.isPowerSourceRegenOnlineEnabled()).thenReturn(true);
        when(config.isSafeZoneEnabled()).thenReturn(true);
        when(config.getPowerTickIntervalSeconds()).thenReturn(30);

        when(dead.getUniqueId()).thenReturn(deadUuid);
        when(dead.isOnline()).thenReturn(true);
        when(killer.isOnline()).thenReturn(true);
        when(dead.getWorld()).thenReturn(world);
        when(dead.getLocation()).thenReturn(deathLocation);
        when(deathLocation.getChunk()).thenReturn(deathChunk);
        when(deathChunk.getX()).thenReturn(5);
        when(deathChunk.getZ()).thenReturn(6);
        when(world.getName()).thenReturn("world");
        when(killer.getUniqueId()).thenReturn(killerUuid);
        deathEvent = org.mockito.Mockito.mock(PlayerDeathEvent.class, inline());
        when(deathEvent.getPlayer()).thenReturn(dead);

        deadModel = new PlayerModel(deadUuid.toString());
        deadModel.setFactionId(FACTION_ID);
        deadModel.setPower(8.0);
        killerModel = new PlayerModel(killerUuid.toString());
        killerModel.setPower(8.0);
        when(players.find(deadUuid.toString())).thenReturn(Optional.of(deadModel));
        when(players.find(killerUuid.toString())).thenReturn(Optional.of(killerModel));

        when(powerService.apply(any(Request.class)))
            .thenReturn(new Result(true, false, 8.0, -4.0, -4.0, 4.0, "DEATH"));

        engine = new EnginePower(repos, config, LOGGER, scheduler, powerService);
    }

    @AfterEach
    void tearDown() {
        bukkit.close();
    }

    private Request lastRequestFor(final Source source) throws StorageException {
        final ArgumentCaptor<Request> captor = ArgumentCaptor.forClass(Request.class);
        verify(powerService, org.mockito.Mockito.atLeastOnce()).apply(captor.capture());
        return captor.getAllValues().stream()
            .filter(r -> r.source() == source)
            .reduce((first, second) -> second)
            .orElseThrow(() -> new AssertionError("no " + source + " request"));
    }

    private void claim(final String factionId) throws StorageException {
        when(board.factionIdAt("world", 5, 6)).thenReturn(Optional.of(factionId));
    }

    // -------------------------------------------------------------------------
    // Death
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("death applies the configured loss as a negative DEATH delta")
    void deathAppliesLoss() throws StorageException {
        engine.onDeath(deathEvent);

        final Request request = lastRequestFor(Source.DEATH);
        assertEquals(deadUuid.toString(), request.playerId());
        assertEquals(-4.0, request.baseDelta(), 1e-9);
        assertEquals(ZoneContext.WILDERNESS, request.zone());
        assertEquals("world", request.world());
    }

    @Test
    @DisplayName("death in own claim reports the OWN_CLAIMED zone, in someone else's ENEMY_CLAIMED")
    void deathZoneContext() throws StorageException {
        claim(FACTION_ID);
        engine.onDeath(deathEvent);
        assertEquals(ZoneContext.OWN_CLAIMED, lastRequestFor(Source.DEATH).zone());

        claim("someone-else");
        engine.onDeath(deathEvent);
        assertEquals(ZoneContext.ENEMY_CLAIMED, lastRequestFor(Source.DEATH).zone());
    }

    @Test
    @DisplayName("death in the safezone loses no power when safezone is enabled")
    void safezoneNoLoss() throws StorageException {
        claim(FactionModel.SAFEZONE_ID);

        engine.onDeath(deathEvent);

        verify(powerService, never()).apply(any(Request.class));
    }

    @Test
    @DisplayName("safezone chunk with safezone disabled still costs power")
    void safezoneDisabledStillLoses() throws StorageException {
        when(config.isSafeZoneEnabled()).thenReturn(false);
        claim(FactionModel.SAFEZONE_ID);

        engine.onDeath(deathEvent);

        assertEquals(-4.0, lastRequestFor(Source.DEATH).baseDelta(), 1e-9);
    }

    @Test
    @DisplayName("no power is lost during the server-start grace period")
    void gracePeriod() throws StorageException {
        when(config.getPowerGracePeriodSeconds()).thenReturn(3600L);

        engine.onDeath(deathEvent);

        verify(powerService, never()).apply(any(Request.class));
    }

    @Test
    @DisplayName("unknown player record means nothing is applied")
    void unknownPlayer() throws StorageException {
        when(players.find(deadUuid.toString())).thenReturn(Optional.empty());

        engine.onDeath(deathEvent);

        verify(powerService, never()).apply(any(Request.class));
    }

    @Test
    @DisplayName("the dead player is told how much power they lost (effective, not requested)")
    void deadPlayerNotified() throws StorageException {
        when(powerService.apply(any(Request.class)))
            .thenReturn(new Result(true, false, 8.0, -4.0, -2.5, 5.5, "DEATH"));
        bukkit.when(() -> Bukkit.getPlayer(deadUuid)).thenReturn(dead);

        engine.onDeath(deathEvent);

        final ArgumentCaptor<Component> msg = ArgumentCaptor.forClass(Component.class);
        verify(dead).sendMessage(msg.capture());
        assertTrue(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
            .serialize(msg.getValue()).contains("2.5"));
    }

    @Test
    @DisplayName("offline victims are not messaged")
    void offlineVictimNotMessaged() {
        bukkit.when(() -> Bukkit.getPlayer(deadUuid)).thenReturn(null);

        engine.onDeath(deathEvent);

        verify(dead, never()).sendMessage(any(Component.class));
    }

    // -------------------------------------------------------------------------
    // Death streak
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("repeated deaths inside the window multiply the loss")
    void deathStreakEscalates() throws StorageException {
        when(config.isDeathStreakEnabled()).thenReturn(true);
        when(config.getDeathStreakWindowSeconds()).thenReturn(600);
        when(config.getDeathStreakMultiplier()).thenReturn(1.5);
        deadModel.setLastDeathAt(System.currentTimeMillis() - 1000L);
        deadModel.setDeathStreak(1);

        engine.onDeath(deathEvent);

        // streak becomes 2 -> 4 * 1.5^2 = 9
        assertEquals(-9.0, lastRequestFor(Source.DEATH).baseDelta(), 1e-9);
        assertEquals(2, deadModel.getDeathStreak());
    }

    @Test
    @DisplayName("first death in the window has no multiplier and starts the clock")
    void firstDeathNoMultiplier() throws StorageException {
        when(config.isDeathStreakEnabled()).thenReturn(true);
        when(config.getDeathStreakWindowSeconds()).thenReturn(600);
        when(config.getDeathStreakMultiplier()).thenReturn(1.5);

        engine.onDeath(deathEvent);

        assertEquals(-4.0, lastRequestFor(Source.DEATH).baseDelta(), 1e-9);
        assertEquals(0, deadModel.getDeathStreak());
        assertTrue(deadModel.getLastDeathAt() > 0);
    }

    @Test
    @DisplayName("a death outside the window resets the streak")
    void deathOutsideWindowResets() throws StorageException {
        when(config.isDeathStreakEnabled()).thenReturn(true);
        when(config.getDeathStreakWindowSeconds()).thenReturn(60);
        when(config.getDeathStreakMultiplier()).thenReturn(2.0);
        deadModel.setLastDeathAt(System.currentTimeMillis() - 3_600_000L);
        deadModel.setDeathStreak(5);

        engine.onDeath(deathEvent);

        assertEquals(-4.0, lastRequestFor(Source.DEATH).baseDelta(), 1e-9);
        assertEquals(0, deadModel.getDeathStreak());
    }

    /**
     * The streak fields must be saved BEFORE {@code powerService.apply}, because the service re-loads
     * the player from the repository and would otherwise discard them.
     */
    @Test
    @DisplayName("death streak state is persisted before the power change is applied")
    void deathStreakStatePersistedBeforeApply() throws StorageException {
        when(config.isDeathStreakEnabled()).thenReturn(true);
        when(config.getDeathStreakWindowSeconds()).thenReturn(600);
        when(config.getDeathStreakMultiplier()).thenReturn(1.5);
        deadModel.setDeathStreak(1);
        deadModel.setLastDeathAt(System.currentTimeMillis() - 1000L);

        engine.onDeath(deathEvent);

        final org.mockito.InOrder order = org.mockito.Mockito.inOrder(players, powerService);
        order.verify(players).save(deadModel);
        order.verify(powerService).apply(argThatSource(Source.DEATH));
        assertEquals(2, deadModel.getDeathStreak());
        assertTrue(deadModel.getLastDeathAt() > 0);
    }

    @Test
    @DisplayName("player is not saved by the engine when death streak is disabled")
    void deathStreakDisabledDoesNotSave() throws StorageException {
        when(config.isDeathStreakEnabled()).thenReturn(false);

        engine.onDeath(deathEvent);

        verify(players, never()).save(any(PlayerModel.class));
    }

    // -------------------------------------------------------------------------
    // Kill gain
    // -------------------------------------------------------------------------

    private void withKiller() throws StorageException {
        when(dead.getKiller()).thenReturn(killer);
        when(config.isPowerGainOnKillEnabled()).thenReturn(true);
        when(config.getPowerGainOnKill()).thenReturn(2.0);
        when(config.getPowerSourceKillGainAmount()).thenReturn(2.0);
        when(powerService.apply(argThatSource(Source.KILL)))
            .thenReturn(new Result(true, false, 8.0, 2.0, 2.0, 10.0, "KILL"));
    }

    private static Request argThatSource(final Source source) {
        return org.mockito.ArgumentMatchers.argThat(r -> r != null && r.source() == source);
    }

    @Test
    @DisplayName("killer gains the configured amount when kill gain is enabled")
    void killerGains() throws StorageException {
        withKiller();

        engine.onDeath(deathEvent);

        final Request kill = lastRequestFor(Source.KILL);
        assertEquals(killerUuid.toString(), kill.playerId());
        assertEquals(2.0, kill.baseDelta(), 1e-9);
    }

    @Test
    @DisplayName("no gain when kill gain is disabled")
    void killGainDisabled() throws StorageException {
        withKiller();
        when(config.isPowerGainOnKillEnabled()).thenReturn(false);

        engine.onDeath(deathEvent);

        verify(powerService, never()).apply(argThatSource(Source.KILL));
    }

    @Test
    @DisplayName("no killer means no gain")
    void noKiller() throws StorageException {
        when(config.isPowerGainOnKillEnabled()).thenReturn(true);

        engine.onDeath(deathEvent);

        verify(powerService, never()).apply(argThatSource(Source.KILL));
    }

    @Test
    @DisplayName("kill scaling multiplies the gain by victim/killer power, clamped to the max factor")
    void killScaleClampedMax() throws StorageException {
        withKiller();
        when(config.isKillScaleEnabled()).thenReturn(true);
        when(config.getKillScaleMinFactor()).thenReturn(0.5);
        when(config.getKillScaleMaxFactor()).thenReturn(1.5);
        deadModel.setPower(20.0);
        killerModel.setPower(5.0); // ratio 4 -> clamped to 1.5

        engine.onDeath(deathEvent);

        assertEquals(3.0, lastRequestFor(Source.KILL).baseDelta(), 1e-9);
    }

    @Test
    @DisplayName("kill scaling is clamped to the min factor for much weaker victims")
    void killScaleClampedMin() throws StorageException {
        withKiller();
        when(config.isKillScaleEnabled()).thenReturn(true);
        when(config.getKillScaleMinFactor()).thenReturn(0.5);
        when(config.getKillScaleMaxFactor()).thenReturn(1.5);
        deadModel.setPower(1.0);
        killerModel.setPower(10.0); // ratio 0.1 -> clamped to 0.5

        engine.onDeath(deathEvent);

        assertEquals(1.0, lastRequestFor(Source.KILL).baseDelta(), 1e-9);
    }

    @Test
    @DisplayName("a killer with zero power gets the min-factor reward")
    void killScaleZeroKillerPower() throws StorageException {
        withKiller();
        when(config.isKillScaleEnabled()).thenReturn(true);
        when(config.getKillScaleMinFactor()).thenReturn(0.25);
        killerModel.setPower(0.0);

        engine.onDeath(deathEvent);

        assertEquals(0.5, lastRequestFor(Source.KILL).baseDelta(), 1e-9);
    }

    // -------------------------------------------------------------------------
    // Regen tick
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("tick regenerates online players below max with REGEN_ONLINE")
    void tickRegenOnline() throws StorageException {
        deadModel.setPower(5.0);
        when(players.findBelowPowerPage(10.0, null, 500)).thenReturn(List.of(deadModel));
        final org.bukkit.event.player.PlayerJoinEvent join = org.mockito.Mockito.mock(
            org.bukkit.event.player.PlayerJoinEvent.class, inline());
        when(join.getPlayer()).thenReturn(dead);
        engine.onJoin(join);

        engine.run();

        final Request request = lastRequestFor(Source.REGEN_ONLINE);
        assertEquals(deadUuid.toString(), request.playerId());
    }

    @Test
    @DisplayName("tick regenerates offline players below max with REGEN_OFFLINE")
    void tickRegenOffline() throws StorageException {
        deadModel.setPower(5.0);
        when(players.findBelowPowerPage(10.0, null, 500)).thenReturn(List.of(deadModel));

        engine.run();

        assertEquals(deadUuid.toString(), lastRequestFor(Source.REGEN_OFFLINE).playerId());
    }

    @Test
    @DisplayName("players already at max power are skipped")
    void tickSkipsFull() throws StorageException {
        deadModel.setPower(10.0);
        when(players.findBelowPowerPage(10.0, null, 500)).thenReturn(List.of(deadModel));

        engine.run();

        verify(powerService, never()).apply(any(Request.class));
    }

    @Test
    @DisplayName("a storage failure during the tick is logged and not rethrown")
    void tickStorageFailure() throws StorageException {
        when(players.findBelowPowerPage(10.0, null, 500)).thenThrow(new StorageException("boom"));

        engine.run();

        verify(powerService, never()).apply(any(Request.class));
    }

    // -------------------------------------------------------------------------
    // Raidable transitions
    // -------------------------------------------------------------------------

    private FactionModel raidableSetup(final int land, final double power) throws StorageException {
        final FactionModel faction = new FactionModel(FACTION_ID);
        faction.setName("Gyvex");
        when(players.findAll()).thenReturn(List.of());
        when(factions.findAll()).thenReturn(List.of(faction));
        when(players.findIdsByFactionId(FACTION_ID)).thenReturn(List.of());
        when(config.isRaidableBroadcastEnabled()).thenReturn(true);
        when(config.getLandPerPower()).thenReturn(1.0);
        when(config.getMaxLand()).thenReturn(100);
        when(players.factionMetrics(0)).thenReturn(java.util.Map.of(FACTION_ID,
            new PlayerRepository.FactionMetrics(1, power, power)));
        when(board.countByFactionId(FACTION_ID)).thenReturn(land);
        return faction;
    }

    @Test
    @DisplayName("a faction holding more land than its power supports becomes raidable and is saved")
    void becomesRaidable() throws StorageException {
        final FactionModel faction = raidableSetup(10, 5.0);

        engine.run();

        assertTrue(faction.isRaidable());
        verify(factions).save(faction);
    }

    @Test
    @DisplayName("a raidable faction that regains power stops being raidable")
    void stopsBeingRaidable() throws StorageException {
        final FactionModel faction = raidableSetup(5, 10.0);
        faction.setRaidable(true);

        engine.run();

        assertTrue(!faction.isRaidable());
        verify(factions).save(faction);
    }

    @Test
    @DisplayName("no transition means no save")
    void noTransitionNoSave() throws StorageException {
        final FactionModel faction = raidableSetup(5, 10.0);

        engine.run();

        verify(factions, never()).save(faction);
    }

    @Test
    @DisplayName("non-normal factions are never marked raidable")
    void zonesSkipped() throws StorageException {
        final FactionModel safezone = new FactionModel(FactionModel.SAFEZONE_ID);
        raidableSetup(10, 5.0);
        when(factions.findAll()).thenReturn(List.of(safezone));

        engine.run();

        verify(factions, never()).save(safezone);
    }

    @Test
    @DisplayName("raidable state is updated even when broadcasts are disabled")
    void raidableDisabled() throws StorageException {
        final FactionModel faction = raidableSetup(10, 5.0);
        when(config.isRaidableBroadcastEnabled()).thenReturn(false);

        engine.run();

        verify(factions).save(faction);
        verify(auditLogs).save(any());
    }

    @Test
    @DisplayName("a resolved raid starts the configured recovery period")
    void resolvedRaidStartsRecovery() throws StorageException {
        final FactionModel faction = raidableSetup(5, 10.0);
        faction.setRaidable(true);
        when(config.getRaidRecoverySeconds()).thenReturn(60);
        when(repos.dirtyFactions()).thenReturn(new DirtyFactions());

        engine.run();

        assertTrue(!faction.isRaidable());
        final ArgumentCaptor<RaidState> state = ArgumentCaptor.forClass(RaidState.class);
        verify(raidStates).save(state.capture());
        assertTrue(state.getValue().getRecoveryUntil() > System.currentTimeMillis());
        verify(auditLogs).save(any());
    }

    @Test
    @DisplayName("a persisted recovery protects an underpowered faction after restart")
    void recoverySurvivesRestart() throws StorageException {
        final FactionModel faction = raidableSetup(10, 5.0);
        final RaidState state = new RaidState(FACTION_ID);
        state.setRecoveryUntil(System.currentTimeMillis() + 60_000);
        when(config.getRaidRecoverySeconds()).thenReturn(60);
        when(raidStates.allStates()).thenReturn(List.of(state));
        when(repos.dirtyFactions()).thenReturn(new DirtyFactions());

        engine.run();

        assertTrue(!faction.isRaidable());
        verify(factions, never()).save(faction);
    }

    @Test
    @DisplayName("expired recovery ends and an underpowered faction can be raided again")
    void recoveryExpires() throws StorageException {
        final FactionModel faction = raidableSetup(10, 5.0);
        final RaidState state = new RaidState(FACTION_ID);
        state.setRecoveryUntil(System.currentTimeMillis() - 1);
        when(config.getRaidRecoverySeconds()).thenReturn(60);
        when(raidStates.allStates()).thenReturn(List.of(state));
        when(raidStates.state(FACTION_ID)).thenReturn(Optional.of(state));
        when(repos.dirtyFactions()).thenReturn(new DirtyFactions());

        engine.run();

        assertTrue(faction.isRaidable());
        assertEquals(0, state.getRecoveryUntil());
        verify(factions).save(faction);
        verify(auditLogs, org.mockito.Mockito.times(2)).save(any());
    }

    // -------------------------------------------------------------------------
    // Lifecycle
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("start schedules an async timer at the configured interval; stop cancels it")
    void startAndStop() {
        when(config.getPowerTickIntervalSeconds()).thenReturn(30);
        when(scheduler.scheduleAsyncTimer(any(Runnable.class), anyLong(), anyLong())).thenReturn(timer);
        final org.bukkit.plugin.PluginManager pluginManager = org.mockito.Mockito.mock(
            org.bukkit.plugin.PluginManager.class);
        bukkit.when(Bukkit::getPluginManager).thenReturn(pluginManager);

        engine.start(org.mockito.Mockito.mock(org.bukkit.plugin.Plugin.class));
        verify(scheduler).scheduleAsyncTimer(eq(engine), eq(600L), eq(600L));

        engine.stop();
        verify(timer).cancel();
        engine.stop(); // idempotent
        verify(timer, org.mockito.Mockito.times(1)).cancel();
    }

    @Test
    @DisplayName("an interval below one second is clamped to one second")
    void intervalClamped() {
        when(config.getPowerTickIntervalSeconds()).thenReturn(0);
        when(scheduler.scheduleAsyncTimer(any(Runnable.class), anyLong(), anyLong())).thenReturn(timer);
        final org.bukkit.plugin.PluginManager pluginManager = org.mockito.Mockito.mock(
            org.bukkit.plugin.PluginManager.class);
        bukkit.when(Bukkit::getPluginManager).thenReturn(pluginManager);

        engine.start(org.mockito.Mockito.mock(org.bukkit.plugin.Plugin.class));

        verify(scheduler).scheduleAsyncTimer(eq(engine), eq(20L), eq(20L));
    }

    @Test
    @DisplayName("computeTotalPower delegates to the power service")
    void totalPowerDelegates() throws StorageException {
        when(powerService.getFactionPower(FACTION_ID)).thenReturn(42.0);

        assertEquals(42.0, engine.computeTotalPower(FACTION_ID), 1e-9);
    }
}
