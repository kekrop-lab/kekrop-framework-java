package org.kekrop.database.handler.fixture;

import org.kekrop.database.TableSuperclass;

/**
 * The MIDDLE link of the three-level chain — a {@code @TableSuperclass} donor
 * (both flags at their own default) whose own IMMEDIATE superclass is {@link
 * TimestampGrandparentFlagDonor}, which sets {@code updatedAt = true}. Contributes neither flag of its
 * own; the monotone-OR walk must still reach the grandparent's {@code true} through it.
 */
@TableSuperclass
public class TimestampMiddlePlainDonor extends TimestampGrandparentFlagDonor {}
