package com.pvpindex.factions.service;

import com.pvpindex.factions.Relation;
import com.pvpindex.factions.data.model.FactionModel;

/** Alliance checks for anything that grants access to another faction's land. */
public final class Alliances {

    private Alliances() {
    }

    /**
     * An alliance counts only when both factions declared it. A single faction's
     * declaration is a request and must never grant access.
     */
    public static boolean isMutual(final FactionModel first, final FactionModel second) {
        return declaresAlly(first, second.getId()) && declaresAlly(second, first.getId());
    }

    private static boolean declaresAlly(final FactionModel faction, final String otherId) {
        final String json = faction.getRelationsJson();
        return json != null && json.contains("\"" + otherId + "\":\"" + Relation.ALLY.name() + "\"");
    }
}
