package com.pvpindex.factions.service;

/** Permanent faction benefits. */
public enum UpgradeType {
    POWER, REGENERATION, CLAIMS, MEMBERS;

    public String column() {
        return "upgrade_" + name().toLowerCase(java.util.Locale.ROOT);
    }
}
