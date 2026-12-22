package org.kekrop.database.handler.fixture.other;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * (defect fix): a {@link TableSuperclass @TableSuperclass} donor deliberately in a
 * <b>different package</b> than its {@code @Table} subclass ({@code
 * org.kekrop.database.handler.fixture.SnapshotCrossPackageEntity}) — mirrors the cross-package precedent
 * ({@link CrossPackageHookDonor}'s own Javadoc): every same-package fixture in this suite would never
 * have caught a package-private-by-default access level on the new {@code kekropCopySnapshotFields}
 * member, since a same-package {@code super.<member>} call links regardless of the target's own access
 * level. This pair actually INVOKES the generated code (not merely {@code BytecodeAssertions}-verifies
 * it) so a link-time {@code IllegalAccessError} — invisible to structural verification — would surface.
 */
@TableSuperclass
public class SnapshotCrossPackageDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String donorLabel;
}
