package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity combining all THREE of the mapping validations at
 * once — no accessible no-arg constructor (an explicit one-arg constructor is declared instead), a
 * {@code final} {@code @Attribute} field, and a user-declared member ({@code kekropId}) colliding with a
 * reserved {@code kekrop}-prefixed generated member name — used to prove all three are collected and
 * reported as ONE addressed {@code KekropDatabaseException} per entity (mirrors the "complete in one
 * pass" rule extended to these new checks).
 */
@Table
public class MultipleMappingViolationsEntity implements KekropEntity {

    // Must stay a field, never a local: it is the very @Attribute field under test (the fixture's
    // final-ness IS the 7b violation being proved) — a local variable carries no annotation and
    // would
    // stop testing anything (qodana).
    @SuppressWarnings({"unused", "FieldCanBeLocal"})
    @Attribute(type = ColumnType.STRING)
    private final String name;

    @SuppressWarnings("unused")
    private Long kekropId;

    public MultipleMappingViolationsEntity(String name) {
        this.name = name;
    }
}
