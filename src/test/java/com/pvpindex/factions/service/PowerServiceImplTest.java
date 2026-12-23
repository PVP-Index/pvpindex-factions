package com.pvpindex.factions.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.model.RaidState;
import com.pvpindex.factions.data.repository.FactionRepository;
import com.pvpindex.factions.data.repository.PlayerRepository;
import com.pvpindex.factions.data.repository.PowerHistoryRepository;
import com.pvpindex.factions.data.repository.RaidStateRepository;
import com.pvpindex.factions.service.PowerService.Request;
import com.pvpindex.factions.service.PowerService.Source;
import com.pvpindex.factions.service.PowerService.ZoneContext;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockMakers;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PowerServiceImplTest {
    @Mock private Repositories repos;
    @Mock private FactionsConfig config;
    @Mock private PlayerRepository players;
    @Mock private FactionRepository factions;
    @Mock private PowerHistoryRepository history;
    @Mock(mockMaker = MockMakers.INLINE) private RaidStateRepository raids;
    private final String id = UUID.randomUUID().toString();
    private PlayerModel member;
    private PowerServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        com.pvpindex.factions.UpgradeTestSupport.disable(config);
        member = new PlayerModel(id);
        member.setFactionId("faction");
        member.setPower(5);
        when(repos.players()).thenReturn(players);
        when(repos.factions()).thenReturn(factions);
        when(repos.powerHistory()).thenReturn(history);
        when(repos.raidStates()).thenReturn(raids);
        when(players.find(id)).thenReturn(Optional.of(member));
        when(config.getPowerMin()).thenReturn(0.0);
        when(config.getPowerMax()).thenReturn(10.0);
        when(config.getPowerWorldMultiplier(anyString())).thenReturn(1.0);
        when(config.getPowerZoneMultiplier(anyString())).thenReturn(1.0);
        service = new PowerServiceImpl(repos, config);
    }

    private Request request(final Source source, final double delta, final boolean bypass) {
        return new Request(id, source, delta, "system", "", "world", ZoneContext.WILDERNESS, bypass);
    }

    @Test
    void missingPlayerAndDisabledSourceDoNotWrite() throws Exception {
        when(players.find(id)).thenReturn(Optional.empty());
        assertEquals("PLAYER_NOT_FOUND", service.apply(request(Source.KILL, 2, false)).reasonCode());
        when(players.find(id)).thenReturn(Optional.of(member));
        assertEquals("SOURCE_DISABLED", service.apply(request(Source.KILL, 2, false)).reasonCode());
        verify(players, never()).save(member);
        verify(history, never()).record(anyString(), anyDouble(), anyString(), anyDouble());
    }

    @Test
    void deathUsesMultipliersAndEventClamp() throws Exception {
        when(config.isPowerSourceDeathLossEnabled()).thenReturn(true);
        when(config.getPowerWorldMultiplier("world")).thenReturn(2.0);
        when(config.getPowerZoneMultiplier("wilderness")).thenReturn(0.5);
        when(config.getPowerMaxChangePerEvent()).thenReturn(3.0);
        final var result = service.apply(request(Source.DEATH, 8, false));
        assertTrue(result.changed());
        assertEquals(-3, result.effectiveDelta(), 0.00001);
        assertEquals(2, member.getPower(), 0.00001);
        verify(history).record(id, -3, "DEATH", 2);
    }

    @Test
    void regenerationUsesConfiguredAmountAndCapsAtMaximum() throws Exception {
        when(config.isPowerSourceRegenOnlineEnabled()).thenReturn(true);
        when(config.getPowerSourceRegenOnlineAmount()).thenReturn(9.0);
        when(config.isPowerHistoryRecordRegen()).thenReturn(false);
        final var result = service.apply(request(Source.REGEN_ONLINE, 100, false));
        assertEquals(5, result.effectiveDelta(), 0.00001);
        assertEquals(10, member.getPower(), 0.00001);
        verify(history, never()).record(anyString(), anyDouble(), anyString(), anyDouble());
        assertEquals("NO_CHANGE", service.apply(request(Source.REGEN_ONLINE, 0, false)).reasonCode());
    }

    @Test
    void factionFreezeBlocksRegenerationAndExpires() throws Exception {
        final RaidState state = new RaidState("faction");
        state.setFreezeUntil(System.currentTimeMillis() + 60_000);
        when(config.getFactionFreezeSeconds()).thenReturn(60);
        when(config.isPowerSourceRegenOnlineEnabled()).thenReturn(true);
        when(config.getPowerSourceRegenOnlineAmount()).thenReturn(1.0);
        when(raids.state("faction")).thenReturn(Optional.of(state));
        final var blocked = service.apply(request(Source.REGEN_ONLINE, 0, true));
        assertTrue(blocked.blockedByFreeze());
        assertEquals("FACTION_FROZEN", blocked.reasonCode());
        verify(players, never()).save(member);
        state.setFreezeUntil(1);
        assertTrue(service.apply(request(Source.REGEN_ONLINE, 0, false)).changed());
    }

    @Test
    void personalFreezeCanBeBypassedAndAdminChangesIgnoreIt() throws Exception {
        member.setPowerFrozen(true);
        when(config.isPowerFreezeBlocksAutomatic()).thenReturn(true);
        when(config.isPowerSourceDeathLossEnabled()).thenReturn(true);
        try (var bukkit = Mockito.mockStatic(Bukkit.class,
                Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            final var blocked = service.apply(request(Source.DEATH, -2, false));
            assertTrue(blocked.blockedByFreeze());
            assertFalse(blocked.changed());
            assertTrue(service.apply(request(Source.DEATH, -2, true)).changed());
            assertTrue(service.apply(request(Source.ADMIN_ADD, 1, false)).changed());
        }
        assertEquals(4, member.getPower(), 0.00001);
    }

    @Test
    void factionPowerIncludesBoostAndZoneClassificationHandlesSentinels() throws Exception {
        final FactionModel faction = new FactionModel("faction");
        faction.setPowerBoost(2);
        when(factions.find("faction")).thenReturn(Optional.of(faction));
        when(players.liveMetrics("faction", 0)).thenReturn(new PlayerRepository.FactionMetrics(2, 8, 8));
        assertEquals(10, service.getFactionPower("faction"), 0.00001);
        assertEquals(ZoneContext.WILDERNESS, PowerServiceImpl.zoneFromOwner(Optional.empty(), "faction"));
        assertEquals(ZoneContext.SAFEZONE,
            PowerServiceImpl.zoneFromOwner(Optional.of(FactionModel.SAFEZONE_ID), "faction"));
        assertEquals(ZoneContext.WARZONE,
            PowerServiceImpl.zoneFromOwner(Optional.of(FactionModel.WARZONE_ID), "faction"));
        assertEquals(ZoneContext.OWN_CLAIMED, PowerServiceImpl.zoneFromOwner(Optional.of("faction"), "faction"));
        assertEquals(ZoneContext.ENEMY_CLAIMED, PowerServiceImpl.zoneFromOwner(Optional.of("other"), null));
    }
}
