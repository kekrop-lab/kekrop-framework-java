package org.kekrop.web.core.route;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.core.KekropWebCoreException;

/**
 * Thrown by {@link RouteTable.Builder#route(String, HttpVerb, Object)} when one path pattern names the
 * same template placeholder twice (e.g. {@code /a/{id}/b/{id}}).
 *
 * <p>Fail-fast at registration, the same shape as {@link DuplicateRouteException}: a matched route's
 * path variables are returned as a name-to-value map ({@link RouteMatch.Handled#pathVariables()}), and
 * a repeated name in one pattern has no honest answer in that shape — the later segment's value would
 * silently overwrite the earlier one's under the same key, with no way for a caller to tell the two
 * apart. Rejecting the pattern outright is the only route that does not quietly drop data.
 *
 * <p><strong>Extends {@link KekropWebCoreException}, for the identical reason
 * {@link DuplicateRouteException} does</strong> (see
 * {@code WEB-CORE-EXCEPTION-3}): a malformed pattern is caught while assembling the
 * route table, before any request exists, so it is a wiring defect, not a request-facing failure, and
 * has no HTTP status to map to.
 */
public final class DuplicatePathVariableException extends KekropWebCoreException {

    @Serial private static final long serialVersionUID = 1L;

    /** Package-private: only this package raises it. */
    DuplicatePathVariableException(@NotNull String pathPattern, @NotNull String name) {
        super(
                "Duplicate path variable '{"
                        + name
                        + "}' in path '"
                        + pathPattern
                        + "' -- each template "
                        + "segment in one path pattern must bind a distinct name.");
    }
}
