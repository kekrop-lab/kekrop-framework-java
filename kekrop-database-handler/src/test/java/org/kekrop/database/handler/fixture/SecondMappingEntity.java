package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A second, independently valid {@link Table @Table} entity, processed alongside {@link MappingEntity}
 * in the same {@code KekropEngine} run — used by the registrar engine-integration oracle to prove
 * {@code registerAll()} populates {@code EntityRegistry} for EVERY entity the run touched, not just the
 * first one handled.
 */
@Table
public class SecondMappingEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String title;
}
