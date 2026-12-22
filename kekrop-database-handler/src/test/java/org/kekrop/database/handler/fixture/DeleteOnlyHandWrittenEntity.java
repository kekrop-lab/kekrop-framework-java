package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity hand-writing ONLY {@code delete} — {@code save}/{@code id} left
 * undeclared, therefore handler-generated. Adversarial coverage: fills the mixed
 * matrix gap the existing fixtures leave (only "all three hand-written" and "only {@code id}
 * hand-written" were covered) with the complementary case — a single hand-written method other than
 * {@code id}, alongside two generated ones, including the generated {@code id} reading the
 * {@code kekropId} backing field.
 */
@Table
public class DeleteOnlyHandWrittenEntity implements KekropEntity {

    public static int deleteCalls = 0;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @Override
    public void delete() {
        deleteCalls++;
    }
}
