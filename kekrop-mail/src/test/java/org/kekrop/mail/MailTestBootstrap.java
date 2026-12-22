package org.kekrop.mail;

import org.jetbrains.annotations.NotNull;
import org.kekrop.mail.config.KekropMailSettings;

/**
 * Lets the tests of other packages of this module mark the mail module started, which a built
 * {@link KekropMailMessage} needs (the body limit is read from the started module's settings).
 */
public final class MailTestBootstrap {

    private MailTestBootstrap() {}

    public static void start(@NotNull KekropMailSettings settings) {
        KekropMailState.start(settings);
    }

    public static void stop() {
        KekropMailState.stop();
    }
}
