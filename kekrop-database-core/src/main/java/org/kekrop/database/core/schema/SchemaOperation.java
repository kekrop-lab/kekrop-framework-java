package org.kekrop.database.core.schema;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * The neutral schema-reconciliation plan unit ({@code DATABASE-CORE-OPERATION-1}):
 * {@link SchemaReconciler} computes a plan as a list of these, and {@link
 * org.kekrop.database.core.dialect.Dialect#ddl} renders each one into SQL text. Core never sees SQL in
 * either direction — neither building it nor parsing it.
 *
 * <p>Sealed hierarchy: {@code DATABASE-CORE-OPERATION-1}. Every member is nested in this one file, so
 * no {@code permits} clause is needed, and every member rejects a {@code null} component with {@link
 * NullPointerException}.
 *
 * <p>Physical table names: {@code DATABASE-CORE-OPERATION-2}.
 */
public sealed interface SchemaOperation {

    /**
     * Creates a table that does not yet exist, with every user attribute (diffs never apply
     * to a brand-new table — it is created already matching the model). Indexes and foreign keys are
     * NOT part of this operation: they are always separate {@link CreateIndex}/{@link AddForeignKey}
     * operations, even for a brand-new table, ordered after every table create so a
     * foreign key's target table is guaranteed to already exist.
     *
     * @param table the desired table's shape, with {@link TableMeta#name()} already the physical
     *              (prefixed) name — see the interface Javadoc. {@link TableMeta#indexes()} here is
     *              always empty: index truth lives only in the separate {@link CreateIndex}
     *              operations. An implementation that read indexes off {@code table} as well would
     *              render each one twice (once inline in the {@code CREATE TABLE}, once via the
     *              paired {@link CreateIndex}).
     */
    record CreateTable(@NotNull TableMeta table) implements SchemaOperation {
        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code table} is {@code null}
         */
        public CreateTable {
            Objects.requireNonNull(table, "table");
        }
    }

    /**
     * Adds a column present in the model but absent from the actual table.
     *
     * @param table  the physical table name
     * @param column the desired column's full shape
     */
    record AddColumn(@NotNull String table, @NotNull AttributeMeta column)
            implements SchemaOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public AddColumn {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * Drops a column: either an orphan (present in the actual table, absent from the model, under
     * {@code schema-drop-orphans = true}) or the first half of a type-mismatch drop + recreate,
     * immediately followed by an {@link AddColumn} for the same column.
     *
     * @param table  the physical table name
     * @param column the column name to drop
     */
    record DropColumn(@NotNull String table, @NotNull String column) implements SchemaOperation {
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
     * Alters a column's length/precision/scale and/or its declared collation in place — the single
     * exception to "any mismatch is drop + recreate": the logical type is unchanged, only the size
     * parameter(s) and/or the declared collation differ, applied by one {@code ALTER COLUMN ... TYPE}
     * ({@code DATABASE-CORE-COLLATION-1}), which also rebuilds the column's indexes.
     * A shrink is arbitrated by the database itself: it either converts the existing data or fails the
     * statement, which fails the open.
     *
     * @param table  the physical table name
     * @param column the desired column's full shape (its {@link AttributeMeta#type()} is unchanged from
     *               the actual column; only length/precision/scale and/or the declared collation
     *               differ)
     */
    record AlterColumnLength(@NotNull String table, @NotNull AttributeMeta column)
            implements SchemaOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public AlterColumnLength {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * Alters a column's {@code NOT NULL} constraint in place to match the model.
     *
     * @param table   the physical table name
     * @param column  the column name
     * @param notNull the desired {@code NOT NULL} state ({@code true} = {@code SET NOT NULL}, {@code
     *                false} = {@code DROP NOT NULL})
     */
    record AlterColumnNotNull(@NotNull String table, @NotNull String column, boolean notNull)
            implements SchemaOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code table} or {@code column} is {@code null}
         */
        public AlterColumnNotNull {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * Sets every row's currently-{@code NULL} value for one column to a literal: the middle
     * step of the {@link AddColumn} (rendered nullable) -&gt; {@link BackfillColumn} -&gt; {@link
     * SetNotNull} triple {@link SchemaReconciler} emits in place of a single {@link AddColumn} when a
     * desired {@code NOT NULL} column is absent from an already-populated table and a seed value is
     * supplied for it — the plain single-operation path has nothing to put in the existing rows, so
     * backfilling is the bridge that lets {@link SetNotNull} succeed afterward.
     *
     * <p>Seed values are transient: {@code DATABASE-CORE-SEED-4}.
     *
     * <p>{@code value} reaches DDL text as a literal, so a dialect renders it only for the {@link
     * org.kekrop.database.ColumnType}s it has implemented literal rendering for ({@code
     * DATABASE-CORE-SEED-4}). The constructor only checks that {@code value}'s Java type is one
     * {@code column.type} accepts ({@link org.kekrop.database.ColumnType#accepts}).
     *
     * @param table  the physical table name
     * @param column the desired column's full shape ({@link AttributeMeta#type()} decides how {@code
     *               value} is rendered); {@link AttributeMeta#notNull()} here reflects the column's
     *               final desired state, not the transient nullable state the preceding {@link
     *               AddColumn} created it in
     * @param value  the seed value to write into every currently-{@code NULL} row of this column
     */
    record BackfillColumn(
            @NotNull String table, @NotNull AttributeMeta column, @NotNull Object value)
            implements SchemaOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException    if a component is {@code null}
         * @throws KekropDatabaseException if {@code value}'s Java type is not accepted by {@code
         *                                 column}'s {@link org.kekrop.database.ColumnType}
         */
        public BackfillColumn {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(column, "column");
            Objects.requireNonNull(value, "value");
            if (!column.type().accepts(value.getClass())) {
                throw new KekropDatabaseException(
                        "BackfillColumn seed value for column '"
                                + column.name()
                                + "' has Java type "
                                + value.getClass().getName()
                                + ", which ColumnType."
                                + column.type()
                                + " does not accept — see ColumnType.javaTypes().");
            }
        }
    }

    /**
     * Backfills every currently-{@code NULL} value of one column with a FRESH, per-row value generated
     * by the DATABASE itself — the generated-value counterpart of {@link BackfillColumn}, whose single
     * literal {@code value} is shared across every backfilled row and is therefore unusable for a column
     * a unique index is about to enforce. {@link SchemaReconciler} emits this as the middle step of the
     * same {@link AddColumn} (rendered nullable) -&gt; ... -&gt; {@link SetNotNull} triple shape {@link
     * BackfillColumn} uses, whenever the desired column is the framework-owned {@code external_id}
     * column ({@link org.kekrop.database.core.metadata.AttributeMeta#externalIdColumn()}) and absent from
     * an already-populated table — never for a brand-new table (created already matching the model,
     * {@code SchemaReconciler.planNewTable}).
     *
     * <p>Rendered by {@link org.kekrop.database.core.dialect.Dialect#externalIdBackfillDdl}, a plain
     * abstract method with no opt-out. Unlike {@link BackfillColumn}, whose literal-value rendering is a
     * generic substitution inside the ordinary {@link org.kekrop.database.core.dialect.Dialect#ddl}
     * switch, this operation's rendering is per-dialect logic (the per-row value-generation expression,
     * e.g. PostgreSQL's {@code uuidv7}).
     *
     * @param table  the physical table name
     * @param column the desired column's full shape — the framework-owned {@code external_id} column
     */
    record BackfillGeneratedExternalId(@NotNull String table, @NotNull AttributeMeta column)
            implements SchemaOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public BackfillGeneratedExternalId {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * Backfills every currently-{@code NULL} value of one column with the DATABASE's OWN current clock
     * reading ({@code DATABASE-CORE-SEED-9}) — the timestamp sibling of {@link
     * BackfillGeneratedExternalId}: a dialect-rendered expression, never a Java-side {@code Instant.now}
     * literal, because the framework-owned {@code created_at}/{@code updated_at} columns take the
     * database's own clock, not the application's. Unlike {@link BackfillGeneratedExternalId}, every
     * backfilled row of ONE statement legitimately shares the same value (a timestamp has no per-row
     * uniqueness requirement); it is still a separate operation kind for naming, so a rendered plan does
     * not describe a timestamp backfill as an external id. {@link SchemaReconciler} emits this as the
     * middle step of the same {@link AddColumn} (rendered nullable) -&gt; ... -&gt; {@link SetNotNull}
     * triple shape {@link BackfillGeneratedExternalId} uses, whenever the desired column is the
     * framework-owned {@code created_at} or {@code updated_at} column ({@link
     * org.kekrop.database.core.metadata.AttributeMeta#createdAtColumn()}/{@link
     * org.kekrop.database.core.metadata.AttributeMeta#updatedAtColumn()}) and absent from an
     * already-populated table — never for a brand-new table (created already matching the model, {@code
     * SchemaReconciler.planNewTable}).
     *
     * <p>Rendered by {@link org.kekrop.database.core.dialect.Dialect#timestampBackfillDdl}, a plain
     * abstract method with no opt-out, like {@link
     * org.kekrop.database.core.dialect.Dialect#externalIdBackfillDdl}.
     *
     * <p><b>Strict-mode classification.</b> {@code SchemaReconciler.toStrictOperation} maps this
     * operation onto the existing {@code org.kekrop.database.StrictSchemaOperation.BackfillGeneratedExternalId}
     * marker rather than adding a member of its own: both are framework-owned, dialect-rendered backfills
     * that are never destructive and never emitted outside the seeding triple, which is the only property
     * {@code StrictSchemaClassifier#isDestructive} reads off either marker (the exemption itself is
     * {@code DATABASE-CORE-STRICT-2}).
     *
     * @param table  the physical table name
     * @param column the desired column's full shape — the framework-owned {@code created_at} or {@code
     *               updated_at} column
     */
    record BackfillGeneratedTimestamp(@NotNull String table, @NotNull AttributeMeta column)
            implements SchemaOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public BackfillGeneratedTimestamp {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * Tightens a column already present in the actual table to {@code NOT NULL}: the final
     * step of the {@link AddColumn} (rendered nullable) -&gt; {@link BackfillColumn} -&gt; {@link
     * SetNotNull} triple {@link SchemaReconciler} emits in place of a single {@link AddColumn} — see
     * {@link BackfillColumn} for the full sequence and why it exists.
     *
     * <p>Distinct from the general-purpose {@link AlterColumnNotNull} (which also toggles {@code DROP
     * NOT NULL} for an existing divergent column): this operation exists specifically as
     * the fixed, always-tightening final step of the seeding triple, never emitted on its own by the
     * ordinary column diff.
     *
     * @param table  the physical table name
     * @param column the column name
     */
    record SetNotNull(@NotNull String table, @NotNull String column) implements SchemaOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public SetNotNull {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * Creates an index present in the model with no matching actual index (matched by definition —
     * columns, unique, where — never by name).
     *
     * @param table the physical table name
     * @param index the desired index's definition
     */
    record CreateIndex(@NotNull String table, @NotNull IndexMeta index) implements SchemaOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public CreateIndex {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(index, "index");
        }
    }

    /**
     * Drops an actual index with no matching desired definition: either genuinely extra,
     * or the stale half of a changed index, immediately paired with a {@link CreateIndex} for the new
     * definition.
     *
     * @param table     the physical table name
     * @param indexName the index's actual physical name
     */
    record DropIndex(@NotNull String table, @NotNull String indexName) implements SchemaOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public DropIndex {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(indexName, "indexName");
        }
    }

    /**
     * Adds a foreign-key constraint present in the model with no matching actual constraint (matched by
     * ({@code column}, {@code referencedTable}), never by name). Ordered after every table
     * create, so the referenced table is guaranteed to already exist.
     *
     * @param table  the physical table name
     * @param column the referencing attribute's full shape ({@link AttributeMeta#referenceTable()} is
     *               non-{@code null})
     */
    record AddForeignKey(@NotNull String table, @NotNull AttributeMeta column)
            implements SchemaOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public AddForeignKey {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(column, "column");
        }
    }

    /**
     * Drops an actual foreign-key constraint with no matching desired reference: either
     * genuinely extra, or the stale half of a changed reference, immediately paired with an {@link
     * AddForeignKey} for the new one.
     *
     * @param table          the physical table name
     * @param constraintName the constraint's actual physical name
     */
    record DropForeignKey(@NotNull String table, @NotNull String constraintName)
            implements SchemaOperation {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        public DropForeignKey {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(constraintName, "constraintName");
        }
    }

    /**
     * Drops an orphan table: present under the configured prefix, not registered as any entity's table
     * (neither {@code MANAGED} nor {@code MANUAL} — the latter's registered names count as known, never
     * orphans), under {@code schema-drop-orphans = true}.
     *
     * @param table the physical table name
     */
    record DropTable(@NotNull String table) implements SchemaOperation {
        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code table} is {@code null}
         */
        public DropTable {
            Objects.requireNonNull(table, "table");
        }
    }
}
