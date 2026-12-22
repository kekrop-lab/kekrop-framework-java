package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table(externalId = true)} entity carrying ZERO {@code @Attribute}-annotated fields —
 * the flag-on fixture for mirroring {@code TimestampCreatedOnlyEntity}'s own
 * degenerate-case style.
 */
@Table(externalId = true)
public class ExternalIdOnEntity implements KekropEntity {}
