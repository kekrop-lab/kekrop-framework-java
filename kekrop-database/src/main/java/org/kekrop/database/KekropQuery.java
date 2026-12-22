package org.kekrop.database;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.paging.KekropPage;
import org.kekrop.paging.KekropPagingException;

/**
 * The paged read path ({@code DATABASE-QUERY-1}): an immutable chain of
 * listing steps, started from {@link KekropTableController} itself. Every step returns a NEW spec
 * object rather than mutating the receiver — the same immutable-chain idiom the rest of this
 * feature's api surface already uses.
 *
 * <p><b>Sort keys are Java field names, not column names.</b> {@link #sortedBy} takes the entity's
 * declared Java field name (e.g. {@code "lastName"}), plus the special key {@code "id"} — the
 * framework-owned surrogate id is not an {@code @Attribute}, but sorting by it must still be
 * possible. An unknown field name fails fast with a {@link KekropDatabaseException} naming the
 * entity's known sort keys. Resolving a field name to its physical column is core's job (the
 * field-to-column map baked at build time), never this interface's.
 *
 * <p><b>Repeatable, call-order-is-priority.</b> {@link #sortedBy} may be called more than once — the
 * call order IS the multi-key sort priority (deliberately no varargs overload). A repeated {@code
 * sortedBy} on the SAME key is a fail-fast error, never last-wins.
 *
 * <p><b>Determinism.</b> The framework always appends {@code id ASC} as the last sort key unless the
 * caller already sorted by {@code id} ({@code DATABASE-QUERY-4}), so paging WITHOUT any explicit {@link
 * #sortedBy} call is correct. {@code NULL}s always sort last (see {@link SortDirection}).
 *
 * <p><b>{@link #page}.</b> A 0-based page number and a page size; {@code page >= 0}, {@code size >=
 * 1}, otherwise fail-fast with a {@link KekropPagingException} — the one rule every paged source in the
 * framework shares ({@code kekrop-paging}), so an argument error is told apart from a chain-state
 * error, which stays a {@link KekropDatabaseException}. A second {@code page(...)} call on an
 * already-paged chain is a fail-fast error, never last-wins — mirroring {@link #sortedBy}'s own
 * repeat-call rule. The chain state is checked BEFORE the arguments, on {@code fetchPage(...)} too: a bad
 * argument on an already-paged chain therefore reports the chain-state {@link KekropDatabaseException},
 * not a {@link KekropPagingException}. {@link #fetch} without a prior {@code page(...)} call is allowed: the whole
 * (sorted) table.
 *
 * <p><b>{@link #fetch} is terminal.</b> Executes the built query and returns every matching row,
 * fully materialized, as a plain {@link List}. It issues no implicit second {@code COUNT} query — a
 * total is the caller's choice, either separately via {@link #count} or together with the page via
 * {@link #fetchPage}.
 *
 * <p><b>{@link #where}, a filter step.</b> Composes freely with {@link #sortedBy}/{@link #page}
 * in any order before the terminal. Exactly one {@code where(...)} call per chain — a second call fails
 * fast, never last-wins, since composition of multiple conditions lives inside the {@link
 * KekropCondition} tree itself ({@code and}/{@code or}), not in repeated {@code where(...)} calls.
 * Validation (unknown field, value/attribute-type mismatch, an inapplicable operator) happens eagerly at
 * the {@code where(...)} call, never deferred to {@link #fetch}/{@link #count}.
 *
 * <p><b>{@link #count}, a second terminal.</b> Counts the rows matching the chain's {@code
 * where(...)} (or every row, absent one); the unfiltered {@code db.table(X).count} shape is
 * unchanged. Its remaining rules are {@code DATABASE-QUERY-13}.
 *
 * <p><b>{@link #fetchPage}, a third terminal.</b> Returns a {@link KekropPage}: one
 * page's rows AND the total row count across the chain's {@code where(...)} restriction (or every
 * row, absent one) TOGETHER, from ONE statement: {@code SELECT <cols>, COUNT(*) OVER AS <reserved alias> FROM t WHERE
 * ... ORDER BY ... LIMIT ? OFFSET ?} — the window function runs over every row the filter matches,
 * before the {@code LIMIT}/{@code OFFSET} restriction, so the rows and the total can never disagree
 * with each other the way two separate queries legitimately could under a concurrent write between
 * them. Unlike {@link #page}, whose {@code page}/{@code size} are supplied through a separate chain
 * step consumed by the later {@link #fetch}/{@link #count} terminal, {@code fetchPage}'s {@code
 * page}/{@code size} are supplied directly to this one terminal call — it fails fast if {@link #page}
 * was already called on this chain, mirroring {@link #count}'s own guard, since the two ways of
 * naming a page would otherwise conflict. When the requested page lies past the end of the matching
 * rows, the window function has no row left to attach its total to, so the implementation falls back to
 * a second, plain {@code COUNT(*)} statement over the identical {@code where} restriction — the only
 * two-statement path, and it cannot disagree with the (correctly empty) page returned alongside it,
 * since both read the same filter inside the same transaction.
 *
 * <p><b>{@link #delete}, a fourth terminal</b> ({@code DATABASE-QUERY-20}). Deletes every row the chain's
 * {@code where(...)} matches and returns how many. It is refused, with no SQL issued, on a chain without
 * {@code where(...)} (deleting every row needs an explicit {@code where(all())}) and on a chain with
 * {@link #page} or {@link #sortedBy} ({@code DATABASE-QUERY-21}). An entity's {@code @BeforeDelete} hook runs
 * once per deleted row ({@code DATABASE-QUERY-22}); the whole call is all or nothing, in the caller's
 * transaction or one it opens itself ({@code DATABASE-QUERY-23}); the version column is not checked
 * ({@code DATABASE-QUERY-24}).
 *
 * @param <T> the entity type this query lists
 */
public interface KekropQuery<T extends KekropEntity> {

    /**
     * Adds {@code fieldName} as the next sort key, ascending. Equivalent to {@link #sortedBy(String,
     * SortDirection)} with {@link SortDirection#ASC}.
     *
     * @param fieldName the entity's Java field name, or the special key {@code "id"}
     * @return a NEW query spec with this sort key appended; the receiver is unchanged
     */
    @NotNull
    KekropQuery<T> sortedBy(@NotNull String fieldName);

    /**
     * Adds {@code fieldName} as the next sort key, in {@code direction}. Call order is sort-key
     * priority — the first {@code sortedBy} call is the primary key, the next is the tiebreaker, and
     * so on.
     *
     * @param fieldName the entity's Java field name, or the special key {@code "id"}
     * @param direction the sort direction for this key
     * @return a NEW query spec with this sort key appended; the receiver is unchanged
     * @throws KekropDatabaseException if {@code fieldName} is not a known sort key for this entity, if
     *                                 this exact key was already added by an earlier {@code sortedBy}
     *                                 call on this chain, or if it names a {@code JSONB} or {@code BYTES}
     *                                 attribute, which has no meaningful order
     *                                 ({@code DATABASE-QUERY-25}, {@code DATABASE-QUERY-26})
     */
    @NotNull
    KekropQuery<T> sortedBy(@NotNull String fieldName, @NotNull SortDirection direction);

    /**
     * Restricts the result to one page, to be read by the later {@link #fetch()} terminal. Both
     * arguments are validated eagerly, at this call, never deferred to the terminal. To get the page
     * together with the total row count, use {@link #fetchPage} instead (it takes its own arguments and
     * cannot be combined with this step).
     *
     * @param page the 0-based page number, {@code >= 0}
     * @param size the page size, {@code >= 1}
     * @return a NEW query spec carrying this page restriction; the receiver is unchanged
     * @throws KekropPagingException   if {@code page < 0} or {@code size < 1} (the shared paging rule of
     *                                 {@code kekrop-paging}, thrown at this call)
     * @throws KekropDatabaseException if {@code page(...)} was already called on this chain
     */
    @NotNull
    KekropQuery<T> page(int page, int size);

    /**
     * Restricts the result to rows matching {@code condition}. Composes freely with {@link
     * #sortedBy}/{@link #page} in any order before the terminal.
     *
     * @param condition the condition tree to filter, built via {@link KekropCondition#field}/{@link
     *                  KekropCondition#and}/{@link KekropCondition#or}/{@link KekropCondition#not}
     * @return a NEW query spec carrying this filter; the receiver is unchanged
     * @throws KekropDatabaseException if {@code where(...)} was already called on this chain, if {@code
     *                                 condition} references a field this entity does not have, or if a
     *                                 value in {@code condition} does not match its attribute's type or
     *                                 an operator is applied where it has no meaning (e.g. {@code like}
     *                                 on a non-{@code STRING}/{@code TEXT} attribute, an ordering
     *                                 comparison on a {@code BOOL} attribute)
     */
    @NotNull
    KekropQuery<T> where(@NotNull KekropCondition condition);

    /**
     * Executes the built query and returns every matching row.
     *
     * @return the matching entities, fully materialized, in the query's sort order
     */
    @NotNull
    List<T> fetch();

    /**
     * The number of rows matching this chain's {@link #where} restriction (or every row, absent one).
     * Ignores any {@link #sortedBy} calls on this chain — order never affects a count.
     *
     * @return the matching row count
     * @throws KekropDatabaseException if {@link #page} was already called on this chain
     */
    // The only implementation the api module itself carries is the contract-test probe fixture,
    // which
    // always returns 0 by construction (the test asserts that exact value) — not a "this always
    // returns
    // a constant, simplify it" signal on the abstract contract method itself (precedent: the former
    // KekropTableController#count, this method's home before the move).
    @SuppressWarnings("SameReturnValue")
    long count();

    /**
     * Executes the built query as one page, returning that page's rows and the matching total row
     * count together, in one statement (see this interface's own "{@code fetchPage}" paragraph above for
     * the SQL shape and the past-the-end fallback).
     *
     * @param page the 0-based page number, {@code >= 0}
     * @param size the page size, {@code >= 1}
     * @return the requested page, never {@code null}: its rows (an empty list, never {@code null},
     *         past the end of the matching rows) plus the total matching row count, which is correct
     *         even for that empty page
     * @throws KekropPagingException   if {@code page < 0} or {@code size < 1} (the same shared paging
     *                                 rule of {@code kekrop-paging} that {@link #page} applies)
     * @throws KekropDatabaseException if {@link #page} was already called on this chain
     */
    @NotNull
    KekropPage<T> fetchPage(int page, int size);

    /**
     * Deletes every row matching this chain's {@link #where} restriction (see this interface's own
     * "{@code delete}" paragraph above).
     *
     * @return the number of rows deleted
     * @throws KekropDatabaseException if the chain has no {@link #where} call, or {@link #page} or {@link
     *                                 #sortedBy} was called on it, or if a {@code @BeforeDelete} hook or the
     *                                 database fails (then no row of this call stays deleted)
     */
    // The contract-test probe fixture returns 0 by construction, like count().
    @SuppressWarnings("SameReturnValue")
    long delete();
}
