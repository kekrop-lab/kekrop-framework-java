package org.kekrop.database.handler.fixture;

import java.time.Instant;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * A minimal, fully valid {@link TableSuperclass @TableSuperclass} donor: one
 * {@code private} {@code @Attribute} field ({@code createdAt}), no superclass of its own (extends {@code
 * java.lang.Object} implicitly). Used as the TOP of the two-level chain ({@link AttributeDonorEntity})
 * and, via {@link AttributeDonorParent}, as the TOP of the three-level chain ({@link
 * AttributeDonorGrandchildEntity}).
 */
@TableSuperclass
public class AttributeDonorBase {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TIMESTAMP)
    private Instant createdAt;
}
