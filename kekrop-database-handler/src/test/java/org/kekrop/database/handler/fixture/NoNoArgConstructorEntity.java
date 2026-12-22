package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity declaring an explicit constructor and therefore carrying NO accessible
 * no-arg constructor (declaring any explicit constructor suppresses Java's implicit default one) — the
 * no-arg-constructor validation: {@code kekropFromRow} instantiates through a no-arg
 * constructor, so its absence must fail the build, addressed by this entity's class name.
 */
@Table
public class NoNoArgConstructorEntity implements KekropEntity {

    // Deliberately non-final, non-local: this fixture's whole point is a plain @Attribute field on
    // an
    // entity that carries no accessible no-arg constructor (7a) — making the field final/local
    // would
    // change what is under test (final trips the DISTINCT 7b validation) without altering the
    // intent
    // (qodana).
    @SuppressWarnings({"unused", "CanBeFinal", "FieldCanBeLocal", "FieldMayBeFinal"})
    @Attribute(type = ColumnType.STRING)
    private String name;

    public NoNoArgConstructorEntity(String name) {
        this.name = name;
    }
}
