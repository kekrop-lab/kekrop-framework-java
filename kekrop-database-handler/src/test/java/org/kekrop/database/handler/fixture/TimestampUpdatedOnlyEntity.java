package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table(updatedAt = true)} entity carrying ZERO {@code @Attribute}-annotated fields —
 * one of the four flag-combination fixtures (off/on), mirroring {@link
 * NoAttributesEntity}'s own "degenerate case" style.
 */
@Table(updatedAt = true)
public class TimestampUpdatedOnlyEntity implements KekropEntity {}
