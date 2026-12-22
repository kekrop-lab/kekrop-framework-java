package org.kekrop.web.core.server;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.web.DownloadFile;
import org.kekrop.web.ResponseCookie;
import org.kekrop.web.SameSite;
import org.kekrop.web.UploadedFile;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.json.KekropJsonParseException;
import org.kekrop.web.core.multipart.KekropMultipartParseException;
import org.kekrop.web.core.multipart.KekropPayloadTooLargeException;
import org.kekrop.web.core.multipart.KekropUnsupportedMediaTypeException;
import org.kekrop.web.core.multipart.MultipartFormData;
import org.kekrop.web.core.multipart.MultipartParser;
import org.kekrop.web.core.problem.ProblemDetails;
import org.kekrop.web.core.route.HttpVerb;
import org.kekrop.web.core.route.RouteTable;

/**
 * Test fixture, discovered via {@code META-INF/services} (see the resource next to this file) — stands
 * in for a {@code kekrop-web-handler}-generated controller registration so {@link
 * KekropWebEndToEndTest} can exercise the real Jetty adapter (route match, dispatch, error mapping,
 * automatic {@code OPTIONS}/{@code HEAD}) without that generator existing.
 *
 * <p><b>{@link #upload}/{@link #download} stand in for the same not-yet-built generator's own
 * {@code @Body}/{@code DownloadFile} binding.</b> A generated dispatcher will eventually read
 * {@code @StatusCode} at build time and map {@link MultipartParser}'s own thrown exceptions to their
 * declared status automatically ({@code WEB-CORE-DISPATCH-4}); until it exists, this
 * fixture performs that mapping by hand, exactly the same stand-in role {@link #fail}/{@link
 * #writeUnserializable} already play for the plain-exception-escape case.
 */
public final class EndToEndRouteRegistrar implements KekropWebRouteRegistrar {

    static final @NotNull String GREETING_PATH = "/greet";

    /**
     * A templated route — {@link WebMetricsEndToEndTest} matches a concrete path against it
     * (e.g. {@code /greet/ann}) and asserts the {@code http.server.requests} metric's own {@code route}
     * tag reports the TEMPLATE {@code "/greet/{name}"}, never the concrete path — the distinction {@link
     * #GREETING_PATH} alone (no path variable) cannot exercise.
     */
    static final @NotNull String GREETING_BY_NAME_PATH = "/greet/{name}";

    static final @NotNull String FAILING_PATH = "/boom";
    static final @NotNull String UNSERIALIZABLE_PATH = "/unserializable";
    static final @NotNull String DOWNLOAD_PATH = "/download";
    static final @NotNull String UPLOAD_PATH = "/upload";
    static final @NotNull String CONFIG_PROBE_PATH = "/config-probe";
    static final @NotNull String CLIENT_ADDRESS_PROBE_PATH = "/client-address-probe";
    static final @NotNull String ECHO_BODY_PATH = "/echo-body";
    static final @NotNull String DATES_BODY_PATH = "/dates-body";
    static final @NotNull String INSTANT_BODY_PATH = "/instant-body";
    static final @NotNull String LOCAL_DATE_BODY_PATH = "/local-date-body";
    static final @NotNull String ECHO_BODY_LIMITED_PATH = "/echo-body-limited";

    /** A body-taking route that refuses (401) without reading the body - an interceptor rejection's wire shape. */
    static final @NotNull String REJECT_UNREAD_BODY_PATH = "/reject-unread-body";

    /** A body-taking route that reads the whole body and answers 204. */
    static final @NotNull String READ_BODY_NO_CONTENT_PATH = "/read-body-no-content";

    static final @NotNull String INFLIGHT_PROBE_PATH = "/inflight-probe";
    static final @NotNull String TRACKED_DOWNLOAD_PATH = "/tracked-download";
    static final @NotNull String WRITE_THEN_THROW_PATH = "/write-then-throw";

    /** A route whose handler takes {@link #SLOW_HANDLER_MILLIS} before answering 200. */
    static final @NotNull String SLOW_PATH = "/slow";

    static final long SLOW_HANDLER_MILLIS = 3_500;

    /** How often the tracked download's handler ran, how many bytes of its stream were read, how often it was closed. */
    static final @NotNull AtomicInteger TRACKED_HANDLER_CALLS = new AtomicInteger();

    static final @NotNull AtomicLong TRACKED_BYTES_READ = new AtomicLong();
    static final @NotNull AtomicInteger TRACKED_CLOSES = new AtomicInteger();

    /** How many bytes of the endless {@link #BIG_DOWNLOAD_PATH} stream the server has pulled from it. */
    static final @NotNull AtomicLong BIG_DOWNLOAD_BYTES_PULLED = new AtomicLong();

    static final @NotNull String UPLOAD_ESCAPING_PATH = "/upload-escaping";
    static final @NotNull String COOKIE_PROBE_PATH = "/cookie-probe";
    static final @NotNull String COOKIE_BY_QUERY_PATH = "/cookie-by-query";
    static final @NotNull String COOKIE_SESSION_PATH = "/cookie-session";
    static final @NotNull String COOKIE_PATH_BY_QUERY_PATH = "/cookie-path-by-query";
    static final @NotNull String BIG_DOWNLOAD_PATH = "/big-download";
    static final @NotNull String MULTI_VERB_PATH = "/multi";
    static final @NotNull String OPTIONS_OVERRIDE_PATH = "/with-options";

    /** A route whose response carries an {@code ETag} header (WEB-CORE-CORS-17 exposure oracle). */
    static final @NotNull String ETAG_PATH = "/etag";

    /** A route answering {@code 429} with a {@code Retry-After} header, written by the handler itself. */
    static final @NotNull String RATE_LIMITED_PATH = "/rate-limited";

    /** The {@code Retry-After} seconds {@link #RATE_LIMITED_PATH} reports. */
    static final int RATE_LIMITED_RETRY_AFTER_SECONDS = 7;

    /** How many times the consumer's own {@code OPTIONS} handler at {@link #OPTIONS_OVERRIDE_PATH} ran. */
    static final @NotNull AtomicInteger OPTIONS_HANDLER_CALLS = new AtomicInteger();

    /**
     * {@link #ECHO_BODY_LIMITED_PATH}'s own per-route request-body size cap —
     * deliberately independent of whatever {@code KekropWebConfig#maxBodySizeBytes()} the responding
     * server was started with, so {@link BodySizeLimitEndToEndTest} can prove the per-route override
     * actually wins over the server's own global default in both directions (narrower AND wider).
     */
    static final long ECHO_BODY_LIMITED_MAX_BYTES = 100;

    /**
     * Stands in for a controller's own {@code @HeaderGroup}-declared header names: every
     * {@link KekropWeb} this fixture is discovered under aggregates this into its CORS allowed-headers
     * set, exercised by {@link KekropWebCorsEndToEndTest}.
     */
    static final @NotNull String DECLARED_HEADER_NAME = "X-Request-Id";

    @Override
    public void register(@NotNull RouteTable.Builder<KekropWebHandler> routes) {
        routes.route(GREETING_PATH, HttpVerb.GET, EndToEndRouteRegistrar::greet);
        routes.route(GREETING_BY_NAME_PATH, HttpVerb.GET, EndToEndRouteRegistrar::greetByName);
        routes.route(FAILING_PATH, HttpVerb.GET, EndToEndRouteRegistrar::fail);
        routes.route(
                UNSERIALIZABLE_PATH, HttpVerb.GET, EndToEndRouteRegistrar::writeUnserializable);
        routes.route(DOWNLOAD_PATH, HttpVerb.GET, EndToEndRouteRegistrar::download);
        routes.route(UPLOAD_PATH, HttpVerb.POST, EndToEndRouteRegistrar::upload);
        routes.route(CONFIG_PROBE_PATH, HttpVerb.GET, EndToEndRouteRegistrar::configProbe);
        routes.route(
                CLIENT_ADDRESS_PROBE_PATH,
                HttpVerb.GET,
                EndToEndRouteRegistrar::clientAddressProbe);
        routes.route(ECHO_BODY_PATH, HttpVerb.POST, EndToEndRouteRegistrar::echoBody);
        routes.route(DATES_BODY_PATH, HttpVerb.POST, EndToEndRouteRegistrar::datesBody);
        routes.route(
                INSTANT_BODY_PATH,
                HttpVerb.POST,
                (request, response) -> rootBody(request, response, java.time.Instant.class));
        routes.route(
                LOCAL_DATE_BODY_PATH,
                HttpVerb.POST,
                (request, response) -> rootBody(request, response, java.time.LocalDate.class));
        routes.route(
                ECHO_BODY_LIMITED_PATH,
                HttpVerb.POST,
                EndToEndRouteRegistrar::echoBody,
                ECHO_BODY_LIMITED_MAX_BYTES);
        routes.route(
                REJECT_UNREAD_BODY_PATH,
                HttpVerb.POST,
                (request, response) ->
                        response.writeProblem(
                                ProblemDetails.of(
                                        401,
                                        "Unauthorized",
                                        "Refused before the body is read.",
                                        "UNAUTHORIZED")));
        routes.route(
                READ_BODY_NO_CONTENT_PATH,
                HttpVerb.POST,
                (request, response) -> {
                    try (InputStream in = request.body()) {
                        in.readAllBytes();
                    }
                    response.status(204);
                    response.writeEmpty();
                });
        routes.route(
                INFLIGHT_PROBE_PATH, HttpVerb.GET, (request, response) -> inFlightProbe(response));
        routes.route(
                TRACKED_DOWNLOAD_PATH,
                HttpVerb.GET,
                (request, response) -> trackedDownload(response));
        routes.route(
                SLOW_PATH,
                HttpVerb.GET,
                (request, response) -> {
                    try {
                        Thread.sleep(SLOW_HANDLER_MILLIS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    response.status(200);
                    response.writeEmpty();
                });
        routes.route(
                WRITE_THEN_THROW_PATH,
                HttpVerb.GET,
                (request, response) -> writeThenThrow(response));
        routes.route(
                UPLOAD_ESCAPING_PATH,
                HttpVerb.POST,
                EndToEndRouteRegistrar::uploadLettingFailuresEscape);
        routes.route(COOKIE_PROBE_PATH, HttpVerb.GET, (request, response) -> cookieProbe(response));
        routes.route(COOKIE_BY_QUERY_PATH, HttpVerb.GET, EndToEndRouteRegistrar::cookieByQuery);
        routes.route(COOKIE_SESSION_PATH, HttpVerb.GET, EndToEndRouteRegistrar::cookieSession);
        routes.route(
                COOKIE_PATH_BY_QUERY_PATH, HttpVerb.GET, EndToEndRouteRegistrar::cookiePathByQuery);
        routes.route(BIG_DOWNLOAD_PATH, HttpVerb.GET, (request, response) -> bigDownload(response));
        for (HttpVerb verb :
                new HttpVerb[] {HttpVerb.GET, HttpVerb.POST, HttpVerb.PUT, HttpVerb.DELETE}) {
            routes.route(MULTI_VERB_PATH, verb, (request, response) -> response.writeEmpty());
        }
        routes.route(OPTIONS_OVERRIDE_PATH, HttpVerb.GET, EndToEndRouteRegistrar::greet);
        routes.route(
                OPTIONS_OVERRIDE_PATH,
                HttpVerb.OPTIONS,
                (request, response) -> consumerOptions(response));
        routes.route(
                ETAG_PATH,
                HttpVerb.GET,
                (request, response) -> {
                    response.status(200);
                    response.header("ETag", "\"v1\"");
                    response.writeJson(new Greeting("etag"));
                });
        routes.route(
                RATE_LIMITED_PATH,
                HttpVerb.GET,
                (request, response) -> {
                    response.header(
                            "Retry-After", String.valueOf(RATE_LIMITED_RETRY_AFTER_SECONDS));
                    response.writeProblem(
                            ProblemDetails.of(
                                    429, "Too Many Requests", "slow down", "TOO_MANY_REQUESTS"));
                });
    }

    @Override
    public @NotNull Set<String> declaredHeaderNames() {
        return Set.of(DECLARED_HEADER_NAME);
    }

    private static void greet(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response) {
        String name = request.queryParam("name");
        response.status(200);
        response.writeJson(new Greeting("hello, " + (name == null ? "world" : name)));
    }

    /**
     * {@link #GREETING_BY_NAME_PATH}'s own handler — the path-variable-carrying counterpart to {@link
     * #greet}, so {@link WebMetricsEndToEndTest} can assert the metric {@code route} tag reports the
     * matched TEMPLATE rather than the concrete path a caller actually sent.
     */
    private static void greetByName(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response) {
        response.status(200);
        response.writeJson(new Greeting("hello, " + request.pathVariables().get("name")));
    }

    // Both parameters are required to match the KekropWebHandler functional interface signature
    // (referenced via method reference above), but this handler always throws unconditionally.
    @SuppressWarnings("unused")
    private static void fail(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response) {
        throw new IllegalStateException("deliberate test failure");
    }

    /**
     * Deliberately triggers a real {@code KekropJsonWriteException} from inside {@code writeJson} — the
     * reproduction of a serialization failure happening AFTER a naive
     * implementation would already have committed {@code Content-Type}, proving {@code writeJson}/
     * {@code writeProblem} never leave a response carrying two {@code Content-Type} values.
     */
    // request is required to match the KekropWebHandler functional interface signature (referenced
    // via
    // method reference above), but this handler never reads it.
    @SuppressWarnings("unused")
    private static void writeUnserializable(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response) {
        response.writeJson(new Unserializable());
    }

    /**
     * Streams a small, fixed download back — proves the wire actually carries a streamed body, the real
     * {@code Content-Type}/{@code Content-Disposition}/{@code Content-Length}, and that the automatic
     * {@code HEAD}-from-{@code GET} route (registered for every {@code GET}, this one included) still
     * reports the true length while sending zero bytes.
     */
    // request is required to match the KekropWebHandler functional interface signature (referenced
    // via
    // method reference above), but this handler never reads it.
    @SuppressWarnings("unused")
    private static void download(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response) {
        byte[] content = "the downloaded file's own content".getBytes(StandardCharsets.UTF_8);
        response.status(200);
        response.writeDownload(
                DownloadFile.of(
                        "greeting.txt",
                        "text/plain; charset=UTF-8",
                        content.length,
                        new ByteArrayInputStream(content)));
    }

    /**
     * Parses the request body as multipart and echoes what it found — the field named {@code title} and
     * the file part named {@code upload}, if either was sent — so a test can assert on the real,
     * wire-level round trip rather than only on {@link MultipartParser} in isolation.
     */
    private static void upload(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response)
            throws Exception {
        try {
            MultipartFormData form =
                    MultipartParser.parse(request.contentType(), request.body(), request.config());
            UploadedFile file = form.file("upload");
            String content = null;
            if (file != null) {
                try (InputStream fileContent = file.content()) {
                    content = new String(fileContent.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
            response.status(200);
            response.writeJson(
                    new UploadSummary(
                            form.field("title"),
                            file == null ? null : file.fileName(),
                            file == null ? -1 : file.size(),
                            content));
        } catch (KekropUnsupportedMediaTypeException e) {
            response.writeProblem(ProblemDetails.unsupportedMediaType(e.getMessage()));
        } catch (KekropPayloadTooLargeException e) {
            response.writeProblem(
                    ProblemDetails.of(
                            413, "Payload Too Large", e.getMessage(), "CONTENT_TOO_LARGE"));
        } catch (KekropMultipartParseException e) {
            response.writeProblem(ProblemDetails.badRequest(e.getMessage()));
        }
    }

    /**
     * Like {@link #upload} but maps nothing by hand: whatever {@link MultipartParser} throws escapes the
     * handler, so the dispatcher's own catch for the over-limit exception is what answers.
     */
    private static void uploadLettingFailuresEscape(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response) {
        MultipartParser.parse(request.contentType(), request.body(), request.config());
        response.status(200);
        response.writeEmpty();
    }

    /**
     * Reports {@code request.config().maxUploadSizePerFileBytes()} back to the caller —
     * proof, over the real wire, that the request a generated dispatcher receives carries the actual
     * server's own live config, not a static default: {@link KekropWebRequestConfigEndToEndTest} starts
     * two real {@link KekropWeb} instances configured with distinct limits and asserts each one's own
     * response here matches only its own configured value, never the other instance's.
     */
    private static void configProbe(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response) {
        response.status(200);
        response.writeJson(new ConfigProbeResult(request.config().maxUploadSizePerFileBytes()));
    }

    /**
     * Reports {@code request.remoteAddress()}/{@code request.scheme()} back to the caller — proof,
     * over the real wire, that the request a generated dispatcher (a future
     * {@code @ClientIp} binding) reads carries the server's own resolved value, not a raw socket peer
     * re-derived per call site. {@link KekropSocketOriginEndToEndTest} exercises the WebSocket half's
     * own equivalent through the {@code Origin} check's own observable instead of a probe route, since
     * the socket half's {@code KekropWebRequest} is never handed back to a caller directly.
     */
    private static void clientAddressProbe(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response) {
        response.status(200);
        response.writeJson(new ClientAddressProbeResult(request.remoteAddress(), request.scheme()));
    }

    /**
     * Reads the whole (non-multipart) request body and echoes its length back — {@link
     * #ECHO_BODY_PATH}/{@link #ECHO_BODY_LIMITED_PATH}'s own handler, the fixture
     * {@link BodySizeLimitEndToEndTest} exercises the non-multipart request-body size cap against,
     * over the real wire.
     */
    private static void echoBody(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response)
            throws IOException {
        byte[] body;
        try (InputStream in = request.body()) {
            body = in.readAllBytes();
        }
        response.status(200);
        response.writeJson(new EchoBodyResult(body.length));
    }

    /**
     * Reads the request body as a {@link DatesBody} through {@code KekropJson} and echoes it back, mapping a
     * {@code KekropJsonParseException} to {@code 400 MALFORMED_REQUEST} by hand - the same stand-in role {@link
     * #upload} plays for the generated dispatcher's own mapping (WEB-CORE-EXCEPTION-4). Any other exception
     * (a {@code NullPointerException} out of a deserializer, say) deliberately escapes to the dispatcher's 500.
     */
    private static void datesBody(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response)
            throws IOException {
        try (InputStream in = request.body()) {
            DatesBody dates = KekropJson.readValue(in.readAllBytes(), DatesBody.class);
            response.status(200);
            response.writeJson(dates);
        } catch (KekropJsonParseException e) {
            response.writeProblem(ProblemDetails.badRequest(e.getMessage()));
        }
    }

    /** Like {@link #datesBody}, but the whole request body is the single value of {@code type}. */
    private static <T> void rootBody(
            @NotNull KekropWebRequest request,
            @NotNull KekropWebResponse response,
            @NotNull Class<T> type)
            throws IOException {
        try (InputStream in = request.body()) {
            T value = KekropJson.readValue(in.readAllBytes(), type);
            response.status(200);
            response.writeJson(value);
        } catch (KekropJsonParseException e) {
            response.writeProblem(ProblemDetails.badRequest(e.getMessage()));
        }
    }

    /** {@link #datesBody}'s request/response shape: one {@code Instant} and one {@code LocalDate} field. */
    public static final class DatesBody {
        public java.time.Instant at;
        public java.time.LocalDate on;
    }

    /**
     * Reports the JVM-wide in-flight request gauge as seen from inside the handler, proving the request
     * is already counted while it is being handled ({@code WEB-CORE-METRICS-4}).
     */
    private static void inFlightProbe(@NotNull KekropWebResponse response) {
        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile(
                                "^http_server_requests_active (\\S+)$",
                                java.util.regex.Pattern.MULTILINE)
                        .matcher(KekropMetrics.scrape());
        double value = matcher.find() ? Double.parseDouble(matcher.group(1)) : -1.0;
        response.status(200);
        response.writeJson(new InFlightProbeResult(value));
    }

    /** Sets three cookies: a default-built one, one that is not Secure, and a strict non-HttpOnly one. */
    private static void cookieProbe(@NotNull KekropWebResponse response) {
        response.cookie(ResponseCookie.builder("defaulted", "1").build());
        response.cookie(ResponseCookie.builder("insecure", "2").secure(false).build());
        response.cookie(
                ResponseCookie.builder("strict", "3")
                        .httpOnly(false)
                        .sameSite(SameSite.STRICT)
                        .build());
        response.status(200);
        response.writeEmpty();
    }

    /** Sets one cookie whose name and value are the decoded {@code name} and {@code value} query parameters, unvalidated. */
    private static void cookieByQuery(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response) {
        response.cookie(
                ResponseCookie.builder(
                                Objects.requireNonNull(request.queryParam("name"), "name"),
                                Objects.requireNonNull(request.queryParam("value"), "value"))
                        .build());
        response.status(200);
        response.writeEmpty();
    }

    /** Issues ({@code mode=issue}) or clears ({@code mode=clear}) a refresh-token cookie with a path and a maxAge. */
    private static void cookieSession(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response) {
        boolean clear = "clear".equals(request.queryParam("mode"));
        response.cookie(
                ResponseCookie.builder("__Host-refresh_token", clear ? "" : "tok123")
                        .path("/")
                        .maxAge(clear ? Duration.ZERO : Duration.ofSeconds(2592000))
                        .sameSite(SameSite.STRICT)
                        .build());
        response.status(200);
        response.writeEmpty();
    }

    /** Sets one cookie whose path is the decoded {@code path} query parameter, unvalidated. */
    private static void cookiePathByQuery(
            @NotNull KekropWebRequest request, @NotNull KekropWebResponse response) {
        response.cookie(
                ResponseCookie.builder("session", "v")
                        .path(Objects.requireNonNull(request.queryParam("path"), "path"))
                        .build());
        response.status(200);
        response.writeEmpty();
    }

    /** Streams a very large body of unknown length, so a client that hangs up mid-way fails the write. */
    private static void bigDownload(@NotNull KekropWebResponse response) {
        InputStream endless =
                new InputStream() {
                    private long remaining = 512L * 1024 * 1024;

                    @Override
                    public int read() {
                        return remaining-- > 0 ? 0 : -1;
                    }

                    @Override
                    public int read(byte @NotNull [] buffer, int off, int len) {
                        if (remaining <= 0) {
                            return -1;
                        }
                        int count = (int) Math.min(len, remaining);
                        remaining -= count;
                        BIG_DOWNLOAD_BYTES_PULLED.addAndGet(count);
                        return count;
                    }
                };
        response.writeDownload(DownloadFile.of("big.bin", "application/octet-stream", -1, endless));
    }

    /** A small download whose stream records whether it was read and closed, and how often the handler ran. */
    private static void trackedDownload(@NotNull KekropWebResponse response) {
        TRACKED_HANDLER_CALLS.incrementAndGet();
        byte[] content = "tracked content".getBytes(StandardCharsets.UTF_8);
        ByteArrayInputStream source = new ByteArrayInputStream(content);
        InputStream tracked =
                new InputStream() {
                    @Override
                    public int read() {
                        int next = source.read();
                        if (next >= 0) {
                            TRACKED_BYTES_READ.incrementAndGet();
                        }
                        return next;
                    }

                    @Override
                    public int read(byte @NotNull [] buffer, int off, int len) {
                        int count = source.read(buffer, off, len);
                        if (count > 0) {
                            TRACKED_BYTES_READ.addAndGet(count);
                        }
                        return count;
                    }

                    @Override
                    public void close() {
                        TRACKED_CLOSES.incrementAndGet();
                    }
                };
        response.writeDownload(
                DownloadFile.of("tracked.txt", "text/plain", content.length, tracked));
    }

    /** Writes a complete response and then fails, so the failure arrives after the response was written. */
    private static void writeThenThrow(@NotNull KekropWebResponse response) {
        response.status(200);
        response.writeJson(new Greeting("already written"));
        throw new IllegalStateException("thrown after the response was written");
    }

    /** The consumer's own {@code OPTIONS} handler, which a genuine CORS preflight must never reach. */
    private static void consumerOptions(@NotNull KekropWebResponse response) {
        OPTIONS_HANDLER_CALLS.incrementAndGet();
        response.status(200);
        response.writeJson(new Greeting("consumer-options"));
    }

    /**
     * {@link #inFlightProbe}'s own response body shape.
     *
     * @param inFlight the in-flight request gauge value read while handling
     */
    public record InFlightProbeResult(double inFlight) {}

    /**
     * The greeting handler's own response body shape.
     *
     * @param message the greeting text
     */
    public record Greeting(@NotNull String message) {}

    /**
     * The upload handler's own response body shape — a plain echo of what the parsed multipart body
     * carried, for the test client to assert on.
     *
     * @param title       the {@code title} field's value, or {@code null} if it was not sent
     * @param fileName    the {@code upload} file part's own file name, or {@code null} if none was sent
     * @param fileSize    the {@code upload} file part's size in bytes, or {@code -1} if none was sent
     * @param fileContent the {@code upload} file part's content, decoded as UTF-8, or {@code null} if
     *                    none was sent
     */
    public record UploadSummary(
            @Nullable String title,
            @Nullable String fileName,
            long fileSize,
            @Nullable String fileContent) {}

    /**
     * {@link #configProbe}'s own response body shape — echoes back the one config value this fixture
     * needs to prove the request-carried reach.
     *
     * @param maxUploadSizePerFileBytes the responding server's own {@code KekropWebConfig
     *                                  #maxUploadSizePerFileBytes()}
     */
    public record ConfigProbeResult(long maxUploadSizePerFileBytes) {}

    /**
     * {@link #clientAddressProbe}'s own response body shape.
     *
     * @param remoteAddress the responding server's own resolved {@code KekropWebRequest#remoteAddress()}
     * @param scheme        the responding server's own resolved {@code KekropWebRequest#scheme()}, or
     *                      {@code null} when it is not known
     */
    public record ClientAddressProbeResult(
            @NotNull String remoteAddress, @Nullable String scheme) {}

    /**
     * {@link #echoBody}'s own response body shape — the number of bytes the server actually read off the
     * request body, for {@link BodySizeLimitEndToEndTest} to assert on.
     *
     * @param length the number of bytes read
     */
    public record EchoBodyResult(int length) {}

    /**
     * A type Jackson cannot serialize: its one getter throws, which Jackson wraps into a {@code
     * JsonMappingException} (a {@link com.fasterxml.jackson.core.JsonProcessingException}) while writing
     * the field — {@code KekropJson#writeValueAsBytes} then throws {@code KekropJsonWriteException}.
     */
    public static final class Unserializable {
        public @NotNull String getValue() {
            throw new IllegalStateException("Unserializable.getValue() always throws, on purpose.");
        }
    }
}
