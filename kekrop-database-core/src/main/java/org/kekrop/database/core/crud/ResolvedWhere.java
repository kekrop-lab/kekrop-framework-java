package org.kekrop.database.core.crud;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.core.dialect.WherePredicate;

/**
 * The resolved {@code where(...)} step of a {@code KekropQuery} chain ({@code
 * DATABASE-CORE-WHERE-1}): the resolved {@link WherePredicate} tree, produced by {@link
 * WhereResolver#resolve}, paired with the ordered, flattened bind-value list it was built against —
 * {@link WherePredicate} itself carries only physical column names, operator kinds and bind-value
 * INDEXES (never the values), so this carrier is what lets {@link CrudExecutor} bind them back at
 * execution time.
 *
 * <p>Package-private: this is {@link ReadQuery}/{@link CrudExecutor}-internal state, mirroring {@link
 * PageSpec} — it never crosses the api boundary.
 *
 * @param predicate the resolved predicate tree
 * @param values    the flattened, ordered bind-value list; {@link WherePredicate.Comparison#valueIndex()}
 *                  and every entry of {@link WherePredicate.In#valueIndexes()} index into this list
 */
record ResolvedWhere(@NotNull WherePredicate predicate, @NotNull List<@NotNull Object> values) {

    ResolvedWhere {
        Objects.requireNonNull(predicate, "predicate");
        Objects.requireNonNull(values, "values");
        // List.copyOf() throws NullPointerException on a null element, giving per-element
        // null-safety
        // for free alongside the defensive copy (precedent: TableMeta/DmlStatement).
        values = List.copyOf(values);
    }
}
