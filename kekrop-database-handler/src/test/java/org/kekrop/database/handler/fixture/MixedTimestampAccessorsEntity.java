package org.kekrop.database.handler.fixture;

import java.time.Instant;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table(createdAt = true, updatedAt = true)} entity mixing a hand-written {@code
 * createdAt} with a left-undeclared, therefore handler-generated, {@code updatedAt} — the
 * timestamp-accessor counterpart to {@link MixedContractMethodsEntity} (the same rule
 * applied to the accessors: any mix of hand-written/generated across the two is
 * legal, the skip is checked independently per method).
 */
@Table(createdAt = true, updatedAt = true)
public class MixedTimestampAccessorsEntity implements KekropEntity {

    @Override
    public @NotNull Instant createdAt() {
        return Instant.EPOCH.plusSeconds(3);
    }
}
