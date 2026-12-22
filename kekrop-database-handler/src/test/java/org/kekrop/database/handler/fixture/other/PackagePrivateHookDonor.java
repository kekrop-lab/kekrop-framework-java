package org.kekrop.database.handler.fixture.other;

import java.util.ArrayList;
import java.util.List;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.TableSuperclass;

/**
 * A {@link TableSuperclass @TableSuperclass} donor
 * whose own {@code @BeforeInsert} hook, {@link #onFire}, is deliberately PACKAGE-PRIVATE (no access
 * modifier) — the one {@code AccessLevel} branch {@code TableHandler#isGenuineHookOverride} takes that
 * neither the round-1 {@code private} fixture ({@link CrossPackageHookDonor}) nor the {@code protected}
 * fixture ({@link org.kekrop.database.handler.fixture.OverriddenHookDonor}) ever exercises: {@code
 * packageOf(declaringClass).equals(packageOf(ancestorHook.declaringQName))}.
 * <p>
 * Paired with two different {@code @Table} subclasses in this suite so BOTH directions of that
 * package-equality comparison run under test:
 * <ul>
 * <li>{@link org.kekrop.database.handler.fixture.PackagePrivateHookCrossPackageEntity} — a DIFFERENT
 * package than this donor's own: NOT an override (a package-private member is not even inherited outside
 * its own package), so both hooks must fire.</li>
 * <li>{@link PackagePrivateHookSamePackageEntity} — the SAME package as this donor: a genuine JLS
 * override, so the hook must fire exactly once.</li>
 * </ul>
 */
@TableSuperclass
public class PackagePrivateHookDonor {

    /**
     * {@code protected}, not package-private, purely so BOTH subclass fixtures — one in this same
     * package, one in a different package — can append to the shared firing-order oracle through
     * ordinary inherited-member access; it plays no role in the access-level comparison under test, which
     * concerns only {@link #onFire()} itself.
     */
    @SuppressWarnings("unused")
    protected final List<String> firedHooks = new ArrayList<>();

    @BeforeInsert
    void onFire() {
        firedHooks.add("donor");
    }
}
