package org.kekrop.it.web.wiring;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.OnOpen;
import org.kekrop.web.Socket;
import org.kekrop.web.ToSender;

/** The socket class both modules of the manual-wiring sandbox compile from the same source. */
@Socket("/wiring-socket")
public final class WiringSocket {

    private WiringSocket() {
    }

    @OnOpen
    @ToSender
    public static @NotNull String welcome() {
        return "welcome";
    }
}
