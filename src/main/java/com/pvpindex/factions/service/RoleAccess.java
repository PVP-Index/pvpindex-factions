package com.pvpindex.factions.service;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.PlayerModel;
import com.pvpindex.factions.data.model.RankModel;

/** Resolves permissions against the member's current faction and rank. */
public final class RoleAccess {
    private RoleAccess() {
    }

    public static boolean allows(final Repositories repos, final PlayerModel member, final RolePermission permission)
            throws StorageException {
        if (member == null || !member.isInFaction() || member.getRankId() == null) {
            return false;
        }
        final RankModel rank = repos.ranks().find(member.getRankId()).orElse(null);
        return rank != null && member.getFactionId().equals(rank.getFactionId()) && permission.allows(rank);
    }
}
