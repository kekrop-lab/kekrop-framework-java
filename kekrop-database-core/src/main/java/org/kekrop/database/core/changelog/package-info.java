/**
 * The change-log runtime engine ({@code DATABASE-CORE-RUNNER-1}): {@link
 * org.kekrop.database.core.changelog.ChangeLogRunner} applies a data-preserving change log at {@code
 * open(...)}, strictly before schema reconciliation ({@link
 * org.kekrop.database.core.schema.SchemaReconciler}) runs.
 *
 * <p>This package owns the neutral change-log model ({@link org.kekrop.database.core.changelog.ChangeLog},
 * {@link org.kekrop.database.core.changelog.ChangeLogRelease}, the sealed {@link
 * org.kekrop.database.core.changelog.ChangeLogEntry}) and its {@link java.util.ServiceLoader}-based
 * discovery ({@link org.kekrop.database.core.changelog.ChangeLogRegistrar}, {@link
 * org.kekrop.database.core.changelog.ChangeLogRegistry}). Everything is reached through {@link
 * org.kekrop.database.core.dialect.Dialect} SPI methods, so core never sees SQL. Reading, validating and
 * baking the {@code .yaml} files is the handler's concern ({@code DATABASE-HANDLER-CHANGELOG-9}).
 */
package org.kekrop.database.core.changelog;
