/**
 * Connections &amp; transactions ({@code DATABASE-CORE-POOL-1}): {@link
 * org.kekrop.database.core.connection.ConnectionPool} is the core-owned minimal {@link
 * javax.sql.DataSource} used when {@code KekropDatabase.open(cfg)} builds its own pool, and {@link
 * org.kekrop.database.core.connection.TransactionContext} is the transaction primitive — auto-commit
 * per operation by default, callback-grouped explicit transactions on request.
 */
package org.kekrop.database.core.connection;
