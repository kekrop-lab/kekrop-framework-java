package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A fully valid {@link Table @Table} entity whose {@code references} attribute points back at its
 * <b>own</b> class (a tree/self-referencing shape, e.g. {@code parentId}) — the neighbor-resolution
 * edge case where {@link org.kekrop.engine.Context#neighbor(String)} must resolve the very class
 * currently being handled rather than treating it as absent.
 */
@Table
public class SelfReferencingEntity implements KekropEntity {

    // Read only as compiled bytes by the annotation scanner during the @Table validation sweep;
    // never
    // referenced from Java (see class Javadoc) (precedent).
    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, references = SelfReferencingEntity.class)
    private Long parentId;
}
