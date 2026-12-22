package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Regression-negative fixture: a {@code @Table} entity (both
 * {@code createdAt}/{@code updatedAt} at their default, {@code false}) whose IMMEDIATE
 * {@code @TableSuperclass} donor, {@link AttributeDonorBase}, ALREADY declares its own {@code @Attribute} field
 * that resolves to the logical name {@code created_at} — the same donor-contributed shape as {@link
 * DonorCreatedAtNameCollisionEntity}, but with the SUBJECT entity's own flag left OFF. Must build
 * successfully: the reserved-name ban is conditional on the matching flag being ON (mirrors the real
 * {@code kekrop-database-e2e} {@code AuditedItem} case, where a table merely reuses these column names
 * for its own, unrelated, user-owned purpose — {@code
 * org.kekrop.database.core.crud.UserOwnedTimestampNamedEntity}'s non-donor sibling at the core level
 * (that class lives in {@code kekrop-database-core}'s own TEST sources, never on this module's
 * classpath).
 */
@Table
public class DonorCreatedAtNameFlagOffEntity extends AttributeDonorBase implements KekropEntity {}
