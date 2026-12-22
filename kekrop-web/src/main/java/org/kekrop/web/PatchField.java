package org.kekrop.web;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A request-body member that tells three states apart, so a body can carry JSON Merge Patch semantics
 * ({@code WEB-PATCHFIELD-1}): the member was not sent ({@link #absent()}), it was sent as JSON {@code null}
 * ({@link #cleared()}), or it was sent with a value ({@link #of(Object)}).
 *
 * <p>Meant as a record component of a request body, where {@code KekropJson} reads it
 * ({@code WEB-CORE-JSON-23}). Exactly one of {@link #isAbsent()}, {@link #isCleared()} and {@link #hasValue()}
 * is {@code true}; {@link #value()} is refused outside the third state ({@code WEB-PATCHFIELD-2}). Equality goes
 * by state and value ({@code WEB-PATCHFIELD-3}). Immutable and thread-safe; the held value is not copied.
 *
 * @param <T> the type of the value of the third state
 */
public final class PatchField<T> {

    private enum State {
        ABSENT,
        CLEARED,
        VALUE
    }

    // The two valueless states carry no T, so one shared instance each serves every T.
    private static final PatchField<?> ABSENT = new PatchField<>(State.ABSENT, null);
    private static final PatchField<?> CLEARED = new PatchField<>(State.CLEARED, null);

    private final @NotNull State state;
    private final T value;

    private PatchField(@NotNull State state, T value) {
        this.state = state;
        this.value = value;
    }

    /**
     * The state "the member was not sent".
     *
     * @param <T> the value type
     * @return the absent field, never {@code null}
     */
    @SuppressWarnings("unchecked") // a valueless field holds no T, so the cast cannot be observed
    public static <T> @NotNull PatchField<T> absent() {
        return (PatchField<T>) ABSENT;
    }

    /**
     * The state "the member was sent as JSON {@code null}".
     *
     * @param <T> the value type
     * @return the cleared field, never {@code null}
     */
    @SuppressWarnings("unchecked") // a valueless field holds no T, so the cast cannot be observed
    public static <T> @NotNull PatchField<T> cleared() {
        return (PatchField<T>) CLEARED;
    }

    /**
     * The state "the member was sent with a value".
     *
     * @param value the value, never {@code null}; a {@code null} is expressed by {@link #cleared()}
     * @param <T>   the value type
     * @return a field holding {@code value}, never {@code null}
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public static <T> @NotNull PatchField<T> of(@NotNull T value) {
        Objects.requireNonNull(
                value, "value (a null is expressed by PatchField.cleared(), WEB-PATCHFIELD-1)");
        return new PatchField<>(State.VALUE, value);
    }

    /**
     * Whether the member was not sent.
     *
     * @return {@code true} for {@link #absent()}
     */
    public boolean isAbsent() {
        return state == State.ABSENT;
    }

    /**
     * Whether the member was sent as JSON {@code null}.
     *
     * @return {@code true} for {@link #cleared()}
     */
    public boolean isCleared() {
        return state == State.CLEARED;
    }

    /**
     * Whether the member was sent with a value.
     *
     * @return {@code true} for {@link #of(Object)}
     */
    public boolean hasValue() {
        return state == State.VALUE;
    }

    /**
     * The value of a field that {@link #hasValue() has one}.
     *
     * @return the value, never {@code null}
     * @throws IllegalStateException if the field is absent or cleared ({@code WEB-PATCHFIELD-2})
     */
    public @NotNull T value() {
        if (state != State.VALUE) {
            throw new IllegalStateException(
                    "PatchField is "
                            + stateName()
                            + ", it has no value; check hasValue() first (WEB-PATCHFIELD-2).");
        }
        return value;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PatchField<?> that
                && state == that.state
                && Objects.equals(value, that.value);
    }

    @Override
    public int hashCode() {
        return 31 * state.hashCode() + Objects.hashCode(value);
    }

    @Override
    public @NotNull String toString() {
        return state == State.VALUE
                ? "PatchField[value=" + value + "]"
                : "PatchField[" + stateName() + "]";
    }

    private @NotNull String stateName() {
        return state.name().toLowerCase(Locale.ROOT);
    }
}
