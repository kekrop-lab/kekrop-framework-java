package org.kekrop.web.handler.route;

import org.jetbrains.annotations.NotNull;

/**
 * A build-time consistency violation found while building the route table — every one of the
 * route-table ERROR cases throws this.
 *
 * <p>Bare name, not {@code Kekrop}-prefixed: {@code kekrop-web-handler} is build-time-only codegen,
 * never shipped onto the app runtime classpath, so this sits on the build-time-internals side of the
 * naming split ({@code FRAMEWORK-EXCEPTIONS-1}); the prefixed names are reserved for the app-facing
 * runtime surface. Mirrors
 * {@link org.kekrop.engine.EngineException}'s own naming, one layer up in this module's own domain.
 *
 * <p>Every message names the offending site(s) with enough detail to fix without guessing — the
 * declaring class and method (and, for a two-site violation such as a path+verb duplicate, both
 * sites).
 */
public final class RouteTableException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler, mirroring every other exception in this
     * project ({@code kekrop-web}'s own ready-made exceptions, {@code KekropWebException}): this class
     * is never actually serialized, so the value carries no compatibility history — it exists only to
     * keep the strict-lint build ({@code -Xlint:all}) free of the {@code [serial]} warning.
     */
    @java.io.Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message, never {@code null}
     */
    public RouteTableException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause (e.g. a
     * {@code @Query(def = ...)} value that failed to parse against its own target type).
     *
     * @param message the addressed failure message, never {@code null}
     * @param cause   the underlying cause, never {@code null}
     */
    public RouteTableException(@NotNull String message, @NotNull Throwable cause) {
        super(message, cause);
    }
}
