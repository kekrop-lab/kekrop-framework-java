package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity carrying one {@code ColumnType.ENUM} attribute —
 * used by the engine-integration oracle to prove the generated read/write round trip for an enum-typed
 * field: {@code status}'s declared type, {@link EnumAttributeStatus}, is resolved via {@code
 * Context.neighbor(String)}'s compile-classpath fallback, never copied into the run's own
 * {@code classesDir}. {@code length = 10} comfortably fits every declared constant's {@code name}
 * ({@code PENDING} at 7 is the longest), so this fixture is also the build-time validation oracle's
 * "no violation" control.
 */
@Table
public class EnumAttributeEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.ENUM, length = 10)
    private EnumAttributeStatus status;
}
