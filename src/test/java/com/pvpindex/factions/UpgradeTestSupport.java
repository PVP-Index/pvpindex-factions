package com.pvpindex.factions;

import com.pvpindex.factions.config.FactionsConfig;
import com.pvpindex.factions.service.UpgradeRules;
import static org.mockito.Mockito.lenient;

/** Supplies the default disabled upgrade catalog to configuration mocks. */
public final class UpgradeTestSupport {
    private UpgradeTestSupport() { }

    public static void disable(final FactionsConfig config) {
        lenient().when(config.upgrades()).thenReturn(new UpgradeRules(null));
    }
}
