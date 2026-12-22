package org.kekrop.database.handler.fixture;

import java.time.Instant;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table(createdAt = true, updatedAt = true)} entity that hand-writes BOTH {@link
 * KekropEntity} timestamp accessors ({@code createdAt}, {@code updatedAt}) — the timestamp-accessor
 * counterpart to {@link HandWrittenContractMethodsEntity}, pinning the per-method skip
 * ({@code TableHandler#generateContractMethodOverrides}) for the two accessors
 * added: a method declared WITH a body in the user class is fully hand-written, and the
 * method-body-opacity invariant means the handler must leave it byte-for-byte untouched, never
 * overwriting it with the generated read of the hidden {@code kekropCreatedAt}/{@code kekropUpdatedAt}
 * field.
 * <p>
 * Each hand-written accessor returns a fixed sentinel {@link Instant} — observable proof it still runs
 * exactly the user-written logic, not the handler-generated read of the hidden field (which would return
 * {@code null} here, since no write accessor is ever invoked by this suite).
 */
@Table(createdAt = true, updatedAt = true)
public class HandWrittenTimestampAccessorsEntity implements KekropEntity {

    @Override
    public @NotNull Instant createdAt() {
        return Instant.EPOCH.plusSeconds(1);
    }

    @Override
    public @NotNull Instant updatedAt() {
        return Instant.EPOCH.plusSeconds(2);
    }
}
