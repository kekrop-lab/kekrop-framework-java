package org.kekrop.web.core.route;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.core.KekropWebCoreException;

/**
 * Thrown by {@link SocketAddressTable.Builder#address(String, Object)} when the same normalized address
 * pattern is registered twice.
 *
 * <p>The socket address table's own last line of defense, the same shape {@link DuplicateRouteException}
 * is for the HTTP route table ({@code WEB-CORE-EXCEPTION-3}): a socket
 * address carries no verb, so — unlike an HTTP route, which may register several verbs at one path —
 * this table may register at most one handler per address, full stop.
 *
 * <p><strong>Extends {@link KekropWebCoreException}, for the identical reason
 * {@link DuplicateRouteException} does.</strong> A duplicate registration is discovered while a {@link
 * SocketAddressTable} is being assembled — before any connection exists — so it is a defect in how the
 * app is wired, not a condition any connection produced, and has no place in the request-facing
 * {@code org.kekrop.web.KekropWebException} hierarchy.
 */
public final class DuplicateSocketAddressException extends KekropWebCoreException {

    @Serial private static final long serialVersionUID = 1L;

    /** Package-private: only this package raises it. */
    DuplicateSocketAddressException(@NotNull String pathPattern) {
        super(
                "Duplicate socket address registration for '"
                        + pathPattern
                        + "' -- a socket address table may register at most one handler per address.");
    }
}
