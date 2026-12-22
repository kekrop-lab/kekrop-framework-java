package org.kekrop.database.handler.fixture;

import org.kekrop.database.BeforeInsert;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.database.handler.fixture.other.PackagePrivateHookDonor;

/**
 * The NEGATIVE direction of the package-private-hook
 * comparison — this entity sits in a DIFFERENT package than {@link PackagePrivateHookDonor}, so its own
 * same-named {@code onFire} is not, and cannot be, a JLS override of the donor's package-private hook
 * (JLS 8.4.8.1 / JVMS 5.4.5: a package-private method is inherited, and therefore overridable, only by a
 * subclass declared in the SAME runtime package). Both hooks must fire, base (donor) first — this is the
 * silent-drop symptom, now pinned for the package-private branch too.
 */
@Table
public class PackagePrivateHookCrossPackageEntity extends PackagePrivateHookDonor
        implements KekropEntity {

    @BeforeInsert
    void onFire() {
        firedHooks.add("entity");
    }
}
