package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity combining TWO independent problems on purpose, for the
 * "UNRESOLVED plus an unrelated violation" engine-integration oracle: an out-of-build superclass ({@link
 * TransitiveBaseEntity}, deliberately absent from the staged classes folder — the walk ends
 * {@code UNRESOLVED}) AND an unrelated violation (a primitive-typed {@code @Attribute} field).
 * Proves the two are handled independently: the check is silently skipped (a WARN, never a
 * violation of its own) while the unrelated primitive-field violation still fails the build on its own.
 */
@Table
public class UnresolvedSuperclassEntityWithPrimitiveAttribute extends TransitiveBaseEntity {

    // Read only as compiled bytes by the annotation scanner during the @Table validation sweep;
    // never
    // referenced from Java (precedent: TransitiveEntity#name).
    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.INT)
    private int count;
}
