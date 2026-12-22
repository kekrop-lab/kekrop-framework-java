package org.kekrop.web.core.server;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.ResponseCookie;

/**
 * Hands out a {@link KekropWebResponse} that records what a route writes and sends nothing
 * ({@code WEB-CORE-CAPTURE-1}). A generated dispatcher of an {@code @Idempotent} route runs the route against
 * it, reads the captured status, headers and body, and gives them to the store; the real response is written
 * afterwards with {@link KekropWebResponse#writeStored} from what the store returns.
 *
 * <p>What the accessors report is {@code WEB-CORE-CAPTURE-2} (headers, cookies) and {@code WEB-CORE-CAPTURE-3}
 * (status, body); {@code writeDownload} on the capturing response throws ({@code WEB-CORE-CAPTURE-4}).
 *
 * <p>Not thread-safe: one capture belongs to one request and is read after the write. The accessors may be
 * read at any time and report what was recorded so far; the returned {@code headers()} map is a snapshot.
 */
public final class ResponseCapture {

    private final @NotNull Map<String, List<String>> headers = new LinkedHashMap<>();

    /** Lower-cased name to the first spelling seen, so names differing in case collect under one key. */
    private final @NotNull Map<String, String> firstSpelling = new HashMap<>();

    private final @NotNull KekropWebResponse response;
    private int status = 200;
    private @Nullable String body;

    /** Creates an empty capture. */
    public ResponseCapture() {
        this.response =
                new KekropWebResponse(
                        code -> status = code,
                        this::addHeader,
                        cookie -> addHeader("Set-Cookie", setCookieValue(cookie)),
                        bytes ->
                                body =
                                        bytes.length == 0
                                                ? null
                                                : new String(bytes, StandardCharsets.UTF_8),
                        content -> {
                            throw new UnsupportedOperationException(
                                    "ResponseCapture: a streamed download cannot be captured.");
                        });
        response.refuseDownloads();
    }

    /**
     * The response a route writes to; every write method records here instead of sending.
     *
     * @return the capturing response, the same instance on every call
     */
    public @NotNull KekropWebResponse response() {
        return response;
    }

    /**
     * The status last set through {@code status(...)}, {@code writeProblem} or {@code writeRefusal},
     * {@code 200} when none was.
     *
     * @return the captured status
     */
    public int status() {
        return status;
    }

    /**
     * The captured headers: name to every value in the order written, names in first-occurrence order.
     *
     * @return a read-only view
     */
    public @NotNull Map<String, List<String>> headers() {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
        return Collections.unmodifiableMap(copy);
    }

    /**
     * The UTF-8 text of the body a real write would have sent.
     *
     * @return the body, or {@code null} when the response was finished empty or nothing was written
     */
    public @Nullable String body() {
        return body;
    }

    private void addHeader(@NotNull String name, @NotNull String value) {
        String spelling =
                firstSpelling.computeIfAbsent(name.toLowerCase(Locale.ROOT), ignored -> name);
        headers.computeIfAbsent(spelling, ignored -> new ArrayList<>()).add(value);
    }

    /**
     * The {@code Set-Cookie} text of an outbound cookie. It is captured only so that a store can see and refuse
     * it; it is never sent, so it carries the attributes the cookie declares and nothing the runtime adds.
     */
    private static @NotNull String setCookieValue(@NotNull ResponseCookie cookie) {
        StringBuilder text = new StringBuilder(cookie.name()).append('=').append(cookie.value());
        String path = cookie.path();
        if (path != null) {
            text.append("; Path=").append(path);
        }
        Duration maxAge = cookie.maxAge();
        if (maxAge != null) {
            text.append("; Max-Age=").append(maxAge.toSeconds());
        }
        if (cookie.httpOnly()) {
            text.append("; HttpOnly");
        }
        if (cookie.secure()) {
            text.append("; Secure");
        }
        String sameSite = cookie.sameSite().name();
        text.append("; SameSite=")
                .append(sameSite.charAt(0))
                .append(sameSite.substring(1).toLowerCase(Locale.ROOT));
        return text.toString();
    }
}
