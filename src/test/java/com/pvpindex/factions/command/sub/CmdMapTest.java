package com.pvpindex.factions.command.sub;


import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;


import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.command.CommandTestBase;
import com.pvpindex.factions.data.model.BoardEntry;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.repository.BoardRepository;
import com.pvpindex.factions.data.repository.FactionRepository;
import com.pvpindex.factions.data.repository.PlayerRepository;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import com.pvpindex.factions.command.StorageTest;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;


@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("CmdMap - /f map [on|off|once]")
class CmdMapTest extends CommandTestBase {


    @Mock private PlayerRepository playerRepository;
    @Mock private BoardRepository boardRepository;
    @Mock private FactionRepository factionRepository;
    @Mock private Location location;
    @Mock private Chunk chunk;
    @Mock private World world;


    private CmdMap cmd;
    private final UUID uuid = UUID.randomUUID();


    @BeforeEach
    void setUp() throws StorageException {
        cmd = new CmdMap();
        when(repos.players()).thenReturn(playerRepository);
        when(repos.board()).thenReturn(boardRepository);
        when(repos.factions()).thenReturn(factionRepository);
        when(player.getUniqueId()).thenReturn(uuid);
        when(player.getLocation()).thenReturn(location);
        when(location.getChunk()).thenReturn(chunk);
        when(player.getWorld()).thenReturn(world);
        when(world.getName()).thenReturn("world");
        when(chunk.getX()).thenReturn(10);
        when(chunk.getZ()).thenReturn(20);
        when(location.getBlockY()).thenReturn(64);
        when(config.getMapOnceRadius()).thenReturn(2);
        when(playerRepository.find(uuid.toString())).thenReturn(Optional.empty());
        when(boardRepository.findByChunk("world", 10, 20)).thenReturn(Optional.empty());
    }


    @StorageTest
    @DisplayName("map on persists territory title preference")
    void mapOnEnablesTerritoryTitles() throws StorageException {
        final PlayerModel model = new PlayerModel(uuid.toString());
        when(playerRepository.findOrCreate(uuid.toString())).thenReturn(model);


        cmd.execute(ctx("on"));


        verify(playerRepository).save(model);
        verify(player).sendMessage(argThat(componentContains("enabled")));
    }


    @StorageTest
    @DisplayName("map once renders stable symbol legend")
    void mapOnceShowsStableLegendSymbol() {
        cmd.execute(ctx("once"));
        verify(player, atLeastOnce()).sendMessage(argThat(componentContains("Legend")));
        verify(player, atLeastOnce()).sendMessage(argThat(componentContains("■")));
    }


    @StorageTest
    @DisplayName("map once default radius uses configured radius")
    void mapOnceDefaultRadiusUsesConfigValue() {
        cmd.execute(ctx("once"));
        verify(player, atLeastOnce()).sendMessage(argThat((Component c) -> hasClaimAtClickFor(c, 8, 20)));
    }


    @StorageTest
    @DisplayName("map rejects excessive radius before reading claims")
    void mapRejectsExcessiveRadius() throws StorageException {
        cmd.execute(ctx("once", "--size=2147483647"));
        verify(boardRepository, org.mockito.Mockito.never()).factionIdAt(
            org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.anyInt());
        verify(player).sendMessage(argThat(componentContains("at most")));
    }

    @StorageTest
    @DisplayName("map once supports --size argument")
    void mapOnceSupportsSizeArgument() {
        cmd.execute(ctx("once", "--size=1"));
        verify(player, atLeastOnce()).sendMessage(argThat((Component c) -> hasClaimAtClickFor(c, 9, 20)));
        verify(player, atLeastOnce()).sendMessage(argThat((Component c) -> hasClaimAtClickFor(c, 11, 20)));
    }


    @StorageTest
    @DisplayName("map once no longer shows z-row suffix")
    void mapOnceNoLongerShowsZRowSuffix() {
        cmd.execute(ctx("once"));
        verify(player, atLeastOnce()).sendMessage(argThat(componentNotContains("z=")));
    }


    @StorageTest
    @DisplayName("map hover text includes explicit Y and Z labels")
    void mapHoverIncludesYAndZLabels() {
        cmd.execute(ctx("once"));
        verify(player, atLeastOnce()).sendMessage(argThat((Component c) -> hasHoverText(c, "Chunk Z: 20")));
        verify(player, atLeastOnce()).sendMessage(argThat((Component c) -> hasHoverText(c, "Player Y: 64")));
    }


    @StorageTest
    @DisplayName("map tiles include hover and click interactions")
    void mapTilesAreInteractive() throws StorageException {
        final String factionId = UUID.randomUUID().toString();
        final BoardEntry boardEntry = new BoardEntry(BoardEntry.buildId("world", 11, 20));
        boardEntry.setFactionId(factionId);
        final FactionModel faction = new FactionModel(factionId);
        faction.setName("Alpha");
        when(boardRepository.factionIdAt("world", 11, 20)).thenReturn(Optional.of(factionId));
        when(factionRepository.find(factionId)).thenReturn(Optional.of(faction));


        cmd.execute(ctx("once"));


        verify(player, atLeastOnce()).sendMessage(argThat((Component c) -> hasInteractiveEvent(c)));
    }


    @StorageTest
    @DisplayName("wilderness tile click runs claim-at command")
    void wildernessTileRunsClaimAt() {
        cmd.execute(ctx("once"));
        verify(player, atLeastOnce()).sendMessage(argThat((Component c) -> hasClaimAtClick(c)));
    }


    private boolean hasInteractiveEvent(final Component component) {
        if (component.clickEvent() != null || component.hoverEvent() != null) {
            return true;
        }
        for (final Component child : component.children()) {
            if (hasInteractiveEvent(child)) {
                return true;
            }
        }
        return false;
    }


    private static String clickValue(final ClickEvent click) {
        return click.payload() instanceof ClickEvent.Payload.Text text ? text.value() : "";
    }

    private boolean hasClaimAtClick(final Component component) {
        final ClickEvent click = component.clickEvent();
        if (click != null && click.action() == ClickEvent.Action.RUN_COMMAND
                && clickValue(click).startsWith("/f claim at ")) {
            return true;
        }
        for (final Component child : component.children()) {
            if (hasClaimAtClick(child)) {
                return true;
            }
        }
        return false;
    }


    private boolean hasClaimAtClickFor(final Component component, final int x, final int z) {
        final ClickEvent click = component.clickEvent();
        if (click != null
            && click.action() == ClickEvent.Action.RUN_COMMAND
            && clickValue(click).equals("/f claim at " + x + " " + z)) {
            return true;
        }
        for (final Component child : component.children()) {
            if (hasClaimAtClickFor(child, x, z)) {
                return true;
            }
        }
        return false;
    }


    private boolean hasHoverText(final Component component, final String text) {
        final HoverEvent<?> hover = component.hoverEvent();
        if (hover != null && hover.value() instanceof Component hoverComponent) {
            final String hoverText = PlainTextComponentSerializer.plainText().serialize(hoverComponent);
            if (hoverText.contains(text)) {
                return true;
            }
        }
        for (final Component child : component.children()) {
            if (hasHoverText(child, text)) {
                return true;
            }
        }
        return false;
    }


    private static org.mockito.ArgumentMatcher<Component> componentNotContains(final String text) {
        return comp -> !net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
            .plainText().serialize(comp).contains(text);
    }
}
