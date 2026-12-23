package com.pvpindex.factions.data.model;

import com.github.ezframework.jaloquent.model.Model;
import java.util.Map;

/** Versioned competition records, stored independently of faction saves. */
public final class CompetitionStateModel extends Model {
    public static final String PREFIX = "competition_state";
    public static final Map<String, String> COLUMNS = Map.of(
        "id", "VARCHAR(128) NOT NULL",
        "payload", "LONGTEXT NOT NULL"
    );

    public CompetitionStateModel(final String id) {
        super(id);
    }

    public String payload() { return getAs("payload", String.class, ""); }
    public void payload(final String value) { set("payload", value); }
}
