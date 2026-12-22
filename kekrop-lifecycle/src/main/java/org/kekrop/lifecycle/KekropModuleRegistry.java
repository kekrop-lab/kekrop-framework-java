package org.kekrop.lifecycle;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The configuration registry the application fills before starting its modules (LIFECYCLE-REGISTRY-1).
 * <p>
 * The application builds it via {@link #builder()}, {@link Builder#put(Class, Object) put}s a type-keyed
 * entry for each value the run needs, then {@link Builder#build() build}s it. The built registry declares
 * no write method at all (LIFECYCLE-REGISTRY-5) and never creates, scans, resolves or injects anything
 * (LIFECYCLE-REGISTRY-8).
 * <p>
 * Read an entry with {@link #get(Class, String) get} (fails fast, naming the asking module, when absent)
 * or {@link #tryGet(Class) tryGet} when absence is a legitimate configuration.
 */
public final class KekropModuleRegistry {

    private final Map<Class<?>, Object> values;

    private KekropModuleRegistry(@NotNull Map<Class<?>, Object> values) {
        this.values = values;
    }

    /**
     * Starts building a new registry.
     *
     * @return a fresh, empty {@link Builder}, never {@code null}
     */
    @NotNull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the entry put for the given type, type-safely: the very instance put under that type,
     * cast through {@link Class#cast} to the requested type (LIFECYCLE-REGISTRY-2).
     *
     * @param type        the requested type, never {@code null}
     * @param requestedBy the identity of the module making the request — normally its own
     *                    {@link KekropModule#id()} — used only to address a missing-entry failure,
     *                    never {@code null}
     * @param <T>         the requested type
     * @return the entry put for {@code type}, never {@code null}
     * @throws KekropMissingRegistryEntryException if the application never put an entry for
     *                                              {@code type}, naming both {@code type} and
     *                                              {@code requestedBy}
     * @throws NullPointerException                if {@code type} or {@code requestedBy} is
     *                                              {@code null}
     */
    @NotNull
    public <T> T get(@NotNull Class<T> type, @NotNull String requestedBy) {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(requestedBy, "requestedBy must not be null");
        Object value = values.get(type);
        if (value == null) {
            throw new KekropMissingRegistryEntryException(type, requestedBy);
        }
        return type.cast(value);
    }

    /**
     * Returns the entry put for the given type as an {@link Optional}: the explicit optional read for a
     * module to which absence is a legitimate configuration (LIFECYCLE-REGISTRY-7). It takes no
     * {@code requestedBy} and never throws {@link KekropMissingRegistryEntryException}.
     *
     * @param type the requested type, never {@code null}
     * @param <T>  the requested type
     * @return the entry put for {@code type}, or {@link Optional#empty()} if the application never put
     *         one — never {@code null}
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    public <T> Optional<T> tryGet(@NotNull Class<T> type) {
        Objects.requireNonNull(type, "type must not be null");
        return Optional.ofNullable(type.cast(values.get(type)));
    }

    /**
     * Returns a new registry containing every entry this one holds, plus one additional type-keyed entry.
     * Package-private: used by {@link KekropLifecycle} to layer the {@link KekropRunningModules} view
     * (LIFECYCLE-RUNNING-8). Never a write to this instance: it always returns a brand-new immutable registry.
     *
     * @param type  the additional entry's type, never {@code null}
     * @param value the additional entry's value, never {@code null}
     * @param <T>   the additional entry's type
     * @return a new registry with every existing entry plus this one, never {@code null}
     */
    @NotNull
    @SuppressWarnings("SameParameterValue")
    <T> KekropModuleRegistry withEntry(@NotNull Class<T> type, @NotNull T value) {
        Map<Class<?>, Object> merged = new HashMap<>(values);
        merged.put(type, value);
        return new KekropModuleRegistry(Map.copyOf(merged));
    }

    /**
     * Accumulates type-keyed entries for a {@link KekropModuleRegistry}. Filled by the application,
     * before the run — never handed to a module.
     */
    public static final class Builder {

        private final Map<Class<?>, Object> values = new HashMap<>();

        private Builder() {}

        /**
         * Puts a type-keyed entry, type-safely. A second {@code put} for the same {@code type}
         * overwrites the first.
         *
         * @param type  the entry's type, never {@code null}
         * @param value the entry's value, never {@code null}
         * @param <T>   the entry's type
         * @return this builder, for chaining
         * @throws NullPointerException if {@code type} or {@code value} is {@code null}: no registry
         *                              entry is ever {@code null}
         */
        @NotNull
        public <T> Builder put(@NotNull Class<T> type, @NotNull T value) {
            Objects.requireNonNull(type, "type must not be null");
            Objects.requireNonNull(value, "value must not be null");
            values.put(type, value);
            return this;
        }

        /**
         * Builds the registry from every entry put so far. Snapshots the accumulated entries into an
         * immutable copy: a {@code put} on this builder after {@code build()} never affects the
         * registry already built.
         *
         * @return a new, immutable {@link KekropModuleRegistry}, never {@code null}
         */
        @NotNull
        public KekropModuleRegistry build() {
            return new KekropModuleRegistry(Map.copyOf(values));
        }
    }
}
