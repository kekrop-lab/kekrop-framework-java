package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.TableSuperclass;

/**
 * A donor with one attribute and one index of its own, no flags (facts DATABASE-HANDLER-META-7 and
 * DATABASE-HANDLER-ORACLE-2: the donor chain contributes first).
 */
@TableSuperclass(indexes = {@Index(columns = {"donor_field"})})
public class MetaOrderDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String donorField;
}
