package org.kekrop.database;

import java.sql.Connection;
import java.sql.SQLException;
import org.jetbrains.annotations.NotNull;

/**
 * The escape hatch for a data conversion no declarative change-log operation expresses
 * ({@code DATABASE-EVOLUTION-5}): a user-authored class the change-log runtime instantiates and runs
 * once, given the live {@link Connection} the rest of that entry's own transaction already runs on.
 *
 * <p><b>Instantiation contract (Java-class change-log entry, {@code DATABASE-EVOLUTION-5}).</b> The
 * implementing class is loaded from the application class loader and instantiated via a <b>public
 * no-arg constructor</b> — a failure to load the class, find that constructor, or construct an instance
 * fails {@code open(...)} naming the class, exactly like any other change-log entry failure. A fresh
 * instance is created every time its entry runs. This interface carries no other member.
 *
 * <p><b>What {@link #apply} MUST NOT do.</b>
 * <ul>
 *     <li>Must not commit, roll back, or change {@code connection}'s autocommit mode — the change-log
 *     runtime owns that transaction boundary and wraps this call together with its own bookkeeping row in
 *     one transaction ("each entry runs in its own transaction together with its bookkeeping
 *     row").</li>
 *     <li>Must not close {@code connection} — it is borrowed, not owned.</li>
 *     <li>Must be deterministic for a given database state: an entry that has already been recorded as
 *     applied is never re-run by the change-log runtime itself (id-keyed idempotency), so {@link #apply}
 *     is never asked "has this already run?" and must not guess — it must simply produce the same result
 *     every time it is genuinely invoked against the same starting state.</li>
 * </ul>
 *
 * <p><b>Checksum limitation.</b> A Java-class change-log entry's checksum covers only the implementing
 * class's fully-qualified name — the class body itself cannot be hashed at runtime. A released entry's
 * class must therefore never change behaviour after release; this is enforced by convention and code
 * review, not mechanically by this framework.
 */
public interface SchemaChange {

    /**
     * Applies this entry's own effect against {@code connection} — see the interface Javadoc for the full
     * transaction-boundary and determinism contract.
     *
     * @param connection the live connection the enclosing change-log entry's own transaction runs on
     * @throws SQLException on any underlying JDBC failure — the change-log runtime rolls back the
     *                       enclosing transaction and reports the failure naming this entry
     */
    void apply(@NotNull Connection connection) throws SQLException;
}
