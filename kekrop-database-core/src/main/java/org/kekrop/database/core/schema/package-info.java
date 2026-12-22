/**
 * The schema reconciliation engine ({@code DATABASE-CORE-RECONCILE-1}): {@link
 * org.kekrop.database.core.schema.SchemaReconciler} diffs the neutral desired schema (from {@link
 * org.kekrop.database.core.metadata.EntityRegistry}) against the neutral actual schema (from {@link
 * org.kekrop.database.core.dialect.Dialect#introspect}), builds a neutral {@link
 * org.kekrop.database.core.schema.SchemaOperation} plan, and executes it via {@link
 * org.kekrop.database.core.dialect.Dialect#ddl}. Core never sees SQL in either direction.
 */
package org.kekrop.database.core.schema;
