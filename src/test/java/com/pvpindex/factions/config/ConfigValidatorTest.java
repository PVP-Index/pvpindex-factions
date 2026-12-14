package com.pvpindex.factions.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("ConfigValidator")
class ConfigValidatorTest {

    private final ConfigValidator validator = new ConfigValidator(name -> !name.startsWith("NOPE"));

    private static YamlConfiguration shipped(final String name) throws IOException {
        try (InputStream in = ConfigValidatorTest.class.getResourceAsStream("/" + name)) {
            assertNotNull(in, "missing resource " + name);
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    private List<ConfigValidator.Issue> validate(final String file, final YamlConfiguration cfg) {
        return switch (file) {
            case "config.yml" -> validator.validateConfig(cfg);
            case "roles.yml" -> validator.validateRoles(cfg);
            case "gui.yml" -> validator.validateGui(cfg);
            default -> validator.validateNotifications(cfg);
        };
    }

    private static Optional<ConfigValidator.Issue> find(final List<ConfigValidator.Issue> issues, final String path) {
        return issues.stream().filter(i -> i.path().equals(path)).findFirst();
    }

    @ParameterizedTest(name = "shipped {0} has no issues")
    @ValueSource(strings = {"config.yml", "roles.yml", "gui.yml", "notifications.yml"})
    void shippedDefaultsAreValid(final String file) throws IOException {
        assertEquals(List.of(), validate(file, shipped(file)));
    }

    @Test
    @DisplayName("missing key is a WARN with the default as fallback")
    void missingKey() throws IOException {
        final YamlConfiguration cfg = shipped("config.yml");
        cfg.set("factions.max-members", null);
        final var issue = find(validator.validateConfig(cfg), "factions.max-members").orElseThrow();
        assertEquals(ConfigValidator.Severity.WARN, issue.severity());
        assertEquals(50, issue.fallback());
        assertEquals("config.yml", issue.file());
    }

    @Test
    @DisplayName("wrong type is an ERROR and fallback restores the default")
    void wrongType() throws IOException {
        final YamlConfiguration cfg = shipped("config.yml");
        cfg.set("factions.max-warps", "lots");
        cfg.set("factions.economy.enabled", "maybe");
        final var issues = validator.validateConfig(cfg);
        assertEquals(ConfigValidator.Severity.ERROR, find(issues, "factions.max-warps").orElseThrow().severity());
        assertTrue(find(issues, "factions.economy.enabled").isPresent());
        ConfigValidator.applyFallbacks(cfg, issues);
        assertEquals(10, cfg.getInt("factions.max-warps"));
        assertEquals(true, cfg.getBoolean("factions.economy.enabled"));
        assertEquals(List.of(), validator.validateConfig(cfg));
    }

    @Test
    @DisplayName("out-of-range values and inconsistent ranges are reported")
    void badValues() throws IOException {
        final YamlConfiguration cfg = shipped("config.yml");
        cfg.set("factions.economy.tax.rate", 5.0);
        cfg.set("factions.power.constraints.min-power", 20.0);
        final var issues = validator.validateConfig(cfg);
        assertEquals(0.05, find(issues, "factions.economy.tax.rate").orElseThrow().fallback());
        assertTrue(find(issues, "factions.power.constraints").isPresent());
        ConfigValidator.applyFallbacks(cfg, issues);
        assertEquals(List.of(), validator.validateConfig(cfg));
    }

    @Test
    @DisplayName("roles priority bounds must be ordered")
    void rolesPriorityOrder() throws IOException {
        final YamlConfiguration cfg = shipped("roles.yml");
        cfg.set("roles.custom.min-priority", 90);
        cfg.set("roles.custom.max-priority", 20);
        final var issues = validator.validateRoles(cfg);
        assertTrue(find(issues, "roles.custom").isPresent());
        ConfigValidator.applyFallbacks(cfg, issues);
        assertEquals(List.of(), validator.validateRoles(cfg));
    }

    @Test
    @DisplayName("notifications reject unknown display types")
    void unknownDisplayType() throws IOException {
        final YamlConfiguration cfg = shipped("notifications.yml");
        cfg.set("ezcountdown.display-types", List.of("ACTION_BAR", "HOLOGRAM"));
        assertTrue(find(validator.validateNotifications(cfg), "ezcountdown.display-types").isPresent());
    }

    @Test
    @DisplayName("gui flags bad action, material, slot and menu references")
    void guiProblems() throws IOException {
        final YamlConfiguration cfg = shipped("gui.yml");
        cfg.set("gui.menus.main.items.info.action", "EXPLODE");
        cfg.set("gui.menus.main.items.map.material", "NOPE_BLOCK");
        cfg.set("gui.menus.main.items.claim.slot", 999);
        cfg.set("gui.menus.language.items.back.menu", "ghost");
        cfg.set("gui.default-menu", "missing");
        final var issues = validator.validateGui(cfg);
        assertTrue(find(issues, "gui.menus.main.items.info.action").isPresent());
        assertTrue(find(issues, "gui.menus.main.items.map.material").isPresent());
        assertTrue(find(issues, "gui.menus.main.items.claim.slot").isPresent());
        assertTrue(find(issues, "gui.menus.language.items.back.menu").isPresent());
        assertTrue(find(issues, "gui.default-menu").isPresent());
    }

    @Test
    @DisplayName("empty configuration never throws")
    void emptyConfig() {
        assertTrue(!validator.validateConfig(new YamlConfiguration()).isEmpty());
        assertTrue(!validator.validateRoles(new YamlConfiguration()).isEmpty());
        assertTrue(!validator.validateGui(new YamlConfiguration()).isEmpty());
        assertTrue(!validator.validateNotifications(new YamlConfiguration()).isEmpty());
    }
}
