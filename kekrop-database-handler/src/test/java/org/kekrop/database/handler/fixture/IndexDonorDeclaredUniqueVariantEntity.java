package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Probe: identity-by-definition must NOT collapse two indexes over the SAME
 * columns that differ only by {@link Index#unique}. {@link IndexDonorDeclaredTwoLevelDonor} contributes
 * {@code @Index(columns = "code", unique = true)}; this entity ALSO declares its own {@code @Index} over
 * the SAME column {@code code} but explicitly {@code unique = false} — a distinct definition (Identity is {@code (columns, unique, where)}), so both must survive as two separate
 * {@code IndexMeta} entries, never collapse to one.
 */
@Table(indexes = {@Index(columns = "code", unique = false)})
public class IndexDonorDeclaredUniqueVariantEntity extends IndexDonorDeclaredTwoLevelDonor
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}
