package com.pvpindex.factions.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pvpindex.factions.service.TeamChestService;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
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
@DisplayName("EngineTeamChests")
class EngineTeamChestsTest {

    /**
     * The module default is the subclass mock maker, which cannot stub final methods (Bukkit events)
     * or mock statics. Opt in to the inline maker for those mocks only.
     */
    private static org.mockito.MockSettings inline() {
        return org.mockito.Mockito.withSettings().mockMaker(org.mockito.MockMakers.INLINE);
    }

    private static final String FACTION_ID = "faction-1";
    private static final String CHEST = "main";

    @Mock private TeamChestService service;
    @Mock private Player player;
    @Mock private Inventory inventory;
    @Mock private ItemStack apple;
    @Mock private ItemStack sword;
    @Mock private InventoryView view;
    @Mock private Player other;

    private MockedStatic<Bukkit> bukkit;
    private EngineTeamChests engine;

    @BeforeEach
    void setUp() {
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        bukkit = mockStatic(Bukkit.class, inline());
        bukkit.when(() -> Bukkit.createInventory(any(Player.class), anyInt(), anyString()))
            .thenReturn(inventory);
        when(player.openInventory(inventory)).thenReturn(view);
        when(other.getUniqueId()).thenReturn(UUID.randomUUID());
        when(other.openInventory(inventory)).thenReturn(view);
        when(inventory.getSize()).thenReturn(3);
        engine = new EngineTeamChests(service, Logger.getLogger("test"));
    }

    @AfterEach
    void tearDown() {
        bukkit.close();
    }

    private InventoryCloseEvent closeEvent(final HumanEntity who, final ItemStack... contents) {
        final InventoryCloseEvent event = org.mockito.Mockito.mock(InventoryCloseEvent.class, inline());
        when(inventory.getSize()).thenReturn(contents.length);
        when(inventory.getContents()).thenReturn(contents);
        when(event.getPlayer()).thenReturn(who);
        when(event.getInventory()).thenReturn(inventory);
        return event;
    }

    private void storedChest() {
        when(service.getChestContents(FACTION_ID, CHEST)).thenReturn(Optional.of(List.of()));
        when(service.setChestContents(anyString(), anyString(), anyList())).thenReturn(true);
        when(inventory.getContents()).thenReturn(new ItemStack[] {apple});
    }

    private EngineTeamChests.OpenResult open(final Player who) {
        return engine.openChest(who, FACTION_ID, CHEST, "Chest");
    }

    @Test
    @DisplayName("faction chests cannot be moved while one is open")
    void openChestBlocksMerge() {
        storedChest();
        open(player);

        org.junit.jupiter.api.Assertions.assertTrue(engine.isInUse(FACTION_ID));
        org.junit.jupiter.api.Assertions.assertFalse(engine.runIfIdle(FACTION_ID, () -> true));
        org.junit.jupiter.api.Assertions.assertTrue(engine.runIfIdle("another", () -> true));
    }

    @Test
    @DisplayName("openChest fails and opens nothing when the chest does not exist")
    void openMissingChest() {
        when(service.getChestContents(FACTION_ID, CHEST)).thenReturn(Optional.empty());

        assertEquals(EngineTeamChests.OpenResult.NOT_FOUND, open(player));

        verify(player, never()).openInventory(any(Inventory.class));
    }

    @Test
    @DisplayName("openChest builds a 54-slot inventory, fills it, and opens it")
    void openFillsInventory() {
        when(service.getChestContents(FACTION_ID, CHEST)).thenReturn(Optional.of(List.of(apple, sword)));

        assertEquals(EngineTeamChests.OpenResult.OPENED, open(player));

        bukkit.verify(() -> Bukkit.createInventory(player, 54, "Chest"));
        verify(inventory).setItem(0, apple);
        verify(inventory).setItem(1, sword);
        verify(player).openInventory(inventory);
    }

    @Test
    @DisplayName("stored contents beyond 54 slots are ignored")
    void oversizedContentsTruncated() {
        final List<ItemStack> oversized = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            oversized.add(apple);
        }
        when(service.getChestContents(FACTION_ID, CHEST)).thenReturn(Optional.of(oversized));

        engine.openChest(player, FACTION_ID, CHEST, "Chest");

        verify(inventory, times(54)).setItem(anyInt(), any(ItemStack.class));
        verify(inventory, never()).setItem(eq(54), any(ItemStack.class));
    }

    @Test
    @DisplayName("closing an opened chest persists the inventory contents")
    void closePersists() {
        when(service.getChestContents(FACTION_ID, CHEST)).thenReturn(Optional.of(List.of()));
        when(service.setChestContents(anyString(), anyString(), anyList())).thenReturn(true);
        engine.openChest(player, FACTION_ID, CHEST, "Chest");

        engine.onInventoryClose(closeEvent(player, apple, null, sword));

        @SuppressWarnings("unchecked")
        final ArgumentCaptor<List<ItemStack>> saved = ArgumentCaptor.forClass(List.class);
        verify(service).setChestContents(eq(FACTION_ID), eq(CHEST), saved.capture());
        assertTrue(saved.getValue().equals(java.util.Arrays.asList(apple, null, sword)));
    }

    @Test
    @DisplayName("a second close does not persist again (session consumed)")
    void sessionConsumedOnClose() {
        when(service.getChestContents(FACTION_ID, CHEST)).thenReturn(Optional.of(List.of()));
        when(service.setChestContents(anyString(), anyString(), anyList())).thenReturn(true);
        engine.openChest(player, FACTION_ID, CHEST, "Chest");

        engine.onInventoryClose(closeEvent(player, apple));
        engine.onInventoryClose(closeEvent(player, apple));

        verify(service, times(1)).setChestContents(anyString(), anyString(), anyList());
    }

    @Test
    @DisplayName("closing an unrelated inventory does not persist anything")
    void unrelatedCloseIgnored() {
        engine.onInventoryClose(closeEvent(player, apple));

        verify(service, never()).setChestContents(anyString(), anyString(), anyList());
    }

    @Test
    @DisplayName("close events from non-player entities are ignored")
    void nonPlayerIgnored() {
        final HumanEntity npc = org.mockito.Mockito.mock(HumanEntity.class);

        engine.onInventoryClose(closeEvent(npc, apple));

        verify(service, never()).setChestContents(anyString(), anyString(), anyList());
    }

    @Test
    @DisplayName("a failed save does not throw")
    void failedSaveLogged() {
        when(service.getChestContents(FACTION_ID, CHEST)).thenReturn(Optional.of(List.of()));
        when(service.setChestContents(anyString(), anyString(), anyList())).thenReturn(false);
        engine.openChest(player, FACTION_ID, CHEST, "Chest");

        engine.onInventoryClose(closeEvent(player, apple));

        verify(service).setChestContents(eq(FACTION_ID), eq(CHEST), anyList());
    }

    @Test
    @DisplayName("a second member cannot open a chest that is in use")
    void secondViewerRefused() {
        storedChest();
        open(player);

        assertEquals(EngineTeamChests.OpenResult.IN_USE, open(other));

        verify(other, never()).openInventory(any(Inventory.class));
        verify(service, times(1)).getChestContents(FACTION_ID, CHEST);
    }

    @Test
    @DisplayName("the chest is free again once the viewer closes it")
    void lockReleasedOnClose() {
        storedChest();
        open(player);
        engine.onInventoryClose(closeEvent(player, apple));

        assertEquals(EngineTeamChests.OpenResult.OPENED, open(other));
    }

    @Test
    @DisplayName("a missing chest does not stay locked")
    void lockReleasedWhenMissing() {
        when(service.getChestContents(FACTION_ID, CHEST)).thenReturn(Optional.empty(), Optional.of(List.of()));
        open(player);

        assertEquals(EngineTeamChests.OpenResult.OPENED, open(other));
    }

    @Test
    @DisplayName("a cancelled open does not stay locked or save")
    void lockReleasedWhenCancelled() {
        storedChest();
        when(player.openInventory(inventory)).thenReturn(null);

        assertEquals(EngineTeamChests.OpenResult.CANCELLED, open(player));
        assertEquals(EngineTeamChests.OpenResult.OPENED, open(other));
        verify(service, never()).setChestContents(anyString(), anyString(), anyList());
    }

    @Test
    @DisplayName("reopening saves the previous session before loading again")
    void reopenSavesFirst() {
        storedChest();
        open(player);

        assertEquals(EngineTeamChests.OpenResult.OPENED, open(player));

        final org.mockito.InOrder order = org.mockito.Mockito.inOrder(service);
        order.verify(service).getChestContents(FACTION_ID, CHEST);
        order.verify(service).setChestContents(eq(FACTION_ID), eq(CHEST), anyList());
        order.verify(service).getChestContents(FACTION_ID, CHEST);
    }

    @Test
    @DisplayName("closeAll saves open chests, closes them and releases the lock")
    void closeAllSaves() {
        storedChest();
        bukkit.when(() -> Bukkit.getPlayer(player.getUniqueId())).thenReturn(player);
        open(player);

        engine.closeAll();

        verify(service).setChestContents(eq(FACTION_ID), eq(CHEST), anyList());
        verify(player).closeInventory();
        assertEquals(EngineTeamChests.OpenResult.OPENED, open(other));
    }

    @Test
    @DisplayName("closeAll still saves when the inventory cannot be closed")
    void closeAllSurvivesCloseFailure() {
        storedChest();
        bukkit.when(() -> Bukkit.getPlayer(player.getUniqueId())).thenReturn(player);
        org.mockito.Mockito.doThrow(new IllegalStateException("wrong thread")).when(player).closeInventory();
        open(player);

        engine.closeAll();

        verify(service).setChestContents(eq(FACTION_ID), eq(CHEST), anyList());
    }
}
