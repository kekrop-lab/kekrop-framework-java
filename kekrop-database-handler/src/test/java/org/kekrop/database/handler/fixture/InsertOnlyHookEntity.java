package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity declaring ONLY {@code @BeforeInsert} — no {@code @BeforeUpdate}, no
 * {@code @BeforeDelete}. Used to prove the hook glue is generated per-kind, never
 * all-or-nothing: this entity must gain {@code kekropBeforeInsert} but neither the typed snapshot copy
 * machinery ({@code kekropSnapshot}/{@code kekropSnapshotValue}/{@code kekropRefreshSnapshot}, which exist
 * ONLY for an entity declaring {@code @BeforeUpdate}) nor a {@code kekropBeforeDelete} glue method.
 */
@Table
public class InsertOnlyHookEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;

    @SuppressWarnings("unused")
    private int insertCount;

    @BeforeInsert
    private void onInsert() {
        insertCount++;
    }
}
