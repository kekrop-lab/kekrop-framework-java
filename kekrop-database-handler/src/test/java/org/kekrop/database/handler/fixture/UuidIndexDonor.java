package org.kekrop.database.handler.fixture;

import java.util.UUID;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.TableSuperclass;

/** A donor declaring a plain and a unique B-tree index over its own {@code UUID} columns. */
@TableSuperclass(indexes = {@Index(columns = "token"), @Index(columns = "owner", unique = true)})
public class UuidIndexDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID)
    private UUID token;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID)
    private UUID owner;
}
