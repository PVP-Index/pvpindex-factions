package com.pvpindex.factions.data.model;

import com.github.ezframework.jaloquent.model.Model;
import com.pvpindex.factions.service.UpgradeType;
import java.util.Map;

/** One row per faction, independent of ordinary faction saves. */
public final class FactionUpgradeModel extends Model {
    public static final String PREFIX = "faction_upgrades";
    public static final Map<String, String> COLUMNS = Map.of(
        "id", "VARCHAR(36) NOT NULL",
        "upgrade_power", "INT NOT NULL DEFAULT 0",
        "upgrade_regeneration", "INT NOT NULL DEFAULT 0",
        "upgrade_claims", "INT NOT NULL DEFAULT 0",
        "upgrade_members", "INT NOT NULL DEFAULT 0"
    );

    public FactionUpgradeModel(final String id) {
        this(id, true);
    }

    public static FactionUpgradeModel empty(final String id) {
        return new FactionUpgradeModel(id, false);
    }

    private FactionUpgradeModel(final String id, final boolean defaults) {
        super(id);
        if (defaults) {
            for (final UpgradeType type : UpgradeType.values()) {
                setUpgradeLevel(type, 0);
            }
        }
    }

    public int getUpgradeLevel(final UpgradeType type) {
        return getAs(type.column(), Integer.class, 0);
    }

    public void setUpgradeLevel(final UpgradeType type, final int level) {
        set(type.column(), Math.max(0, level));
    }
}
