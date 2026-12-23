package com.pvpindex.factions.mission;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;

/** Calendar periods use the configured local reset hour, including daylight saving changes. */
public record MissionPeriod(String key, long end) {
    public enum Frequency { DAILY, WEEKLY }

    public static MissionPeriod at(final Frequency frequency, final Instant now, final ZoneId zone,
            final int hour, final DayOfWeek weekStart) {
        final ZonedDateTime local = now.atZone(zone);
        LocalDate date = local.toLocalDate();
        if (local.toInstant().isBefore(date.atTime(hour, 0).atZone(zone).toInstant())) {
            date = date.minusDays(1);
        }
        if (frequency == Frequency.WEEKLY) {
            date = date.with(TemporalAdjusters.previousOrSame(weekStart));
        }
        final LocalDate next = frequency == Frequency.DAILY ? date.plusDays(1) : date.plusWeeks(1);
        return new MissionPeriod((frequency == Frequency.DAILY ? "D:" : "W:") + date,
            next.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli());
    }
}
