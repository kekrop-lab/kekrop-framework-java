package org.kekrop.database.core.connection;

import java.sql.Connection;
import java.sql.SQLException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One unit of work against a {@link Connection} ({@code DATABASE-CORE-TRANSACTION-1}):
 * the shape {@link TransactionContext#withConnection} accepts — the "single internal {@code
 * withConnection} point" every generated persistence method and the raw lane route
 * through, so both ride the thread-bound transaction connection when {@link
 * TransactionContext#transaction} is active, and a fresh auto-commit connection otherwise.
 *
 * @param <T> the result type of the unit of work
 */
@FunctionalInterface
public interface ConnectionCallback<T> {

    /**
     * Runs against {@code connection}. Never called with a closed connection, and never responsible for
     * closing it — {@link TransactionContext} owns that lifecycle.
     *
     * @param connection the connection to operate on
     * @return the result of this unit of work
     * @throws SQLException on any JDBC failure; {@link TransactionContext} wraps it into a {@link
     *                       org.kekrop.database.KekropDatabaseException}
     */
    @Nullable
    T doInConnection(@NotNull Connection connection) throws SQLException;
}
