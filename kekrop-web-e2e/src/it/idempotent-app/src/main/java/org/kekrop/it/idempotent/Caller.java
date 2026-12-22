package org.kekrop.it.idempotent;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.IdempotencyScope;

/** The authenticated user; its scope is the user, so one key of two users never meets one record. */
public record Caller(@NotNull String user) implements IdempotencyScope {

    @Override
    public @NotNull String idempotencyScope() {
        return "user:" + user;
    }
}
