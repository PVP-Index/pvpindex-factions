package com.pvpindex.factions.data;

/** Aggregate database state without query text or player data. */
public record DatabaseDiagnostics(int active, int idle, int waiting, SqlTiming sql) {
    /** Timings since the most recent periodic SQL metrics report. */
    public record SqlTiming(long executions, long acquisitions, double averageQueryMs, double averageWaitMs) {
    }
}
