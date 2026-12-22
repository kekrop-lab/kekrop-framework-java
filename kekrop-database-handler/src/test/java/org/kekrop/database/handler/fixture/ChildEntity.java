package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A fully valid {@link Table @Table} entity carrying a {@code references} attribute pointing at
 * {@link OwnerEntity} (also {@code @Table}-annotated), used to prove a real cross-entity reference
 * chain — read through the Class-File API from two independently compiled classes, both processed by
 * {@code TableHandler} in the same {@code KekropEngine} run — passes validation and both classes are
 * successfully codegenerated (each carries zero violations, so a builder is requested for each and the
 * mapping glue is generated on both).
 */
@Table
public class ChildEntity implements KekropEntity {

    // Read only as compiled bytes by the annotation scanner during the @Table validation sweep;
    // never
    // referenced from Java (see class Javadoc) (precedent).
    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, references = OwnerEntity.class)
    private Long ownerId;
}
