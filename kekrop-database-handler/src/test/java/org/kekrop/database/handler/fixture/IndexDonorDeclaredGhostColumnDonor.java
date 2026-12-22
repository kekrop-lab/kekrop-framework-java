package org.kekrop.database.handler.fixture;

import org.kekrop.database.Index;
import org.kekrop.database.TableSuperclass;

/**
 * — donor-side validation failure probe: a {@link TableSuperclass @TableSuperclass}
 * donor, extending {@link IndexDonorDeclaredGhostColumnGrandparentDonor} (contributing the real column
 * {@code real}), whose OWN {@link Index @Index} names a column ({@code ghost}) present NOWHERE in its own
 * visible chain — not its own fields (it declares none) and not its ancestor's ({@code real}). Must fail
 * the build at THIS donor's OWN {@code TableSuperclassHandler} dispatch — never at some subclass's, since
 * this donor has none in this fixture set — with the widened, donor-subject existence-check message.
 */
@TableSuperclass(indexes = {@Index(columns = "ghost")})
public class IndexDonorDeclaredGhostColumnDonor
        extends IndexDonorDeclaredGhostColumnGrandparentDonor {}
