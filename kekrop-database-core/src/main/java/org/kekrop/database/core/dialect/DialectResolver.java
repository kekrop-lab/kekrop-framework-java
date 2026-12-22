package org.kekrop.database.core.dialect;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;

/**
 * Discovers and selects the {@link Dialect} to use ({@code DATABASE-CORE-DIALECT-4}).
 *
 * <p><b>Discovery</b> is {@link ServiceLoader#load(Class)} over {@link Dialect}. <b>Selection</b> is by
 * {@link Dialect#name} against an optionally configured name:
 * <ul>
 *   <li>a configured name not matching any discovered dialect fails fast, listing the available
 *       dialects;</li>
 *   <li>two discovered dialects sharing the same {@link Dialect#name} fail fast, naming both
 *       implementation classes — a classpath inconsistency, independent of what (if anything) is
 *       configured;</li>
 *   <li>no name configured and exactly one dialect discovered auto-selects it (mirrors the
 *       {@code "default"}-database convention);</li>
 *   <li>no name configured and zero or several dialects discovered fails fast (for several: naming the
 *       candidates);</li>
 *   <li>a registered provider that fails to load or instantiate — missing class, not a {@link Dialect},
 *       no public no-arg constructor, or a throwing constructor — fails fast, with the underlying
 *       {@link ServiceConfigurationError} retained as the cause.</li>
 * </ul>
 *
 * <p>Called once per database open; not instantiable — every member is static.
 */
public final class DialectResolver {

    private DialectResolver() {}

    /**
     * Resolves the {@link Dialect} to use, discovering candidates via {@link ServiceLoader#load(Class)}.
     *
     * @param name the configured dialect name, or {@code null} if none is configured (auto-select
     *             applies, see the class Javadoc)
     * @return the resolved dialect, never {@code null}
     * @throws KekropDatabaseException per the selection rules in the class Javadoc, including a
     *                                 registered provider that failed to load or instantiate (the
     *                                 {@link ServiceConfigurationError} is retained as the cause; same
     *                                 approach as {@code HandlerLoader.load()} in {@code kekrop-engine})
     */
    public static @NotNull Dialect resolve(@Nullable String name) {
        // Materialize discovery eagerly into a list: ServiceLoader instantiates providers lazily
        // during
        // iteration, so a broken registration would otherwise escape as a raw
        // ServiceConfigurationError
        // deep inside the package-private overload below, far from an addressed
        // KekropDatabaseException.
        List<Dialect> discovered = new ArrayList<>();
        try {
            for (Dialect dialect : ServiceLoader.load(Dialect.class)) {
                discovered.add(dialect);
            }
        } catch (ServiceConfigurationError e) {
            throw new KekropDatabaseException(
                    "Dialect discovery via ServiceLoader failed — check that every class registered "
                            + "under META-INF/services/"
                            + Dialect.class.getName()
                            + " exists, implements "
                            + Dialect.class.getSimpleName()
                            + ", and has a public no-arg constructor.",
                    e);
        }
        return resolve(name, discovered);
    }

    /**
     * Package-private test seam: resolves against an explicit candidate list instead of going through
     * {@link ServiceLoader}, so the fail-fast matrix can be exercised without classloader gymnastics
     * (precedent: {@code EntityRegistry}'s package-private {@code reset()}).
     *
     * @param name       the configured dialect name, or {@code null} if none is configured
     * @param candidates the candidate dialects to select among
     * @return the resolved dialect, never {@code null}
     * @throws KekropDatabaseException per the selection rules in the class Javadoc
     * @throws NullPointerException    if {@code candidates}, an element of it or an element's {@code
     *                                 name()} is {@code null} — on the auto-select path too
     */
    static @NotNull Dialect resolve(
            @Nullable String name, @NotNull Iterable<@NotNull Dialect> candidates) {
        Objects.requireNonNull(candidates, "candidates");

        // LinkedHashMap: preserves discovery order in the "available dialects" / "candidates"
        // messages,
        // so a fail-fast message is deterministic for a fixed candidate order rather than depending
        // on
        // hash-bucket placement.
        Map<String, Dialect> byName = new LinkedHashMap<>();
        for (Dialect candidate : candidates) {
            Objects.requireNonNull(candidate, "candidate");
            String candidateName = candidate.name();
            Objects.requireNonNull(candidateName, "candidate.name()");

            Dialect existing = byName.putIfAbsent(candidateName, candidate);
            if (existing != null) {
                throw new KekropDatabaseException(
                        "Duplicate dialect name '"
                                + candidateName
                                + "': both "
                                + existing.getClass().getName()
                                + " and "
                                + candidate.getClass().getName()
                                + " declare Dialect.name() == \""
                                + candidateName
                                + "\" — dialect names "
                                + "must be unique across every discovered Dialect implementation.");
            }
        }

        if (name != null) {
            Dialect selected = byName.get(name);
            if (selected == null) {
                throw new KekropDatabaseException(
                        "Unknown dialect '"
                                + name
                                + "' configured — no Dialect implementation with that "
                                + "name was discovered via ServiceLoader. Available dialects: "
                                + byName.keySet()
                                + ".");
            }
            return selected;
        }

        if (byName.isEmpty()) {
            throw new KekropDatabaseException(
                    "No Dialect implementation was discovered via ServiceLoader, and no dialect name is "
                            + "configured. Add a dialect module to the classpath (its META-INF/services "
                            + "entry registers it for discovery).");
        }
        if (byName.size() > 1) {
            throw new KekropDatabaseException(
                    "Several Dialect implementations were discovered ("
                            + byName.keySet()
                            + ") but none "
                            + "is configured — configure the dialect name to select among them.");
        }
        return byName.values().iterator().next();
    }
}
