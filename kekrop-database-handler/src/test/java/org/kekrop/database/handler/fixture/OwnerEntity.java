package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A fully valid {@link Table @Table} entity used as the {@code references} target by
 * {@link ChildEntity}, exercising a real cross-entity reference chain read through the Class-File API (not a
 * hand-built model) by the {@code TableHandler} engine-integration oracle.
 */
@Table
public class OwnerEntity implements KekropEntity {

    // Read only as compiled bytes by the annotation scanner during the @Table validation sweep;
    // never
    // referenced from Java (see class Javadoc) (precedent).
    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;
}
