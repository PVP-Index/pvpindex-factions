package com.pvpindex.factions.data.repository;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.github.ezframework.jaloquent.model.TableRegistry;
import com.github.ezframework.jaloquent.store.sql.DataSourceJdbcStore;
import com.github.ezframework.javaquerybuilder.query.builder.QueryBuilder;
import com.pvpindex.factions.data.model.AutoTerritoryMode;
import com.pvpindex.factions.data.model.PlayerModel;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import javax.sql.DataSource;
import java.util.Optional;
import java.util.Objects;
import java.util.Set;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Repository for {@link PlayerModel} instances.
 */
public class PlayerRepository extends CachedModelRepository<PlayerModel> {

    private final DataSource dataSource;
    private volatile Map<String, FactionMetrics> leaderboardMetrics = Map.of();
    private volatile long leaderboardExpires;

    private record SummaryEntry(FactionMetrics metrics, long expires, long epoch) {
    }

    private final Map<String, SummaryEntry> summaries = new LinkedHashMap<>(16, 0.75f, true);
    private long summaryGeneration;

    public int displayCacheSize() {
        synchronized (summaries) {
            return summaries.size();
        }
    }

    private void invalidateSummaries(final String... ids) {
        synchronized (summaries) {
            summaryGeneration++;
            if (ids.length == 0) {
                summaries.clear();
            } else {
                for (final String id : ids) {
                    summaries.remove(id);
                }
            }
        }
    }

    /** Short-lived display summary. Protection decisions must use live metrics instead. */
    public FactionMetrics displayMetrics(final String factionId) throws StorageException {
        if (inTransaction()) {
            return liveMetrics(factionId, 0);
        }
        final long epoch = transactionEpoch();
        final long now = System.nanoTime();
        final long generation;
        synchronized (summaries) {
            final SummaryEntry entry = summaries.get(factionId);
            if (entry != null && entry.epoch() == epoch && now - entry.expires() < 0) {
                return entry.metrics();
            }
            generation = summaryGeneration;
        }
        final FactionMetrics metrics = liveMetrics(factionId, 0);
        synchronized (summaries) {
            if (generation == summaryGeneration && epoch == transactionEpoch()) {
                summaries.put(factionId, new SummaryEntry(metrics, System.nanoTime() + TimeUnit.SECONDS.toNanos(2), epoch));
                if (summaries.size() > 8192) {
                    summaries.remove(summaries.keySet().iterator().next());
                }
            }
        }
        return metrics;
    }

    /** Read current faction membership and power for a decision. */
    public FactionMetrics liveMetrics(final String factionId, final long cutoff) throws StorageException {
        return factionMetrics(cutoff, Set.of(factionId)).getOrDefault(factionId, new FactionMetrics(0, 0, 0));
    }

    /** Advance activity timestamps without overwriting other player fields. */
    public void touchActivity(final Set<String> ids, final long timestamp) throws StorageException {
        if (ids.isEmpty()) {
            return;
        }
        if (dataSource == null) {
            for (final String id : ids) {
                final PlayerModel player = find(id).orElse(null);
                if (player != null && player.getLastActivity() < timestamp) {
                    player.setLastActivity(timestamp);
                    save(player);
                }
            }
            return;
        }
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                 "UPDATE players SET last_activity = ? WHERE id = ? AND last_activity < ?")) {
            for (final String id : ids) {
                statement.setLong(1, timestamp);
                statement.setString(2, id);
                statement.setLong(3, timestamp);
                statement.addBatch();
            }
            statement.executeBatch();
        } catch (SQLException e) {
            throw new StorageException("Failed to update player activity", e);
        } finally {
            ids.forEach(this::invalidate);
            invalidateSummaries();
        }
    }


    public PlayerRepository(final DataSourceJdbcStore store) {
        this(store, null);
    }

    public PlayerRepository(final DataSourceJdbcStore store, final DataSource dataSource) {
        super(store, PlayerModel.PREFIX, PlayerModel::empty, 16384);
        this.dataSource = dataSource;
        TableRegistry.register(PlayerModel.PREFIX, "players", PlayerModel.COLUMNS);
    }

    @Override
    public void save(final PlayerModel player) throws StorageException {
        final PlayerModel previous = dirtyFactions == null ? null : find(player.getId()).orElse(null);
        super.save(player);
        if (previous == null || !Objects.equals(previous.getFactionId(), player.getFactionId())
                || previous.getPower() != player.getPower()) {
            invalidateSummaries(previous == null ? null : previous.getFactionId(), player.getFactionId());
        }
        if (dirtyFactions != null && (previous == null
                || !Objects.equals(previous.getFactionId(), player.getFactionId())
                || previous.getPower() != player.getPower() || previous.getLastActivity() != player.getLastActivity())) {
            if (previous != null) {
                dirtyFactions.mark(previous.getFactionId());
            }
            dirtyFactions.mark(player.getFactionId());
        }
    }

    @Override
    public void delete(final String id) throws StorageException {
        try {
            super.delete(id);
        } finally {
            invalidateSummaries();
        }
    }

    @Override
    public void deleteAll(final List<String> ids) throws StorageException {
        try {
            super.deleteAll(ids);
        } finally {
            invalidateSummaries();
        }
    }

    @Override
    public void deleteWhere(final String column, final Object value) throws StorageException {
        try {
            super.deleteWhere(column, value);
        } finally {
            invalidateSummaries();
        }
    }

    @Override
    public void deleteWhere(final com.github.ezframework.javaquerybuilder.query.Query query) throws StorageException {
        try {
            super.deleteWhere(query);
        } finally {
            invalidateSummaries();
        }
    }

    @Override
    public void deleteWhereInSubquery(final String column,
            final com.github.ezframework.javaquerybuilder.query.Query query) throws StorageException {
        try {
            super.deleteWhereInSubquery(column, query);
        } finally {
            invalidateSummaries();
        }
    }

    @Override
    public void deleteWhereExists(final com.github.ezframework.javaquerybuilder.query.Query query) throws StorageException {
        try {
            super.deleteWhereExists(query);
        } finally {
            invalidateSummaries();
        }
    }

    /** Read member identifiers without loading full player models. */
    public List<String> findIdsByFactionId(final String factionId) throws StorageException {
        if (dataSource == null || inTransaction()) {
            return findByFactionId(factionId).stream().map(PlayerModel::getId).toList();
        }
        final List<String> ids = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT id FROM players WHERE faction_id = ?")) {
            statement.setString(1, factionId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    ids.add(result.getString(1));
                }
            }
        } catch (SQLException e) {
            throw new StorageException("Failed to load faction member identifiers", e);
        }
        return ids;
    }

    /** Count current members without materializing their models. */
    public int countByFactionId(final String factionId) throws StorageException {
        if (dataSource == null || inTransaction()) {
            return findByFactionId(factionId).size();
        }
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*) FROM players WHERE faction_id = ?")) {
            statement.setString(1, factionId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        } catch (SQLException e) {
            throw new StorageException("Failed to count faction members", e);
        }
    }

    public record FactionMetrics(int members, double power, double activePower) {
        public FactionMetrics add(final PlayerModel player, final long cutoff) {
            final long last = player.getLastActivity();
            return new FactionMetrics(members + 1, power + player.getPower(),
                activePower + (cutoff <= 0 || last <= 0 || last >= cutoff ? player.getPower() : 0));
        }
    }

    /** Count recently active members in one grouped query. */
    public Map<String, Integer> activeMemberCounts(final long cutoff) throws StorageException {
        final Map<String, Integer> result = new HashMap<>();
        if (dataSource == null) {
            for (final var player : findAll()) {
                if (player.isInFaction() && player.getLastActivity() >= cutoff) {
                    result.merge(player.getFactionId(), 1, Integer::sum);
                }
            }
            return result;
        }
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement("SELECT faction_id, COUNT(*) FROM players "
                 + "WHERE faction_id IS NOT NULL AND faction_id <> '' "
                 + "AND last_activity >= ? GROUP BY faction_id")) {
            statement.setLong(1, cutoff);
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.put(rows.getString(1), rows.getInt(2));
                }
            }
        } catch (SQLException e) {
            throw new StorageException("Failed to count active faction members", e);
        }
        return result;
    }

    /** Aggregate membership in one query. A zero cutoff includes all members in active power. */
    public Map<String, FactionMetrics> factionMetrics(final long cutoff) throws StorageException {
        return factionMetrics(cutoff, null);
    }

    /** Aggregate only the requested factions, in bounded SQL batches. */
    public Map<String, FactionMetrics> factionMetrics(final long cutoff, final Set<String> ids)
            throws StorageException {
        final Map<String, FactionMetrics> result = new HashMap<>();
        if (ids != null && ids.isEmpty()) {
            return result;
        }
        if (ids != null && ids.size() > 500) {
            final List<String> list = new ArrayList<>(ids);
            for (int i = 0; i < list.size(); i += 500) {
                result.putAll(factionMetrics(cutoff, Set.copyOf(list.subList(i, Math.min(i + 500, list.size())))));
            }
            return result;
        }
        if (dataSource == null) {
            final List<PlayerModel> players = new ArrayList<>();
            if (ids == null) {
                players.addAll(findAll());
            } else {
                for (final String id : ids) {
                    players.addAll(findByFactionId(id));
                }
            }
            for (final PlayerModel player : players) {
                if (player.isInFaction()) {
                    result.compute(player.getFactionId(), (id, old) ->
                        (old == null ? new FactionMetrics(0, 0, 0) : old).add(player, cutoff));
                }
            }
            return result;
        }
        final String filter = ids == null ? "" : " AND faction_id IN ("
            + String.join(",", java.util.Collections.nCopies(ids.size(), "?")) + ")";
        final String sql = "SELECT faction_id, COUNT(*), SUM(power), "
            + "SUM(CASE WHEN last_activity = 0 OR last_activity >= ? THEN power ELSE 0 END) "
            + "FROM players WHERE faction_id IS NOT NULL AND faction_id <> ''"
            + filter + " GROUP BY faction_id";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, cutoff);
            if (ids != null) {
                int index = 2;
                for (final String id : ids) {
                    statement.setString(index++, id);
                }
            }
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    result.put(rows.getString(1), new FactionMetrics(
                        rows.getInt(2), rows.getDouble(3), rows.getDouble(4)));
                }
            }
        } catch (SQLException e) {
            throw new StorageException("Failed to aggregate faction membership", e);
        }
        return result;
    }

    /** Short-lived statistics for display only. Protection and power checks use live values. */
    public Map<String, FactionMetrics> leaderboardMetrics() throws StorageException {
        final long now = System.nanoTime();
        if (now - leaderboardExpires < 0) {
            return leaderboardMetrics;
        }
        synchronized (this) {
            if (System.nanoTime() - leaderboardExpires >= 0) {
                leaderboardMetrics = Map.copyOf(factionMetrics(0));
                leaderboardExpires = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            }
            return leaderboardMetrics;
        }
    }

    /** Load only players who can still regenerate. */
    public List<PlayerModel> findBelowPower(final double max) throws StorageException {
        return query(new QueryBuilder().whereLessThanOrEquals("power", Math.nextDown(max)).build());
    }

    /** Keyset page of players eligible for regeneration, ordered by immutable player id. */
    public List<PlayerModel> findBelowPowerPage(final double max, final String afterId, final int limit)
            throws StorageException {
        final QueryBuilder query = new QueryBuilder().whereLessThanOrEquals("power", Math.nextDown(max));
        if (afterId != null) {
            query.whereGreaterThan("id", afterId);
        }
        query.orderBy("id", true).limit(Math.max(1, limit));
        return query(query.build());
    }

    /**
     * Find all players that belong to a given faction.
     *
     * @param factionId faction UUID string
     * @return list of member PlayerModels
     * @throws StorageException on database error
     */
    public List<PlayerModel> findByFactionId(final String factionId) throws StorageException {
        return query(new QueryBuilder().whereEquals("faction_id", factionId).build());
    }

    /**
     * Find all players in the database.
     *
     * @return list of all PlayerModels
     * @throws StorageException on database error
     */
    public List<PlayerModel> findAll() throws StorageException {
        return query(new QueryBuilder().build());
    }

    /**
     * Find the PlayerModel for the given player UUID, or insert a fresh one.
     *
     * @param playerUuid player UUID string
     * @return existing or new PlayerModel (not yet saved for new ones)
     * @throws StorageException on database error
     */
    public PlayerModel findOrCreate(final String playerUuid) throws StorageException {
        final Optional<PlayerModel> existing = find(playerUuid);
        if (existing.isPresent()) {
            return ensureWriteSafeDefaults(existing.get());
        }
        return ensureWriteSafeDefaults(new PlayerModel(playerUuid));
    }

    /**
     * Remove all player membership records that belong to the given faction.
     * This does NOT delete the PlayerModel row - it clears the faction_id field.
     *
     * @param factionId faction UUID string
     * @throws StorageException on database error
     */
    public void clearFactionMembers(final String factionId) throws StorageException {
        final List<PlayerModel> members = findByFactionId(factionId);
        for (final PlayerModel member : members) {
            member.setFactionId(null);
            member.setRankId(null);
            save(member);
        }
    }

    private PlayerModel ensureWriteSafeDefaults(final PlayerModel model) {
        if (model.getTitle() == null) {
            model.setTitle("");
        }
        model.setTerritoryTitles(model.hasTerritoryTitles());
        model.setOverriding(model.isOverriding());
        model.setInviteNotifications(model.hasInviteNotifications());
        model.setBankTaxNotifications(model.hasBankTaxNotifications());
        model.setPowerFrozen(model.isPowerFrozen());
        if (model.getLocale() != null && model.getLocale().isBlank()) {
            model.setLocale(null);
        }
        model.setAutoTerritoryMode(model.getAutoTerritoryMode());
        if (model.getAutoTerritoryMode() == null) {
            model.setAutoTerritoryMode(AutoTerritoryMode.OFF);
        }
        return model;
    }
}
