package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Regression fixture: symmetric to {@link
 * DonorCreatedAtNameCollisionEntity} for the {@code updated_at} arm — a {@code @Table(updatedAt = true)}
 * entity whose IMMEDIATE {@code @TableSuperclass} donor, {@link AttributeDonorParent}, ALREADY declares
 * its own {@code @Attribute} field that resolves to the logical name {@code updated_at} ({@code Instant
 * updatedAt}, default naming).
 */
@Table(updatedAt = true)
public class DonorUpdatedAtNameCollisionEntity extends AttributeDonorParent
        implements KekropEntity {}
