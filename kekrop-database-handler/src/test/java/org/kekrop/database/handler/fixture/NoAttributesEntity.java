package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity declaring ZERO {@code @Attribute}-annotated fields — the degenerate
 * case for the {@code TableHandler} validation sweep, used to prove an engine run over it neither
 * throws nor rewrites the class.
 */
@Table
public class NoAttributesEntity implements KekropEntity {}
