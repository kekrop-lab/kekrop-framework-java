package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table(createdAt = true)} entity carrying ZERO {@code @Attribute}-annotated fields —
 * one of the four flag-combination fixtures (on/off), mirroring {@link
 * NoAttributesEntity}'s own "degenerate case" style.
 */
@Table(createdAt = true)
public class TimestampCreatedOnlyEntity implements KekropEntity {}
