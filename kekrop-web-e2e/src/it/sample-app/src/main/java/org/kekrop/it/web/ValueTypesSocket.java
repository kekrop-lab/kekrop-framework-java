package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.OnMessage;
import org.kekrop.web.Socket;
import org.kekrop.web.ToSender;

/** A socket whose incoming message holds the JDK value types. */
@Socket("/value-types-socket")
public final class ValueTypesSocket {

    private ValueTypesSocket() {
    }

    @OnMessage("values")
    @ToSender
    public static @NotNull ValueTypesResult values(@NotNull ValueTypes message) {
        return new ValueTypesResult(message.describe());
    }
}
