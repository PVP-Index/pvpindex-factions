package com.pvpindex.factions.service;

import com.github.ezframework.jaloquent.exception.StorageException;
import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.data.Repositories;
import com.pvpindex.factions.data.model.FactionModel;
import java.time.DayOfWeek;
import java.util.Locale;

/** UTC weekday schedules use the day on which an overnight window starts. */
public final class ShieldRules {
    private ShieldRules() { }

    public static int days(final String value) {
        if (value == null || value.isBlank() || "all".equalsIgnoreCase(value)) {
            return 127;
        }
        int mask = 0;
        for (final String token : value.split(",", -1)) {
            final String day = token.trim().toUpperCase(Locale.ROOT);
            DayOfWeek parsed = null;
            for (final DayOfWeek candidate : DayOfWeek.values()) {
                if (candidate.name().equals(day) || candidate.name().substring(0, 3).equals(day)) {
                    parsed = candidate;
                    break;
                }
            }
            if (parsed == null) {
                throw new IllegalArgumentException("Invalid weekday");
            }
            mask |= 1 << (parsed.getValue() - 1);
        }
        return mask;
    }

    public static long cooldownRemaining(final long changedAt, final int seconds, final long now) {
        return changedAt <= 0 || seconds <= 0 ? 0 : Math.max(0, changedAt + seconds * 1000L - now);
    }

    /** Every scheduled window must leave the required unprotected time before the next. */
    public static boolean validSpacing(final int days, final int durationHours, final int cooldownSeconds) {
        if (cooldownSeconds <= 0) {
            return true;
        }
        for (int day = 0; day < 7; day++) {
            if ((days & (1 << day)) == 0) {
                continue;
            }
            int gap = 1;
            while (gap <= 7 && (days & (1 << ((day + gap) % 7))) == 0) {
                gap++;
            }
            if (gap * 86_400L - durationHours * 3600L < cooldownSeconds) {
                return false;
            }
        }
        return days != 0;
    }

    public static boolean scheduled(final FactionModel faction, final FactionsConfig config) {
        return faction.isShieldActive() && (config.getShieldActivationCooldownSeconds() <= 0
            || validSpacing(faction.getShieldDays(), faction.getShieldDurationHours(),
                config.getShieldActivationCooldownSeconds()));
    }

    public static boolean raidActive(final Repositories repos, final FactionsConfig config,
            final String factionId, final long now) throws StorageException {
        return repos.raidStates().state(factionId)
            .map(state -> cooldownRemaining(state.getLastHostileAt(), config.getActiveRaidWindowSeconds(), now) > 0)
            .orElse(false);
    }

    public static void markHostile(final Repositories repos, final String factionId, final long now)
            throws StorageException {
        synchronized (repos.raidStates()) {
            final var state = repos.raidStates().state(factionId).orElseGet(
                () -> new com.pvpindex.factions.data.model.RaidState(factionId));
            if (now - state.getLastHostileAt() >= 1000) {
                state.setLastHostileAt(now);
                repos.raidStates().save(state);
            }
        }
    }
}
