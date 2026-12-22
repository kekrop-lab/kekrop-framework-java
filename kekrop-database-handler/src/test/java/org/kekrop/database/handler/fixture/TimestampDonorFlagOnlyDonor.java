package org.kekrop.database.handler.fixture;

import org.kekrop.database.TableSuperclass;

/**
 * A {@code @TableSuperclass(createdAt = true)} donor carrying ZERO
 * {@code @Attribute}-annotated fields — one of the four donor/subclass flag-combination fixtures (donor ON,
 * subclass OFF), mirroring {@code TimestampCreatedOnlyEntity}'s own degenerate-case style.
 */
@TableSuperclass(createdAt = true)
public class TimestampDonorFlagOnlyDonor {}
