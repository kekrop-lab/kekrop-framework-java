package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * The response headers of a key record against a live PostgreSQL: every header the route produced is
 * stored with its repeats and its order and replayed identically, the denylist is never stored, and a
 * response carrying {@code Set-Cookie} is refused with everything rolled back.
 *
 * <p>The route's headers are the {@code Map<String, List<String>>} of {@link IdempotentResponse}; the
 * maps below are insertion-ordered, so the order the route gave is the order the tests expect back.
 */
// Pins WEB-IDEMPOTENCY-HEADERS-1
// Pins WEB-IDEMPOTENCY-HEADERS-2
// Pins WEB-IDEMPOTENCY-HEADERS-3
// Pins WEB-IDEMPOTENCY-HEADERS-4
// Pins WEB-IDEMPOTENCY-HEADERS-5
// Pins WEB-IDEMPOTENCY-HEADERS-7
// Pins WEB-IDEMPOTENCY-EXECUTE-5
class IdempotencyHeadersIT {

    @RegisterExtension static final KekropDatabaseExtension DATABASE = ItSupport.extension();

    private static final String ROUTE = "POST /orders";
    private static final Duration KEEP = Duration.ofHours(1);

    private KekropIdempotencyStore store;

    @BeforeEach
    void openStoreAndUserTable(KekropDatabase database) {
        database.execute("CREATE TABLE idem_orders (id int)");
        store =
                KekropIdempotencyStore.open(
                        new KekropIdempotencyConfig(
                                null,
                                KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS,
                                KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));
    }

    private static @NotNull IdempotentResponse responseWith(
            @NotNull Map<String, List<String>> headers) {
        return new IdempotentResponse(201, "{\"id\":7}", headers, false);
    }

    /** The header names of {@code headers}, lower-cased, in the map's order. */
    private static @NotNull List<String> lowerNames(@NotNull Map<String, List<String>> headers) {
        return headers.keySet().stream().map(name -> name.toLowerCase(Locale.ROOT)).toList();
    }

    /** The values of the header called {@code name} (any case), or an empty list when there is none. */
    private static @NotNull List<String> valuesOf(
            @NotNull Map<String, List<String>> headers, @NotNull String name) {
        return headers.entrySet().stream()
                .filter(entry -> entry.getKey().equalsIgnoreCase(name))
                .flatMap(entry -> entry.getValue().stream())
                .toList();
    }

    private @NotNull IdempotentResponse replayOf(@NotNull UUID key) {
        return ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                KEEP,
                () -> {
                    throw new AssertionError("the route must not run on a replay");
                });
    }

    @Test
    @DisplayName(
            "a replay returns ETag, a custom header set twice, Content-Type and Location with their "
                    + "repeats and in the order the route produced them, and adds no header of its own")
    void replayReturnsEveryStoredHeaderInOrder() {
        UUID key = UUID.randomUUID();
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("ETag", List.of("\"v1\""));
        headers.put("Content-Type", List.of("application/json"));
        headers.put("X-Custom", List.of("first", "second"));
        headers.put("Location", List.of("/orders/7"));
        ItSupport.execute(store, ROUTE, "alice", key, KEEP, () -> responseWith(headers));

        IdempotentResponse replay = replayOf(key);

        assertThat(replay.status()).isEqualTo(201);
        assertThat(replay.body()).isEqualTo("{\"id\":7}");
        assertThat(List.copyOf(replay.headers().keySet()))
                .containsExactly("ETag", "Content-Type", "X-Custom", "Location");
        assertThat(replay.headers().get("ETag")).containsExactly("\"v1\"");
        assertThat(replay.headers().get("Content-Type")).containsExactly("application/json");
        assertThat(replay.headers().get("X-Custom"))
                .as("the repeated field keeps both values in order")
                .containsExactly("first", "second");
        assertThat(replay.headers().get("Location")).containsExactly("/orders/7");
    }

    @Test
    @DisplayName(
            "a header the route set under a name in another case is stored and replayed under the name "
                    + "the route gave it")
    void storedHeaderKeepsTheNameTheRouteGave() {
        UUID key = UUID.randomUUID();
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                key,
                KEEP,
                () -> responseWith(Map.of("x-lower-name", List.of("v"))));

        IdempotentResponse replay = replayOf(key);

        assertThat(replay.headers()).containsOnlyKeys("x-lower-name");
        assertThat(replay.headers().get("x-lower-name")).containsExactly("v");
    }

    @Test
    @DisplayName(
            "Date, Content-Length, the hop-by-hop fields and a field named in Connection are not stored: "
                    + "the replay carries none of them, whatever the case of their names, and keeps the others")
    void denylistedHeadersAreNotStored() {
        UUID key = UUID.randomUUID();
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("ETag", List.of("\"v1\""));
        headers.put("DATE", List.of("Thu, 12 Nov 2026 04:45:08 GMT"));
        headers.put("content-length", List.of("8"));
        headers.put("Connection", List.of("close, X-Hop-Named"));
        headers.put("Keep-Alive", List.of("timeout=5"));
        headers.put("Proxy-Connection", List.of("keep-alive"));
        headers.put("TE", List.of("trailers"));
        headers.put("Trailer", List.of("X-Checksum"));
        headers.put("Transfer-Encoding", List.of("chunked"));
        headers.put("Upgrade", List.of("h2c"));
        headers.put("x-hop-named", List.of("secret-hop"));
        headers.put("X-After", List.of("kept"));
        ItSupport.execute(store, ROUTE, "alice", key, KEEP, () -> responseWith(headers));

        IdempotentResponse replay = replayOf(key);

        assertThat(lowerNames(replay.headers())).containsExactly("etag", "x-after");
        assertThat(valuesOf(replay.headers(), "ETag")).containsExactly("\"v1\"");
        assertThat(valuesOf(replay.headers(), "X-After")).containsExactly("kept");
    }

    @Test
    @DisplayName(
            "a replay is identical to the second replay: the stored headers are not rewritten by a replay")
    void twoReplaysReturnTheSameHeaders() {
        UUID key = UUID.randomUUID();
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("X-Custom", List.of("a", "b"));
        headers.put("ETag", List.of("\"v1\""));
        ItSupport.execute(store, ROUTE, "alice", key, KEEP, () -> responseWith(headers));

        IdempotentResponse first = replayOf(key);
        IdempotentResponse second = replayOf(key);

        assertThat(List.copyOf(second.headers().keySet()))
                .isEqualTo(List.copyOf(first.headers().keySet()));
        assertThat(second.headers()).isEqualTo(first.headers());
    }

    @Test
    @DisplayName(
            "a response with Set-Cookie is refused with KekropIdempotencyCookieException: the route's "
                    + "write and the key record are rolled back and a retry runs the route again")
    void setCookieResponseIsRefusedAndEverythingRollsBack(KekropDatabase database) {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();

        assertThatThrownBy(() ->
                        ItSupport.execute(
                                store,
                                ROUTE,
                                "alice",
                                key,
                                KEEP,
                                () -> {
                                    runs.incrementAndGet();
                                    database.execute("INSERT INTO idem_orders (id) VALUES (?)", 1);
                                    return responseWith(
                                            Map.of("Set-Cookie", List.of("session=abc; HttpOnly")));
                                }))
                .isInstanceOf(KekropIdempotencyCookieException.class);

        assertThat(ItSupport.count(DATABASE.settings(), "idem_orders"))
                .as("the route's write is rolled back")
                .isZero();
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE))
                .as("no key record remains")
                .isZero();
        IdempotentResponse retry =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            database.execute("INSERT INTO idem_orders (id) VALUES (?)", 1);
                            return responseWith(Map.of("ETag", List.of("\"v1\"")));
                        });
        assertThat(retry.replayed()).as("the retry ran the route again").isFalse();
        assertThat(runs).hasValue(2);
        assertThat(ItSupport.count(DATABASE.settings(), "idem_orders")).isEqualTo(1L);
    }

    @Test
    @DisplayName("Set-Cookie is recognised whatever the case of its name and among other headers")
    void setCookieIsRecognisedInAnyCase() {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("ETag", List.of("\"v1\""));
        headers.put("SET-COOKIE", List.of("a=b", "c=d"));

        assertThatThrownBy(() ->
                        ItSupport.execute(
                                store,
                                ROUTE,
                                "alice",
                                UUID.randomUUID(),
                                KEEP,
                                () -> responseWith(headers)))
                .isInstanceOf(KekropIdempotencyCookieException.class);

        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE)).isZero();
    }

    @Test
    @DisplayName(
            "quotes, backslashes, tabs, non-ASCII text, other legal control characters, empty values and an "
                    + "empty value list survive the store: the replay equals the first call")
    void escapedAndNonAsciiValuesSurviveTheRoundTrip() {
        UUID key = UUID.randomUUID();
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("X-Quote", List.of("say \"hi\"", "back\\slash", "tab\there"));
        headers.put("X-Unicode", List.of("café ü中文", "emoji 😀", "\u007f\u0001\u001f"));
        headers.put("X-Empty", List.of("", "x", ""));
        headers.put("X-None", List.of());
        headers.put("X-Slash", List.of("a/b", "{\"json\":[1,2]}", "\\u0041"));
        IdempotentResponse first =
                ItSupport.execute(store, ROUTE, "alice", key, KEEP, () -> responseWith(headers));

        IdempotentResponse replay = replayOf(key);

        assertThat(replay.headers()).isEqualTo(first.headers());
        assertThat(List.copyOf(replay.headers().keySet())).isEqualTo(List.copyOf(headers.keySet()));
        assertThat(replay.headers().get("X-Quote"))
                .containsExactly("say \"hi\"", "back\\slash", "tab\there");
        assertThat(replay.headers().get("X-Slash"))
                .containsExactly("a/b", "{\"json\":[1,2]}", "\\u0041");
    }

    @Test
    @DisplayName(
            "a header value or name holding NUL, CR or LF is refused with KekropIdempotencyException naming "
                    + "the header, and nothing is stored")
    void headerWithNulCrOrLfIsRefusedAndRollsBack(KekropDatabase database) {
        for (String bad : List.of("a\0b", "a\rb", "a\nb")) {
            UUID key = UUID.randomUUID();
            Map<String, List<String>> inValue = Map.of("X-Bad", List.of("fine", bad));
            Map<String, List<String>> inName = Map.of("X-Bad" + bad, List.of("v"));

            assertThatThrownBy(() ->
                            ItSupport.execute(
                                    store,
                                    ROUTE,
                                    "alice",
                                    key,
                                    KEEP,
                                    () -> {
                                        database.execute(
                                                "INSERT INTO idem_orders (id) VALUES (?)", 1);
                                        return responseWith(inValue);
                                    }))
                    .isInstanceOf(KekropIdempotencyException.class)
                    .hasMessageContaining("X-Bad");
            assertThatThrownBy(() ->
                            ItSupport.execute(
                                    store,
                                    ROUTE,
                                    "alice",
                                    key,
                                    KEEP,
                                    () -> {
                                        database.execute(
                                                "INSERT INTO idem_orders (id) VALUES (?)", 1);
                                        return responseWith(inName);
                                    }))
                    .isInstanceOf(KekropIdempotencyException.class)
                    .hasMessageContaining("X-Bad")
                    .satisfies(e ->
                            assertThat(e.getMessage())
                                    .as("a bad name is masked in the message")
                                    .doesNotContain("\0")
                                    .doesNotContain("\r")
                                    .doesNotContain("\n"));
        }
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE))
                .as("nothing is stored")
                .isZero();
        assertThat(ItSupport.count(DATABASE.settings(), "idem_orders"))
                .as("the route's write is rolled back")
                .isZero();
    }

    @Test
    @DisplayName("a denylisted header holding CR or LF is not examined: the call succeeds")
    void denylistedHeaderIsNotExaminedForControlCharacters() {
        IdempotentResponse result =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        UUID.randomUUID(),
                        KEEP,
                        () ->
                                responseWith(
                                        Map.of(
                                                "Date",
                                                List.of("a\r\nb"),
                                                "ETag",
                                                List.of("\"v1\""))));

        assertThat(lowerNames(result.headers())).containsExactly("etag");
    }

    @Test
    @DisplayName(
            "a fresh run's result carries no denylisted header: it equals what the record stores and "
                    + "what the replay returns")
    void freshRunResultCarriesNoDenylistedHeader() {
        UUID key = UUID.randomUUID();
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("ETag", List.of("\"v1\""));
        headers.put("Date", List.of("Thu, 12 Nov 2026 04:45:08 GMT"));
        headers.put("Content-Length", List.of("8"));
        headers.put("Connection", List.of("close, X-Hop-Named"));
        headers.put("X-Hop-Named", List.of("hop"));
        headers.put("Transfer-Encoding", List.of("chunked"));

        IdempotentResponse fresh =
                ItSupport.execute(store, ROUTE, "alice", key, KEEP, () -> responseWith(headers));

        assertThat(fresh.replayed()).isFalse();
        assertThat(lowerNames(fresh.headers())).containsExactly("etag");
        assertThat(fresh.headers()).isEqualTo(replayOf(key).headers());
    }

    @Test
    @DisplayName(
            "KekropIdempotencyCookieException answers 500 with the code IDEMPOTENCY_RESPONSE_SET_COOKIE")
    void cookieExceptionCarriesStatus500AndTheDocumentedCode() {
        var problem = new KekropIdempotencyCookieException("refused").problem();

        assertThat(problem.status()).isEqualTo(500);
        assertThat(problem.code()).isEqualTo("IDEMPOTENCY_RESPONSE_SET_COOKIE");
    }
}
