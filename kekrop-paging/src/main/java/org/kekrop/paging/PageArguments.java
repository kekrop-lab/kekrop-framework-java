package org.kekrop.paging;

/**
 * The single shared rule for a {@code page}/{@code size} pair (PAGING-ARGUMENTS-1): {@code page >= 0}
 * (0-based) and {@code size >= 1}. Every paged source calls {@link #require} instead of restating the
 * check (PAGING-ARGUMENTS-6). Stateless utility; not instantiable.
 */
public final class PageArguments {

    private PageArguments() {}

    /**
     * Rejects an invalid page number or page size, fail-fast. The page number is checked first
     * (PAGING-ARGUMENTS-4); there is no upper bound on either value.
     *
     * @param page the 0-based page number, must be {@code >= 0}
     * @param size the page size, must be {@code >= 1}
     * @throws KekropPagingException if {@code page < 0} or {@code size < 1}
     */
    public static void require(int page, int size) {
        if (page < 0) {
            throw new KekropPagingException(
                    "page(...) rejects a negative page number: " + page + ".");
        }
        if (size < 1) {
            throw new KekropPagingException("page(...) rejects a page size below 1: " + size + ".");
        }
    }
}
