package org.kekrop.database.handler.fixture;

import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.Index;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.TableSuperclass;

/**
 * A donor declaring a GIN index with JSONB_PATH_OPS over a JSONB column that only its ANCESTOR donor
 * ({@link GinIndexDonorJsonbBaseDonor}) contributes: the column type resolves against the donor's own
 * visible chain, so the donor builds.
 */
@TableSuperclass(
        indexes = {
            @Index(
                    columns = "doc",
                    method = IndexMethod.GIN,
                    operatorClass = GinOperatorClass.JSONB_PATH_OPS)
        })
public class GinIndexDonorValidDonor extends GinIndexDonorJsonbBaseDonor {}
