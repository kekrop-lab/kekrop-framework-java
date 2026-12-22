package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.OnOpen;
import org.kekrop.web.PageQuery;
import org.kekrop.web.Socket;
import org.kekrop.web.ToSender;

/**
 * The "direct use" form of {@code PageQuery} on a socket (closing the gap
 * WEB-HANDLER-PAGEQUERY-1 recorded): {@code PageQuery} itself is the connect-time parameter type — a library interface
 * no {@code Handler} is ever dispatched on, so its implementation must be created by the socket dispatcher
 * generator itself — proven here against a real started server, together with the range check on {@code
 * page}/{@code size} at connect time.
 */
@Socket("/paged-socket")
public final class PagedSocket {

    private PagedSocket() {
    }

    /** {@code @OnOpen @ToSender}: echoes {@code page:size} once the handshake's range check passed. */
    @OnOpen
    @ToSender
    public static @NotNull ValidationWelcome welcome(@NotNull PageQuery page) {
        return new ValidationWelcome(page.page() + ":" + page.size());
    }
}
