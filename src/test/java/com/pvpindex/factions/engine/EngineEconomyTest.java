package com.pvpindex.factions.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.github.ezframework.jaloquent.model.TransactionCallback;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.config.NotificationsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.BankTransactionModel;
import com.pvpindex.factions.data.model.FactionModel;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.repository.BankTransactionRepository;
import com.pvpindex.factions.data.repository.FactionRepository;
import com.pvpindex.factions.data.repository.PlayerRepository;
import com.pvpindex.factions.event.FactionBankTransactionEvent;
import com.pvpindex.factions.integration.vault.VaultEconomy;
import com.pvpindex.factions.scheduler.CancelableTask;
import com.pvpindex.factions.scheduler.TaskScheduler;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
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
@DisplayName("EngineEconomy")
class EngineEconomyTest {

    /**
     * The module default is the subclass mock maker, which cannot stub final methods (Bukkit events)
     * or mock statics. Opt in to the inline maker for those mocks only.
     */
    private static org.mockito.MockSettings inline() {
        return org.mockito.Mockito.withSettings().mockMaker(org.mockito.MockMakers.INLINE);
    }

    private static final Logger LOGGER = Logger.getLogger("test");
    private static final String FACTION_A = "faction-a";
    private static final String FACTION_B = "faction-b";

    @Mock private Plugin plugin;
    @Mock private Repositories repos;
    @Mock private FactionsConfig config;
    @Mock private NotificationsConfig notifications;
    @Mock private VaultEconomy vault;
    @Mock private FactionRepository factions;
    @Mock private PlayerRepository players;
    @Mock private BankTransactionRepository transactions;
    @Mock private PluginManager pluginManager;
    @Mock private Player player;
    @Mock private TaskScheduler scheduler;
    @Mock private CancelableTask timer;

    private final UUID playerUuid = UUID.randomUUID();
    private FactionModel factionA;
    private FactionModel factionB;
    private MockedStatic<Bukkit> bukkit;
    private EngineEconomy engine;

    @BeforeEach
    void setUp() throws Exception {
        bukkit = mockStatic(Bukkit.class, inline());
        bukkit.when(Bukkit::getPluginManager).thenReturn(pluginManager);

        when(repos.factions()).thenReturn(factions);
        when(repos.players()).thenReturn(players);
        when(repos.bankTransactions()).thenReturn(transactions);
        when(config.isBankEnabled()).thenReturn(true);
        when(vault.isEnabled()).thenReturn(true);
        when(player.getUniqueId()).thenReturn(playerUuid);

        factionA = new FactionModel(FACTION_A);
        factionA.setName("Alpha");
        factionA.setBank(100.0);
        factionB = new FactionModel(FACTION_B);
        factionB.setName("Beta");
        factionB.setBank(10.0);
        when(factions.find(FACTION_A)).thenReturn(Optional.of(factionA));
        when(factions.find(FACTION_B)).thenReturn(Optional.of(factionB));
        // Withdrawals require membership and a permitted role.
        factionA.setOwnerId(playerUuid.toString());
        final var owner = new com.pvpindex.factions.data.model.PlayerModel(playerUuid.toString());
        owner.setFactionId(FACTION_A);
        when(players.find(playerUuid.toString())).thenReturn(Optional.of(owner));

        // Run Jaloquent transactions inline.
        doAnswer(inv -> {
            inv.<TransactionCallback>getArgument(0).execute();
            return null;
        }).when(factions).transaction(any(TransactionCallback.class));

        engine = new EngineEconomy(plugin, repos, config, notifications, vault, null, LOGGER);
    }

    @AfterEach
    void tearDown() {
        bukkit.close();
    }

    private BankTransactionModel lastTransaction(final int expectedCount) throws StorageException {
        final ArgumentCaptor<BankTransactionModel> captor = ArgumentCaptor.forClass(BankTransactionModel.class);
        verify(transactions, times(expectedCount)).save(captor.capture());
        return captor.getValue();
    }

    // -------------------------------------------------------------------------
    // Deposit
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("deposit moves money from wallet to bank and records a DEPOSIT transaction")
    void depositSuccess() throws StorageException {
        when(vault.getBalance(player)).thenReturn(50.0);
        when(vault.withdraw(player, 30.0)).thenReturn(true);

        assertTrue(engine.deposit(player, FACTION_A, 30.0));

        assertEquals(130.0, factionA.getBank(), 1e-9);
        verify(factions).save(factionA);
        final BankTransactionModel tx = lastTransaction(1);
        assertEquals("DEPOSIT", tx.getType());
        assertEquals(30.0, tx.getAmount(), 1e-9);
        assertEquals(FACTION_A, tx.getFactionId());
        verify(player).sendMessage(any(Component.class));
    }

    @Test
    @DisplayName("deposit rejects zero and negative amounts without touching anything")
    void depositRejectsNonPositive() throws StorageException {
        assertFalse(engine.deposit(player, FACTION_A, 0.0));
        assertFalse(engine.deposit(player, FACTION_A, -5.0));

        verify(vault, never()).withdraw(any(Player.class), anyDouble());
        verify(factions, never()).save(any(FactionModel.class));
    }

    @Test
    @DisplayName("deposit fails when Vault is unavailable")
    void depositVaultDisabled() throws StorageException {
        when(vault.isEnabled()).thenReturn(false);

        assertFalse(engine.deposit(player, FACTION_A, 10.0));

        verify(factions, never()).save(any(FactionModel.class));
    }

    @Test
    @DisplayName("deposit fails when banks are disabled")
    void depositBanksDisabled() throws StorageException {
        when(config.isBankEnabled()).thenReturn(false);

        assertFalse(engine.deposit(player, FACTION_A, 10.0));

        verify(vault, never()).withdraw(any(Player.class), anyDouble());
    }

    @Test
    @DisplayName("deposit fails for an unknown faction")
    void depositUnknownFaction() throws StorageException {
        when(factions.find("nope")).thenReturn(Optional.empty());

        assertFalse(engine.deposit(player, "nope", 10.0));
    }

    @Test
    @DisplayName("deposit fails when the wallet is too poor")
    void depositInsufficientFunds() throws StorageException {
        when(vault.getBalance(player)).thenReturn(5.0);

        assertFalse(engine.deposit(player, FACTION_A, 10.0));

        verify(vault, never()).withdraw(any(Player.class), anyDouble());
        assertEquals(100.0, factionA.getBank(), 1e-9);
    }

    @Test
    @DisplayName("deposit does not credit the bank if Vault refuses the withdrawal")
    void depositWithdrawFails() throws StorageException {
        when(vault.getBalance(player)).thenReturn(50.0);
        when(vault.withdraw(player, 10.0)).thenReturn(false);

        assertFalse(engine.deposit(player, FACTION_A, 10.0));

        assertEquals(100.0, factionA.getBank(), 1e-9);
        verify(factions, never()).save(any(FactionModel.class));
    }

    @Test
    @DisplayName("a cancelled bank event aborts the deposit before any money moves")
    void depositCancelledByEvent() throws StorageException {
        when(vault.getBalance(player)).thenReturn(50.0);
        doAnswer(inv -> {
            inv.<FactionBankTransactionEvent>getArgument(0).setCancelled(true);
            return null;
        }).when(pluginManager).callEvent(any(FactionBankTransactionEvent.class));

        assertFalse(engine.deposit(player, FACTION_A, 10.0));

        verify(vault, never()).withdraw(any(Player.class), anyDouble());
        assertEquals(100.0, factionA.getBank(), 1e-9);
    }

    @Test
    @DisplayName("listeners may change the deposit amount")
    void depositAmountAdjustedByEvent() throws StorageException {
        when(vault.getBalance(player)).thenReturn(50.0);
        when(vault.withdraw(player, 20.0)).thenReturn(true);
        doAnswer(inv -> {
            inv.<FactionBankTransactionEvent>getArgument(0).setAmount(20.0);
            return null;
        }).when(pluginManager).callEvent(any(FactionBankTransactionEvent.class));

        assertTrue(engine.deposit(player, FACTION_A, 10.0));

        assertEquals(120.0, factionA.getBank(), 1e-9);
    }

    @Test
    @DisplayName("storage failure during deposit returns false")
    void depositStorageFailure() throws StorageException {
        when(vault.getBalance(player)).thenReturn(50.0);
        when(vault.withdraw(player, 10.0)).thenReturn(true);
        org.mockito.Mockito.doThrow(new StorageException("boom")).when(factions).save(any(FactionModel.class));

        assertFalse(engine.deposit(player, FACTION_A, 10.0));
    }

    // -------------------------------------------------------------------------
    // Withdraw
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("withdraw debits the bank, credits the wallet and records WITHDRAW")
    void withdrawSuccess() throws StorageException {
        when(vault.deposit(player, 40.0)).thenReturn(true);

        assertTrue(engine.withdraw(player, FACTION_A, 40.0));

        assertEquals(60.0, factionA.getBank(), 1e-9);
        assertEquals("WITHDRAW", lastTransaction(1).getType());
    }

    @Test
    @DisplayName("withdraw rejects amounts above the bank balance")
    void withdrawInsufficientBank() throws StorageException {
        assertFalse(engine.withdraw(player, FACTION_A, 100.01));

        verify(vault, never()).deposit(any(Player.class), anyDouble());
        assertEquals(100.0, factionA.getBank(), 1e-9);
    }

    @Test
    @DisplayName("withdraw rejects non-positive amounts")
    void withdrawNonPositive() {
        assertFalse(engine.withdraw(player, FACTION_A, 0.0));
        assertFalse(engine.withdraw(player, FACTION_A, -1.0));
    }

    @Test
    @DisplayName("withdraw rolls the bank back when Vault cannot credit the player")
    void withdrawRollsBack() throws StorageException {
        when(vault.deposit(player, 40.0)).thenReturn(false);

        assertFalse(engine.withdraw(player, FACTION_A, 40.0));

        assertEquals(100.0, factionA.getBank(), 1e-9);
        verify(transactions, never()).save(any(BankTransactionModel.class));
    }

    @Test
    @DisplayName("withdraw fails when Vault is unavailable or the faction is unknown")
    void withdrawUnavailable() {
        assertFalse(engine.withdraw(player, "nope", 1.0));
        when(vault.isEnabled()).thenReturn(false);
        assertFalse(engine.withdraw(player, FACTION_A, 1.0));
    }

    @Test
    @DisplayName("a cancelled event aborts the withdrawal")
    void withdrawCancelledByEvent() throws StorageException {
        doAnswer(inv -> {
            inv.<FactionBankTransactionEvent>getArgument(0).setCancelled(true);
            return null;
        }).when(pluginManager).callEvent(any(FactionBankTransactionEvent.class));

        assertFalse(engine.withdraw(player, FACTION_A, 10.0));

        assertEquals(100.0, factionA.getBank(), 1e-9);
    }

    // -------------------------------------------------------------------------
    // Transfer
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("transfer moves money between banks and writes OUT and IN records")
    void transferSuccess() throws StorageException {
        assertTrue(engine.transfer(playerUuid, FACTION_A, FACTION_B, 25.0));

        assertEquals(75.0, factionA.getBank(), 1e-9);
        assertEquals(35.0, factionB.getBank(), 1e-9);
        final ArgumentCaptor<BankTransactionModel> captor = ArgumentCaptor.forClass(BankTransactionModel.class);
        verify(transactions, times(2)).save(captor.capture());
        assertEquals("TRANSFER_OUT", captor.getAllValues().get(0).getType());
        assertEquals("TRANSFER_IN", captor.getAllValues().get(1).getType());
        verify(pluginManager).callEvent(any(FactionBankTransactionEvent.class));
    }

    @Test
    @DisplayName("transfer fails without changes when the source is short of funds")
    void transferInsufficient() throws StorageException {
        assertFalse(engine.transfer(playerUuid, FACTION_B, FACTION_A, 50.0));

        assertEquals(10.0, factionB.getBank(), 1e-9);
        assertEquals(100.0, factionA.getBank(), 1e-9);
        verify(factions, never()).save(any(FactionModel.class));
    }

    @Test
    @DisplayName("transfer fails when either faction is missing")
    void transferMissingFaction() throws StorageException {
        when(factions.find("nope")).thenReturn(Optional.empty());

        assertFalse(engine.transfer(playerUuid, FACTION_A, "nope", 5.0));
        assertFalse(engine.transfer(playerUuid, "nope", FACTION_A, 5.0));

        assertEquals(100.0, factionA.getBank(), 1e-9);
    }

    @Test
    @DisplayName("transfer rejects non-positive amounts and unavailable economy")
    void transferGuards() throws StorageException {
        assertFalse(engine.transfer(playerUuid, FACTION_A, FACTION_B, 0.0));
        assertFalse(engine.transfer(playerUuid, FACTION_A, FACTION_B, -3.0));
        when(vault.isEnabled()).thenReturn(false);
        assertFalse(engine.transfer(playerUuid, FACTION_A, FACTION_B, 3.0));
        verify(factions, never()).transaction(any(TransactionCallback.class));
    }

    @Test
    @DisplayName("transfer returns false when the transaction blows up with a storage error")
    void transferStorageFailure() throws StorageException {
        org.mockito.Mockito.doThrow(new StorageException("boom")).when(factions)
            .transaction(any(TransactionCallback.class));

        assertFalse(engine.transfer(playerUuid, FACTION_A, FACTION_B, 5.0));
    }

    // -------------------------------------------------------------------------
    // Tax
    // -------------------------------------------------------------------------

    private void taxConfig(final double rate, final double minBank, final double minCharge) {
        when(config.isTaxEnabled()).thenReturn(true);
        when(config.getTaxRate()).thenReturn(rate);
        when(config.getTaxMinBankBalance()).thenReturn(minBank);
        when(config.getTaxMinChargeAmount()).thenReturn(minCharge);
    }

    @Test
    @DisplayName("tax charges rate * bank to each normal faction and records TAX transactions")
    void taxCharges() throws StorageException {
        taxConfig(0.10, 0.0, 0.0);
        factionB.setBank(50.0);
        when(factions.findAll()).thenReturn(List.of(factionA, factionB));

        assertEquals(2, engine.applyFactionTaxesNow());

        assertEquals(90.0, factionA.getBank(), 1e-9);
        assertEquals(45.0, factionB.getBank(), 1e-9);
        final ArgumentCaptor<BankTransactionModel> captor = ArgumentCaptor.forClass(BankTransactionModel.class);
        verify(transactions, times(2)).save(captor.capture());
        assertEquals("TAX", captor.getAllValues().get(0).getType());
        assertEquals(10.0, captor.getAllValues().get(0).getAmount(), 1e-9);
    }

    @Test
    @DisplayName("tax amounts are rounded to cents")
    void taxRounded() throws StorageException {
        taxConfig(0.0333, 0.0, 0.0);
        factionA.setBank(123.45);
        when(factions.findAll()).thenReturn(List.of(factionA));

        engine.applyFactionTaxesNow();

        // 123.45 * 0.0333 = 4.1109 -> 4.11
        assertEquals(119.34, factionA.getBank(), 1e-9);
    }

    @Test
    @DisplayName("factions at or below the minimum bank balance are not taxed")
    void taxMinBank() throws StorageException {
        taxConfig(0.10, 100.0, 0.0);
        when(factions.findAll()).thenReturn(List.of(factionA));

        assertEquals(0, engine.applyFactionTaxesNow());

        assertEquals(100.0, factionA.getBank(), 1e-9);
    }

    @Test
    @DisplayName("charges below the minimum charge amount are skipped")
    void taxMinCharge() throws StorageException {
        taxConfig(0.01, 0.0, 5.0);
        when(factions.findAll()).thenReturn(List.of(factionA)); // 1.00 < 5.00

        assertEquals(0, engine.applyFactionTaxesNow());

        assertEquals(100.0, factionA.getBank(), 1e-9);
    }

    @Test
    @DisplayName("a tax rate above 100% can never push the bank negative")
    void taxCappedAtBalance() throws StorageException {
        taxConfig(2.0, 0.0, 0.0);
        when(factions.findAll()).thenReturn(List.of(factionA));

        engine.applyFactionTaxesNow();

        assertEquals(0.0, factionA.getBank(), 1e-9);
        assertEquals(100.0, lastTransaction(1).getAmount(), 1e-9);
    }

    @Test
    @DisplayName("safezone, warzone and wilderness are never taxed")
    void taxSkipsSystemFactions() throws StorageException {
        taxConfig(0.10, 0.0, 0.0);
        final FactionModel safezone = new FactionModel(FactionModel.SAFEZONE_ID);
        safezone.setBank(1000.0);
        when(factions.findAll()).thenReturn(List.of(safezone));

        assertEquals(0, engine.applyFactionTaxesNow());

        assertEquals(1000.0, safezone.getBank(), 1e-9);
    }

    @Test
    @DisplayName("tax does nothing when disabled, when banks are off or when the rate is zero")
    void taxDisabled() throws StorageException {
        taxConfig(0.10, 0.0, 0.0);
        when(factions.findAll()).thenReturn(List.of(factionA));

        when(config.isTaxEnabled()).thenReturn(false);
        assertEquals(0, engine.applyFactionTaxesNow());
        when(config.isTaxEnabled()).thenReturn(true);
        when(config.isBankEnabled()).thenReturn(false);
        assertEquals(0, engine.applyFactionTaxesNow());
        when(config.isBankEnabled()).thenReturn(true);
        when(config.getTaxRate()).thenReturn(0.0);
        assertEquals(0, engine.applyFactionTaxesNow());

        assertEquals(100.0, factionA.getBank(), 1e-9);
    }

    @Test
    @DisplayName("members with bank-tax notifications get the charge message when enabled")
    void taxNotifiesMembers() throws StorageException {
        taxConfig(0.10, 0.0, 0.0);
        when(notifications.isEconomyTaxNotifyMembers()).thenReturn(true);
        when(factions.findAll()).thenReturn(List.of(factionA));
        final PlayerModel member = new PlayerModel(playerUuid.toString());
        final PlayerModel muted = new PlayerModel(UUID.randomUUID().toString());
        muted.setBankTaxNotifications(false);
        when(players.findByFactionId(FACTION_A)).thenReturn(List.of(member, muted));
        when(player.isOnline()).thenReturn(true);
        bukkit.when(() -> Bukkit.getPlayer(playerUuid)).thenReturn(player);

        engine.applyFactionTaxesNow();

        verify(player).sendMessage(any(Component.class));
    }

    @Test
    @DisplayName("no member notification is sent when tax notifications are off")
    void taxNoNotification() throws StorageException {
        taxConfig(0.10, 0.0, 0.0);
        when(notifications.isEconomyTaxNotifyMembers()).thenReturn(false);
        when(factions.findAll()).thenReturn(List.of(factionA));

        engine.applyFactionTaxesNow();

        verify(players, never()).findByFactionId(FACTION_A);
    }

    @Test
    @DisplayName("storage failure during the tax pass is contained")
    void taxStorageFailure() throws StorageException {
        taxConfig(0.10, 0.0, 0.0);
        when(factions.findAll()).thenThrow(new StorageException("boom"));

        assertEquals(0, engine.applyFactionTaxesNow());
    }

    // -------------------------------------------------------------------------
    // Tax scheduler
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("the tax timer is scheduled with the configured interval in ticks")
    void schedulerStarts() {
        when(config.isTaxEnabled()).thenReturn(true);
        when(config.getTaxIntervalHours()).thenReturn(2);
        when(config.getTaxRate()).thenReturn(0.1);
        when(scheduler.scheduleAsyncTimer(any(Runnable.class), anyLong(), anyLong())).thenReturn(timer);

        engine.startTaxScheduler(scheduler);

        final long ticks = 2L * 60L * 60L * 20L;
        verify(scheduler).scheduleAsyncTimer(any(Runnable.class), org.mockito.ArgumentMatchers.eq(ticks),
            org.mockito.ArgumentMatchers.eq(ticks));
    }

    @Test
    @DisplayName("the tax timer is not scheduled when tax is disabled")
    void schedulerSkippedWhenDisabled() {
        when(config.isTaxEnabled()).thenReturn(false);

        engine.startTaxScheduler(scheduler);

        verify(scheduler, never()).scheduleAsyncTimer(any(Runnable.class), anyLong(), anyLong());
    }

    @Test
    @DisplayName("restarting cancels the previous timer and stop cancels the current one")
    void schedulerRestartAndStop() {
        when(config.isTaxEnabled()).thenReturn(true);
        when(config.getTaxIntervalHours()).thenReturn(1);
        when(scheduler.scheduleAsyncTimer(any(Runnable.class), anyLong(), anyLong())).thenReturn(timer);

        engine.startTaxScheduler(scheduler);
        engine.startTaxScheduler(scheduler);
        verify(timer, times(1)).cancel();

        engine.stopTaxScheduler();
        verify(timer, times(2)).cancel();
    }
}
