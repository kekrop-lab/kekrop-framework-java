package org.kekrop.database.core.crud;

import org.kekrop.paging.PageArguments;

/**
 * The resolved {@code page(page, size)} step of a {@code KekropQuery} chain ({@code
 * DATABASE-CORE-QUERY-5}): a 0-based page number and a page size, fail-fast validated at
 * construction — the same "reject invalid state at the earliest call site" idiom as every other
 * value carrier in this module.
 *
 * <p>Package-private: this is {@link ReadQuery}/{@link CrudExecutor}-internal state. It never
 * crosses the api boundary — {@code KekropQuery.page(...)} returns a NEW {@code KekropQuery}, not
 * this type.
 *
 * <p>Validation is delegated to the one shared page/size rule of {@code kekrop-paging}, so
 * constructing an invalid spec throws {@link org.kekrop.paging.KekropPagingException} — the same
 * exception, for the same reason, whichever paged source the caller uses.
 *
 * @param page the 0-based page number, {@code >= 0}
 * @param size the page size, {@code >= 1}
 */
record PageSpec(int page, int size) {

    PageSpec {
        // The one shared page/size rule (kekrop-paging) — the same check, messages and exception
        // type
        // References#page applies, so a caller sees one contract whichever source it pages.
        PageArguments.require(page, size);
    }

    /**
     * The {@code OFFSET} value: {@code page * size}, computed with {@code long} arithmetic so a large
     * {@code page}/{@code size} combination cannot silently overflow {@code int}.
     *
     * @return the number of rows to skip before this page starts; never negative
     */
    long offset() {
        return (long) page * (long) size;
    }
}
