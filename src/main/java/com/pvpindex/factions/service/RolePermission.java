package com.pvpindex.factions.service;

import com.pvpindex.factions.data.model.RankModel;

/** Permissions for actions within a member's own faction. */
public enum RolePermission {
    BUILD(1),
    LAND(2),
    ACCESS(4),
    UPGRADE(8);

    private final int bit;

    RolePermission(final int bit) {
        this.bit = bit;
    }

    public boolean allows(final RankModel rank) {
        return rank != null && (rank.isOwner() || enabled(rank.getPermissions()));
    }

    public int toggle(final int permissions) {
        return permissions ^ bit;
    }

    public boolean enabled(final int permissions) {
        return (permissions & bit) != 0;
    }
}
