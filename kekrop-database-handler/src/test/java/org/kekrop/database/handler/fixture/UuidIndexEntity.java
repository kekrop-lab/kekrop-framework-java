package org.kekrop.database.handler.fixture;

import java.util.UUID;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/** A plain and a unique B-tree index, each over a {@code UUID} column. */
@Table(indexes = {@Index(columns = "token"), @Index(columns = "owner", unique = true)})
public class UuidIndexEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID)
    private UUID token;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID)
    private UUID owner;
}
