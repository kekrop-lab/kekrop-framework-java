package org.kekrop.database.handler.fixture;

import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.TableSuperclass;

/**
 * A donor declaring a GIN index with TRGM_OPS over a STRING column that only its ANCESTOR donor
 * ({@link TrgmIndexDonorBaseDonor}) contributes: the column type resolves against the donor's own visible
 * chain, so the donor builds.
 */
@TableSuperclass(
        indexes = {
            @Index(
                    columns = "label",
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.TRGM_OPS)
        })
public class TrgmIndexDonorValidDonor extends TrgmIndexDonorBaseDonor {}
