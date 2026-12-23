package com.pvpindex.factions.service;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.model.BankTransactionModel;
import com.pvpindex.factions.data.model.FactionUpgradeModel;
import java.util.UUID;

/** Handles purchases and commits the balance, level and bank record together. */
public final class UpgradeService {
    public enum Result { SUCCESS, DISABLED, BANK_DISABLED, NO_FACTION, FORBIDDEN, MAX_LEVEL, STALE, INSUFFICIENT_FUNDS }

    private final Repositories repos;
    private final UpgradeRules rules;
    private final FactionsConfig config;

    public UpgradeService(final Repositories repos, final FactionsConfig config) {
        this.repos = repos;
        this.config = config;
        this.rules = config.upgrades();
    }

    public Result purchase(final UUID actor, final UpgradeType type, final int expectedLevel)
            throws StorageException {
        return purchase(actor, type, expectedLevel, null);
    }

    public Result purchase(final UUID actor, final UpgradeType type, final int expectedLevel,
            final String expectedFaction) throws StorageException {
        if (!rules.enabled()) {
            return Result.DISABLED;
        }
        if (!config.isBankEnabled()) {
            return Result.BANK_DISABLED;
        }
        final var initialMember = repos.players().find(actor.toString()).orElse(null);
        if (initialMember == null || !initialMember.isInFaction()) {
            return Result.NO_FACTION;
        }
        final String lockedFaction = initialMember.getFactionId();
        synchronized (FactionLocks.lock(lockedFaction)) {
            final var member = repos.players().find(actor.toString()).orElse(null);
            if (member == null || !member.isInFaction() || !lockedFaction.equals(member.getFactionId())) {
                return Result.STALE;
            }
            if (expectedFaction != null && !expectedFaction.equals(member.getFactionId())) {
                return Result.STALE;
            }
            final var faction = repos.factions().find(member.getFactionId()).orElse(null);
            if (faction == null || !faction.isNormal()) {
                return Result.NO_FACTION;
            }
            if (!faction.isOwner(actor)) {
                final var rank = member.getRankId() == null ? null : repos.ranks().find(member.getRankId()).orElse(null);
                if (rank == null || !faction.getId().equals(rank.getFactionId()) || !rank.isOfficerOrAbove()
                        || !RolePermission.UPGRADE.allows(rank)) {
                    return Result.FORBIDDEN;
                }
            }
            final var levels = repos.upgrades().find(faction.getId())
                .orElseGet(() -> new FactionUpgradeModel(faction.getId()));
            final int current = levels.getUpgradeLevel(type);
            if (expectedLevel >= 0 && current != expectedLevel) {
                return Result.STALE;
            }
            if (current >= rules.levels(type).size()) {
                return Result.MAX_LEVEL;
            }
            final double price = rules.levels(type).get(current).price();
            if (!Double.isFinite(faction.getBank()) || faction.getBank() < price) {
                return Result.INSUFFICIENT_FUNDS;
            }
            final BankTransactionModel tx = new BankTransactionModel(UUID.randomUUID().toString());
            tx.setFactionId(faction.getId());
            tx.setActorUuid(actor.toString());
            tx.setType("UPGRADE");
            tx.setAmount(price);
            tx.setCreatedAt(System.currentTimeMillis());
            tx.setNote(type.name() + " level " + (current + 1));
            faction.setBank(faction.getBank() - price);
            levels.setUpgradeLevel(type, current + 1);
            // Coordinate DTR checkpoints with raid state changes.
            synchronized (config.isDtrMode() ? repos.raidStates() : FactionLocks.lock(lockedFaction)) {
                final var raid = config.isDtrMode() && (type == UpgradeType.POWER || type == UpgradeType.REGENERATION)
                    ? repos.raidStates().state(faction.getId()).orElse(null) : null;
                if (raid != null) {
                    final long now = System.currentTimeMillis();
                    raid.setDtr(RaidRules.dtr(raid, config, now, faction.getId()));
                    raid.setDtrUpdated(now);
                }
                repos.factions().transaction(() -> {
                    if (raid != null) {
                        repos.raidStates().save(raid);
                    }
                    repos.factions().save(faction);
                    repos.upgrades().save(levels);
                    repos.bankTransactions().save(tx);
                });
                rules.update(levels);
            }
            return Result.SUCCESS;
        }
    }
}
