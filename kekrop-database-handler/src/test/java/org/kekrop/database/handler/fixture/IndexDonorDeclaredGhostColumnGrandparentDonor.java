package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * — donor-side validation failure probe: a plain, fully valid {@link
 * TableSuperclass @TableSuperclass} ancestor donor, contributing ONE real column ({@code real}), that
 * {@link IndexDonorDeclaredGhostColumnDonor} extends. Exists only so the ghost-column donor below has an
 * ANCESTOR donor chain to be checked against (not merely its own, empty-ancestor case) — proving the
 * donor-side {@code @Index.columns} check reads the donor's OWN visible chain (its own fields plus its
 * ancestors'), and that a real ancestor column does not accidentally satisfy an unrelated ghost name.
 */
@TableSuperclass
public class IndexDonorDeclaredGhostColumnGrandparentDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "real")
    private String real;
}
