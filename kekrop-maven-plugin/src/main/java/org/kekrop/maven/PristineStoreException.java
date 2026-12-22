package org.kekrop.maven;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;

/**
 * Signals that {@code target/kekrop}'s pristine-copy state is corrupted beyond
 * what {@link PristineStore} can repair on its own: the index names a class this plugin has not
 * touched since its last run (the class file's current hash still matches the recorded post-generation
 * hash), but the pristine copy that should back it up is missing.
 * <p>
 * This can only happen from an external interference with {@code target/kekrop} (a manual edit, a
 * partial/interrupted disk operation, a build tool other than this plugin touching that tree) — the
 * plugin's own read/write sequence never produces it. It is unchecked because it is a fail-fast build
 * error, not a recoverable condition: the message tells the user to run {@code mvn clean} rather than
 * have the plugin guess at a repair.
 */
public class PristineStoreException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler: {@link RuntimeException} is {@link
     * java.io.Serializable}, so an implicit UID would be derived from the class shape and would change
     * silently on any edit to it. This class is never actually serialized (it is thrown and read as a
     * message), so the value carries no compatibility history — it exists to keep the declaration stable
     * and the strict-lint build ({@code -Xlint:all}) free of the {@code [serial]} warning.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message the failure description, including the {@code mvn clean} remedy; never {@code null}
     */
    public PristineStoreException(@NotNull String message) {
        super(message);
    }
}
