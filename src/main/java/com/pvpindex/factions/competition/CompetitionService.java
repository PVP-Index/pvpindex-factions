package com.pvpindex.factions.competition;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.google.gson.Gson;
import com.pvpindex.factions.competition.CompetitionRecords.PointOwner;
import com.pvpindex.factions.competition.CompetitionRecords.Score;
import com.pvpindex.factions.competition.CompetitionRecords.Season;
import com.pvpindex.factions.competition.CompetitionRecords.War;
import com.pvpindex.factions.competition.CompetitionRecords.WarStatus;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.BankTransactionModel;
import com.pvpindex.factions.data.model.CompetitionStateModel;
import com.pvpindex.factions.service.FactionLocks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Competition state machine. Gameplay updates use memory only. Persistence is batched by flush.
 * All state transitions are serialized, including transitions from different Folia regions.
 */
public final class CompetitionService {
    private final CompetitionConfig config;
    private final Repositories repos;
    private final Logger logger;
    private final boolean bankEnabled;
    private final Gson gson = new Gson();
    private final Map<String, Object> dirty = new LinkedHashMap<>();
    private final Map<String, Season> seasons = new HashMap<>();
    private final Map<String, Map<String, Long>> scores = new HashMap<>();
    private final Map<String, PointOwner> owners = new HashMap<>();
    private final Map<String, War> wars = new HashMap<>();
    private final Map<String, War> openPairs = new HashMap<>();
    private final Map<String, Capture> captures = new HashMap<>();
    private final Map<UUID, Presence> presence = new HashMap<>();
    private final Map<String, Map<UUID, String>> occupants = new HashMap<>();
    private final Map<Chunk, List<String>> chunks = new HashMap<>();
    private final Map<String, CompetitionConfig.Point> points = new HashMap<>();
    private final Map<String, Reward> rewards = new HashMap<>();
    private Season current;
    private long lastTick;
    private final Object flushLock = new Object();

    public record Chunk(String world, int x, int z) { }
    private record Presence(String faction, List<String> points) { }
    private record Capture(String faction, long elapsed, long holdElapsed) { }
    public record Reward(String faction, double amount, boolean paid) { }

    public CompetitionService(final CompetitionConfig config, final Repositories repos, final Logger logger,
            final boolean bankEnabled) {
        this.config = config;
        this.repos = repos;
        this.logger = logger;
        this.bankEnabled = bankEnabled;
        for (final var point : config.points()) {
            points.put(point.id(), point);
            occupants.put(point.id(), new HashMap<>());
            for (int x = point.x() - point.radius(); x <= point.x() + point.radius(); x++) {
                for (int z = point.z() - point.radius(); z <= point.z() + point.radius(); z++) {
                    chunks.computeIfAbsent(new Chunk(point.world(), x, z), ignored -> new ArrayList<>()).add(point.id());
                }
            }
        }
    }


    public CompetitionConfig config() { return config; }

    public synchronized void load(final long now) throws StorageException {
        for (final var row : repos.competition().all()) {
            final String id = row.getId();
            final String data = row.payload();
            if (id.startsWith("season:")) {
                final Season season = gson.fromJson(data, Season.class);
                seasons.put(season.id(), season);
                if (!season.closed()) {
                    if (current != null) {
                        throw new IllegalStateException("Multiple active competition seasons");
                    }
                    current = season;
                }
            } else if (id.startsWith("score:")) {
                final Score score = gson.fromJson(data, Score.class);
                scores.computeIfAbsent(score.season(), ignored -> new HashMap<>()).put(score.faction(), score.points());
            } else if (id.startsWith("point:")) {
                final PointOwner owner = gson.fromJson(data, PointOwner.class);
                owners.put(owner.point(), owner);
            } else if (id.startsWith("war:")) {
                final War war = gson.fromJson(data, War.class);
                wars.put(war.id(), war);
                if (open(war)) {
                    openPairs.put(pair(war.first(), war.second()), war);
                }
            } else if (id.startsWith("reward:")) {
                rewards.put(id, gson.fromJson(data, Reward.class));
            }
        }
        if (current == null) {
            startSeason(now, 0);
        }
        tick(now);
    }

    private void mark(final String id, final Object value) {
        dirty.put(id, value);
    }

    private void startSeason(final long now, final long external) {
        current = new Season(UUID.randomUUID().toString(), now, now + config.seasonMillis(), false, external);
        seasons.put(current.id(), current);
        mark("season:" + current.id(), current);
    }

    public synchronized Season current() { return current; }

    public synchronized List<Season> seasons() {
        return seasons.values().stream().sorted(Comparator.comparingLong(Season::start).reversed()).toList();
    }

    public synchronized List<Score> leaderboard(final String season, final int limit) {
        return scores.getOrDefault(season, Map.of()).entrySet().stream()
            .map(e -> new Score(season, e.getKey(), e.getValue()))
            .sorted(Comparator.comparingLong(Score::points).reversed().thenComparing(Score::faction))
            .limit(Math.max(0, limit)).toList();
    }

    private void addScore(final String faction, final long amount) {
        if (amount <= 0 || current == null) {
            return;
        }
        final var map = scores.computeIfAbsent(current.id(), ignored -> new HashMap<>());
        final long value = map.getOrDefault(faction, 0L) + amount;
        map.put(faction, value);
        mark("score:" + current.id() + ":" + faction, new Score(current.id(), faction, value));
    }

    public synchronized boolean rollover(final long now, final long external) {
        if (current == null || external > 0 && external <= current.externalReset()) {
            return false;
        }
        final Season closed = new Season(current.id(), current.start(), now, true, current.externalReset());
        seasons.put(closed.id(), closed);
        mark("season:" + closed.id(), closed);
        final var ranking = leaderboard(closed.id(), config.rewards().size());
        for (int i = 0; i < ranking.size(); i++) {
            final double amount = config.rewards().get(i);
            if (amount > 0) {
                final String id = "reward:" + closed.id() + ":" + ranking.get(i).faction();
                final Reward reward = new Reward(ranking.get(i).faction(), amount, false);
                rewards.put(id, reward);
                mark(id, reward);
            }
        }
        if (config.resetPoints()) {
            for (final var owner : new ArrayList<>(owners.values())) {
                setOwner(owner.point(), null, now);
            }
            captures.clear();
        }
        if (config.endWars()) {
            for (final var war : new ArrayList<>(openPairs.values())) {
                saveWar(war.status(WarStatus.CANCELLED, now, null));
            }
        }
        startSeason(now, external > 0 ? external : closed.externalReset());
        return true;
    }

    private void setOwner(final String point, final String faction, final long now) {
        final PointOwner owner = new PointOwner(point, faction, now);
        owners.put(point, owner);
        mark("point:" + point, owner);
    }

    /** Called only when a player changes chunk or faction. No database access occurs here. */
    public synchronized void move(final UUID player, final String faction, final Chunk chunk) {
        final Presence old = presence.remove(player);
        if (old != null) {
            for (final String point : old.points()) {
                occupants.get(point).remove(player);
            }
        }
        final List<String> at = chunks.get(chunk);
        if (faction == null || at == null || at.isEmpty()) {
            return;
        }
        presence.put(player, new Presence(faction, at));
        for (final String point : at) {
            occupants.get(point).put(player, faction);
        }
    }

    public synchronized void remove(final UUID player) { move(player, null, null); }

    public synchronized boolean tracks(final Chunk chunk) { return chunks.containsKey(chunk); }

    public synchronized void tick(final long now) {
        if (current != null && now >= current.end()) {
            rollover(now, 0);
        }
        for (final var war : new ArrayList<>(openPairs.values())) {
            if (now >= war.ends()) {
                if (war.status() == WarStatus.PENDING) {
                    saveWar(war.status(WarStatus.EXPIRED, now, null));
                } else {
                    finish(war, now);
                }
            }
        }
        final long delta = lastTick == 0 ? 0 : Math.max(0, Math.min(5000, now - lastTick));
        lastTick = now;
        for (final var point : points.values()) {
            final var present = occupants.get(point.id()).values();
            final Map<String, Integer> counts = new HashMap<>();
            for (final String faction : present) {
                counts.merge(faction, 1, Integer::sum);
            }
            final Capture previous = captures.getOrDefault(point.id(), new Capture(null, 0, 0));
            if (counts.size() != 1) {
                captures.put(point.id(), new Capture(null, 0, 0));
                continue;
            }
            final var entry = counts.entrySet().iterator().next();
            final String faction = entry.getKey();
            if (entry.getValue() < point.minimum()) {
                captures.put(point.id(), new Capture(null, 0, 0));
                continue;
            }
            final PointOwner owner = owners.get(point.id());
            if (owner != null && faction.equals(owner.faction())) {
                final long elapsed = (faction.equals(previous.faction()) ? previous.holdElapsed() : 0) + delta;
                final long interval = point.holdSeconds() * 1000L;
                final long periods = elapsed / interval;
                if (periods > 0) {
                    addScore(faction, periods * point.holdReward());
                }
                captures.put(point.id(), new Capture(faction, 0, elapsed % interval));
            } else {
                final long elapsed = (faction.equals(previous.faction()) ? previous.elapsed() : 0) + delta;
                if (elapsed >= point.seconds() * 1000L) {
                    final boolean scoreCapture = owner == null || owner.faction() == null
                        || now - owner.since() >= config.captureCooldown();
                    setOwner(point.id(), faction, now);
                    if (scoreCapture) {
                        addScore(faction, point.captureReward());
                        if (owner != null && owner.faction() != null) {
                            warCapture(faction, owner.faction(), now);
                        }
                    }
                    captures.put(point.id(), new Capture(faction, 0, 0));
                } else {
                    captures.put(point.id(), new Capture(faction, elapsed, 0));
                }
            }
        }
    }

    public synchronized List<String> mapCell(final Chunk chunk) {
        return List.copyOf(chunks.getOrDefault(chunk, List.of()));
    }

    public record PointView(String id, String owner, String capturing, long elapsedMillis, int requiredSeconds,
                            int factions) { }

    public synchronized List<PointView> points() {
        return points.values().stream().sorted(Comparator.comparing(CompetitionConfig.Point::id)).map(p -> {
            final var owner = owners.get(p.id());
            final var cap = captures.get(p.id());
            return new PointView(p.id(), owner == null ? null : owner.faction(),
                cap == null ? null : cap.faction(), cap == null ? 0 : cap.elapsed(), p.seconds(),
                (int) occupants.get(p.id()).values().stream().distinct().count());
        }).toList();
    }

    private static String pair(final String a, final String b) {
        return a.compareTo(b) < 0 ? a + ":" + b : b + ":" + a;
    }

    private static boolean open(final War war) {
        return war.status() == WarStatus.PENDING || war.status() == WarStatus.ACTIVE;
    }

    private void saveWar(final War war) {
        wars.put(war.id(), war);
        final String key = pair(war.first(), war.second());
        if (open(war)) {
            openPairs.put(key, war);
        } else {
            openPairs.remove(key);
        }
        mark("war:" + war.id(), war);
    }

    /** Returns an error message, or null on success. */
    public synchronized String declare(final String from, final String to, final long now) {
        if (from.equals(to)) {
            return "A faction cannot declare war on itself.";
        }
        final String key = pair(from, to);
        if (openPairs.containsKey(key)) {
            return "A war or declaration already exists between these factions.";
        }
        if (wars.values().stream().anyMatch(w -> pair(w.first(), w.second()).equals(key)
                && !open(w) && now < w.ends() + config.warCooldown())) {
            return "These factions are still on war cooldown.";
        }
        saveWar(new War(UUID.randomUUID().toString(), from, to, WarStatus.PENDING, now,
            now + config.acceptDuration(), 0, 0, null, Map.of()));
        return null;
    }

    public synchronized String respond(final String faction, final String other, final boolean accept, final long now) {
        final War war = openPairs.get(pair(faction, other));
        if (war == null || war.status() != WarStatus.PENDING || !war.second().equals(faction) || now >= war.ends()) {
            return "No incoming declaration from that faction.";
        }
        saveWar(war.status(accept ? WarStatus.ACTIVE : WarStatus.DECLINED,
            accept ? now + config.warDuration() : now, null));
        return null;
    }

    public synchronized void kill(final String attacker, final String victim, final UUID killer,
            final UUID killed, final long now) {
        if (attacker == null || victim == null || attacker.equals(victim)) {
            return;
        }
        final War war = openPairs.get(pair(attacker, victim));
        if (war == null || war.status() != WarStatus.ACTIVE || now >= war.ends()) {
            return;
        }
        final String key = killer.compareTo(killed) < 0 ? killer + ":" + killed : killed + ":" + killer;
        final var recent = new HashMap<>(war.kills());
        final Long last = recent.get(key);
        if (last != null && now - last < config.killCooldown()) {
            return;
        }
        recent.entrySet().removeIf(e -> now - e.getValue() >= config.killCooldown());
        if (recent.size() >= config.maxKillPairs()) {
            return;
        }
        recent.put(key, now);
        saveWar(war.score(attacker, config.killScore(), recent));
        addScore(attacker, config.killSeasonScore());
    }

    private void warCapture(final String faction, final String previous, final long now) {
        final War war = openPairs.get(pair(faction, previous));
        if (war != null && war.status() == WarStatus.ACTIVE && now < war.ends()) {
            saveWar(war.score(faction, config.captureWarScore(), war.kills()));
        }
    }

    private void finish(final War war, final long now) {
        final String winner = war.firstScore() == war.secondScore() ? null
            : war.firstScore() > war.secondScore() ? war.first() : war.second();
        saveWar(war.status(WarStatus.ENDED, now, winner));
        if (winner != null) {
            addScore(winner, config.warWinScore());
        }
    }

    public synchronized List<War> wars(final String faction) {
        return wars.values().stream().filter(w -> faction == null || w.involves(faction))
            .sorted(Comparator.comparingLong(War::created).reversed()).limit(50).toList();
    }

    /** Remove live ownership and cancel open wars when a faction disappears. */
    public synchronized void disband(final String faction, final long now) {
        for (final var owner : new ArrayList<>(owners.values())) {
            if (faction.equals(owner.faction())) {
                setOwner(owner.point(), null, now);
            }
        }
        for (final var war : new ArrayList<>(openPairs.values())) {
            if (war.involves(faction)) {
                saveWar(war.status(WarStatus.CANCELLED, now, null));
            }
        }
        for (final var entry : new ArrayList<>(presence.entrySet())) {
            if (faction.equals(entry.getValue().faction())) {
                remove(entry.getKey());
            }
        }
    }

    public void flush() {
        synchronized (flushLock) {
            final Map<String, Object> batch;
            synchronized (this) {
                batch = new LinkedHashMap<>(dirty);
            }
            try {
                if (!batch.isEmpty()) {
                    repos.competition().transaction(() -> {
                        for (final var entry : batch.entrySet()) {
                            final var row = new CompetitionStateModel(entry.getKey());
                            row.payload(gson.toJson(entry.getValue()));
                            repos.competition().save(row);
                        }
                    });
                    synchronized (this) {
                        batch.forEach((key, value) -> dirty.remove(key, value));
                    }
                }
                if (bankEnabled) {
                    payRewards();
                }
            } catch (StorageException e) {
                logger.log(Level.SEVERE, "Could not persist competition state", e);
            }
        }
    }

    private void payRewards() throws StorageException {
        final Map<String, Reward> pending;
        synchronized (this) {
            pending = new HashMap<>(rewards);
        }
        for (final var entry : pending.entrySet()) {
            final Reward reward = entry.getValue();
            if (reward.paid()) {
                continue;
            }
            synchronized (FactionLocks.lock(reward.faction())) {
                final var faction = repos.factions().find(reward.faction()).orElse(null);
                if (faction == null || !faction.isNormal()) {
                    continue;
                }
                final Reward paid = new Reward(reward.faction(), reward.amount(), true);
                final var row = new CompetitionStateModel(entry.getKey());
                row.payload(gson.toJson(paid));
                final var tx = new BankTransactionModel(UUID.randomUUID().toString());
                tx.setFactionId(reward.faction());
                tx.setType("COMPETITION_REWARD");
                tx.setAmount(reward.amount());
                tx.setCreatedAt(System.currentTimeMillis());
                tx.setNote("Competition season reward");
                repos.competition().transaction(() -> {
                    faction.setBank(faction.getBank() + reward.amount());
                    repos.factions().save(faction);
                    repos.bankTransactions().save(tx);
                    repos.competition().save(row);
                });
                synchronized (this) {
                    rewards.put(entry.getKey(), paid);
                }
            }
        }
    }
}
