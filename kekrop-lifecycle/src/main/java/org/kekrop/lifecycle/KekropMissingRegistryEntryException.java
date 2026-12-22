package org.kekrop.lifecycle;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;

/**
 * Thrown by {@link KekropModuleRegistry#get(Class, String)} when no entry was put into the registry
 * for the requested type (LIFECYCLE-EXCEPTION-2).
 */
public final class KekropMissingRegistryEntryException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler (precedent: {@code KekropDatabaseException}):
     * this class is never actually serialized, so the value carries no compatibility history — it
     * exists only to keep the strict-lint build ({@code -Xlint:all}) free of the {@code [serial]}
     * warning.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception, naming both the missing type and the module that requested it.
     *
     * @param type        the requested type, never {@code null}
     * @param requestedBy the identity of the module that made the request, never {@code null}
     */
    public KekropMissingRegistryEntryException(
            @NotNull Class<?> type, @NotNull String requestedBy) {
        super(
                "Module '"
                        + requestedBy
                        + "' requested a registry entry of type '"
                        + type.getName()
                        + "', but the application never put one in before the run.");
    }
}
