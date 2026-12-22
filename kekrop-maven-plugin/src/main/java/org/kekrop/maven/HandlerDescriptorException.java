package org.kekrop.maven;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Signals that a Kekrop handler descriptor is present but invalid — a malformed feature contract.
 * <p>
 * <b>Why a dedicated runtime type.</b> The scanner ({@link HandlerDescriptorScanner}) and the GAV
 * parser ({@link HandlerCoordinates#parse(String)}) live in the Maven-agnostic core, so they must not
 * throw Maven's {@code MojoExecutionException} (that would drag the Maven API into the pure core and
 * break unit-testability). They throw this domain exception instead; the Mojos catch it and wrap it
 * into a {@code MojoExecutionException} for the build.
 * <p>
 * It is unchecked because a broken descriptor is a fail-fast build error, not a recoverable condition:
 * the offending artifact ships an invalid contract and the build must stop rather than silently proceed.
 */
public class HandlerDescriptorException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler: {@link RuntimeException} is {@link
     * java.io.Serializable}, so an implicit UID would be derived from the class shape and would change
     * silently on any edit to it. This class is never actually serialized (it is thrown and read as a
     * message), so the value carries no compatibility history — it exists to keep the declaration stable
     * and the strict-lint build ({@code -Xlint:all}) free of the {@code [serial]} warning.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with no underlying cause.
     *
     * @param message the failure description; it names the offending jar or value, never {@code null}
     */
    public HandlerDescriptorException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception wrapping the failure that made the descriptor unusable.
     *
     * @param message the failure description; it names the offending jar or value, never {@code null}
     * @param cause   the underlying failure (for example an unreadable archive), may be {@code null}
     */
    public HandlerDescriptorException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
