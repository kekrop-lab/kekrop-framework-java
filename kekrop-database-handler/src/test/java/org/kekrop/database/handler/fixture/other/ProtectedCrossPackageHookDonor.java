package org.kekrop.database.handler.fixture.other;

import java.util.ArrayList;
import java.util.List;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.TableSuperclass;

/**
 * The {@code protected} branch of the full override matrix (the dispatch
 * asked for private / package-private-same-package / package-private-cross-package / protected / public,
 * each asserted by the observed fire list). Deliberately in a DIFFERENT package than its overriding
 * subclass ({@link org.kekrop.database.handler.fixture.ProtectedCrossPackageHookEntity}) — unlike
 * package-private, a {@code protected} member IS inherited (and therefore overridable) by a subclass in a
 * different package (JLS 8.4.8.1), so this is the one access level where a cross-package same-name,
 * same-descriptor subclass method genuinely overrides regardless of package.
 */
@TableSuperclass
public class ProtectedCrossPackageHookDonor {

    @SuppressWarnings("unused")
    protected final List<String> stampLog = new ArrayList<>();

    @BeforeInsert
    protected void stamp() {
        stampLog.add("donor");
    }
}
