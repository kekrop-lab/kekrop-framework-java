package org.kekrop.web;

/**
 * A ready-made {@link QueryGroup @QueryGroup} for page-based pagination: {@code page} (0-based,
 * default {@code 0}) and {@code size} (default {@code 25}). The wire names are
 * {@code page}/{@code size}, derived from these methods' own names, exactly
 * like any other {@code @Query} member with no explicit {@link Query#value()}.
 *
 * <p><b>The framework checks validity only</b> ({@code WEB-PAGE-3}): the range check and its {@code 422}
 * are generated into the implementation of whichever group interface uses {@code PageQuery}; this
 * interface only declares the wire contract and runs no code of its own. <b>The consumer reads
 * {@link #page()}/{@link #size()} itself</b> and may layer any further rule of its own on top.
 *
 * <p><b>Two usage forms, both ordinary group-interface composition ({@link QueryGroup @QueryGroup}'s own
 * javadoc, "Composition").</b>
 * <ul>
 *     <li><b>Direct use.</b> A route handler method takes {@code PageQuery} itself as one of its
 *     {@code @QueryGroup} parameters, when no further query member is needed.</li>
 *     <li><b>Extension.</b> A consumer's own group interface {@code extends PageQuery} to add further
 *     members, and gets {@link #page()}/{@link #size()} for free:
 *     <pre>{@code
 * @QueryGroup
 * public interface UserListQuery extends PageQuery {
 *     @Query
 *     @Nullable String login();
 * }
 *     }</pre>
 *     </li>
 * </ul>
 *
 * <p><b>Where the implementation is generated.</b> {@code PageQuery} ships in the {@code kekrop-web} jar,
 * so it is never itself part of a consumer's own build the way a locally-declared group interface is —
 * {@code kekrop-web-handler} therefore never generates {@code PageQuery}'s implementation into
 * {@code org.kekrop.web} (that would split the package). It generates one implementation per
 * <em>consuming</em> group interface instead — the route parameter type in the direct-use form, or the
 * extending interface in the extension form — into that interface's own package, exactly as it already
 * does for any other {@code @QueryGroup}.
 */
@QueryGroup
public interface PageQuery {

    /**
     * The 0-based page index. Absent from the request, it defaults to {@code 0}; present, it is
     * required to be {@code >= 0} (checked by the generated implementation, not here — see this
     * interface's own class-level javadoc).
     *
     * @return the requested page index
     */
    @Query(def = "0")
    int page();

    /**
     * The page size. Absent from the request, it defaults to {@code 25}; present, it is required to be
     * between {@code 1} and the configured {@code web.page-size-max} (checked by the generated
     * implementation, not here — see this interface's own class-level javadoc).
     *
     * @return the requested page size
     */
    @Query(def = "25")
    int size();
}
