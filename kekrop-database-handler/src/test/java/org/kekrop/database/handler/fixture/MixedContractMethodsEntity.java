package org.kekrop.database.handler.fixture;

import org.jetbrains.annotations.NotNull;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity mixing hand-written and generated contract methods (planning
 * outcome 3: "any mix of hand-written/generated across the three methods is legal"): {@code id} is
 * hand-written (a fixed sentinel, never touching the {@code kekropId} backing field), while
 * {@code save}/{@code delete} are left undeclared and therefore handler-generated.
 */
@Table
public class MixedContractMethodsEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @Override
    public @NotNull Long id() {
        return -1L;
    }
}
