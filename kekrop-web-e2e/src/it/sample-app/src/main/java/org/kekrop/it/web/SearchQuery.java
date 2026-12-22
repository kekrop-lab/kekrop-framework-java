package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.PageQuery;
import org.kekrop.web.Query;
import org.kekrop.web.QueryGroup;

/**
 * The query group of {@link ValidationController#search}: one member of every
 * shape the bound-value validation contract distinguishes — a MANDATORY value ({@code term}, missing is a
 * {@code REQUIRED} violation), an OPTIONAL enum ({@code status}, unknown constant is {@code UNKNOWN_VALUE}
 * with {@code allowed}), an int with a default ({@code level}, non-numeric is {@code INVALID_VALUE}) —
 * plus {@code page}/{@code size} inherited from {@link PageQuery}, whose range check must land in the SAME
 * response as the member violations.
 */
@QueryGroup
public interface SearchQuery extends PageQuery {

    @Query
    @NotNull String term();

    @Query
    @Nullable ItemStatus status();

    @Query(def = "1")
    int level();
}
