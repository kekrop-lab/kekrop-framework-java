package org.kekrop.it.web;

import org.kekrop.web.PageQuery;
import org.kekrop.web.QueryGroup;

/**
 * The "extension" usage form of {@code PageQuery} ({@code org.kekrop.web}, D6): a
 * consumer group interface {@code extends PageQuery} to get {@code page()}/{@code size()} for free,
 * proven here over real HTTP against a real generated implementation — the "direct use" form ({@code
 * PageQuery} taken as a route parameter's own type) is already proven at the unit level
 * ({@code GroupImplementationGeneratorTest}), so this sandbox exercises the other of the two documented
 * forms instead. No further query member is needed for this Task's own scenarios, so this interface adds
 * none.
 */
@QueryGroup
public interface ItemListQuery extends PageQuery {
}
