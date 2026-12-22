package org.kekrop.database.handler.fixture;

import org.kekrop.database.TableSuperclass;

/**
 * A plain {@code @TableSuperclass} donor with BOTH flags left at their default
 * ({@code false}) and ZERO {@code @Attribute}-annotated fields — used to prove a donor's mere PRESENCE
 * in the chain, with neither flag set, contributes nothing (donor OFF, subclass OFF combination).
 */
@TableSuperclass
public class TimestampNeitherFlagDonor {}
