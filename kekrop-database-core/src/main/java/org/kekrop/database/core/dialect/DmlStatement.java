package org.kekrop.database.core.dialect;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One {@link Dialect} DML method's result ({@code DATABASE-CORE-DIALECT-11}): the
 * SQL text with {@code ?} placeholders, plus the ordered {@link BindSlot} list that IS the bind
 * contract for that text — see {@link BindSlot} for why there is no implicit ordering convention.
 *
 * <p>Immutable value carrier: a Java 21 record, the same idiom as the metadata model ({@code
 * TableMeta}/{@code AttributeMeta}/{@code IndexMeta}) — a dialect method's result is a write-once value,
 * not incrementally built AST.
 *
 * @param sql       the SQL text, with one {@code ?} placeholder per entry in {@link #bindSlots}, in
 *                  the same order
 * @param bindSlots the ordered bind-slot list, held as an unmodifiable defensive copy; {@code
 *                  CrudExecutor} walks it verbatim to bind each placeholder
 */
public record DmlStatement(@NotNull String sql, @NotNull List<@NotNull BindSlot> bindSlots) {

    /**
     * Validates the components and takes the defensive copy of {@code bindSlots}.
     *
     * @throws NullPointerException if {@code sql}, {@code bindSlots} or an element of {@code bindSlots}
     *                              is {@code null}
     */
    public DmlStatement {
        Objects.requireNonNull(sql, "sql");
        Objects.requireNonNull(bindSlots, "bindSlots");
        // List.copyOf() throws NullPointerException on a null element, giving per-element
        // null-safety
        // for free alongside the defensive copy (precedent: TableMeta).
        bindSlots = List.copyOf(bindSlots);
    }
}
