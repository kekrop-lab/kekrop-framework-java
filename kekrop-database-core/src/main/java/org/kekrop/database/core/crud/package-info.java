/**
 * The neutral CRUD executor ({@code DATABASE-CORE-CRUD-1}): {@link
 * org.kekrop.database.core.crud.CrudExecutor} builds SQL via the {@link
 * org.kekrop.database.core.dialect.Dialect} and executes it strictly through {@link
 * java.sql.PreparedStatement} bind parameters, and {@link org.kekrop.database.core.crud.TableController}
 * is the core-side implementation of {@link org.kekrop.database.KekropTableController} it backs. No
 * {@code Kekrop} name prefix — internal machinery, not a user-facing type (naming precedent).
 */
package org.kekrop.database.core.crud;
