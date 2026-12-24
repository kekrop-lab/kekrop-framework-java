package org.kekrop.web;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A route's returned value that is either a success {@link Response} or a {@link KekropRefusal}
 * ({@code WEB-OUTCOME-1}). Created only by {@link #ok(Response)}, {@link #ok()} or
 * {@link #refuse(KekropRefusal)}; immutable once created and holding exactly one of the two. Defines no
 * {@code equals}, {@code hashCode} or {@code toString}, so two outcomes are equal only when they are the same
 * instance.
 *
 * <p>Carries no status member ({@code WEB-OUTCOME-3}): the success status comes from {@link Status @Status},
 * the refusal status from {@link StatusCode @StatusCode} on the refusal's type, both at build time. The
 * accessor names {@link #refused()}, {@link #response()} and {@link #refusal()} are the contract with the
 * generated dispatcher ({@code WEB-OUTCOME-4}).
 *
 * @param <T> the success response body's type
 * @param <R> the refusal type
 */
public final class Outcome<T, R extends KekropRefusal> {

    private final Response<T> response;
    private final R refusal;

    private Outcome(Response<T> response, R refusal) {
        this.response = response;
        this.refusal = refusal;
    }

    /**
     * Creates the success outcome carrying a response, with whatever body, headers and cookies it has; an
     * {@code Outcome<Void, R>} that needs no header or cookie is made by {@link #ok()}. The refusal type
     * {@code R} is not constrained by the argument, so it is inferred from the declared return type of the route.
     *
     * @param response the success response, never {@code null}
     * @param <T>      the body type
     * @param <R>      the refusal type
     * @return the outcome carrying {@code response}
     * @throws NullPointerException if {@code response} is {@code null}
     */
    public static <T, R extends KekropRefusal> @NotNull Outcome<T, R> ok(
            @NotNull Response<T> response) {
        Objects.requireNonNull(response, "response must not be null");
        return new Outcome<>(response, null);
    }

    /**
     * Creates the success outcome without a body ({@code WEB-OUTCOME-5}), for a route declaring
     * {@code Outcome<Void, R>}, which answers it with {@code 204}. A success that carries headers or cookies
     * is made by {@link #ok(Response)} with a {@code Response<Void>}.
     *
     * @param <R> the refusal type
     * @return a success outcome whose response has a {@code null} body, no header and no cookie
     */
    public static <R extends KekropRefusal> @NotNull Outcome<Void, R> ok() {
        return new Outcome<>(Response.of(null), null);
    }

    /**
     * Creates the refusal outcome. The success body type {@code T} is not constrained by the argument, so it
     * is inferred from the declared return type of the route.
     *
     * @param refusal the refusal, never {@code null}
     * @param <T>     the body type
     * @param <R>     the refusal type
     * @return the outcome carrying {@code refusal}
     * @throws NullPointerException if {@code refusal} is {@code null}
     */
    public static <T, R extends KekropRefusal> @NotNull Outcome<T, R> refuse(@NotNull R refusal) {
        Objects.requireNonNull(refusal, "refusal must not be null");
        return new Outcome<>(null, refusal);
    }

    /**
     * Tells the two outcomes apart; test it before {@link #response()} or {@link #refusal()}.
     *
     * @return {@code true} for a refusal, {@code false} for a success
     */
    public boolean refused() {
        return refusal != null;
    }

    /**
     * The carried success response: the very instance given to {@link #ok(Response)}, or, for an outcome made
     * by {@link #ok()}, one with a {@code null} body and no header or cookie.
     *
     * @return the response, never {@code null}
     * @throws IllegalStateException if this outcome is a refusal
     */
    public @NotNull Response<T> response() {
        if (response == null) {
            throw new IllegalStateException(
                    "Outcome.response() called on a refusal (WEB-OUTCOME-2); test refused() first.");
        }
        return response;
    }

    /**
     * The carried refusal, the very instance given to {@link #refuse(KekropRefusal)}.
     *
     * @return the refusal, never {@code null}
     * @throws IllegalStateException if this outcome is a success
     */
    public @NotNull R refusal() {
        if (refusal == null) {
            throw new IllegalStateException(
                    "Outcome.refusal() called on a success (WEB-OUTCOME-2); test refused() first.");
        }
        return refusal;
    }
}
