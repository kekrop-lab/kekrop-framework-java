package org.kekrop.it.prometheus;

import org.jetbrains.annotations.NotNull;

/**
 * Thrown by {@link PrometheusTextFormatParser} when a document does not conform to the Prometheus text
 * exposition format 0.0.4 grammar — the parser's own fail-loudly contract ("Decisions": the format is proven by a real parser, never asserted by eye or papered over with a
 * lenient regex). The message names the offending line number and its text.
 */
public final class PrometheusTextFormatParseException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public PrometheusTextFormatParseException(@NotNull String message) {
        super(message);
    }

    public PrometheusTextFormatParseException(@NotNull String message, @NotNull Throwable cause) {
        super(message, cause);
    }
}
