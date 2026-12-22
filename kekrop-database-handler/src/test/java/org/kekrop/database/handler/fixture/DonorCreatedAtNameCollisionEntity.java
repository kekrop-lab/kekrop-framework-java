package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Regression fixture: a {@code @Table(createdAt = true)} entity whose
 * IMMEDIATE {@code @TableSuperclass} donor, {@link AttributeDonorBase}, ALREADY declares its own
 * {@code @Attribute} field that resolves to the logical name {@code created_at} ({@code Instant
 * createdAt}, default naming). The reserved-name ban in {@code TableHandler#validateAttribute} is
 * conditional on THIS entity's own {@code createdAt}/{@code updatedAt} flags,
 * but is checked only against this entity's OWN declared fields — {@code
 * TableHandler#collectDonorChainAttributeInfos} validates a donor's field with the flags hard-coded
 * {@code false, false} (a donor never carries {@code @Table}'s flags itself) and never re-checks a
 * donor-contributed logical name against the SUBCLASS's own flags either. The two omissions combine so
 * that this entity's build never rejects the collision the flag exists to guard against, and {@code
 * TableMeta.attributes} silently ends up with two {@code AttributeMeta} entries both named
 * {@code created_at} — the donor's own (user-owned) and the framework-owned one the
 * {@code buildTimestampAttributeMetaExpression} bakes.
 */
@Table(createdAt = true)
public class DonorCreatedAtNameCollisionEntity extends AttributeDonorBase implements KekropEntity {}
