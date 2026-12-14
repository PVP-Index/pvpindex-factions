package com.pvpindex.factions.integration.standalone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pvpindex.factions.PvPIndexFactions;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Static guard for the "runs standalone" rule: only designated adapter classes may reference the
 * classes of an optional plugin. Any other class doing so would throw {@link NoClassDefFoundError}
 * on servers without that plugin.
 *
 * <p>The check scans the compiled constant pool of every plugin class for internal names of the
 * optional packages (string references such as {@code Class.forName("a.b.C")} use dots and are
 * intentionally allowed; they fail softly at runtime).
 */
@DisplayName("Optional dependency isolation (compiled class scan)")
class OptionalDependencyIsolationTest {

    private static final String BASE = "com/pvpindex/factions/";

    /** Optional package (internal form) -> which compiled classes may reference it. */
    private static final Map<String, Predicate<String>> ALLOWED = Map.of(
        "net/milkbowl/vault/", startsWith(BASE + "integration/vault/"),
        "me/clip/placeholderapi/", startsWith(BASE + "integration/placeholderapi/"),
        "com/sk89q/", startsWith(BASE + "integration/worldguard/WorldGuard"),
        "com/earth2me/essentials/", startsWith(BASE + "integration/essentials/Essentials"),
        "net/ess3/", startsWith(BASE + "integration/essentials/Essentials"),
        "org/dynmap/", startsWith(BASE + "integration/dynmap/"),
        "github/scarsz/", name -> false,
        "com/griefcraft/", name -> false,
        "com/skyblockexp/ezcountdown/", startsWith(BASE + "integration/ezcountdown/EzCountdownNotifierImpl"),
        "com/skyblockexp/teamsapi/", OptionalDependencyIsolationTest::isTeamsAdapter
    );

    private static Predicate<String> startsWith(final String prefix) {
        return name -> name.startsWith(prefix);
    }

    /** TeamsAPI adapters: the api package minus the TeamsAPI-free contracts, plus the command bridge. */
    private static boolean isTeamsAdapter(final String name) {
        if (name.startsWith(BASE + "command/TeamsCommandBridgeImpl")) {
            return true;
        }
        if (!name.startsWith(BASE + "api/")) {
            return false;
        }
        return !name.startsWith(BASE + "api/RoleChangeNotifier")
            && !name.startsWith(BASE + "api/TeamsApiRegistrar.");
    }

    @Test
    @DisplayName("optional plugin classes are referenced only from their adapter classes")
    void optionalClassesOnlyReferencedFromAdapters() throws IOException, URISyntaxException {
        final Path root = Paths.get(
            PvPIndexFactions.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        final List<String> violations = new ArrayList<>();
        int scanned = 0;
        try (Stream<Path> files = Files.walk(root.resolve(BASE))) {
            for (final Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".class"))::iterator) {
                scanned++;
                final String name = root.relativize(file).toString().replace('\\', '/');
                final String constants = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                for (final Map.Entry<String, Predicate<String>> rule : ALLOWED.entrySet()) {
                    if (constants.contains(rule.getKey()) && !rule.getValue().test(name)) {
                        violations.add(name + " references " + rule.getKey());
                    }
                }
            }
        }
        assertTrue(scanned > 100, "expected to scan the plugin classes, scanned " + scanned);
        assertEquals(List.of(), violations, "classes outside adapters reference optional dependencies");
    }
}
