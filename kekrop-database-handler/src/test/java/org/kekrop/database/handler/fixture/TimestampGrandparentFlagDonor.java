package org.kekrop.database.handler.fixture;

import org.kekrop.database.TableSuperclass;

/**
 * The TOP of a three-level chain — a {@code @TableSuperclass(updatedAt = true)}
 * donor with no superclass of its own. Used, via {@link TimestampMiddlePlainDonor}, to prove the
 * monotone-OR resolution reaches a subclass TWO hops away, past a middle donor that contributes neither
 * flag of its own (mirroring {@code TableHandlerDonorDeclaredIndexEngineIntegrationTest}'s own
 * three-level chain-walk shape).
 */
@TableSuperclass(updatedAt = true)
public class TimestampGrandparentFlagDonor {}
