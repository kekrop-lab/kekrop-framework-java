package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A fully valid {@link Table @Table} entity declaring NO hand-written contract-method bodies — used by
 * the engine-integration oracle to prove all three {@link KekropEntity} contract methods
 * ({@code save}, {@code delete}, {@code id}) are handler-generated (no body present in the
 * user class means fully generated): {@code id} reads the {@code kekropId} backing field,
 * {@code save}/{@code delete} each delegate to a single call on {@code KekropDatabase.get}.
 */
@Table
public class ContractMethodEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;
}
