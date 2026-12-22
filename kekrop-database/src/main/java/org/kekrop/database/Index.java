package org.kekrop.database;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares one database index on an entity: either on the enclosing {@link Table @Table} itself, or
 * on a {@link TableSuperclass @TableSuperclass} donor, where it is materialized on each
 * of its {@code @Table} subclasses' own tables. No shared index object, mirroring how a donor's
 * {@link Attribute @Attribute} fields are copied into each subclass's own table.
 *
 * <p>Expressible only inside {@link Table#indexes} or {@link TableSuperclass#indexes} —
 * {@code @Target({})} means this annotation cannot be placed directly on any program element (a
 * declaration-level {@code @Index} on a class, field, etc. does not compile); it is meaningful only as
 * an element of one of those two {@code indexes} arrays, where {@code @Target} placement rules do not
 * apply.
 *
 * <p><b>Columns.</b> {@link #columns} is mandatory and names, in order, the logical
 * {@link Attribute} names (i.e. {@link Attribute#name} or its derived default — not necessarily the
 * Java field name, where the two differ) that make up the index. When declared on a {@link Table @Table},
 * the columns must exist on that entity. When declared on a {@link TableSuperclass @TableSuperclass},
 * the columns must exist in that donor's own visible chain — its own {@link Attribute} fields plus its
 * ancestor donors' fields — never a column visible only to some subclass; this is enforced at the donor's
 * own build time, not the subclass's. Whether a donor's named columns actually exist is
 * {@code kekrop-database-handler}'s build-time validation concern, not enforced by this annotation
 * itself.
 *
 * <p><b>Uniqueness.</b> {@link #unique} (default {@code false}) makes the index enforce uniqueness
 * of {@link #columns} across rows.
 *
 * <p><b>{@code where}</b> is an opaque, dialect-specific partial-index predicate ({@code DATABASE-ANNOTATION-13}).
 *
 * <p><b>Identity.</b> An index has no name and is compared by its definition: columns, unique, where,
 * method, operator class and nullsNotDistinct ({@code DATABASE-ANNOTATION-14}).
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}: the runtime never reads this annotation — a
 * build-time handler normalizes it once into the entity's metadata passport (single interpretation
 * point).
 */
@Target({})
@Retention(RetentionPolicy.CLASS)
public @interface Index {

    /**
     * The logical attribute names, in column order, that make up this index. Mandatory — an
     * {@code @Index} always names at least the columns it indexes; emptiness/existence checks are
     * {@code kekrop-database-handler}'s build-time validation concern.
     *
     * @return the logical attribute names making up this index, in column order
     */
    String[] columns();

    /**
     * Whether this index enforces uniqueness of {@link #columns()} across rows.
     *
     * @return {@code true} if this index enforces uniqueness
     */
    // Declarative annotation member, not an invertible boolean predicate: the build-time handler
    // reads
    // it; there is no "always inverted" call site to fix.
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    boolean unique() default false;

    /**
     * An opaque, dialect-specific DDL predicate for a partial index; {@code ""} (the default) means
     * "no predicate — index every row". The text is never parsed or compared
     * ({@code DATABASE-ANNOTATION-13}).
     *
     * @return the partial-index DDL predicate, or {@code ""} for none
     */
    String where() default "";

    /**
     * The index method; {@link IndexMethod#BTREE} (the default) is a plain B-tree index
     * ({@code DATABASE-ANNOTATION-6}). Which methods fit which column types, and the combination with
     * {@link #unique()}, are the handler's build-time rules ({@code DATABASE-HANDLER-INDEXES-8},
     * {@code DATABASE-HANDLER-INDEXES-9}); this member declares, it does not check.
     *
     * @return the index method
     */
    IndexMethod method() default IndexMethod.BTREE;

    /**
     * The operator class of a {@link IndexMethod#GIN} index: a JSONB class for {@link ColumnType#JSONB}
     * columns, {@link GinOperatorClass#TRGM_OPS} for {@link ColumnType#STRING}/{@link ColumnType#TEXT}
     * columns. {@link GinOperatorClass#JSONB_OPS} (the default) renders no explicit operator class. Its
     * combination with the index method and the column types is a build-time rule
     * ({@code DATABASE-HANDLER-INDEXES-10}, {@code DATABASE-HANDLER-INDEXES-13}); this member declares, it
     * does not check.
     *
     * @return the GIN operator class
     */
    GinOperatorClass operatorClass() default GinOperatorClass.JSONB_OPS;

    /**
     * Whether a unique index treats two NULLs as equal ({@code NULLS NOT DISTINCT}), so a second row
     * equal to an existing one in every indexed column, NULLs included, is refused
     * ({@code DATABASE-ANNOTATION-19}). Legal only together with {@link #unique()} and only on a
     * {@link IndexMethod#BTREE} index; the build-time handler rejects the other combinations
     * ({@code DATABASE-HANDLER-INDEXES-15}, {@code DATABASE-HANDLER-INDEXES-16}).
     *
     * @return {@code true} if NULLs of a unique index are not distinct
     */
    // Declarative annotation member, not an invertible boolean predicate: the build-time handler
    // reads
    // it; there is no "always inverted" call site to fix (INFRA-SUPPRESS-6).
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    boolean nullsNotDistinct() default false;
}
