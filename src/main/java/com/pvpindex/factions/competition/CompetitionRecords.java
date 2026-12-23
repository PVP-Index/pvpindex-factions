package com.pvpindex.factions.competition;

import java.util.Map;

/** Immutable persisted snapshots. Times are Unix milliseconds. */
public final class CompetitionRecords {
    private CompetitionRecords() { }

    public record Season(String id, long start, long end, boolean closed, long externalReset) { }
    public record Score(String season, String faction, long points) { }
    public record PointOwner(String point, String faction, long since) { }
    public enum WarStatus { PENDING, ACTIVE, DECLINED, EXPIRED, ENDED, CANCELLED }
    public record War(String id, String first, String second, WarStatus status, long created, long ends,
                      long firstScore, long secondScore, String winner, Map<String, Long> kills) {
        public boolean involves(final String faction) {
            return first.equals(faction) || second.equals(faction);
        }

        public boolean opponents(final String a, final String b) {
            return !a.equals(b) && involves(a) && involves(b);
        }

        public War status(final WarStatus next, final long deadline, final String victor) {
            return new War(id, first, second, next, created, deadline, firstScore, secondScore, victor, kills);
        }

        public War score(final String faction, final int amount, final Map<String, Long> recent) {
            return new War(id, first, second, status, created, ends,
                firstScore + (first.equals(faction) ? amount : 0),
                secondScore + (second.equals(faction) ? amount : 0), winner, Map.copyOf(recent));
        }
    }
}
