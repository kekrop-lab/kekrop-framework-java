package org.kekrop.web.core.route;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.core.KekropWebCoreException;

/**
 * Thrown by {@link RouteTable.Builder#route(String, HttpVerb, Object)} when the same normalized
 * path and verb are registered twice. A template segment occupies the same slot whatever its
 * placeholder name, so {@code /a/{x}} and {@code /a/{y}} are the same path.
 *
 * <p>This is the route table's own last line of defense, thrown at the moment a duplicate
 * registration is attempted — it is <strong>not</strong> a substitute for the build-time duplicate
 * check {@code kekrop-web-handler} performs while reading the {@code @Get}/{@code @Post}/...
 * annotations: that check exists so a consumer sees the conflict as a build failure, with the
 * offending methods named, long before this exception could ever fire. Nothing here removes the
 * need for that check; this class exists only so a route table built any other way (by hand, in a
 * test, from any other caller) still fails fast on the same mistake.
 *
 * <p><strong>Extends {@link KekropWebCoreException}, never {@code org.kekrop.web.KekropWebException}
 * (see {@code WEB-CORE-EXCEPTION-3}).</strong> A duplicate registration is
 * discovered while a {@link RouteTable} is being assembled — before any request exists, exactly like
 * {@code KekropWebConfig}'s own compact-constructor failures. It is a defect in how the app is wired,
 * not a condition any request produced, so it has no HTTP status to map to and does not belong under
 * the abstract, status-mapped {@code org.kekrop.web.KekropWebException} hierarchy.
 */
public final class DuplicateRouteException extends KekropWebCoreException {

    @Serial private static final long serialVersionUID = 1L;

    /** Package-private: only this package raises it. */
    DuplicateRouteException(@NotNull String pathPattern, @NotNull HttpVerb verb) {
        super(
                "Duplicate route registration for path '"
                        + pathPattern
                        + "' and verb "
                        + verb
                        + " -- a route table may register at most one handler per path+verb pair.");
    }
}
