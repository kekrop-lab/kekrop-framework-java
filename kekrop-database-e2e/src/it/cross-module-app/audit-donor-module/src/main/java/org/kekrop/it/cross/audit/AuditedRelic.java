package org.kekrop.it.cross.audit;

import org.kekrop.database.TableSuperclass;

/**
 * cross-module e2e fixture — the sole donor of the {@code audit-donor-module} reactor
 * child: a {@code @TableSuperclass(createdAt = true, updatedAt = true)} donor with no {@code @Table}
 * of its own and no {@code @Attribute}-annotated field of its own (mirroring {@code
 * kekrop-database-handler}'s own {@code TimestampDonorFlagOnlyDonor}-style degenerate-case fixture),
 * compiled and woven in ITS OWN Maven module and reached by {@code entity-module} purely as a jar
 * dependency — the load-bearing case exists to prove for the built-in row-timestamp flags
 * specifically (gave {@code @TableSuperclass} the two flags and the monotone-OR
 * resolution up the donor chain; proved them same-module; this donor is the cross-module
 * counterpart).
 *
 * <p>Deliberately an INDEPENDENT lineage, not chained onto {@code donor-module}'s own {@code Base}/
 * {@code Creature}: neither donor declares the other's flags, so a subclass of THIS donor (see {@code
 * entity-module}'s {@code Vault}) proves "donor-on, subclass-silent stays on" without any interference
 * from {@code donor-module}'s own hook-order/index assertions, while a subclass of {@code Creature}
 * (see {@code entity-module}'s {@code Beacon}) proves the complementary "donor-off, subclass-on turns
 * on" shape through the ALREADY-established donor-module boundary.
 */
@TableSuperclass(createdAt = true, updatedAt = true)
public abstract class AuditedRelic {
}
