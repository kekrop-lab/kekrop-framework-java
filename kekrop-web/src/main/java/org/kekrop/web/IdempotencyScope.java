package org.kekrop.web;

import org.jetbrains.annotations.NotNull;

/**
 * Names whose {@code Idempotency-Key} a request carries ({@code WEB-IDEMPOTENT-2}). An interceptor of an
 * {@link Idempotent @Idempotent} route implements it on the value it produces, and the generated dispatcher
 * reads it at run time; which value wins and what happens without one is {@code WEB-HANDLER-IDEMPOTENT-4}
 * and {@code WEB-IDEMPOTENT-3}.
 */
public interface IdempotencyScope {

    /**
     * The scope of the key, for example an identifier of the authenticated user.
     *
     * @return the scope string
     */
    @NotNull
    String idempotencyScope();
}
