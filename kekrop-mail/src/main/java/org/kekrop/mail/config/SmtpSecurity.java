package org.kekrop.mail.config;

import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The value of {@code mail.smtp.security} (MAIL-CONFIG-2): how the connection to the relay is secured.
 */
public enum SmtpSecurity {

    /** No encryption. */
    NONE,

    /** A plain connection upgraded with STARTTLS. */
    STARTTLS,

    /** TLS from the first byte. */
    TLS;

    /**
     * Reads the settings text, case-insensitively.
     *
     * @param text the {@code mail.smtp.security} value, never {@code null}
     * @return the matching constant, or {@code null} when {@code text} is none of {@code none},
     * {@code starttls}, {@code tls}
     */
    static @Nullable SmtpSecurity parse(@NotNull String text) {
        return switch (text.trim().toLowerCase(Locale.ROOT)) {
            case "none" -> NONE;
            case "starttls" -> STARTTLS;
            case "tls" -> TLS;
            default -> null;
        };
    }
}
