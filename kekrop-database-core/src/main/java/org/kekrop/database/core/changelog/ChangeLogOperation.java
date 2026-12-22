package org.kekrop.database.core.changelog;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.metadata.AttributeMeta;

/**
 * The neutral declarative change-log operation kinds ({@code
 * DATABASE-CORE-DECLARATIVE-1}): {@code
 * rename-column}, {@code rename-table}, {@code drop-column}, {@code drop-table}, {@code add-column} (with
 * a {@link Fill}) and {@code change-type} — the declarative half of the operation set the entry YAML
 * syntax names; the Java-class entry kind is {@link ChangeLogEntry.JavaClassEntry}.
 *
 * <p><b>The core/dialect split mirrors {@link org.kekrop.database.core.schema.SchemaOperation}.</b>
 * This module never sees SQL: {@link ChangeLogEntry.Declarative} carries one of these neutral
 * operations, and {@link Dialect#changeLogDdl} renders it into SQL text — the same "plan as data,
 * dialect renders" split as {@code SchemaOperation}/{@link Dialect#ddl}. It is a SEPARATE sealed
 * hierarchy because the lifecycles differ: a {@code SchemaOperation} is a diff RESULT, computed fresh on
 * every {@code open(...)} against the live schema; a {@code ChangeLogOperation} is an authored, immutable
 * fact of the change log, applied at most once and frozen by its entry's checksum.
 *
 * <p><b>Every {@code table}/{@code column} name is physical</b>, the table-name prefix included ({@code
 * DATABASE-CORE-EVOLUTION-10}).
 *
 * <p><b>Sealed, exhaustive by construction</b> — a {@link Dialect#changeLogDdl} implementation's {@code
 * switch} over this hierarchy is exhaustive, so a new operation kind is a compile error in every
 * implementation, never a silent gap. Every record component is non-{@code null}; a {@code null} raises
 * {@link NullPointerException} at construction.
 */
public sealed interface ChangeLogOperation {

    /**
     * {@code table.from -> table.to}: renames one column in place — the reversible half of the vanished/
     * appeared-column ambiguity {@code SchemaReconciler}'s strict-mode refusal suggests alongside {@code
     * drop-column} (DATABASE-CORE-STRICT-2).
     *
     * @param table the physical table name
     * @param from  the column's current physical name
     * @param to    the column's new physical name
     */
    record RenameColumn(@NotNull String table, @NotNull String from, @NotNull String to)
            implements ChangeLogOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public RenameColumn {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }
    }

    /**
     * {@code from -> to}: renames a table in place — the reversible half of the vanished/appeared-table
     * ambiguity {@code SchemaReconciler}'s strict-mode refusal suggests alongside {@code drop-table}.
     *
     * @param from the table's current physical name
     * @param to   the table's new physical name
     */
    record RenameTable(@NotNull String from, @NotNull String to) implements ChangeLogOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public RenameTable {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }
    }

    /**
     * Drops one column — the covering operation for a genuine orphan-column drop, or the first half of a
     * rename the author decided against.
     *
     * @param table  the physical table name
     * @param column the physical column name to drop
     */
    record DropColumn(@NotNull String table, @NotNull String column) implements ChangeLogOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public DropColumn {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * Drops one table — the covering operation for a genuine orphan-table drop, or the first half of a
     * rename the author decided against.
     *
     * @param table the physical table name to drop
     */
    record DropTable(@NotNull String table) implements ChangeLogOperation {
        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code table} is {@code null}
         */
        public DropTable {
            Objects.requireNonNull(table, "table");
        }
    }

    /**
     * How {@link AddColumn} fills the rows that already exist when the column is added — the covering
     * operation for a genuine user {@code NOT NULL} column added to a table that holds rows.
     * Sealed to exactly the two shapes the operation set names: a shared literal, or a fresh per-row
     * database-generated value (never both, never neither).
     */
    sealed interface Fill {

        /**
         * A single literal value, written into EVERY currently-{@code NULL} row of the column — the same
         * shape (the same dialect-side "only the types with a caller" rendering rule) as {@link
         * org.kekrop.database.core.schema.SchemaOperation.BackfillColumn}.
         *
         * @param value the seed value to write into every currently-{@code NULL} row
         */
        record Constant(@NotNull Object value) implements Fill {
            /**
             * Validates the component.
             *
             * @throws NullPointerException if {@code value} is {@code null}
             */
            public Constant {
                Objects.requireNonNull(value, "value");
            }
        }

        /**
         * A fresh, per-row value generated by the DATABASE itself — never a single Java-side literal
         * shared across every row (unusable once a unique index follows). Uses the generation shape of
         * {@link Dialect#externalIdBackfillDdl}, for an ordinary user column. Legal only on a {@link
         * ColumnType#STRING} column (filled with the UUID's canonical text) or a {@link ColumnType#UUID}
         * column (filled with a native {@code uuid}, no text cast); {@link AddColumn} rejects any other
         * column type ({@code DATABASE-CORE-DECLARATIVE-3}).
         */
        record RandomUuid() implements Fill {}
    }

    /**
     * Adds a column present in the model but absent from an already-populated table: the column's
     * type/nullability come from the model ({@code column}), the row-fill strategy is authored in the
     * entry ({@code fill}). Rendered as the {@code AddColumn} (nullable) -&gt; backfill -&gt; {@code
     * SetNotNull} triple, reusing that triple's dialect rendering where it fits (see {@link
     * Dialect#changeLogDdl}).
     *
     * @param table  the physical table name
     * @param column the desired column's full shape (type, length/precision/scale, nullability) — the
     *               same {@link AttributeMeta} shape {@link org.kekrop.database.core.schema.SchemaOperation.AddColumn}
     *               already carries
     * @param fill   how the rows that already exist are filled
     */
    record AddColumn(@NotNull String table, @NotNull AttributeMeta column, @NotNull Fill fill)
            implements ChangeLogOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException    if a component is {@code null}
         * @throws KekropDatabaseException if a {@link Fill.Constant} value's Java type is not accepted
         *                                 by {@code column}'s {@link ColumnType}, or a {@link
         *                                 Fill.RandomUuid} is paired with a column that is neither
         *                                 {@link ColumnType#STRING} nor {@link ColumnType#UUID}
         */
        public AddColumn {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(column, "column");
            Objects.requireNonNull(fill, "fill");
            if (fill instanceof Fill.Constant(Object value)
                    && !column.type().accepts(value.getClass())) {
                throw new KekropDatabaseException(
                        "add-column '"
                                + column.name()
                                + "' on table '"
                                + table
                                + "': fill value has Java type "
                                + value.getClass().getName()
                                + ", which ColumnType."
                                + column.type()
                                + " does not accept — see ColumnType.javaTypes().");
            }
            if (fill instanceof Fill.RandomUuid
                    && column.type() != ColumnType.STRING
                    && column.type() != ColumnType.UUID) {
                throw new KekropDatabaseException(
                        "add-column '"
                                + column.name()
                                + "' on table '"
                                + table
                                + "': fill random-uuid is only "
                                + "supported for ColumnType.STRING and ColumnType.UUID columns (the random-uuid "
                                + "fill writes a UUID, as text or as a native uuid), not "
                                + column.type()
                                + ".");
            }
        }
    }

    /**
     * Changes one column's type — the ONE operation for every type change {@code SchemaReconciler}'s
     * strict-mode classifies as destructive (a full logical-type mismatch, DATABASE-CORE-RECONCILE-14,
     * DATABASE-CORE-STRICT-2), narrowing included: a shorter
     * length, a lower precision/scale, or a smaller type. {@code using} is the user-authored SQL
     * conversion expression carried verbatim — the documented, deterministic escape hatch for values that
     * do not fit a narrowing target; the user owns what happens to them (e.g. truncate or map).
     *
     * @param table  the physical table name
     * @param column the column's physical name — must equal {@code to.name()}
     * @param to     the column's new full shape (type, length/precision/scale) — {@link
     *               AttributeMeta#notNull()}/other flags on {@code to} are not rendered by this operation;
     *               only its type/length/precision/scale are read (NOT NULL is a separate, non-destructive
     *               operation, {@code DATABASE-CORE-DECLARATIVE-1})
     * @param using  the {@code USING (...)} conversion expression, carried verbatim into the rendered DDL
     */
    record ChangeType(
            @NotNull String table,
            @NotNull String column,
            @NotNull AttributeMeta to,
            @NotNull String using)
            implements ChangeLogOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException    if a component is {@code null}
         * @throws KekropDatabaseException if {@code column} differs from {@code to.name()}, or
         *                                 {@code using} is blank
         */
        public ChangeType {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(column, "column");
            Objects.requireNonNull(to, "to");
            Objects.requireNonNull(using, "using");
            if (!column.equals(to.name())) {
                throw new KekropDatabaseException(
                        "change-type on table '"
                                + table
                                + "': column '"
                                + column
                                + "' does not match "
                                + "to.name() '"
                                + to.name()
                                + "' — the two must name the same column.");
            }
            if (using.isBlank()) {
                throw new KekropDatabaseException(
                        "change-type on table '"
                                + table
                                + "', column '"
                                + column
                                + "': using must not be "
                                + "blank — the user-authored conversion expression is required for every "
                                + "change-type entry, narrowing included.");
            }
        }
    }
}
