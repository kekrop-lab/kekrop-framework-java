package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Regression fixture: a {@code @Table(createdAt = true)}
 * entity whose IMMEDIATE {@code @TableSuperclass} donor, {@link DonorExplicitCreatedAtNameDonor},
 * contributes the reserved {@code created_at} logical name via an EXPLICIT {@code @Attribute.name}
 * override rather than its bare field name.
 */
@Table(createdAt = true)
public class DonorExplicitCreatedAtNameCollisionEntity extends DonorExplicitCreatedAtNameDonor
        implements KekropEntity {}
