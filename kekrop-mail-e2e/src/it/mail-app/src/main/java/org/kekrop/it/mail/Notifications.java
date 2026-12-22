package org.kekrop.it.mail;

import org.jetbrains.annotations.NotNull;
import org.kekrop.mail.KekropMailMessage;

/**
 * The sandbox application's own code: the one place that builds the message it sends, the way a consumer
 * builds its messages. It also gives the module a compiled class, which the plugin's {@code generate} goal
 * needs to walk.
 */
public final class Notifications {

    public static final @NotNull String RECIPIENT = "reader@kekrop-e2e.example";
    public static final @NotNull String TEXT = "Plain text part of the e2e message.";
    public static final @NotNull String HTML = "<p>HTML part of the e2e message.</p>";
    public static final @NotNull String EXTRA_HEADER = "X-E2e-Marker";
    public static final @NotNull String EXTRA_VALUE = "marker-4711";

    private Notifications() {
    }

    /** A message with a text part, an HTML part and one extra header; needs the mail module started. */
    public static @NotNull KekropMailMessage welcome(@NotNull String subject) {
        return KekropMailMessage.builder()
                .to(RECIPIENT)
                .subject(subject)
                .text(TEXT)
                .html(HTML)
                .header(EXTRA_HEADER, EXTRA_VALUE)
                .build();
    }
}
