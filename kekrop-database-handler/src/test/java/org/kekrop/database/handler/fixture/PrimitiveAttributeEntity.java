package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity carrying exactly one violation — a primitive-typed
 * {@link Attribute @Attribute} field — used by the {@code TableHandler} engine-integration oracle to
 * prove the full real pipeline (ServiceLoader discovery, the Class-File API read, class-level {@code @Table}
 * dispatch) wires up to a build-failing {@code KekropDatabaseException}, not just the handler in
 * isolation.
 */
@Table
public class PrimitiveAttributeEntity implements KekropEntity {

    // Read only as compiled bytes by the annotation scanner during the @Table validation sweep;
    // never
    // referenced from Java (see class Javadoc) (precedent).
    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.INT)
    private int count;
}
