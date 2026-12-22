package org.kekrop.database.handler.fixture.other;

import org.kekrop.database.BeforeInsert;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * The POSITIVE direction of the package-private-hook
 * comparison — this entity sits in the SAME package as {@link PackagePrivateHookDonor}, so its own
 * same-named, same-descriptor {@link #onFire} IS a genuine JLS override (JLS 8.4.8.1 / JVMS 5.4.5: a
 * package-private method is overridden by a subclass method of the same name and descriptor declared in
 * the SAME runtime package). The hook must fire exactly once — never the donor's own body, never twice.
 */
@Table
public class PackagePrivateHookSamePackageEntity extends PackagePrivateHookDonor
        implements KekropEntity {

    @Override
    @BeforeInsert
    void onFire() {
        firedHooks.add("entity");
    }
}
