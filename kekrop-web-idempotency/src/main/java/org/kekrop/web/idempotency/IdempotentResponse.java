package org.kekrop.web.idempotency;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The part of a route's response the idempotency store keeps and replays: the status, the body and the
 * headers (WEB-IDEMPOTENCY-TABLE-6, WEB-IDEMPOTENCY-HEADERS-1), plus whether this result is a replay
 * (WEB-IDEMPOTENCY-EXECUTE-10). Never {@code Set-Cookie} and no other denylisted header is stored
 * (WEB-IDEMPOTENCY-HEADERS-2).
 *
 * <p>The headers are insertion-ordered and the map is an unmodifiable copy with unmodifiable value
 * lists, the same shape as {@code kekrop-web}'s {@code Response}.
 *
 * @param status   the HTTP status, 100-599
 * @param body     the response body, {@code null} when the response had none
 * @param headers  the response headers, each name with its values in order; copied on construction
 * @param replayed {@code true} when this result was read from a stored record, {@code false} when the
 *                 route ran in this call
 */
public record IdempotentResponse(
        int status,
        @Nullable String body,
        @NotNull Map<String, List<String>> headers,
        boolean replayed) {

    /**
     * Validates the status and takes an unmodifiable, insertion-ordered copy of the headers.
     *
     * @throws IllegalArgumentException if {@code status} is not a valid HTTP status code (100-599)
     * @throws NullPointerException     if {@code headers}, a header name or a header value list is
     *                                  {@code null}
     */
    public IdempotentResponse {
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException(
                    "IdempotentResponse.status must be a valid HTTP status code "
                            + "(100-599), got "
                            + status
                            + ".");
        }
        Objects.requireNonNull(headers, "headers");
        Map<String, List<String>> copy = new LinkedHashMap<>();
        headers.forEach((name, values) ->
                copy.put(
                        Objects.requireNonNull(name, "header name"),
                        List.copyOf(Objects.requireNonNull(values, "header values"))));
        headers = Collections.unmodifiableMap(copy);
    }
}
