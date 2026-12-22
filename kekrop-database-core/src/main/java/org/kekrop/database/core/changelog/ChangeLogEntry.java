package org.kekrop.database.core.changelog;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaChange;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.metadata.AttributeMeta;

/**
 * One already-resolved change-log entry: a sealed, plain, executable callback {@link ChangeLogRunner}
 * applies verbatim, knowing nothing about what kind of operation it represents.
 *
 * <p><b>Sealed hierarchy of three members.</b> {@link RawStatement} executes exactly one SQL statement
 * (used by this module's unit tests and {@code kekrop-database-it}'s live-database suite). {@link
 * Declarative} carries one neutral {@link ChangeLogOperation} (the declarative kinds {@code
 * rename-column}, {@code drop-column}, {@code change-type}, … — {@code DATABASE-CORE-RUNNER-2}) and
 * renders it via {@link Dialect#changeLogDdl} at apply time. {@link JavaClassEntry} is the Java-class
 * entry kind: a user class implementing {@link SchemaChange}, run once inside the entry's transaction.
 * The hierarchy mirrors {@link org.kekrop.database.core.schema.SchemaOperation} (a sealed interface with
 * nested record implementations), so a new member is a compile error in every exhaustive switch, never a
 * silent gap. Every record component is non-{@code null}; a {@code null} raises {@link
 * NullPointerException} at construction.
 *
 * <p><b>{@link #apply} runs raw SQL/Java against {@code connection}</b>, unlike the neutral {@code
 * SchemaOperation} model {@code SchemaReconciler} uses (core never sees SQL there). It takes the resolved
 * {@code dialect}: {@link Declarative} renders its {@link ChangeLogOperation} through {@link
 * Dialect#changeLogDdl}, while {@link JavaClassEntry} and {@link RawStatement} ignore {@code dialect}
 * because their SQL/Java is dialect-independent or supplied verbatim.
 *
 * <p><b>Transaction boundary.</b> {@link ChangeLogRunner} wraps one call to {@link #apply} together with
 * recording this entry's history row in a single transaction — an implementation never commits or rolls
 * back {@code connection} itself.
 */
public sealed interface ChangeLogEntry {

    /**
     * This entry's stable identifier (the {@code id} field of the entry YAML syntax, {@code
     * DATABASE-CORE-RUNNER-2}) — the history table's row key for this granularity, and the value
     * {@link ChangeLogRunner} uses to recognize an entry already applied in an earlier {@code open(...)}.
     * Never equal to any {@link ChangeLogRelease#id()} in the same change log (the two share one id-space
     * in the history table, see {@link ChangeLogRunner}).
     *
     * @return this entry's id, never {@code null}
     */
    @NotNull
    String id();

    /**
     * This entry's checksum, over whatever canonical form its resolution produced. {@link
     * ChangeLogRunner} treats this value as an opaque string: it never computes or interprets a checksum,
     * only compares it against what the history table recorded for the same {@link #id}, so a changed
     * released entry fails startup.
     *
     * @return this entry's checksum, never {@code null}
     */
    @NotNull
    String checksum();

    /**
     * Applies this entry's effect against {@code connection}. Never commits, rolls back, or changes
     * {@code connection}'s autocommit mode — {@link ChangeLogRunner} owns that transaction boundary (see
     * the interface Javadoc).
     *
     * @param connection the connection to apply this entry's effect on
     * @param dialect    the resolved dialect — an implementation renders its dialect-specific SQL
     *                   through it (e.g. {@link Declarative} via {@link Dialect#changeLogDdl}); {@link
     *                   RawStatement} and {@link JavaClassEntry} ignore it
     * @throws SQLException on any underlying JDBC failure — {@link ChangeLogRunner} rolls back and
     *                       propagates it as a {@link org.kekrop.database.KekropDatabaseException}
     * @throws KekropDatabaseException from {@link JavaClassEntry} only, when its class cannot be loaded,
     *                       instantiated or is not a {@link SchemaChange}
     */
    void apply(@NotNull Connection connection, @NotNull Dialect dialect) throws SQLException;

    /**
     * The trivial {@link ChangeLogEntry} member: executes {@link #sql} as a single plain {@link
     * Statement}, nothing more.
     *
     * @param id       this entry's id
     * @param checksum this entry's checksum
     * @param sql      the one SQL statement {@link #apply} executes verbatim
     */
    record RawStatement(@NotNull String id, @NotNull String checksum, @NotNull String sql)
            implements ChangeLogEntry {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public RawStatement {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(checksum, "checksum");
            Objects.requireNonNull(sql, "sql");
        }

        @Override
        public void apply(@NotNull Connection connection, @NotNull Dialect dialect)
                throws SQLException {
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
    }

    /**
     * A resolved {@link ChangeLogOperation} — one of the declarative kinds ({@code rename-column},
     * {@code rename-table}, {@code drop-column}, {@code drop-table}, {@code add-column}, {@code
     * change-type}) — applied by rendering it through {@link Dialect#changeLogDdl} and executing every
     * returned statement, in order, as a plain {@link Statement}.
     *
     * @param id        this entry's id
     * @param checksum  this entry's checksum
     * @param operation the neutral operation this entry applies
     */
    record Declarative(
            @NotNull String id, @NotNull String checksum, @NotNull ChangeLogOperation operation)
            implements ChangeLogEntry {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public Declarative {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(checksum, "checksum");
            Objects.requireNonNull(operation, "operation");
        }

        @Override
        public void apply(@NotNull Connection connection, @NotNull Dialect dialect)
                throws SQLException {
            for (String sql : dialect.changeLogDdl(operation)) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute(sql);
                }
            }
        }
    }

    /**
     * The Java-class change-log entry kind: a user-authored class implementing {@link SchemaChange},
     * instantiated via a public no-arg constructor from the application class loader and run once inside
     * this entry's transaction, for conversions no declarative operation expresses.
     *
     * <p><b>Checksum limitation.</b> {@link #checksum} covers only {@link #className} — the class body
     * cannot be hashed at runtime. A released entry's class must never change behaviour after release;
     * this is enforced by convention and code review only, not mechanically ({@code
     * DATABASE-CORE-RUNNER-2}).
     *
     * <p><b>{@link #affects}.</b> The class body is opaque Java, never parsed or executed at build time,
     * so its effect on the schema cannot be inferred and the entry declares its schema outcome
     * explicitly, with the same information a declarative operation carries. {@code
     * AffectedColumn.resultingType} is a full {@link AttributeMeta}, mirroring {@link
     * ChangeLogOperation.ChangeType#to()} — not a bare {@link org.kekrop.database.ColumnType}, which
     * could not express the length/precision/scale differences strict reconciliation classifies as
     * destructive. The build-time forgotten-entry check can then compute an expected schema without a
     * database and without running the class.
     *
     * @param id        this entry's id
     * @param checksum  this entry's checksum — see the "Checksum limitation" paragraph above
     * @param className the fully-qualified name of the {@link SchemaChange} implementation to instantiate
     *                  and run
     * @param affects   the table/column this entry's own conversion targets, and the resulting full
     *                  column shape
     */
    record JavaClassEntry(
            @NotNull String id,
            @NotNull String checksum,
            @NotNull String className,
            @NotNull AffectedColumn affects)
            implements ChangeLogEntry {

        /**
         * Validates the components; {@code className} is not loaded until {@link #apply}.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public JavaClassEntry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(checksum, "checksum");
            Objects.requireNonNull(className, "className");
            Objects.requireNonNull(affects, "affects");
        }

        @Override
        public void apply(@NotNull Connection connection, @NotNull Dialect dialect)
                throws SQLException {
            instantiate(className).apply(connection);
        }

        /**
         * Loads {@code className} from the application class loader — the one {@link KekropDatabase}
         * was loaded from, never the thread context class loader (an embedding application may repoint
         * that per thread) and never the bootstrap/system class loader, as in {@code KekropDatabase}'s
         * registrar discovery — and constructs it via its public no-arg constructor. Any failure (the
         * class does not exist, is not a {@link SchemaChange}, has no public no-arg constructor, or the
         * constructor throws) fails with a {@link KekropDatabaseException} naming {@code className}, not
         * a bare {@link ReflectiveOperationException}.
         */
        private static @NotNull SchemaChange instantiate(@NotNull String className) {
            Class<?> loaded;
            try {
                loaded = Class.forName(className, true, KekropDatabase.class.getClassLoader());
            } catch (ClassNotFoundException e) {
                throw new KekropDatabaseException(
                        "Change-log Java entry class '"
                                + className
                                + "' could not be found on the "
                                + "application class loader.",
                        e);
            }
            if (!SchemaChange.class.isAssignableFrom(loaded)) {
                throw new KekropDatabaseException(
                        "Change-log Java entry class '"
                                + className
                                + "' does not implement "
                                + SchemaChange.class.getName()
                                + ".");
            }
            try {
                return (SchemaChange) loaded.getConstructor().newInstance();
            } catch (ReflectiveOperationException e) {
                throw new KekropDatabaseException(
                        "Failed to construct change-log Java entry class '"
                                + className
                                + "' via its public no-arg constructor.",
                        e);
            }
        }

        /**
         * The schema outcome a Java-class entry declares for itself (see the enclosing record's {@code
         * affects}): the physical table/column it converts and the resulting full column shape, the same
         * shape {@link ChangeLogOperation.ChangeType#to()} carries. The full shape lets the build-time
         * check compare it against the current model with the additive/destructive classification applied
         * to declarative operations, and tell "no information" apart from "a genuine
         * length/precision/scale mismatch".
         *
         * @param table         the physical table name (DATABASE-CORE-EVOLUTION-10: the table-name
         *                      prefix included, no prefix added or stripped by the framework)
         * @param column        the physical column name this entry converts — must equal
         *                      {@code resultingType.name}
         * @param resultingType the column's full desired shape (type, length/precision/scale,
         *                      nullability) once this entry has run
         */
        public record AffectedColumn(
                @NotNull String table,
                @NotNull String column,
                @NotNull AttributeMeta resultingType) {

            /**
             * Validates the components.
             *
             * @throws NullPointerException    if a component is {@code null}
             * @throws KekropDatabaseException if {@code column} differs from {@code resultingType.name()}
             */
            public AffectedColumn {
                Objects.requireNonNull(table, "table");
                Objects.requireNonNull(column, "column");
                Objects.requireNonNull(resultingType, "resultingType");
                // Same cross-check as ChangeLogOperation.ChangeType between column and to.name():
                // the two
                // must never disagree about which column is being described.
                if (!column.equals(resultingType.name())) {
                    throw new KekropDatabaseException(
                            "affects on table '"
                                    + table
                                    + "': column '"
                                    + column
                                    + "' does not match "
                                    + "resultingType.name() '"
                                    + resultingType.name()
                                    + "' — the two must "
                                    + "name the same column.");
                }
            }
        }
    }
}
