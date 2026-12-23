package com.pvpindex.factions.data;

import com.github.ezframework.jaloquent.store.sql.DataSourceJdbcStore;
import javax.sql.DataSource;
import com.pvpindex.factions.data.repository.AuditLogRepository;
import com.pvpindex.factions.data.repository.BankTransactionRepository;
import com.pvpindex.factions.data.repository.BoardRepository;
import com.pvpindex.factions.data.repository.FactionInboxRepository;
import com.pvpindex.factions.data.repository.FactionRepository;
import com.pvpindex.factions.data.repository.InvitationRepository;
import com.pvpindex.factions.data.repository.PlayerRepository;
import com.pvpindex.factions.data.repository.PowerHistoryRepository;
import com.pvpindex.factions.data.repository.RankRepository;
import com.pvpindex.factions.data.repository.RaidStateRepository;
import com.pvpindex.factions.data.repository.MergeRequestRepository;
import com.pvpindex.factions.data.repository.TeamChestRepository;
import com.pvpindex.factions.data.repository.WarpRepository;

/**
 * Convenience container that holds all repository instances.
 *
 * <p>Constructed once in {@code PvPIndexFactions#onEnable()} after the
 * {@link DatabaseManager} is initialized, then passed to every service that
 * needs persistence access.
 */
public class Repositories {

    private final com.pvpindex.factions.data.repository.CompetitionRepository competition;
    private final DirtyFactions dirtyFactions = new DirtyFactions();
    private final FactionRepository factions;
    private final com.pvpindex.factions.data.repository.FactionMissionRepository missions;
    private final com.pvpindex.factions.data.repository.FactionUpgradeRepository upgrades;
    private final PlayerRepository players;
    private final BoardRepository board;
    private final WarpRepository warps;
    private final InvitationRepository invitations;
    private final RankRepository ranks;
    private final BankTransactionRepository bankTransactions;
    private final PowerHistoryRepository powerHistory;
    private final FactionInboxRepository inbox;
    private final AuditLogRepository auditLogs;
    private final MergeRequestRepository mergeRequests;
    private final TeamChestRepository teamChests;
    private final RaidStateRepository raidStates;

    public Repositories(final DataSourceJdbcStore store) {
        this(store, null);
    }

    public Repositories(final DataSourceJdbcStore store, final DataSource dataSource) {
        this.competition = new com.pvpindex.factions.data.repository.CompetitionRepository(store);
        this.factions = new FactionRepository(store, dataSource);
        this.missions = new com.pvpindex.factions.data.repository.FactionMissionRepository(store, dataSource);
        this.upgrades = new com.pvpindex.factions.data.repository.FactionUpgradeRepository(store);
        this.players = new PlayerRepository(store, dataSource);
        this.board = new BoardRepository(store);
        this.warps = new WarpRepository(store);
        this.invitations = new InvitationRepository(store);
        this.ranks = new RankRepository(store);
        this.bankTransactions = new BankTransactionRepository(store);
        this.powerHistory = new PowerHistoryRepository(store);
        this.inbox = new FactionInboxRepository(store);
        this.auditLogs = new AuditLogRepository(store);
        this.mergeRequests = new MergeRequestRepository(store);
        this.teamChests = new TeamChestRepository(store);
        this.raidStates = new RaidStateRepository(store);
        this.factions.trackChanges(dirtyFactions);
        this.players.trackChanges(dirtyFactions);
        this.board.trackChanges(dirtyFactions);
        this.ranks.trackChanges(dirtyFactions);
    }

    public com.pvpindex.factions.data.repository.CompetitionRepository competition() { return competition; }

    public DirtyFactions dirtyFactions() {
        return dirtyFactions;
    }

    public RaidStateRepository raidStates() {
        return raidStates;
    }

    public com.pvpindex.factions.data.repository.FactionUpgradeRepository upgrades() {
        return upgrades;
    }

    public com.pvpindex.factions.data.repository.FactionMissionRepository missions() { return missions; }

    public FactionRepository factions() {
        return factions;
    }

    public PlayerRepository players() {
        return players;
    }

    public BoardRepository board() {
        return board;
    }

    public WarpRepository warps() {
        return warps;
    }

    public InvitationRepository invitations() {
        return invitations;
    }

    public RankRepository ranks() {
        return ranks;
    }

    public BankTransactionRepository bankTransactions() {
        return bankTransactions;
    }

    public PowerHistoryRepository powerHistory() {
        return powerHistory;
    }

    public FactionInboxRepository inbox() {
        return inbox;
    }

    public AuditLogRepository auditLogs() {
        return auditLogs;
    }

    public MergeRequestRepository mergeRequests() {
        return mergeRequests;
    }

    public TeamChestRepository teamChests() {
        return teamChests;
    }
}
