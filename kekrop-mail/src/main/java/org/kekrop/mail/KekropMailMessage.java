package org.kekrop.mail;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An outgoing message, immutable once built (MAIL-MESSAGE-1). Create one with {@link #builder()}.
 *
 * <p><b>Limitation of this version (MAIL-MESSAGE-9):</b> exactly one recipient, no CC, no BCC and no
 * attachments. New capabilities arrive later as new builder methods, without breaking existing callers.
 * The sender address is not part of a message: it comes from the {@code mail.from} setting.
 *
 * <p>Every check happens in {@link Builder#build()}, the trust boundary, so an invalid message never
 * reaches the outbox.
 */
public final class KekropMailMessage {

    /** The longest subject {@link Builder#build()} accepts, in characters (RFC 5322 line limit). */
    public static final int MAX_SUBJECT_LENGTH = 998;

    /**
     * The headers the module itself writes; an extra header with one of these names, in any case, is
     * rejected (MAIL-MESSAGE-6).
     */
    private static final Set<String> STRUCTURAL_HEADERS =
            Set.of(
                    "from",
                    "to",
                    "cc",
                    "bcc",
                    "subject",
                    "date",
                    "message-id",
                    "mime-version",
                    "content-type",
                    "content-transfer-encoding");

    private final String recipient;
    private final String subject;
    private final @Nullable String text;
    private final @Nullable String html;
    private final Map<String, String> headers;
    private final @Nullable Instant expiresAt;

    private KekropMailMessage(
            @NotNull String recipient,
            @NotNull String subject,
            @Nullable String text,
            @Nullable String html,
            @NotNull Map<String, String> headers,
            @Nullable Instant expiresAt) {
        this.recipient = recipient;
        this.subject = subject;
        this.text = text;
        this.html = html;
        this.headers = headers;
        this.expiresAt = expiresAt;
    }

    /**
     * A new, empty builder. The builder is not thread-safe.
     *
     * @return a builder, never {@code null}
     */
    public static @NotNull Builder builder() {
        return new Builder();
    }

    /** The recipient address as given to the builder. */
    public @NotNull String recipient() {
        return recipient;
    }

    /** The subject. */
    public @NotNull String subject() {
        return subject;
    }

    /** The plain-text body, or {@code null} when the message has none. */
    public @Nullable String text() {
        return text;
    }

    /** The HTML body, or {@code null} when the message has none. */
    public @Nullable String html() {
        return html;
    }

    /** The extra headers in the order they were added, unmodifiable. */
    public @NotNull Map<String, String> headers() {
        return headers;
    }

    /** The point in time after which the message must not be sent, or {@code null} when it never expires. */
    public @Nullable Instant expiresAt() {
        return expiresAt;
    }

    /**
     * Builds a {@link KekropMailMessage}. Not thread-safe; a message already built is not affected by later
     * calls on the builder.
     */
    public static final class Builder {

        private @Nullable String recipient;
        private @Nullable String subject;
        private @Nullable String text;
        private @Nullable String html;
        private final Map<String, String> headers = new LinkedHashMap<>();
        private @Nullable Instant expiresAt;

        private Builder() {}

        /**
         * Sets the one recipient address.
         *
         * @param recipient exactly one address such as {@code user@example.org}, or
         *                  {@code Name <user@example.org>}; {@code null}, blank or malformed is accepted by
         *                  this call and rejected by {@link #build()}
         * @return this builder
         */
        public @NotNull Builder to(@Nullable String recipient) {
            this.recipient = recipient;
            return this;
        }

        /**
         * Sets the subject.
         *
         * @param subject the subject, 1 to {@value KekropMailMessage#MAX_SUBJECT_LENGTH} characters, no CR or LF;
         *                anything else, including {@code null}, is accepted by this call and rejected by
         *                {@link #build()}
         * @return this builder
         */
        public @NotNull Builder subject(@Nullable String subject) {
            this.subject = subject;
            return this;
        }

        /**
         * Sets the plain-text body. A message needs this, {@link #html(String)} or both.
         *
         * @param text the text, or {@code null}; blank counts as absent
         * @return this builder
         */
        public @NotNull Builder text(@Nullable String text) {
            this.text = text;
            return this;
        }

        /**
         * Sets the HTML body. A message needs this, {@link #text(String)} or both.
         *
         * @param html the HTML, or {@code null}; blank counts as absent
         * @return this builder
         */
        public @NotNull Builder html(@Nullable String html) {
            this.html = html;
            return this;
        }

        /**
         * Adds an extra header. A second call with the same name, ignoring case, replaces the first: the later
         * spelling and position win, and the message keeps one value per name.
         *
         * <p>Nothing is checked here: a {@code null} name (parked internally as an empty name) or a
         * {@code null} value is accepted by this call and rejected by {@link #build()}, like every other
         * invalid header.
         *
         * @param name  the header name, printable ASCII without ':' and not a structural header; {@code null}
         *              and blank are rejected by {@link #build()}
         * @param value the header value, no CR or LF; {@code null} is rejected by {@link #build()}
         * @return this builder
         */
        public @NotNull Builder header(@Nullable String name, @Nullable String value) {
            // Held as given so that build() reports a bad header; the null name cannot be a map key
            // of the
            // case-insensitive replace below, so it is parked under an empty name build() rejects.
            String key = name == null ? "" : name;
            headers.keySet().removeIf(existing -> existing.equalsIgnoreCase(key));
            headers.put(key, value);
            return this;
        }

        /**
         * Sets the instant after which the message must not be sent.
         *
         * @param expiresAt the instant, or {@code null} for a message that never expires
         * @return this builder
         */
        public @NotNull Builder expiresAt(@Nullable Instant expiresAt) {
            this.expiresAt = expiresAt;
            return this;
        }

        /**
         * Validates and builds the message: the one place a message is checked (MAIL-ENQUEUE-4). The builder
         * stays usable afterwards. The text of an {@link IllegalArgumentException} names the offending part
         * and never repeats the recipient address.
         *
         * @return the immutable message, never {@code null}
         * @throws IllegalStateException    if the mail module is not started (the body-size limit comes from
         *                                  its settings, MAIL-MESSAGE-8)
         * @throws IllegalArgumentException if the recipient is missing, malformed or more than one address
         *                                  (MAIL-MESSAGE-3); the subject is empty or longer than
         *                                  {@value KekropMailMessage#MAX_SUBJECT_LENGTH} characters
         *                                  (MAIL-MESSAGE-4); a CR or LF is in the subject or in a header
         *                                  name or value, a header name is blank or has a character outside
         *                                  printable ASCII or a colon, or a header value is {@code null}
         *                                  (MAIL-MESSAGE-5); a header overrides a structural one
         *                                  (MAIL-MESSAGE-6); neither text nor HTML is given, a blank one
         *                                  counting as absent (MAIL-MESSAGE-2); or the UTF-8 size of text
         *                                  and HTML together is over {@code mail.max-body-size}
         *                                  (MAIL-MESSAGE-8)
         */
        public @NotNull KekropMailMessage build() {
            int maxBodySize = KekropMailState.requireStarted().maxBodySize();

            String checkedRecipient = checkRecipient(recipient);
            String checkedSubject = checkSubject(subject);
            Map<String, String> checkedHeaders = checkHeaders(headers);
            String checkedText = blankToNull(text);
            String checkedHtml = blankToNull(html);
            if (checkedText == null && checkedHtml == null) {
                throw new IllegalArgumentException(
                        "A message needs a text, an HTML body or both; neither is set.");
            }
            long bodyBytes = utf8Length(checkedText) + utf8Length(checkedHtml);
            if (bodyBytes > maxBodySize) {
                throw new IllegalArgumentException(
                        "The message body is "
                                + bodyBytes
                                + " bytes, over the mail.max-body-size limit of "
                                + maxBodySize
                                + " bytes.");
            }
            return new KekropMailMessage(
                    checkedRecipient,
                    checkedSubject,
                    checkedText,
                    checkedHtml,
                    checkedHeaders,
                    expiresAt);
        }

        private static @NotNull String checkRecipient(@Nullable String recipient) {
            if (recipient == null || recipient.isBlank()) {
                throw new IllegalArgumentException("The recipient is missing.");
            }
            // The exception text never repeats the address, nor the parser's own message (which
            // quotes it):
            // it is personal data and this message may be logged.
            try {
                InternetAddress[] parsed = InternetAddress.parse(recipient, true);
                if (parsed.length != 1 || parsed[0].isGroup()) {
                    throw new IllegalArgumentException(
                            "The recipient must be exactly one address.");
                }
                // Strict parsing alone accepts a bare local part; validate() demands the @domain.
                parsed[0].validate();
            } catch (AddressException e) {
                throw new IllegalArgumentException("The recipient is not a valid address.");
            }
            return recipient;
        }

        private static @NotNull String checkSubject(@Nullable String subject) {
            if (subject == null || subject.isEmpty()) {
                throw new IllegalArgumentException("The subject is empty.");
            }
            if (subject.length() > MAX_SUBJECT_LENGTH) {
                throw new IllegalArgumentException(
                        "The subject is "
                                + subject.length()
                                + " characters, over the limit of "
                                + MAX_SUBJECT_LENGTH
                                + ".");
            }
            rejectLineBreak(subject, "subject");
            return subject;
        }

        private static @NotNull Map<String, String> checkHeaders(
                @NotNull Map<String, String> headers) {
            Map<String, String> checked = new LinkedHashMap<>();
            for (Map.Entry<String, String> header : headers.entrySet()) {
                String name = header.getKey();
                String value = header.getValue();
                if (name.isBlank()) {
                    throw new IllegalArgumentException("An extra header has a blank name.");
                }
                rejectLineBreak(name, "header name");
                rejectInvalidHeaderName(name);
                if (value == null) {
                    throw new IllegalArgumentException(
                            "The extra header '" + name + "' has a null value.");
                }
                rejectLineBreak(value, "value of header '" + name + "'");
                if (STRUCTURAL_HEADERS.contains(name.trim().toLowerCase(Locale.ROOT))) {
                    throw new IllegalArgumentException(
                            "The extra header '"
                                    + name
                                    + "' would override a structural header the module sets itself.");
                }
                checked.put(name, value);
            }
            return Collections.unmodifiableMap(checked);
        }

        /** RFC 5322 field name: printable ASCII 33..126 without ':' (a space or colon would change the header). */
        private static void rejectInvalidHeaderName(@NotNull String name) {
            for (int i = 0; i < name.length(); i++) {
                char c = name.charAt(i);
                if (c < 33 || c > 126 || c == ':') {
                    throw new IllegalArgumentException(
                            "The extra header '"
                                    + name
                                    + "' has an invalid name: only "
                                    + "printable ASCII without ':' is allowed.");
                }
            }
        }

        private static void rejectLineBreak(@NotNull String value, @NotNull String part) {
            if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                throw new IllegalArgumentException(
                        "The " + part + " contains a CR or LF (header injection).");
            }
        }

        private static @Nullable String blankToNull(@Nullable String body) {
            return body == null || body.isBlank() ? null : body;
        }

        private static long utf8Length(@Nullable String body) {
            return body == null ? 0 : body.getBytes(StandardCharsets.UTF_8).length;
        }
    }
}
