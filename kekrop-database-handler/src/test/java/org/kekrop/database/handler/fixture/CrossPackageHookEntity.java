package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeInsert;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.database.handler.fixture.other.CrossPackageHookDonor;

/**
 * Regression fixture: the {@code @Table} half of the
 * cross-package hook fixture pair — see {@link CrossPackageHookDonor}'s Javadoc for the full rationale.
 * Extends a donor in a DIFFERENT package and declares its own {@code @BeforeInsert} hook under the exact
 * same method name as the donor's own, deliberately {@code private} on both sides so neither hook is a
 * genuine JLS override of the other: firing {@code beforeInsert(entity)} must run BOTH, base (donor)
 * first, then this entity's own — never one only, and never the donor's twice.
 */
@Table
public class CrossPackageHookEntity extends CrossPackageHookDonor implements KekropEntity {

    @BeforeInsert
    private void onFire() {
        firedHooks.add("entity");
    }
}
