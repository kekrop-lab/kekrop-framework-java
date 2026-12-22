package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeInsert;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.database.handler.fixture.other.ProtectedCrossPackageHookDonor;

/**
 * Overrides {@link ProtectedCrossPackageHookDonor#stamp} (same name,
 * same zero-argument descriptor) from a DIFFERENT package. A {@code protected} donor hook IS overridable
 * across packages (unlike package-private), so this must fire exactly once — never the donor's own body,
 * never twice — and the cross-package {@code super.kekropBeforeInsert} chain call must link and run
 * without an {@code IllegalAccessError} (the donor's own glue is unconditionally {@code protected}).
 */
@Table
public class ProtectedCrossPackageHookEntity extends ProtectedCrossPackageHookDonor
        implements KekropEntity {

    @Override
    @BeforeInsert
    protected void stamp() {
        stampLog.add("entity");
    }
}
