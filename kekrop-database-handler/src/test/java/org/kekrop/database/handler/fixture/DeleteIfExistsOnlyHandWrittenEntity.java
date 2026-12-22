package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity hand-writing ONLY {@code deleteIfExists} — {@code save}/{@code
 * delete}/{@code id} left undeclared, therefore handler-generated. skip coverage
 * for the new {@code deleteIfExists} contract member (precedent: {@link DeleteOnlyHandWrittenEntity},
 * the equivalent fixture for {@code delete}): proves the mechanical per-method skip extends to the
 * fourth contract method without inspecting its declared body (method-body opacity, fact {@code
 * FRAMEWORK-OPACITY-1}).
 */
@Table
public class DeleteIfExistsOnlyHandWrittenEntity implements KekropEntity {

    public static int deleteIfExistsCalls = 0;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @Override
    public boolean deleteIfExists() {
        deleteIfExistsCalls++;
        return true;
    }
}
