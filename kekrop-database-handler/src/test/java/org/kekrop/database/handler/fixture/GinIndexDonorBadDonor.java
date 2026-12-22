package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.TableSuperclass;

/**
 * A donor whose own indexes break all three index method rules (a GIN over a STRING column, a unique GIN over
 * a JSONB column, JSONB_PATH_OPS on a BTREE): the build must fail at THIS donor's dispatch with one complete
 * report.
 */
@TableSuperclass(
        indexes = {
            @Index(columns = "label", method = IndexMethod.GIN),
            @Index(columns = "doc", method = IndexMethod.GIN, unique = true),
            @Index(columns = "doc", operatorClass = GinOperatorClass.JSONB_PATH_OPS)
        })
public class GinIndexDonorBadDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.JSONB)
    private String doc;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}
