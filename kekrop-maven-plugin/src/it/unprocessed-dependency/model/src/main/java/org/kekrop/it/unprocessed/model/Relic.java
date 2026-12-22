package org.kekrop.it.unprocessed.model;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;
import org.kekrop.it.unprocessed.donor.Audited;

@Table
public class Relic extends Audited implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String name;

    public Relic() {
    }

    public String getName() {
        return name;
    }
}
