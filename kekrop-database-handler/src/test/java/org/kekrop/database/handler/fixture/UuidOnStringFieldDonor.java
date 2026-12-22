package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** A donor whose {@code String} field is declared as logical type {@code UUID}: the build fails at the donor. */
@TableSuperclass
public class UuidOnStringFieldDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.UUID)
    private String token;
}
