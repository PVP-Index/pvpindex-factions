package com.pvpindex.factions.service;

import java.util.function.BooleanSupplier;

/** Keeps a faction's team chests from being moved while somebody has one open. */
public interface ChestMergeGuard {

    ChestMergeGuard NONE = new ChestMergeGuard() {
        @Override
        public boolean isInUse(final String factionId) {
            return false;
        }

        @Override
        public boolean runIfIdle(final String factionId, final BooleanSupplier action) {
            return action.getAsBoolean();
        }
    };

    boolean isInUse(String factionId);

    /**
     * Run {@code action} only if no chest of the faction is open, keeping it that way until it returns.
     *
     * @return the action's result, or {@code false} if a chest was open
     */
    boolean runIfIdle(String factionId, BooleanSupplier action);
}
