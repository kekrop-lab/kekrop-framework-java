package org.kekrop.database.handler.fixture;

import java.time.Instant;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/**
 * Regression fixture: a {@code @TableSuperclass} donor whose
 * single {@code @Attribute} field is NOT literally named {@code createdAt} — it is explicitly overridden
 * via {@code @Attribute.name} to resolve to the reserved logical name {@code created_at} anyway. Pins
 * that the donor-path reserved-name check ({@code TableHandler#checkReservedTimestampName}, reached from
 * {@code collectDonorChainAttributeInfos}) reads the RESOLVED logical name (via {@code
 * TableHandler#attributeLogicalName}) rather than the bare field name — a donor field named e.g. {@code
 * stampedAt} still collides once its explicit override resolves to {@code created_at}.
 */
@TableSuperclass
public class DonorExplicitCreatedAtNameDonor {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.TIMESTAMP, name = "created_at")
    private Instant stampedAt;
}
