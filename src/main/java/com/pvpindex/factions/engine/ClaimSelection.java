package com.pvpindex.factions.engine;

import java.util.ArrayList;
import java.util.List;

/** Shared chunk selection for bulk claims and previews. */
public final class ClaimSelection {
    public static final int MAX_RADIUS = 32;

    private ClaimSelection() {
    }

    public record Offset(int x, int z) {
    }

    public static List<Offset> select(final String mode, final int requestedRadius, final int limit) {
        final int radius = switch (mode) {
            case "square", "circle", "nearby" -> Math.min(MAX_RADIUS, Math.max(1, requestedRadius));
            case "fill" -> 1;
            default -> 0;
        };
        final List<Offset> result = new ArrayList<>();
        for (int x = -radius; x <= radius && result.size() < Math.max(1, limit); x++) {
            for (int z = -radius; z <= radius && result.size() < Math.max(1, limit); z++) {
                if (!"circle".equals(mode) || x * x + z * z <= radius * radius) {
                    result.add(new Offset(x, z));
                }
            }
        }
        return result;
    }
}
