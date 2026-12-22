package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Probe: identity-by-definition must NOT collapse two indexes over the SAME
 * columns AND the same {@link Index#unique} that differ only by {@link Index#where}.
 * {@link IndexDonorDeclaredTwoLevelDonor} contributes {@code @Index(columns = "code", unique = true)}
 * (default {@code where = ""}); this entity ALSO declares its own {@code @Index} over the SAME column,
 * ALSO {@code unique = true}, but with a non-default {@code where} predicate — a distinct definition
 * (identity is {@code (columns, unique, where)}), so both must survive as two separate
 * {@code IndexMeta} entries, never collapse to one.
 */
@Table(indexes = {@Index(columns = "code", unique = true, where = "code IS NOT NULL")})
public class IndexDonorDeclaredWhereVariantEntity extends IndexDonorDeclaredTwoLevelDonor
        implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}
