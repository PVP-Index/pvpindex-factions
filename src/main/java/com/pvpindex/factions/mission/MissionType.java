package com.pvpindex.factions.mission;

/** Supported cooperative objectives. */
public enum MissionType {
    ENEMY_KILL, CLAIM, BLOCK_BREAK, BLOCK_PLACE, ORE_MINE, DEFEND_TERRITORY, DEFEND_RAID,
    RAID_WIN, RAID_DEFENSE_WIN, HOLD_CLAIMS;

    public boolean system() {
        return this == RAID_DEFENSE_WIN || this == HOLD_CLAIMS;
    }
}
