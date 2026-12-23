package com.pvpindex.factions.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pvpindex.factions.data.model.RankModel;
import org.junit.jupiter.api.Test;

class RolePermissionTest {
    @Test
    void togglesIndependentlyAndProtectsOwner() {
        final RankModel rank = new RankModel("rank");
        rank.setPermissions(RolePermission.BUILD.toggle(rank.getPermissions()));
        assertFalse(RolePermission.BUILD.allows(rank));
        assertTrue(RolePermission.LAND.allows(rank));
        rank.setPriority(RankModel.PRIORITY_OWNER);
        assertTrue(RolePermission.BUILD.allows(rank));
    }
}
