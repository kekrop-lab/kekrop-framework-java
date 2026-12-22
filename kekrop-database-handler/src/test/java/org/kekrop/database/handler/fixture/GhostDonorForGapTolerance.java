package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Fixture (unresolvable-ancestor tolerance probe): a perfectly ordinary donor,
 * compiled normally, but DELIBERATELY never copied into {@link UnresolvableAncestorGapEntity}'s own
 * engine run — simulating an ancestor that lives outside this build (a different module's jar not yet
 * built, precedent: {@code TransitiveBaseEntity}'s own role in the harness). See {@link
 * UnresolvableAncestorGapEntity}'s Javadoc.
 */
@TableSuperclass
public class GhostDonorForGapTolerance {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String ghostField;
}
