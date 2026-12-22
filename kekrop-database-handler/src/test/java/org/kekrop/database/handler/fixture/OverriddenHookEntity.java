package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeInsert;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * scope item 4: overrides {@link OverriddenHookDonor#stamp} — SAME name, SAME
 * (zero-argument) descriptor — and redeclares {@code @BeforeInsert} on the override itself. Firing {@code
 * beforeInsert(entity)} must run THIS class's own {@link #stamp} exactly once: the donor's own generated
 * {@code kekropBeforeInsert} calls {@code this.stamp} virtually, which already dispatches to this
 * override at runtime — the entity's own generated {@code kekropBeforeInsert} must NOT also add a
 * second, independent {@code this.stamp} call, or {@link OverriddenHookDonor#overrideLog} would record
 * the SAME override twice.
 */
@Table
public class OverriddenHookEntity extends OverriddenHookDonor implements KekropEntity {

    @Override
    @BeforeInsert
    protected void stamp() {
        overrideLog.add("entity");
    }
}
