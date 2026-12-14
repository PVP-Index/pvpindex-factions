package com.pvpindex.factions.integration.standalone;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * Test class loader that simulates a server where none of the optional provider plugins are installed.
 *
 * <p>Classes from the optional packages ({@link #HIDDEN_PACKAGES}) throw {@link ClassNotFoundException}
 * even though they are on the Maven test classpath. Plugin classes in the integration/API packages are
 * loaded child-first so that their links to the optional classes are resolved through this loader;
 * everything else (Bukkit, JDK, config, repositories) is delegated to the parent loader.
 */
public final class OptionalDependencyHidingClassLoader extends ClassLoader {

    /** Optional provider packages that must be invisible. */
    public static final List<String> HIDDEN_PACKAGES = List.of(
        "net.milkbowl.vault.",
        "me.clip.placeholderapi.",
        "com.sk89q.",
        "net.ess3.",
        "com.earth2me.",
        "org.dynmap.",
        "github.scarsz.discordsrv.",
        "com.griefcraft.",
        "com.skyblockexp.teamsapi.",
        "com.skyblockexp.ezcountdown.",
        "com.skyblockexp.ezeconomy."
    );

    /** Plugin packages whose classes are re-defined in this loader. */
    private static final List<String> CHILD_FIRST_PREFIXES = List.of(
        "com.pvpindex.factions.integration.",
        "com.pvpindex.factions.api.",
        "com.pvpindex.factions.command.TeamsCommandBridge"
    );

    public OptionalDependencyHidingClassLoader(final ClassLoader parent) {
        super(parent);
    }

    @Override
    protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
        for (final String hidden : HIDDEN_PACKAGES) {
            if (name.startsWith(hidden)) {
                throw new ClassNotFoundException(name + " (hidden: optional dependency not installed)");
            }
        }
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded == null && isChildFirst(name)) {
                loaded = defineFromParentResources(name);
            }
            if (loaded == null) {
                return super.loadClass(name, resolve);
            }
            if (resolve) {
                resolveClass(loaded);
            }
            return loaded;
        }
    }

    private static boolean isChildFirst(final String name) {
        for (final String prefix : CHILD_FIRST_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private Class<?> defineFromParentResources(final String name) throws ClassNotFoundException {
        final String path = name.replace('.', '/') + ".class";
        try (InputStream in = getParent().getResourceAsStream(path)) {
            if (in == null) {
                return null;
            }
            final byte[] bytes = in.readAllBytes();
            return defineClass(name, bytes, 0, bytes.length);
        } catch (IOException e) {
            throw new ClassNotFoundException(name, e);
        }
    }
}
