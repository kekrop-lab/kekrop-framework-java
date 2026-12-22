package org.kekrop.database.handler.fixture;

import java.util.UUID;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** A valid donor contributing one {@code java.util.UUID} attribute of logical type {@code UUID}. */
@TableSuperclass
public class UuidColumnDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID)
    private UUID donated;
}
