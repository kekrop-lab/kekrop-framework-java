package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity that does NOT itself declare {@code implements KekropEntity} — it
 * satisfies the contract only TRANSITIVELY, via its superclass {@link TransitiveBaseEntity}.
 * Used by the {@code TableHandler} engine-integration oracle to prove the transitive walk against a real
 * compiled, Class-File-API-read hierarchy (two independently compiled {@code .class} files staged in the same run),
 * not just the hand-built-model unit tests in {@code TableHandlerTest}.
 */
@Table
public class TransitiveEntity extends TransitiveBaseEntity {

    // Read only as compiled bytes by the annotation scanner during the @Table validation sweep;
    // never
    // referenced from Java (see class Javadoc) (precedent).
    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;
}
