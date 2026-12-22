package org.kekrop.database.handler.fixture;

import org.jetbrains.annotations.NotNull;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity that hand-writes ALL THREE {@link KekropEntity} contract methods
 * ({@code save}, {@code delete}, {@code id}) — used by the engine-integration oracle to
 * pin the per-method skip: a method declared WITH a body in the user class is fully hand-written, and
 * the method-body-opacity invariant means the handler must leave it byte-for-byte untouched.
 * <p>
 * Each hand-written body increments its own dedicated static counter — observable proof it still runs
 * exactly the user-written logic, not a handler-generated dispatch into {@code KekropDatabase}, which
 * would instead throw a "database not open" {@code KekropDatabaseException} (no database is ever opened
 * by this suite). {@code id} returns a fixed sentinel, never touching the {@code kekropId}
 * backing field the generated override would read.
 */
@Table
public class HandWrittenContractMethodsEntity implements KekropEntity {

    public static int saveCalls = 0;
    public static int deleteCalls = 0;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @Override
    public void save() {
        saveCalls++;
    }

    @Override
    public void delete() {
        deleteCalls++;
    }

    @Override
    public @NotNull Long id() {
        return 999L;
    }
}
