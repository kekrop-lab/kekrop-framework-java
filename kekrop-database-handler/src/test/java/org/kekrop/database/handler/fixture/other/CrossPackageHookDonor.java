package org.kekrop.database.handler.fixture.other;

import java.util.ArrayList;
import java.util.List;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.TableSuperclass;

/**
 * Regression fixture: a
 * {@link TableSuperclass @TableSuperclass} donor deliberately in a <b>different package</b> than its {@code @Table} subclass
 * ({@code org.kekrop.database.handler.fixture.CrossPackageHookEntity}) — every other hook fixture in this
 * suite shares one package with its subclass, which is exactly why neither defect was caught by
 * a same-package test.
 * <p>
 * <b>Donor glue access level.</b> This donor sits at the TOP of its own chain (no donor
 * ancestor of its own), so its generated {@code kekropBeforeInsert} used to be woven {@code
 * PACKAGE_PRIVATE} (only {@code chainsToAncestor ? PROTECTED : PACKAGE_PRIVATE}). The subclass entity's
 * own generated glue emits {@code super.kekropBeforeInsert} against it; from a different package, a
 * package-private target is not just inaccessible from Java source, it is an {@code IllegalAccessError}
 * at link time — {@code BytecodeAssertions} verifies structure, never real cross-class accessibility, so it
 * cannot catch this. The fix makes a donor's own hook glue unconditionally {@code PROTECTED} (mirroring
 * {@code TableSuperclassHandler}'s already-unconditional {@code kekropHydrateAttributes}/{@code
 * kekropAttributeValue}), which this fixture exercises by actually loading and INVOKING the generated
 * bytecode (verification alone would not have caught the original defect).
 * <p>
 * <b>Name equality mistaken for override.</b> {@link #onFire} is deliberately {@code
 * private} and shares its exact name with the subclass entity's own {@code @BeforeInsert} hook. A {@code
 * private} method is never overridden (JLS 8.4.8.1) — doubly so across two different packages, where even
 * a package-private method could not be — so the two same-named hooks are two entirely independent
 * methods that must BOTH fire. The buggy predicate compared names only and wrongly suppressed the
 * subclass's own explicit call, silently dropping it.
 */
@TableSuperclass
public class CrossPackageHookDonor {

    /**
     * Shared firing-order oracle, {@code protected} (not package-private, unlike {@code
     * org.kekrop.database.handler.fixture.HookChainBaseDonor#firedHooks}, inaccessible from this
     * different package) so the subclass entity, in a different package, can append to it through
     * ordinary inherited-member access.
     */
    @SuppressWarnings("unused")
    protected final List<String> firedHooks = new ArrayList<>();

    @BeforeInsert
    private void onFire() {
        firedHooks.add("donor");
    }
}
