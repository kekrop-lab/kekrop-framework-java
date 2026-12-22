package org.kekrop.database.handler.fixture;

import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity (external-id flag OFF) that declares its own {@code externalId()} — the
 * handler must never overwrite it (fact DATABASE-HANDLER-EXTERNALID-2).
 */
@Table
public class HandWrittenExternalIdAccessorEntity implements KekropEntity {

    @Override
    public @NotNull String externalId() {
        return "hand-written-external-id";
    }
}
