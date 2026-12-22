package org.kekrop.database;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.kekrop.api.KekropTrigger;

/**
 * Marks a class as a donor of shared {@link Attribute @Attribute} fields, shared lifecycle hooks
 * ({@link BeforeInsert @BeforeInsert}/{@link BeforeUpdate @BeforeUpdate}/
 * {@link BeforeDelete @BeforeDelete}) and shared {@link Index @Index} declarations to every {@link Table @Table} class
 * below it in its class hierarchy.
 *
 * <p><b>Not an entity:</b> {@code DATABASE-INHERITANCE-1}.
 *
 * <p><b>Column semantics</b> ({@code DATABASE-INHERITANCE-2}): a donor's {@code @Attribute} fields are
 * <em>copied</em> into each {@code @Table} subclass's own table, base-first.
 *
 * <p><b>Index semantics.</b> A donor's {@link #indexes} are, likewise, <em>materialized</em> on each
 * {@code @Table} subclass's own table — no shared index, no cross-table object. This is safe precisely
 * because {@link Index @Index} carries no name: reconciliation compares an index by its
 * <em>definition</em> ({@link Index#columns columns}, {@link Index#unique unique}, {@link
 * Index#where where}), so two tables carrying the same definition never collide. A {@code @Table}
 * subclass's effective index set is therefore the <em>union, by definition,</em> of every donor's
 * {@link #indexes} in its chain plus its own {@link Table#indexes} — a subclass re-declaring an
 * index its donor already contributes collapses to exactly one, not two.
 *
 * <p><b>Generated code stays private per class, and a donor may live in another module</b>
 * ({@code DATABASE-INHERITANCE-4}): a donor's fields may stay {@code private} and its public API is
 * otherwise untouched.
 *
 * <p>Inheritance restriction: {@code DATABASE-INHERITANCE-5}.
 *
 * <p>Retained at {@link RetentionPolicy#CLASS}: the runtime never reads this annotation — matching
 * {@link Table @Table}'s own shape, structural matching by name is done at build time, and user code is
 * never classloaded to discover it.
 *
 * <p><b>Built-in row timestamps.</b> {@link #createdAt} and {@link
 * #updatedAt} (both default {@code false}) let a donor contribute the SAME opt-in flags {@link
 * Table#createdAt}/{@link Table#updatedAt} carry, on behalf of every {@code @Table} subclass below
 * it. How the flags resolve up the chain: {@code DATABASE-INHERITANCE-10}.
 *
 * <p><b>Built-in external id.</b> {@link #externalId} (default {@code false}) lets a donor contribute
 * the SAME opt-in flag {@link Table#externalId} carries, resolved by the same rule
 * ({@code DATABASE-INHERITANCE-10}).
 *
 * <p>Carries the {@link KekropTrigger} meta-annotation ({@code DATABASE-INHERITANCE-6}), exactly like
 * {@link Table @Table}.
 */
@Target(ElementType.TYPE)
@KekropTrigger
@Retention(RetentionPolicy.CLASS)
public @interface TableSuperclass {

    /**
     * This donor's declared indexes, materialized on each {@code @Table} subclass's own table — see the
     * class-level "Index semantics" documentation for the union-by-definition contract. Defaults to
     * {@code {}} (none). Column validation: {@code DATABASE-INHERITANCE-9}.
     *
     * @return this donor's declared indexes
     */
    Index[] indexes() default {};

    /**
     * Opts every {@code @Table} subclass below this donor into the framework-owned {@code created_at}
     * column, defaulting to {@code false} — the SAME member {@link Table#createdAt()} carries, resolved
     * by monotone OR up the chain (see this annotation's class-level "Built-in row timestamps"
     * documentation). Independent of {@link #updatedAt()}.
     *
     * @return whether this donor opts every {@code @Table} subclass below it into the framework-owned
     *         {@code created_at} column
     */
    // The inspection's premise (every call site inverts the boolean) is inapplicable to an
    // annotation
    // attribute: the only "call sites" are the handler reading the compiled annotation value.
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    boolean createdAt() default false;

    /**
     * Opts every {@code @Table} subclass below this donor into the framework-owned {@code updated_at}
     * column, defaulting to {@code false} — the SAME member {@link Table#updatedAt()} carries, resolved
     * by monotone OR up the chain (see this annotation's class-level "Built-in row timestamps"
     * documentation). Independent of {@link #createdAt()}.
     *
     * @return whether this donor opts every {@code @Table} subclass below it into the framework-owned
     *         {@code updated_at} column
     */
    // The inspection's premise (every call site inverts the boolean) is inapplicable to an
    // annotation
    // attribute: the only "call sites" are the handler reading the compiled annotation value.
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    boolean updatedAt() default false;

    /**
     * Opts every {@code @Table} subclass below this donor into the framework-owned {@code external_id}
     * column, defaulting to {@code false} — the SAME member {@link Table#externalId()} carries, resolved
     * by monotone OR up the chain (see this annotation's class-level "Built-in external id"
     * documentation). Independent of {@link #createdAt()}/{@link #updatedAt()}.
     *
     * @return whether this donor opts every {@code @Table} subclass below it into the framework-owned
     *         {@code external_id} column
     */
    // The inspection's premise (every call site inverts the boolean) is inapplicable to an
    // annotation
    // attribute: the only "call sites" are the handler reading the compiled annotation value.
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    boolean externalId() default false;
}
