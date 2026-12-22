package org.kekrop.it.web;

import org.jetbrains.annotations.Nullable;
import org.kekrop.web.Query;
import org.kekrop.web.QueryGroup;

/**
 * Query-parameter group for the item routes: {@code limit} is mandatory but carries a
 * build-time-parsed default (proves {@code @Query(def = ...)}, and — passed a non-numeric value at
 * request time — proves the 422 {@code INVALID_VALUE} for a parameter that will not parse); {@code filter} is
 * genuinely optional (proves {@code @Nullable}).
 */
@QueryGroup
public interface ItemQuery {

    @Query(def = "10")
    int limit();

    @Query
    @Nullable String filter();
}
