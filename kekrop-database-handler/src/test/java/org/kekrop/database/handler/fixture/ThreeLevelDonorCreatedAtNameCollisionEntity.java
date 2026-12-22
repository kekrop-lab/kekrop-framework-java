package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Regression fixture: a {@code @Table(createdAt = true)}
 * entity whose IMMEDIATE {@code @TableSuperclass} donor is {@link AttributeDonorParent} — itself
 * extending {@link AttributeDonorBase}, TWO hops up, which is the class that actually declares the
 * colliding {@code created_at}-named field ({@link AttributeDonorParent}'s own field is {@code
 * updatedAt}, unrelated here). Pins that {@code TableHandler#collectDonorChainAttributeInfos}'s
 * recursion reaches every donor in the chain — not just the immediate one — when checking a
 * donor-contributed name against the subject entity's own flag.
 */
@Table(createdAt = true)
public class ThreeLevelDonorCreatedAtNameCollisionEntity extends AttributeDonorParent
        implements KekropEntity {}
