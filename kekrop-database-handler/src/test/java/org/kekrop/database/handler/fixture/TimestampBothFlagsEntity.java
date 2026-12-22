package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table(createdAt = true, updatedAt = true)} entity carrying ZERO
 * {@code @Attribute}-annotated fields — one of the four flag-combination
 * fixtures (on/on), mirroring {@link NoAttributesEntity}'s own "degenerate case" style.
 */
@Table(createdAt = true, updatedAt = true)
public class TimestampBothFlagsEntity implements KekropEntity {}
