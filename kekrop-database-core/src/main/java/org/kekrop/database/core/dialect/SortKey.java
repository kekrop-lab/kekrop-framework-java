package org.kekrop.database.core.dialect;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.SortDirection;

/**
 * One resolved {@code ORDER BY} key for {@link Dialect#pagedSelectSql} ({@code
 * DATABASE-CORE-DIALECT-16}): a physical column name, plus its sort direction.
 *
 * <p><b>Already resolved.</b> {@link #column} is the physical column name — never a Java field
 * name; resolving a caller's field name (or the special {@code "id"} sort key) happens in core's read
 * chain, never in the dialect ({@code DATABASE-CORE-DIALECT-16}).
 *
 * <p><b>{@code NULL}s always sort last</b> ({@code DATABASE-QUERY-5}), independent of {@link
 * #direction}. Rendering that guarantee in SQL text is the implementing dialect's concern.
 *
 * <p>Immutable value carrier: a Java 21 record, the same idiom as {@link DmlStatement}/{@link
 * BindSlot} — a dialect-facing value is a write-once carrier, not incrementally built AST.
 *
 * @param column    the physical column name (never a Java field name)
 * @param direction the sort direction for this key
 */
public record SortKey(@NotNull String column, @NotNull SortDirection direction) {

    /**
     * Validates the components; two keys are equal iff both components are.
     *
     * @throws NullPointerException if {@code column} or {@code direction} is {@code null}
     */
    public SortKey {
        Objects.requireNonNull(column, "column");
        Objects.requireNonNull(direction, "direction");
    }
}
