package org.kekrop.it.web;

import java.util.concurrent.atomic.AtomicInteger;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.OnOpen;
import org.kekrop.web.Socket;
import org.kekrop.web.ToSender;

/**
 * The bound-value validation oracle's own socket: {@code /validation-socket}
 * binds, at connect time, the SAME query group and header group {@link ValidationController} binds, so
 * one handshake can violate the contract in several places at once and must be answered exactly like the
 * HTTP route — one {@code 422 INVALID_PARAMETER} on the handshake response, never an upgrade.
 * {@link #OPENED} is how the IT suite proves a refused handshake never reached {@code @OnOpen}.
 *
 * <p>Every handler method is {@code static}: a {@code @Socket} class is never instantiated.
 */
@Socket("/validation-socket")
public final class ValidationSocket {

    /** Bumped once per {@link #welcome} invocation; a refused handshake must leave it unchanged. */
    public static final @NotNull AtomicInteger OPENED = new AtomicInteger();

    private ValidationSocket() {
    }

    /**
     * {@code @OnOpen @ToSender}: echoes {@code term:status:level:page:size:tenant} exactly like {@link
     * ValidationController#search}, {@code status} rendered as {@code -} when the optional value was
     * left out — reaching it at all is the proof that the connect-time validation passed.
     */
    @OnOpen
    @ToSender
    public static @NotNull ValidationWelcome welcome(@NotNull SearchQuery query, @NotNull TenantHeaders headers) {
        OPENED.incrementAndGet();
        ItemStatus status = query.status();
        return new ValidationWelcome(query.term() + ":" + (status == null ? "-" : status.name()) + ":"
                + query.level() + ":" + query.page() + ":" + query.size() + ":" + headers.tenant());
    }
}
