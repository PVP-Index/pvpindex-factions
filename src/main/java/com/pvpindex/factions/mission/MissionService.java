package com.pvpindex.factions.mission;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.BankTransactionModel;
import com.pvpindex.factions.data.model.FactionMissionModel;
import com.pvpindex.factions.service.FactionLocks;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Material;

/** Event-driven progress. Database writes and bank rewards are committed together in batches. */
public final class MissionService {
    private record Key(String faction, String period) { }
    private record Contribution(long count, String fingerprint, String name) { }
    private record Seen(String mission, String actor, String subject) { }

    private static final class Entry {
        final String id;
        final String mission;
        final MissionType type;
        final long target;
        final double reward;
        final int required;
        final long memberCap;
        final Map<UUID, Contribution> members = new HashMap<>();
        long progress;
        long lastSample;
        boolean rewarded;

        Entry(final FactionMissionModel row) {
            id = row.getId();
            mission = row.mission();
            type = MissionType.valueOf(row.type());
            target = row.target();
            reward = row.reward();
            required = row.requiredMembers();
            lastSample = row.lastSample();
            memberCap = row.memberCap();
            progress = row.progress();
            rewarded = row.rewarded();
            if (row.contributors() != null && !row.contributors().isEmpty()) {
                for (final String part : row.contributors().split(";")) {
                    final String[] fields = part.split(":", -1);
                    members.put(UUID.fromString(fields[0]),
                        new Contribution(Long.parseLong(fields[1]), fields.length > 2 ? fields[2] : "",
                            fields.length > 3 ? decode(fields[3]) : ""));
                }
            }
        }

        boolean complete() { return progress >= target && members.size() >= required; }

        FactionMissionModel snapshot(final Key key, final long end, final boolean paid, final int scaleMembers,
                final String cooldowns) {
            final var row = new FactionMissionModel(id);
            row.describe(key.faction(), key.period(), end, mission, type.name(), target, reward, required);
            final String encoded = members.entrySet().stream()
                .map(e -> e.getKey() + ":" + e.getValue().count() + ":" + e.getValue().fingerprint()
                    + ":" + encode(e.getValue().name()))
                .collect(java.util.stream.Collectors.joining(";"));
            row.setProgress(progress, encoded, paid);
            row.setLastSample(lastSample);
            row.tracking(cooldowns, scaleMembers, memberCap);
            return row;
        }
    }

    private static final class Group {
        final Key key;
        final long end;
        final int scaleMembers;
        final List<Entry> entries = new ArrayList<>();
        final Map<MissionType, List<Entry>> byType = new java.util.EnumMap<>(MissionType.class);
        final LinkedHashMap<Seen, Long> seen = new LinkedHashMap<>();
        long version;
        long nextSweep;
        boolean dirty;

        Group(final Key key, final long end, final int scaleMembers) {
            this.key = key;
            this.end = end;
            this.scaleMembers = scaleMembers;
        }

        void add(final Entry entry) {
            entries.add(entry);
            byType.computeIfAbsent(entry.type, ignored -> new ArrayList<>()).add(entry);
        }
    }

    public record View(String id, int tier, String next, String name, String description, Material icon,
            String period, long progress, long target,
            int members, int required,
            double reward, boolean rewarded) { }

    private java.util.function.BiConsumer<String, UUID> rewardListener = (mission, player) -> { };

    public void setRewardListener(final java.util.function.BiConsumer<String, UUID> listener) {
        rewardListener = java.util.Objects.requireNonNull(listener);
    }

    private final MissionCatalog catalog;
    private final Repositories repos;
    private final Logger log;
    private final boolean bankEnabled;
    private final ConcurrentHashMap<Key, Group> groups = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, String> membership = new ConcurrentHashMap<>();
    private final Set<Key> dirtyKeys = ConcurrentHashMap.newKeySet();
    private record Calendar(long from, long until, MissionPeriod daily, MissionPeriod weekly) { }
    private final Object calendarLock = new Object();
    private volatile Calendar calendar;
    private long nextPrune;
    private long nextRefresh;
    private volatile Map<String, Integer> activeMembers = Map.of();

    public MissionService(final MissionCatalog catalog, final Repositories repos, final boolean bankEnabled,
            final Logger log) {
        this.catalog = catalog;
        this.repos = repos;
        this.bankEnabled = bankEnabled;
        this.log = log;
    }

    public MissionCatalog catalog() { return catalog; }

    public void load(final Instant now) throws StorageException {
        if (!catalog.enabled()) {
            return;
        }
        refreshMembers(System.currentTimeMillis());
        final var daily = catalog.period(MissionPeriod.Frequency.DAILY, now);
        final var weekly = catalog.period(MissionPeriod.Frequency.WEEKLY, now);
        final var rows = new ArrayList<>(repos.missions().active(List.of(daily.key(), weekly.key())));
        if (bankEnabled) {
            rows.addAll(repos.missions().pending());
        }
        final Set<String> loaded = new HashSet<>();
        for (final var row : rows) {
            if (!loaded.add(row.getId())) {
                continue;
            }
            final Key key = new Key(row.faction(), row.period());
            final Group group = groups.computeIfAbsent(key, ignored -> new Group(key, row.end(), row.scaleMembers()));
            final Entry entry = new Entry(row);
            group.add(entry);
            restoreCooldowns(group, entry.mission, row.cooldowns());
            if (bankEnabled && entry.complete() && !entry.rewarded) {
                group.dirty = true;
                dirtyKeys.add(key);
            }
        }
        for (final Group group : groups.values()) {
            if (group.end > now.toEpochMilli()) {
                for (int i = 0; i < group.entries.size(); i++) {
                    final Entry entry = group.entries.get(i);
                    if (entry.complete()) {
                        unlock(group, entry);
                    }
                }
            }
        }
    }

    private void refreshMembers(final long now) {
        if (!catalog.scaling() || now < nextRefresh) {
            return;
        }
        nextRefresh = now + catalog.refreshSeconds() * 1000L;
        try {
            activeMembers = Map.copyOf(repos.players().activeMemberCounts(now - catalog.activeDays() * 86400000L));
        } catch (StorageException e) {
            log.log(Level.WARNING, "Could not refresh mission difficulty", e);
        }
    }

    private Calendar calendar(final Instant now) {
        final long time = now.toEpochMilli();
        Calendar current = calendar;
        if (current == null || time < current.from() || time >= current.until()) {
            synchronized (calendarLock) {
                current = calendar;
                if (current == null || time < current.from() || time >= current.until()) {
                    final var daily = catalog.period(MissionPeriod.Frequency.DAILY, now);
                    final var weekly = catalog.period(MissionPeriod.Frequency.WEEKLY, now);
                    current = new Calendar(time, Math.min(daily.end(), weekly.end()), daily, weekly);
                    calendar = current;
                }
            }
        }
        return current;
    }

    public void invalidate(final UUID player) { membership.remove(player); }

    public void invalidateFaction(final String faction) {
        membership.entrySet().removeIf(entry -> entry.getValue().equals(faction));
    }

    public String faction(final UUID player) throws StorageException {
        final String cached = membership.get(player);
        if (cached != null) {
            return cached;
        }
        final var member = repos.players().find(player.toString()).orElse(null);
        if (member == null || !member.isInFaction()) {
            return null;
        }
        membership.put(player, member.getFactionId());
        return member.getFactionId();
    }

    private Group group(final String faction, final MissionPeriod.Frequency frequency, final Instant now) {
        final Calendar current = calendar(now);
        final MissionPeriod period = frequency == MissionPeriod.Frequency.DAILY ? current.daily() : current.weekly();
        final Key key = new Key(faction, period.key());
        return groups.computeIfAbsent(key, ignored -> {
            final int active = Math.max(1, activeMembers.getOrDefault(faction, 1));
            final Group group = new Group(key, period.end(), active);
            for (final var def : catalog.select(faction, period, frequency)) {
                group.add(createEntry(group, def));
            }
            group.dirty = true;
            dirtyKeys.add(key);
            return group;
        });
    }

    private Entry createEntry(final Group group, final MissionCatalog.Definition def) {
        final double multiplier = catalog.multiplier(def, group.scaleMembers);
        final long target = Math.min(1_000_000_000L, (long) Math.ceil(def.target() * multiplier));
        final double reward = Math.min(Double.MAX_VALUE, def.reward() * catalog.rewardMultiplier(multiplier));
        final long cap = def.memberCap() == 0 ? 0
            : Math.min(target, (long) Math.ceil(def.memberCap() * multiplier));
        final var row = new FactionMissionModel(UUID.randomUUID().toString());
        row.describe(group.key.faction(), group.key.period(), group.end, def.id(), def.type().name(),
            target, reward, def.type().system() ? 0 : def.contributors());
        row.tracking("", group.scaleMembers, cap);
        return new Entry(row);
    }

    private void unlock(final Group group, final Entry entry) {
        final var def = catalog.definition(entry.mission);
        if (def == null || def.next().isEmpty()
                || group.entries.stream().anyMatch(e -> e.mission.equals(def.next()))) {
            return;
        }
        final var next = catalog.definition(def.next());
        if (next != null) {
            group.add(createEntry(group, next));
            group.version++;
            group.dirty = true;
            dirtyKeys.add(group.key);
        }
    }

    private static String encode(final String text) {
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(final String text) {
        return new String(java.util.Base64.getUrlDecoder().decode(text), StandardCharsets.UTF_8);
    }

    private void restoreCooldowns(final Group group, final String mission, final String data) {
        if (!catalog.persistCooldowns() || data == null || data.isEmpty()) {
            return;
        }
        for (final String part : data.split(";")) {
            final String[] fields = part.split(":", -1);
            if (fields.length == 3) {
                try {
                    group.seen.put(new Seen(mission, decode(fields[1]), decode(fields[2])), Long.parseLong(fields[0]));
                    trimSeen(group);
                } catch (IllegalArgumentException e) {
                    log.warning("Ignoring invalid mission cooldown");
                }
            }
        }
    }

    private void trimSeen(final Group group) {
        while (group.seen.size() > catalog.dedupeCapacity()) {
            group.seen.remove(group.seen.keySet().iterator().next());
        }
    }

    private boolean remember(final Group group, final Seen seen, final long time) {
        if (!group.seen.containsKey(seen) && group.seen.size() >= catalog.dedupeCapacity()) {
            if (time >= group.nextSweep) {
                group.nextSweep = time + 1000;
                group.seen.entrySet().removeIf(item -> {
                    final var def = catalog.definition(item.getKey().mission());
                    return def == null || !def.oncePerSubject() && !def.distinctEnemyFactions()
                        && time - item.getValue() >= def.cooldownSeconds() * 1000L;
                });
            }
            if (group.seen.size() >= catalog.dedupeCapacity()) {
                return false;
            }
        }
        group.seen.put(seen, time);
        return true;
    }

    /** Subject identifies the action, such as a block position, chunk or victim. */
    public void record(final String faction, final UUID actor, final MissionType type, final String world,
            final Material material, final boolean own, final String subject, final String address, final Instant now) {
        record(faction, actor, "", type, world, material, own, subject, address, now);
    }

    public void record(final String faction, final UUID actor, final String name, final MissionType type,
            final String world, final Material material, final boolean own, final String subject,
            final String address, final Instant now) {
        record(faction, actor, name, type, world, material, own, subject, address, null, now);
    }

    public void record(final String faction, final UUID actor, final String name, final MissionType type,
            final String world, final Material material, final boolean own, final String subject,
            final String address, final String enemyFaction, final Instant now) {
        if (!catalog.enabled() || type.system() || !catalog.uses(type)
                || faction == null || actor == null || subject == null) {
            return;
        }
        for (final var frequency : MissionPeriod.Frequency.values()) {
            final Group group = group(faction, frequency, now);
            synchronized (group) {
                List<Entry> completed = null;
                for (final Entry entry : group.byType.getOrDefault(type, List.of())) {
                    final var def = catalog.definition(entry.mission);
                    if (entry.complete() || def == null || entry.type != def.type()
                            || !def.matches(type, world, material, own)) {
                        continue;
                    }
                    final Contribution previous = entry.members.get(actor);
                    if (previous == null && entry.members.size() >= catalog.maxContributors()) {
                        continue;
                    }
                    final long cap = entry.memberCap < 0 ? def.memberCap() : entry.memberCap;
                    if (previous != null && cap > 0 && previous.count() >= cap) {
                        continue;
                    }
                    if (entry.progress >= entry.target && previous != null) {
                        continue;
                    }
                    final String fingerprint = catalog.sharedIp() && address != null
                        ? previous == null ? fingerprint(faction + ":" + group.end + ":" + address)
                            : previous.fingerprint() : "";
                    final boolean shared = previous == null && catalog.sharedIp()
                        && entry.members.values().stream().anyMatch(c -> c.fingerprint().equals(fingerprint));
                    if (catalog.sharedIp() && (fingerprint.isEmpty() || shared)) {
                        continue;
                    }
                    final boolean distinctFaction = def.distinctEnemyFactions();
                    if (distinctFaction && (type != MissionType.ENEMY_KILL || enemyFaction == null)) {
                        continue;
                    }
                    final boolean once = def.oncePerSubject() || distinctFaction;
                    if (once || def.cooldownSeconds() > 0) {
                        final Seen seen = new Seen(entry.mission,
                            def.factionCooldown() || distinctFaction ? "" : actor.toString(),
                            distinctFaction ? enemyFaction : subject);
                        final long time = now.toEpochMilli();
                        final Long last = group.seen.get(seen);
                        if (last != null && (once || time - last < def.cooldownSeconds() * 1000L)) {
                            continue;
                        }
                        if (!remember(group, seen, time)) {
                            continue;
                        }
                    }
                    entry.members.put(actor, new Contribution(previous == null ? 1 : previous.count() + 1,
                        previous == null ? fingerprint : previous.fingerprint(),
                        name == null || name.isEmpty() ? previous == null ? "" : previous.name() : name));
                    entry.progress = Math.min(entry.target, entry.progress + 1);
                    if (entry.complete()) {
                        if (completed == null) {
                            completed = new ArrayList<>();
                        }
                        completed.add(entry);
                    }
                    group.version++;
                    if (!group.dirty) {
                        group.dirty = true;
                        dirtyKeys.add(group.key);
                    }
                }
                if (completed != null) {
                    completed.forEach(entry -> unlock(group, entry));
                }
            }
        }
    }

    /** A sampled minute of claim ownership, with no credit for downtime. */
    public void sampleClaims(final Instant now) {
        if (!catalog.enabled() || !catalog.uses(MissionType.HOLD_CLAIMS) || !repos.board().index().isLoaded()) {
            return;
        }
        final Map<String, Integer> counts = repos.board().index().counts();
        final Set<String> factions = new HashSet<>(counts.keySet());
        for (final Group group : groups.values()) {
            if (group.end > now.toEpochMilli()) {
                factions.add(group.key.faction());
            }
        }
        final long minute = now.toEpochMilli() / 60000L;
        for (final String faction : factions) {
            if (Set.of("WILDERNESS", "SAFEZONE", "WARZONE").contains(faction)) {
                continue;
            }
            for (final var frequency : MissionPeriod.Frequency.values()) {
                final Group group = group(faction, frequency, now);
                synchronized (group) {
                    for (final Entry entry : group.byType.getOrDefault(MissionType.HOLD_CLAIMS, List.of())) {
                        final var def = catalog.definition(entry.mission);
                        if (entry.complete() || def == null || entry.lastSample == minute) {
                            continue;
                        }
                        final boolean qualifies = counts.getOrDefault(faction, 0) >= def.minimumClaims();
                        if (!qualifies && (!def.consecutive() || entry.progress == 0)) {
                            continue;
                        }
                        if (qualifies) {
                            if (def.consecutive() && entry.lastSample != minute - 1) {
                                entry.progress = 0;
                            }
                            entry.progress = Math.min(entry.target, entry.progress + 1);
                        } else if (def.consecutive()) {
                            entry.progress = 0;
                        }
                        entry.lastSample = minute;
                        group.version++;
                        group.dirty = true;
                        dirtyKeys.add(group.key);
                    }
                    final var finished = group.byType.getOrDefault(MissionType.HOLD_CLAIMS, List.of()).stream()
                        .filter(Entry::complete).toList();
                    finished.forEach(entry -> unlock(group, entry));
                }
            }
        }
    }

    /** Record one contested raid that ended with all of the defender's land intact. */
    public void raidDefenseWin(final String faction, final long started, final Instant now) {
        if (!catalog.enabled() || !catalog.uses(MissionType.RAID_DEFENSE_WIN) || started <= 0) {
            return;
        }
        for (final var frequency : MissionPeriod.Frequency.values()) {
            final Group group = group(faction, frequency, now);
            synchronized (group) {
                final List<Entry> finished = new ArrayList<>();
                for (final Entry entry : group.byType.getOrDefault(MissionType.RAID_DEFENSE_WIN, List.of())) {
                    final var def = catalog.definition(entry.mission);
                    final Seen seen = new Seen(entry.mission, "", "raid:" + started);
                    if (entry.complete() || def == null || group.seen.containsKey(seen)
                            || !remember(group, seen, now.toEpochMilli())) {
                        continue;
                    }
                    entry.progress++;
                    group.version++;
                    group.dirty = true;
                    dirtyKeys.add(group.key);
                    if (entry.complete()) {
                        finished.add(entry);
                    }
                }
                finished.forEach(entry -> unlock(group, entry));
            }
        }
    }

    private static String fingerprint(final String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public List<View> views(final String faction, final Instant now) {
        final List<View> result = new ArrayList<>();
        for (final var frequency : MissionPeriod.Frequency.values()) {
            final Group group = group(faction, frequency, now);
            synchronized (group) {
                for (final Entry entry : group.entries) {
                    final var def = catalog.definition(entry.mission);
                    result.add(new View(entry.id, catalog.tier(entry.mission), def == null ? "" : def.next(),
                        def == null ? entry.mission : def.name(), def == null ? "" : def.description(),
                        def == null ? Material.PAPER : def.icon(), frequency.name(), entry.progress,
                        entry.target, entry.members.size(), entry.required, entry.reward, entry.rewarded));
                }
            }
        }
        return List.copyOf(result);
    }

    public record Leader(UUID player, String name, long count) { }

    /** Current period contributions, optionally restricted to one unlocked mission. */
    public List<Leader> leaderboard(final String faction, final String missionId, final Instant now) {
        final Map<UUID, Leader> totals = new HashMap<>();
        for (final var frequency : MissionPeriod.Frequency.values()) {
            final Group group = group(faction, frequency, now);
            synchronized (group) {
                for (final Entry entry : group.entries) {
                    if (missionId != null && !entry.id.equals(missionId)) {
                        continue;
                    }
                    entry.members.forEach((id, contribution) -> totals.compute(id, (ignored, old) ->
                        new Leader(id, contribution.name().isEmpty() && old != null ? old.name() : contribution.name(),
                            contribution.count() + (old == null ? 0 : old.count()))));
                }
            }
        }
        return totals.values().stream().sorted(java.util.Comparator.comparingLong(Leader::count).reversed()
            .thenComparing(leader -> leader.player().toString())).toList();
    }

    /** Called by one asynchronous timer and during shutdown. */
    public synchronized void flush() {
        final long now = System.currentTimeMillis();
        refreshMembers(now);
        for (final Key key : dirtyKeys) {
            final Group group = groups.get(key);
            if (group == null) {
                continue;
            }
            synchronized (FactionLocks.lock(key.faction())) {
                try {
                    final List<FactionMissionModel> rows = new ArrayList<>();
                    final List<Entry> paid = new ArrayList<>();
                    final List<BankTransactionModel> transactions = new ArrayList<>();
                    final long version;
                    synchronized (group) {
                        if (!group.dirty) {
                            continue;
                        }
                        version = group.version;
                        final Map<String, StringBuilder> cooldowns = new HashMap<>();
                        if (catalog.persistCooldowns()) {
                            group.seen.forEach((seen, time) -> {
                                final var value = cooldowns.computeIfAbsent(seen.mission(), ignored -> new StringBuilder());
                                if (value.length() > 0) {
                                    value.append(';');
                                }
                                value.append(time).append(':').append(encode(seen.actor()))
                                    .append(':').append(encode(seen.subject()));
                            });
                        }
                        for (final Entry entry : group.entries) {
                            final boolean pay = entry.complete() && !entry.rewarded
                                && (entry.reward == 0 || bankEnabled);
                            if (pay) {
                                if (entry.reward > 0) {
                                    final var tx = new BankTransactionModel(UUID.randomUUID().toString());
                                    tx.setFactionId(key.faction());
                                    tx.setType("MISSION");
                                    tx.setAmount(entry.reward);
                                    tx.setCreatedAt(now);
                                    tx.setNote(entry.mission + " " + key.period());
                                    transactions.add(tx);
                                }
                                paid.add(entry);
                            }
                            final var seen = cooldowns.get(entry.mission);
                            rows.add(entry.snapshot(key, group.end, entry.rewarded || pay, group.scaleMembers,
                                seen == null ? "" : seen.toString()));
                        }
                    }
                    final var faction = repos.factions().find(key.faction()).orElse(null);
                    if (faction == null) {
                        groups.remove(key, group);
                        dirtyKeys.remove(key);
                        continue;
                    }
                    double balance = faction.getBank();
                    for (final var tx : transactions) {
                        balance += tx.getAmount();
                    }
                    if (!Double.isFinite(balance)) {
                        throw new IllegalStateException("Mission reward exceeds bank limit");
                    }
                    final double finalBalance = balance;
                    repos.factions().transaction(() -> {
                        if (!transactions.isEmpty()) {
                            faction.setBank(finalBalance);
                            repos.factions().save(faction);
                            for (final var tx : transactions) {
                                repos.bankTransactions().save(tx);
                            }
                        }
                        for (final var row : rows) {
                            repos.missions().save(row);
                        }
                    });
                    for (final Entry entry : paid) {
                        final UUID recipient = entry.members.entrySet().stream()
                            .sorted(java.util.Comparator.<Map.Entry<UUID, Contribution>>comparingLong(
                                item -> item.getValue().count()).reversed()
                                .thenComparing(item -> item.getKey().toString()))
                            .map(Map.Entry::getKey).findFirst().orElse(null);
                        if (recipient != null) {
                            try {
                                rewardListener.accept(entry.mission, recipient);
                            } catch (RuntimeException e) {
                                log.log(Level.WARNING, "Could not schedule external mission reward", e);
                            }
                        }
                    }
                    synchronized (group) {
                        paid.forEach(entry -> entry.rewarded = true);
                        group.dirty = group.version != version;
                        if (!group.dirty) {
                            dirtyKeys.remove(key);
                        }
                    }
                } catch (StorageException | IllegalStateException e) {
                    log.log(Level.WARNING, "Could not save faction missions for " + key.faction(), e);
                }
            }
        }
        if (now >= nextPrune) {
            groups.entrySet().removeIf(item -> {
                final Group group = item.getValue();
                synchronized (group) {
                    return group.end < now - 3600000L && !group.dirty;
                }
            });
            try {
                repos.missions().prune(now - catalog.retentionDays() * 86400000L);
                nextPrune = now + 3600000L;
            } catch (StorageException e) {
                nextPrune = now + 60000L;
                log.log(Level.WARNING, "Could not prune faction missions", e);
            }
        }
    }
}
