package org.kekrop.it.web.bad;

import org.kekrop.web.OnOpen;
import org.kekrop.web.Socket;
import org.kekrop.web.ToSender;

/**
 * Deliberately broken fixture: two {@code @OnOpen @ToSender} methods on the same
 * {@code @Socket} class — a build-time ERROR ({@code SocketDispatcherGenerator#checkUniqueRecipient}:
 * "at most one method per event and recipient").
 */
@Socket("/dup")
public final class DuplicateSocketRecipientSocket {

    private DuplicateSocketRecipientSocket() {
    }

    @OnOpen
    @ToSender
    public static void first() {
    }

    @OnOpen
    @ToSender
    public static void second() {
    }
}
