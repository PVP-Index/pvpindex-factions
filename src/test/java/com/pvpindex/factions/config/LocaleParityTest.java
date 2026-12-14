package com.pvpindex.factions.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Locale bundles stay in sync with English")
class LocaleParityTest {

    private static final Pattern BRACE = Pattern.compile("\\{([A-Za-z0-9_.-]+)}");
    private static final Pattern TAG = Pattern.compile("<(#?[A-Za-z_0-9][A-Za-z0-9_-]*)[^<>]*>");
    /**
     * Real MiniMessage tags. Anything else in angle brackets (for example {@code <player>} in a usage
     * string) is literal text and translators may localise it.
     */
    private static final Set<String> KNOWN_TAGS = Set.of(
        "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray", "grey",
        "dark_gray", "dark_grey", "blue", "green", "aqua", "red", "light_purple", "yellow", "white",
        "bold", "b", "italic", "i", "em", "underlined", "u", "strikethrough", "st", "obfuscated", "obf",
        "reset", "rainbow", "gradient", "transition", "color", "colour", "c", "click", "hover", "key", "lang",
        "tr", "translate", "insertion", "newline", "br", "font", "shadow", "selector", "score", "nbt");

    private static Map<String, String> load(final String locale) throws IOException {
        final String path = "/messages/messages_" + locale + ".yml";
        try (InputStream in = LocaleParityTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "missing resource " + path);
            final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                new InputStreamReader(in, StandardCharsets.UTF_8));
            final Map<String, String> flat = new TreeMap<>();
            for (final String key : yaml.getKeys(true)) {
                final Object value = yaml.get(key);
                if (value instanceof List<?> list) {
                    final StringBuilder sb = new StringBuilder();
                    for (final Object o : list) {
                        sb.append(o).append('\n');
                    }
                    flat.put(key, sb.toString());
                } else if (value != null && !(value instanceof ConfigurationSection)) {
                    flat.put(key, String.valueOf(value));
                }
            }
            return flat;
        }
    }

    static Set<String> placeholders(final String text) {
        final Set<String> out = new TreeSet<>();
        final Matcher b = BRACE.matcher(text);
        while (b.find()) {
            out.add("{" + b.group(1) + "}");
        }
        final Matcher t = TAG.matcher(text);
        while (t.find()) {
            final String name = t.group(1).toLowerCase(Locale.ROOT);
            if (name.startsWith("#") || KNOWN_TAGS.contains(name)) {
                out.add("<" + name + ">");
            }
        }
        return out;
    }

    @ParameterizedTest(name = "{0} has the same keys and placeholders as en")
    @ValueSource(strings = {"de", "es", "fr", "ja", "pt-BR", "ru", "zh"})
    void localeMatchesEnglish(final String locale) throws IOException {
        final Map<String, String> en = load("en");
        final Map<String, String> other = load(locale);

        final Set<String> missing = new TreeSet<>(en.keySet());
        missing.removeAll(other.keySet());
        final Set<String> extra = new TreeSet<>(other.keySet());
        extra.removeAll(en.keySet());
        assertTrue(missing.isEmpty(), locale + " is missing keys: " + missing);
        assertTrue(extra.isEmpty(), locale + " has keys not in en: " + extra);

        final List<String> drift = new ArrayList<>();
        for (final Map.Entry<String, String> e : en.entrySet()) {
            final Set<String> want = placeholders(e.getValue());
            final Set<String> got = placeholders(other.get(e.getKey()));
            if (!want.equals(got)) {
                drift.add(e.getKey() + " expected " + want + " but was " + got);
            }
        }
        assertEquals(List.of(), drift, locale + " placeholder drift");
    }
}
