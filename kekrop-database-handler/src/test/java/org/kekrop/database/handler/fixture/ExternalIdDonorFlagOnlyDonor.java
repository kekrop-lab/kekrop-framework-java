package org.kekrop.database.handler.fixture;

import org.kekrop.database.TableSuperclass;

/**
 * A {@code @TableSuperclass(externalId = true)} donor carrying ZERO
 * {@code @Attribute}-annotated fields — donor ON, subclass OFF, mirroring {@code TimestampDonorFlagOnlyDonor}'s
 * own degenerate-case style.
 */
@TableSuperclass(externalId = true)
public class ExternalIdDonorFlagOnlyDonor {}
