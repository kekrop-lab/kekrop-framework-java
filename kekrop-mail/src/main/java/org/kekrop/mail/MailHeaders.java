package org.kekrop.mail;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The codec of the outbox row's extra-headers column: one line per header, the Base64 of the name and
 * the Base64 of the value (UTF-8) separated by one space. Base64 keeps the format free of any escaping
 * rule: a name or a value may contain any character a header can, and the line structure never depends on
 * it.
 *
 * <p>Not instantiable: every member is static.
 */
final class MailHeaders {

    private static final char SEPARATOR = ' ';

    private MailHeaders() {}

    /**
     * Encodes headers into the column text.
     *
     * @param headers the headers in order, never {@code null}
     * @return the column text, or {@code null} when there is no header (the column is nullable)
     */
    static @Nullable String encode(@NotNull Map<String, String> headers) {
        Objects.requireNonNull(headers, "headers");
        if (headers.isEmpty()) {
            return null;
        }
        Base64.Encoder encoder = Base64.getEncoder();
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> header : headers.entrySet()) {
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append(encoder.encodeToString(header.getKey().getBytes(StandardCharsets.UTF_8)))
                    .append(SEPARATOR)
                    .append(
                            encoder.encodeToString(
                                    header.getValue().getBytes(StandardCharsets.UTF_8)));
        }
        return text.toString();
    }

    /**
     * Decodes the column text back into headers, in the stored order.
     *
     * @param column the column text, or {@code null} for no headers
     * @return the headers, never {@code null}; empty when {@code column} is {@code null} or blank
     * @throws IllegalArgumentException if a line is not a pair of Base64 texts
     */
    static @NotNull Map<String, String> decode(@Nullable String column) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (column == null || column.isBlank()) {
            return headers;
        }
        Base64.Decoder decoder = Base64.getDecoder();
        for (String line : column.split("\n")) {
            int separator = line.indexOf(SEPARATOR);
            if (separator < 0) {
                throw new IllegalArgumentException(
                        "A stored header line must be '<name> <value>' in Base64.");
            }
            headers.put(
                    new String(
                            decoder.decode(line.substring(0, separator)), StandardCharsets.UTF_8),
                    new String(
                            decoder.decode(line.substring(separator + 1)), StandardCharsets.UTF_8));
        }
        return headers;
    }
}
