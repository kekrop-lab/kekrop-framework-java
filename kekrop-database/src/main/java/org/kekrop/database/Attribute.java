package org.kekrop.database;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares a persisted database column for an entity field.
 *
 * <p>This is the per-field companion to {@link Table @Table} ({@code
 * DATABASE-ANNOTATION-5}): only fields carrying {@code @Attribute} are persisted — an
 * unannotated field is invisible to the framework (explicit persistence, no auto-mapping, no
 * {@code @Transient}-style opt-out).
 *
 * <p><b>Field inheritance via {@code @TableSuperclass}.</b> An entity's persisted fields are collected
 * from its own {@code @Attribute}-annotated fields and from every {@code @TableSuperclass} donor in its
 * hierarchy, ordered base-first. Each class in the chain contributes its own fields
 * to the entity's single table; no join, no discriminator, just a union of all inherited columns.
 *
 * <p>Naming: {@code DATABASE-ANNOTATION-8}.
 *
 * <p><b>Logical type and its parameters.</b> {@link #type} is mandatory and selects one of the
 * closed {@link ColumnType} logical types. {@link #length}, {@link #precision} and
 * {@link #scale} carry the type parameters {@link ColumnType#parameterKind()} recognizes; each
 * defaults to {@code -1}, meaning "not specified" — {@code kekrop-database-handler}'s build-time
 * validation resolves an unspecified, applicable parameter to the type's own framework default ({@link
 * ColumnType#defaultLength()}, {@link ColumnType#defaultPrecision()}, {@link
 * ColumnType#defaultScale()}), and rejects a parameter supplied where the type does not accept one
 * ({@link ColumnType.ParameterKind#NONE}). This annotation only carries the raw member values; the
 * resolution/validation itself is the handler's job, not this module's.
 *
 * <p><b>Nullability.</b> {@link #notNull} (default {@code false}) is annotation-only metadata: the
 * entity field itself is always declared with a wrapper/reference Java type — never a primitive
 * (amendment of the Java-type table) — so a nullable column always has a representable
 * {@code null}. A {@code null} value written into a {@code notNull} attribute surfaces as a save-time
 * failure (a core concern), not a compile- or annotation-level one.
 *
 * <p><b>Foreign-key references.</b> {@link #references} makes this attribute a foreign key: its
 * value names the referenced entity class, and {@code void.class} (the default) means "this attribute
 * is not a reference". A referencing attribute's {@link #type} must be {@link ColumnType#LONG} (the
 * referenced entity's surrogate id is always a {@code LONG}), and the referenced class must
 * itself carry {@link Table @Table}; both are build-time validation concerns enforced by
 * {@code kekrop-database-handler}, not by this annotation itself. There is deliberately no
 * string-based table reference in v1 — external tables go through the raw lane instead
 * ({@link #referencesParameter} below is a string, but it names a type parameter, never a table).
 *
 * <p><b>Generic donor references.</b> {@link #referencesParameter} is the donor-side counterpart of
 * {@link #references}: on a {@link TableSuperclass} donor it names a type parameter of the donor
 * instead of a fixed class, and each {@link Table @Table} subclass supplies the referenced entity in
 * its {@code extends} clause ({@code RaceName extends NameBase<RaceEntry>}). {@code ""} (the default)
 * means "not a parameter reference". The attribute is held to the same rules as a fixed reference
 * (type {@link ColumnType#LONG}, a {@link Table @Table} target), the two members are never set together,
 * and a misspelt or undeclared name is a build error, not a compile error — an annotation member
 * cannot express a type-parameter name as anything but a string. All of this is build-time validation
 * by {@code kekrop-database-handler}; the rules are held in {@code DATABASE-ANNOTATION-20}.
 *
 * <p><b>Collation.</b> {@link #collation} names the database collation of a {@link ColumnType#STRING} or
 * {@link ColumnType#TEXT} column ({@code DATABASE-COLLATION-1}); an index on the column and a {@code
 * sortedBy} over it follow it ({@code DATABASE-COLLATION-2}). It is a build error on any other type.
 *
 * <p>No {@code @Id}: {@code DATABASE-ANNOTATION-10}.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}: the runtime never reads this annotation — a
 * build-time handler normalizes every {@code @Attribute} once into the entity's metadata passport
 * (single interpretation point).
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.CLASS)
public @interface Attribute {

    /**
     * The physical column name; {@code ""} (the default) means "derive it as the snake_case of the
     * field's own name". An explicit value overrides the derivation.
     *
     * @return the physical column name, or {@code ""} to derive it
     */
    String name() default "";

    /**
     * The closed logical type this column stores. Mandatory — there is no default.
     *
     * @return this column's logical type
     */
    ColumnType type();

    /**
     * The {@code length} parameter, applicable only where {@link ColumnType#supportsLength()} is
     * {@code true}. {@code -1} (the default) means "not specified"; see the class-level documentation
     * for how an unspecified value resolves.
     *
     * <p>On a {@link ColumnType#BYTES} attribute it is the maximum size of the value in <b>bytes</b>,
     * checked by the framework on every write; {@code -1} means no limit, and {@code 0} or any value
     * below {@code -1} is a build error. It renders no DDL.
     *
     * @return the {@code length} parameter, or {@code -1} if not specified
     */
    int length() default -1;

    /**
     * The {@code precision} parameter, applicable only where {@link ColumnType#supportsPrecisionScale()}
     * is {@code true}. {@code -1} (the default) means "not specified"; see the class-level
     * documentation for how an unspecified value resolves.
     *
     * @return the {@code precision} parameter, or {@code -1} if not specified
     */
    int precision() default -1;

    /**
     * The {@code scale} parameter, applicable only where {@link ColumnType#supportsPrecisionScale()}
     * is {@code true}. {@code -1} (the default) means "not specified"; see the class-level
     * documentation for how an unspecified value resolves.
     *
     * @return the {@code scale} parameter, or {@code -1} if not specified
     */
    int scale() default -1;

    /**
     * Whether this column rejects {@code null}. Defaults to {@code false}. Annotation-only metadata —
     * see the class-level documentation for where it is actually enforced.
     *
     * @return {@code true} if this column rejects {@code null}
     */
    // Declarative annotation member, not an invertible boolean predicate: notNull names the
    // contract value read reflectively by the handler; there is no "always inverted" call site to
    // fix.
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    boolean notNull() default false;

    /**
     * The entity class this attribute references, making it a foreign key; {@code void.class} (the
     * default) means "not a reference". See the class-level documentation for the exact contract.
     *
     * @return the referenced entity class, or {@code void.class} if this attribute is not a reference
     */
    Class<?> references() default void.class;

    /**
     * The name of a type parameter of the declaring {@link TableSuperclass} donor whose binding in each
     * {@code @Table} subclass's {@code extends} clause is the referenced entity class; {@code ""} (the
     * default) means "not a parameter reference". Meaningful only on a {@link TableSuperclass} donor's
     * attribute: on a field of a {@link Table @Table} class itself it is a build error. See the
     * class-level documentation for the exact contract.
     *
     * @return the donor's type-parameter name, or {@code ""} if this attribute is not a parameter reference
     */
    String referencesParameter() default "";

    /**
     * The database name of this column's collation (for example {@code ru-x-icu}); {@code ""} (the
     * default) means "none declared": the column behaves as without this member and the database's own
     * default collation applies. Allowed on {@link ColumnType#STRING} and {@link ColumnType#TEXT}
     * attributes only; any other type is a build error naming the entity and the attribute ({@code
     * DATABASE-HANDLER-VALIDATION-23}).
     *
     * <p>The column is created with this collation, the name always quoted as an identifier, and an
     * index on the column and a {@code sortedBy} over it use it with no per-index or per-query
     * declaration ({@code DATABASE-COLLATION-2}). A difference from the database's actual collation is
     * an ordinary schema difference handled by the schema mode, and a collation the database does not
     * have fails {@code open(...)} before any DDL, naming the table, the column and the collation
     * ({@code DATABASE-CORE-COLLATION-3}). A column with no declared collation never has its actual
     * collation compared.
     *
     * @return the collation's database name, or {@code ""} if none is declared
     */
    String collation() default "";
}
