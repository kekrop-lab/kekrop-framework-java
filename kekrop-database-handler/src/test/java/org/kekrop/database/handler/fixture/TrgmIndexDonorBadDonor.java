package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.TableSuperclass;

/**
 * A donor whose own indexes break three TRGM_OPS rules (a GIN over a JSONB column, a unique GIN over a STRING
 * column, TRGM_OPS on a BTREE): the build must fail at THIS donor's dispatch with one complete report.
 */
@TableSuperclass(
        indexes = {
            @Index(
                    columns = "doc",
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.TRGM_OPS),
            @Index(
                    columns = "label",
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.TRGM_OPS,
                    unique = true),
            @Index(columns = "label", operatorClass = GinOperatorClass.TRGM_OPS)
        })
public class TrgmIndexDonorBadDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}
