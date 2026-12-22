package org.kekrop.it.sample;

import org.kekrop.database.TableSuperclass;

/**
 * The e2e slice's standing oracle for a {@code @TableSuperclass(externalId = true)} donor
 * — a donor carrying ZERO {@code @Attribute}-annotated fields, mirroring {@link
 * StampingDonor}'s two-level-chain style but proving flag composition rather than attribute/hook
 * composition: the donor contributes only the {@code externalId} flag, never a column of its own, to
 * every {@code @Table} subclass below it (see {@link ExternalIdGadgetEntity}).
 */
@TableSuperclass(externalId = true)
public class ExternalIdDonor {
}
