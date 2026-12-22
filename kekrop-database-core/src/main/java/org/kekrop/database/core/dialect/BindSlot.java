package org.kekrop.database.core.dialect;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.ColumnType;

/**
 * One bind slot in the ordered list a {@link Dialect} DML method returns alongside its SQL text
 * ({@code DATABASE-CORE-DIALECT-13}): a user attribute addressed by its {@link
 * org.kekrop.database.core.metadata.AttributeMeta#name()}, the framework-owned surrogate id, the page
 * limit or offset, or a where-clause value (single or array). Every nested record lives in this one
 * file, so the sealed interface needs no {@code permits} clause.
 *
 * <p>The slot list is the whole bind contract: {@code DATABASE-CORE-DIALECT-17}.
 */
public sealed interface BindSlot {

    /**
     * Binds a user attribute's current value, addressed by its logical/column name (never a Java field
     * name — {@link org.kekrop.database.core.metadata.AttributeMeta} carries none).
     *
     * <p>Two slots are equal iff their names are.
     *
     * @param name the attribute's logical/column name
     */
    record Attribute(@NotNull String name) implements BindSlot {
        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         */
        public Attribute {
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * Binds the framework-owned surrogate id — never a member of {@link
     * org.kekrop.database.core.metadata.TableMeta#attributes()}. All instances are equal.
     */
    record Id() implements BindSlot {

        /**
         * The physical column name of the framework-owned surrogate id. Every {@link Dialect}
         * implementation's SQL text MUST use this exact name for that column — the executor requests it
         * by name as the sole generated-key column on {@code INSERT} ({@code
         * Connection.prepareStatement(sql, new String[] {COLUMN_NAME})}) and reads it back the same way
         * from {@code getGeneratedKeys}, never positionally ({@code DATABASE-CORE-DIALECT-14},
         * {@code DATABASE-CORE-DIALECT-15}).
         */
        public static final @NotNull String COLUMN_NAME = "id";
    }

    /**
     * Binds the page size for a paged {@code SELECT}: the {@code LIMIT}-equivalent bind
     * value. The actual numeric value travels out of band, supplied by the caller at bind time (the
     * {@code CrudExecutor.list} page argument) — mirroring how {@link Id} carries no value itself. All
     * instances are equal, and a {@code Limit} never equals an {@link Offset}.
     */
    record Limit() implements BindSlot {}

    /**
     * Binds the page offset for a paged {@code SELECT}: the {@code OFFSET}-equivalent bind
     * value, computed by core as {@code page * size}. The actual numeric value travels out of band,
     * supplied by the caller at bind time — mirroring how {@link Id} carries no value itself. All
     * instances are equal.
     */
    record Offset() implements BindSlot {}

    /**
     * Binds one value from the flattened where-clause value list: {@link #index} is the
     * position of the value in that list, never the value itself — mirroring how {@link Limit}/{@link
     * Offset} carry no value, the actual value traveling out of band, supplied by the caller (the
     * resolved {@code where(...)} value list) at bind time.
     *
     * @param index the position of this value in the flattened where-clause value list
     */
    record WhereValue(int index) implements BindSlot {}

    /**
     * Binds every value of a resolved {@code IN} predicate as ONE array parameter, via {@code
     * java.sql.Connection#createArrayOf}, instead of one placeholder per value — emitted by
     * a {@link Dialect} in place of one {@link WhereValue} per entry whenever the where-filter column's
     * {@link ColumnType} has an array mapping (see {@code PostgresDialect.renderWhere}), so a filter list
     * far beyond the driver's per-statement bind-parameter cap still binds in one round trip.
     *
     * @param valueIndexes the ordered indexes into the flattened where-clause value list — every value
     *                     goes into ONE array, in this order, mirroring {@link WherePredicate.In#valueIndexes()};
     *                     held as an unmodifiable defensive copy
     * @param type         the where-filter column's logical type — used to convert each bound element the
     *                     same way an ordinary {@link Attribute} slot of that type would be
     * @param sqlTypeName  the dialect-supplied {@code createArrayOf} type name for one array element (e.g.
     *                     PostgreSQL's bare {@code "varchar"}/{@code "int8"}, never a parameterized form
     *                     like {@code "varchar(255)"}) — core treats this as an opaque string, never
     *                     interpreting or validating it itself, keeping the physical type name a dialect
     *                     concern
     */
    record WhereArray(
            @NotNull List<@NotNull Integer> valueIndexes,
            @NotNull ColumnType type,
            @NotNull String sqlTypeName)
            implements BindSlot {
        /**
         * Validates the components and takes the defensive copy of {@code valueIndexes}.
         *
         * @throws NullPointerException if {@code valueIndexes}, an element of it, {@code type} or
         *                              {@code sqlTypeName} is {@code null}
         */
        public WhereArray {
            Objects.requireNonNull(valueIndexes, "valueIndexes");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(sqlTypeName, "sqlTypeName");
            valueIndexes = List.copyOf(valueIndexes);
        }
    }
}
