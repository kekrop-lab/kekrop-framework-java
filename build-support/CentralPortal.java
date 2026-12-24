// Maven Central Portal helper of the central-publish and central-rehearsal CI jobs (Task #1056). A JDK single-file
// source program, NOT a compiled module; it carries no business logic and has no dependency beyond the JDK.
//
//     java build-support/CentralPortal.java published <groupId> <artifactId> <version>
//     java build-support/CentralPortal.java status <deploymentId>
//     java build-support/CentralPortal.java drop <deploymentId>
//     java build-support/CentralPortal.java publish <deploymentId> <version>
//     java build-support/CentralPortal.java --self-test
//
// Options (before or after the command): --portal-url <url> (default https://central.sonatype.com),
// --repo-url <url> (default https://repo1.maven.org/maven2), --wait-seconds <n> (drop: how long to wait for a
// deployment that is still PENDING or VALIDATING, default 600), --poll-seconds <n> (default 5).
// The portal token comes from the environment variables CENTRAL_TOKEN_USERNAME and CENTRAL_TOKEN_PASSWORD, never
// from an argument, and is never printed.
//
//   published  Is the version already on Maven Central? Decided from what is really published, never from a failed
//              upload: the component's POM on the repository (repo1.maven.org) and the portal's own published
//              endpoint. Exit 0 = published (either source says so), 20 = not published (both say so), 1 = the
//              answer is unknown (a source is unreachable or answers something unexpected and the other one did not
//              say "published"): an unknown answer is never treated as "not published" nor as "published".
//   status     Prints the portal's state of one deployment (PENDING, VALIDATING, VALIDATED, PUBLISHING, PUBLISHED,
//              FAILED). Exit 1 when it cannot be read.
//   drop       Removes a deployment from the portal. The portal accepts a drop only in the states VALIDATED and
//              FAILED, so a PENDING or VALIDATING deployment is awaited (bounded by --wait-seconds) and dropped when
//              it settles. Exit 1, with the deployment id in the message, when the deployment cannot be dropped:
//              the drop is refused, the state does not settle in time, the portal is unreachable, or the deployment
//              is PUBLISHING/PUBLISHED (which no drop can undo).
//
//   publish    Publishes a VALIDATED, user-managed deployment (POST on the deployment; it then moves to PUBLISHING and
//              PUBLISHED, and a published version can never be taken back). Refuses, without any request, unless
//              <version> has the release shape X.Y.Z, so a rehearsal version (0.0.0-rehearsal.N) can never reach it. Also
//              refuses when the deployment is not VALIDATED. Exit 1, naming the deployment id, on any refusal; the
//              deployment then stays VALIDATED and a person can press Publish in the portal.
//
// Exit 2 is a usage error, a missing token variable or, in CI (GITLAB_CI set), an address other than the production ones.

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CentralPortal {

    static final int EXIT_OK = 0;
    static final int EXIT_FAIL = 1;
    static final int EXIT_USAGE = 2;
    static final int EXIT_NOT_PUBLISHED = 20;

    private static final String DEFAULT_PORTAL = "https://central.sonatype.com";
    private static final String DEFAULT_REPO = "https://repo1.maven.org/maven2";
    private static final Pattern STATE = Pattern.compile("\"deploymentState\"\\s*:\\s*\"([A-Z_]+)\"");
    private static final Pattern PUBLISHED = Pattern.compile("\"published\"\\s*:\\s*(true|false)");

    private static PrintStream out = System.out;
    private static PrintStream err = System.err;

    /** The time every limit and pause goes by; the self-test swaps in one that it controls. */
    interface Clock {
        long millis();

        void sleep(long millis) throws InterruptedException;
    }

    private static final Clock SYSTEM_CLOCK = new Clock() {
        @Override
        public long millis() {
            return System.currentTimeMillis();
        }

        @Override
        public void sleep(long millis) throws InterruptedException {
            Thread.sleep(millis);
        }
    };

    private static Clock clock = SYSTEM_CLOCK;

    /** Where to talk to, how long to wait and the token. The token is held here only to build the header. */
    record Config(String portalUrl, String repoUrl, long waitMillis, long pollMillis, String user, String password) {
        String authHeader() {
            return "Bearer " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
        }
    }

    record Reply(int status, String body) {}

    /** An answer the program cannot use: carries the reason for the log. */
    static final class PortalException extends Exception {
        private static final long serialVersionUID = 1L;

        PortalException(String message) {
            super(message);
        }
    }

    public static void main(String[] args) {
        System.exit(run(args));
    }

    static int run(String[] args) {
        if (args.length == 1 && args[0].equals("--self-test")) {
            return selfTest();
        }
        String portal = DEFAULT_PORTAL;
        String repo = DEFAULT_REPO;
        long wait = 600;
        long poll = 5;
        List<String> positional = new ArrayList<>();
        try {
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--portal-url" -> portal = args[++i];
                    case "--repo-url" -> repo = args[++i];
                    case "--wait-seconds" -> wait = Long.parseLong(args[++i]);
                    case "--poll-seconds" -> poll = Long.parseLong(args[++i]);
                    default -> positional.add(args[i]);
                }
            }
        } catch (RuntimeException e) {
            return usage();
        }
        if (positional.isEmpty() || wait < 0 || poll < 1) {
            return usage();
        }
        String problem = addressProblem(System.getenv("GITLAB_CI") != null, trimSlash(portal), trimSlash(repo));
        if (problem != null) {
            err.println("[central-portal] " + problem);
            return EXIT_USAGE;
        }
        String command = positional.get(0);
        int expected = command.equals("published") ? 4 : command.equals("publish") ? 3 : 2;
        if (!List.of("published", "status", "drop", "publish").contains(command) || positional.size() != expected) {
            return usage();
        }
        String user = System.getenv("CENTRAL_TOKEN_USERNAME");
        String password = System.getenv("CENTRAL_TOKEN_PASSWORD");
        if (user == null || user.isEmpty() || password == null || password.isEmpty()) {
            err.println("[central-portal] CENTRAL_TOKEN_USERNAME and CENTRAL_TOKEN_PASSWORD must both be set.");
            return EXIT_USAGE;
        }
        Config config = new Config(trimSlash(portal), trimSlash(repo), wait * 1000, poll * 1000, user, password);
        return switch (command) {
            case "published" -> published(config, positional.get(1), positional.get(2), positional.get(3));
            case "status" -> status(config, positional.get(1));
            case "publish" -> publish(config, positional.get(1), positional.get(2));
            default -> drop(config, positional.get(1));
        };
    }

    private static int usage() {
        err.println("[central-portal] usage: CentralPortal published <groupId> <artifactId> <version> | status <id> | drop <id> | publish <id> <version>"
                + " [--portal-url u] [--repo-url u] [--wait-seconds n] [--poll-seconds n] | --self-test");
        return EXIT_USAGE;
    }

    /** In CI only the production addresses are allowed, so the token can not be sent elsewhere; null when the addresses are fine. */
    static String addressProblem(boolean ci, String portal, String repo) {
        if (ci && (!portal.equals(DEFAULT_PORTAL) || !repo.equals(DEFAULT_REPO))) {
            return "refused: in CI the portal address must be " + DEFAULT_PORTAL + " and the repository address " + DEFAULT_REPO
                    + " (the token is never sent anywhere else).";
        }
        return null;
    }

    private static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    // ---------------------------------------------------------------- published

    static int published(Config config, String groupId, String artifactId, String version) {
        String coordinates = groupId + ":" + artifactId + ":" + version;
        Boolean onRepository = null;
        String repositoryProblem = null;
        try {
            onRepository = onRepository(config, groupId, artifactId, version);
        } catch (IOException | PortalException e) {
            repositoryProblem = describe(e);
        }
        Boolean onPortal = null;
        String portalProblem = null;
        try {
            onPortal = onPortal(config, groupId, artifactId, version);
        } catch (IOException | PortalException e) {
            portalProblem = describe(e);
        }
        if (Boolean.TRUE.equals(onRepository) || Boolean.TRUE.equals(onPortal)) {
            out.println("[central-portal] " + coordinates + " is already published (repository: " + answer(onRepository, repositoryProblem)
                    + ", portal: " + answer(onPortal, portalProblem) + ").");
            return EXIT_OK;
        }
        if (onRepository == null || onPortal == null) {
            err.println("[central-portal] cannot tell whether " + coordinates + " is published, so nothing is assumed"
                    + " (repository: " + answer(onRepository, repositoryProblem) + ", portal: " + answer(onPortal, portalProblem) + ").");
            return EXIT_FAIL;
        }
        out.println("[central-portal] " + coordinates + " is not published (repository: false, portal: false).");
        return EXIT_NOT_PUBLISHED;
    }

    private static String answer(Boolean value, String problem) {
        return value != null ? value.toString() : "UNKNOWN - " + problem;
    }

    private static boolean onRepository(Config config, String groupId, String artifactId, String version)
            throws IOException, PortalException {
        String url = config.repoUrl() + "/" + groupId.replace('.', '/') + "/" + artifactId + "/" + version + "/" + artifactId + "-" + version + ".pom";
        Reply reply = send(client(HttpClient.Redirect.NORMAL), "HEAD", url, null);
        if (reply.status() == 200) {
            return true;
        }
        if (reply.status() == 404) {
            return false;
        }
        throw new PortalException("GET " + url + " answered HTTP " + reply.status());
    }

    private static boolean onPortal(Config config, String groupId, String artifactId, String version)
            throws IOException, PortalException {
        String url = config.portalUrl() + "/api/v1/publisher/published?namespace=" + enc(groupId) + "&name=" + enc(artifactId) + "&version=" + enc(version);
        Reply reply = send(client(HttpClient.Redirect.NEVER), "GET", url, config.authHeader());
        if (reply.status() != 200) {
            throw new PortalException("the portal's published endpoint answered HTTP " + reply.status() + " " + shorten(reply.body()));
        }
        Matcher m = PUBLISHED.matcher(reply.body());
        if (!m.find()) {
            throw new PortalException("the portal's published endpoint answered no \"published\" field: " + shorten(reply.body()));
        }
        return Boolean.parseBoolean(m.group(1));
    }

    // ---------------------------------------------------------------- status and drop

    static int status(Config config, String id) {
        try {
            out.println(state(config, id));
            return EXIT_OK;
        } catch (IOException | PortalException e) {
            err.println("[central-portal] cannot read the state of deployment " + id + ": " + describe(e));
            return EXIT_FAIL;
        }
    }

    static String state(Config config, String id) throws IOException, PortalException {
        String url = config.portalUrl() + "/api/v1/publisher/status?id=" + enc(id);
        Reply reply = send(client(HttpClient.Redirect.NEVER), "POST", url, config.authHeader());
        if (reply.status() != 200) {
            throw new PortalException("the portal's status endpoint answered HTTP " + reply.status() + " " + shorten(reply.body()));
        }
        Matcher m = STATE.matcher(reply.body());
        if (!m.find()) {
            throw new PortalException("the portal's status endpoint answered no deploymentState: " + shorten(reply.body()));
        }
        return m.group(1);
    }

    static int drop(Config config, String id) {
        long deadline = clock.millis() + config.waitMillis();
        String last = "state unknown";
        while (true) {
            String state = null;
            try {
                state = state(config, id);
                last = "state " + state;
            } catch (IOException | PortalException e) {
                last = describe(e);
            }
            if (state != null) {
                switch (state) {
                    case "VALIDATED", "FAILED" -> {
                        return delete(config, id, state);
                    }
                    case "PENDING", "VALIDATING" -> out.println("[central-portal] deployment " + id + " is " + state + ", waiting for it to settle before the drop.");
                    case "PUBLISHING", "PUBLISHED" -> {
                        return dropFailed(config, id, "it is " + state + " and no drop can undo that");
                    }
                    default -> {
                        return dropFailed(config, id, "the portal reports the unknown state " + state);
                    }
                }
            } else {
                out.println("[central-portal] cannot read the state of deployment " + id + " yet: " + last);
            }
            long left = deadline - clock.millis();
            if (left <= 0) {
                return dropFailed(config, id, "it cannot be dropped within " + config.waitMillis() / 1000 + " s (" + last + ")");
            }
            try {
                clock.sleep(Math.min(config.pollMillis(), left));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return dropFailed(config, id, "interrupted while waiting (" + last + ")");
            }
        }
    }

    private static int delete(Config config, String id, String state) {
        String url = config.portalUrl() + "/api/v1/publisher/deployment/" + enc(id);
        try {
            Reply reply = send(client(HttpClient.Redirect.NEVER), "DELETE", url, config.authHeader());
            if (reply.status() / 100 == 2) {
                out.println("[central-portal] deployment " + id + " (" + state + ") dropped.");
                return EXIT_OK;
            }
            return dropFailed(config, id, "the portal refused the drop with HTTP " + reply.status() + " " + shorten(reply.body()));
        } catch (IOException | PortalException e) {
            return dropFailed(config, id, "the drop request failed: " + describe(e));
        }
    }

    static int publish(Config config, String id, String version) {
        if (!version.matches("[0-9]+\\.[0-9]+\\.[0-9]+")) {
            err.println("[central-portal] PUBLISH REFUSED - version " + version + " is not a release version X.Y.Z (a rehearsal version never"
                    + " publishes); deployment " + id + " was not touched.");
            return EXIT_FAIL;
        }
        String state;
        try {
            state = state(config, id);
        } catch (IOException | PortalException e) {
            return publishFailed(config, id, "its state cannot be read: " + describe(e));
        }
        if (!state.equals("VALIDATED")) {
            return publishFailed(config, id, "it is " + state + ", not VALIDATED");
        }
        String url = config.portalUrl() + "/api/v1/publisher/deployment/" + enc(id);
        try {
            Reply reply = send(client(HttpClient.Redirect.NEVER), "POST", url, config.authHeader());
            if (reply.status() / 100 != 2) {
                return publishFailed(config, id, "the portal refused the publish with HTTP " + reply.status() + " " + shorten(reply.body()));
            }
        } catch (IOException | PortalException e) {
            return publishFailed(config, id, "the publish request failed, so its outcome is unknown: " + describe(e));
        }
        String after;
        try {
            after = state(config, id);
        } catch (IOException | PortalException e) {
            after = "state unreadable (" + describe(e) + ")";
        }
        out.println("[central-portal] publish of deployment " + id + " (version " + version + ") accepted by the portal; its state is now " + after + ".");
        return EXIT_OK;
    }

    private static int publishFailed(Config config, String id, String reason) {
        err.println("[central-portal] PUBLISH FAILED - deployment " + id + " was not published: " + reason + ". Check it at "
                + config.portalUrl() + "/publishing/deployments; a person can press Publish there.");
        return EXIT_FAIL;
    }

    private static int dropFailed(Config config, String id, String reason) {
        err.println("[central-portal] DROP FAILED - deployment " + id + " is still in the portal: " + reason + ". A person must drop"
                + " deployment " + id + " at " + config.portalUrl() + "/publishing/deployments.");
        return EXIT_FAIL;
    }

    // ---------------------------------------------------------------- http

    private static HttpClient client(HttpClient.Redirect redirect) {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(redirect).build();
    }

    private static Reply send(HttpClient client, String method, String url, String authorization) throws IOException, PortalException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        try {
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body() == null ? "" : response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PortalException("interrupted");
        }
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String shorten(String body) {
        String flat = body.replaceAll("\\s+", " ").trim();
        return flat.length() > 300 ? flat.substring(0, 300) + "..." : flat;
    }

    private static String describe(Exception e) {
        return e instanceof PortalException ? e.getMessage() : e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
    }

    // ---------------------------------------------------------------- self-test

    /** One request the fake server saw. */
    record Seen(String method, String path, String authorization) {}

    /**
     * A throwaway portal and repository on a loopback port. Each path answers from a script: the status endpoint
     * pops one scripted answer per call (the last one repeats), every other endpoint has one fixed answer.
     */
    private static final class Fake implements AutoCloseable {
        final HttpServer server;
        final List<Seen> seen = new CopyOnWriteArrayList<>();
        final ConcurrentLinkedDeque<String> statusAnswers = new ConcurrentLinkedDeque<>();
        volatile int deleteStatus = 204;
        volatile int publishPostStatus = 204;
        volatile int publishedStatus = 200;
        volatile String publishedBody = "{\"published\":false}";
        volatile int repoStatus = 404;
        volatile boolean hangUp;

        Fake() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", this::handle);
            server.start();
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        private void handle(HttpExchange exchange) throws IOException {
            if (hangUp) {
                exchange.close();
                return;
            }
            String path = exchange.getRequestURI().getPath();
            seen.add(new Seen(exchange.getRequestMethod(), path, exchange.getRequestHeaders().getFirst("Authorization")));
            int status;
            String body = "";
            if (path.equals("/api/v1/publisher/status")) {
                String answer = statusAnswers.size() > 1 ? statusAnswers.pollFirst() : statusAnswers.peekFirst();
                status = answer != null && answer.startsWith("HTTP ") ? Integer.parseInt(answer.substring(5)) : 200;
                body = answer == null || answer.startsWith("HTTP ") ? "{\"error\":\"nope\"}" : "{\"deploymentId\":\"d1\",\"deploymentState\":\"" + answer + "\",\"errors\":{}}";
            } else if (path.startsWith("/api/v1/publisher/deployment/")) {
                status = exchange.getRequestMethod().equals("POST") ? publishPostStatus : deleteStatus;
                body = status == 204 ? "" : "{\"error\":\"refused\"}";
            } else if (path.equals("/api/v1/publisher/published")) {
                status = publishedStatus;
                body = publishedBody;
            } else if (path.endsWith(".pom")) {
                status = repoStatus;
            } else {
                status = 500;
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, status == 204 || exchange.getRequestMethod().equals("HEAD") ? -1 : bytes.length);
            if (status != 204 && !exchange.getRequestMethod().equals("HEAD")) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        }

        long count(String method, String pathPrefix) {
            return seen.stream().filter(s -> s.method().equals(method) && s.path().startsWith(pathPrefix)).count();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    /**
     * A clock that only a pause moves, so a verdict of the self-test does not depend on how fast the machine or the fake
     * server is. A pause of zero or less, or a minute of pauses in all (far more than every scenario together needs),
     * means that a time limit was not honoured: the test then fails instead of hanging.
     */
    private static final class VirtualClock implements Clock {
        private final AtomicLong now = new AtomicLong();

        @Override
        public long millis() {
            return now.get();
        }

        @Override
        public void sleep(long millis) {
            if (millis <= 0 || now.addAndGet(millis) > 60_000) {
                throw new IllegalStateException("a time limit of the program was not honoured");
            }
        }
    }

    private static int failures;

    private static void check(String name, boolean ok) {
        if (!ok) {
            failures++;
            System.err.println("[central-portal] SELF-TEST FAILED: " + name);
        }
    }

    private static int selfTest() {
        PrintStream realOut = out;
        PrintStream realErr = err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        ByteArrayOutputStream everything = new ByteArrayOutputStream();
        PrintStream sink = new PrintStream(new java.io.OutputStream() {
            @Override
            public void write(int b) {
                captured.write(b);
                everything.write(b);
            }
        }, true, StandardCharsets.UTF_8);
        failures = 0;
        try (Fake fake = new Fake()) {
            out = sink;
            err = sink;
            clock = new VirtualClock();
            Config config = new Config(fake.url(), fake.url(), 600, 20, "user-x", "secret-y");
            String header = config.authHeader();

            // drop: VALIDATED, FAILED (a rejected deployment), and a state that settles after a while
            for (String state : List.of("VALIDATED", "FAILED")) {
                fake.seen.clear();
                fake.deleteStatus = 204;
                fake.statusAnswers.clear();
                fake.statusAnswers.add(state);
                check("drop " + state + " exits 0", drop(config, "d1") == EXIT_OK);
                check("drop " + state + " sends one DELETE", fake.count("DELETE", "/api/v1/publisher/deployment/d1") == 1);
            }
            fake.seen.clear();
            fake.statusAnswers.clear();
            fake.statusAnswers.addAll(List.of("PENDING", "VALIDATING", "VALIDATING", "VALIDATED"));
            check("drop of a settling deployment exits 0", drop(config, "d1") == EXIT_OK);
            check("drop of a settling deployment polls until it settles", fake.count("POST", "/api/v1/publisher/status") == 4);
            check("drop of a settling deployment sends exactly one DELETE, after the last poll",
                    fake.count("DELETE", "/") == 1 && fake.seen.get(fake.seen.size() - 1).method().equals("DELETE"));
            check("every portal request carries the token header", fake.seen.stream().allMatch(s -> header.equals(s.authorization())));

            // drop: never settles in time -> red, no DELETE, the id is named
            fake.seen.clear();
            fake.statusAnswers.clear();
            fake.statusAnswers.add("VALIDATING");
            captured.reset();
            check("drop of a deployment that never settles exits 1", drop(config, "d-stuck") == EXIT_FAIL);
            check("no DELETE while it is still VALIDATING", fake.count("DELETE", "/") == 0);
            check("the failure names the deployment id", captured.toString(StandardCharsets.UTF_8).contains("deployment d-stuck"));

            // drop: the portal refuses the drop -> red naming the id
            fake.seen.clear();
            fake.statusAnswers.clear();
            fake.statusAnswers.add("VALIDATED");
            fake.deleteStatus = 400;
            captured.reset();
            check("drop refused by the portal exits 1", drop(config, "d-refused") == EXIT_FAIL);
            check("the refusal names the deployment id", captured.toString(StandardCharsets.UTF_8).contains("deployment d-refused"));
            fake.deleteStatus = 204;

            // drop: PUBLISHING / PUBLISHED can not be dropped, and no DELETE is tried
            for (String state : List.of("PUBLISHING", "PUBLISHED")) {
                fake.seen.clear();
                fake.statusAnswers.clear();
                fake.statusAnswers.add(state);
                check("drop of a " + state + " deployment exits 1", drop(config, "d-public") == EXIT_FAIL);
                check("no DELETE for a " + state + " deployment", fake.count("DELETE", "/") == 0);
            }

            // drop: the status answer is unusable, then the portal is unreachable
            fake.statusAnswers.clear();
            fake.statusAnswers.add("HTTP 500");
            check("drop with a failing status endpoint exits 1 after the wait", drop(config, "d-500") == EXIT_FAIL);
            Config dead = new Config(fake.url(), fake.url(), 300, 20, "user-x", "secret-y");
            fake.hangUp = true;
            check("drop with an unreachable portal exits 1", drop(dead, "d-dead") == EXIT_FAIL);
            fake.hangUp = false;

            // publish: accepted, refused, not validated, and a rehearsal version never reaches the portal
            fake.seen.clear();
            fake.statusAnswers.clear();
            fake.statusAnswers.add("VALIDATED");
            check("publish of a validated deployment exits 0", publish(config, "d1", "1.2.3") == EXIT_OK);
            check("publish sends exactly one POST on the deployment", fake.count("POST", "/api/v1/publisher/deployment/d1") == 1);
            check("publish sends no DELETE", fake.count("DELETE", "/") == 0);
            fake.seen.clear();
            fake.publishPostStatus = 400;
            captured.reset();
            check("publish refused by the portal exits 1", publish(config, "d-no", "1.2.3") == EXIT_FAIL);
            check("the publish refusal names the deployment id", captured.toString(StandardCharsets.UTF_8).contains("deployment d-no"));
            fake.publishPostStatus = 204;
            for (String state : List.of("PENDING", "VALIDATING", "FAILED", "PUBLISHED")) {
                fake.seen.clear();
                fake.statusAnswers.clear();
                fake.statusAnswers.add(state);
                check("publish of a " + state + " deployment exits 1", publish(config, "d-" + state, "1.2.3") == EXIT_FAIL);
                check("no publish POST for a " + state + " deployment", fake.count("POST", "/api/v1/publisher/deployment/") == 0);
            }
            fake.statusAnswers.clear();
            fake.statusAnswers.add("VALIDATED");
            for (String version : List.of("0.0.0-rehearsal.77", "1.2.3-SNAPSHOT", "v1.2.3", "1.2", "")) {
                fake.seen.clear();
                check("publish with version '" + version + "' exits 1", publish(config, "d1", version) == EXIT_FAIL);
                check("publish with version '" + version + "' sends no request at all", fake.seen.isEmpty());
            }
            fake.hangUp = true;
            check("publish with an unreachable portal exits 1", publish(dead, "d-dead", "1.2.3") == EXIT_FAIL);
            fake.hangUp = false;

            check("in CI the production addresses pass", addressProblem(true, DEFAULT_PORTAL, DEFAULT_REPO) == null);
            check("in CI another portal address is refused", addressProblem(true, "http://127.0.0.1:1", DEFAULT_REPO) != null);
            check("in CI another repository address is refused", addressProblem(true, DEFAULT_PORTAL, "https://example.org/maven2") != null);
            check("outside CI a local address passes", addressProblem(false, "http://127.0.0.1:1", "http://127.0.0.1:1") == null);

            // status
            fake.statusAnswers.clear();
            fake.statusAnswers.add("VALIDATED");
            captured.reset();
            check("status prints the state", status(config, "d1") == EXIT_OK && captured.toString(StandardCharsets.UTF_8).trim().equals("VALIDATED"));

            // published: not published, then each way of being published, then every way of not knowing
            check("not published (both say no) exits 20", published(config, "org.x", "a", "1.0.0") == EXIT_NOT_PUBLISHED);
            fake.repoStatus = 200;
            check("published on the repository exits 0", published(config, "org.x", "a", "1.0.0") == EXIT_OK);
            fake.repoStatus = 404;
            fake.publishedBody = "{\"published\":true}";
            check("published on the portal exits 0", published(config, "org.x", "a", "1.0.0") == EXIT_OK);
            fake.publishedBody = "{\"published\":false}";
            fake.repoStatus = 503;
            check("repository answering 503 and portal no -> unknown, exit 1", published(config, "org.x", "a", "1.0.0") == EXIT_FAIL);
            fake.repoStatus = 404;
            fake.publishedStatus = 401;
            check("portal answering 401 and repository no -> unknown, exit 1", published(config, "org.x", "a", "1.0.0") == EXIT_FAIL);
            fake.publishedStatus = 200;
            fake.publishedBody = "<html>not json</html>";
            check("portal answering garbage and repository no -> unknown, exit 1", published(config, "org.x", "a", "1.0.0") == EXIT_FAIL);
            fake.publishedBody = "{\"published\":true}";
            fake.repoStatus = 503;
            check("repository unknown but portal says published -> published, exit 0", published(config, "org.x", "a", "1.0.0") == EXIT_OK);
            fake.hangUp = true;
            check("everything unreachable -> unknown, exit 1", published(dead, "org.x", "a", "1.0.0") == EXIT_FAIL);
            fake.hangUp = false;
            fake.repoStatus = 404;
            fake.publishedBody = "{\"published\":false}";
            fake.seen.clear();
            published(config, "org.kekrop.framework", "kekrop-framework", "1.2.3");
            check("the repository is asked for the POM of the exact coordinates",
                    fake.count("HEAD", "/org/kekrop/framework/kekrop-framework/1.2.3/kekrop-framework-1.2.3.pom") == 1);
            check("the repository is asked without the token", fake.seen.stream().filter(s -> s.method().equals("HEAD")).allMatch(s -> s.authorization() == null));

            // the token never reaches the output
            String all = everything.toString(StandardCharsets.UTF_8);
            check("neither the token nor its header is ever printed", !all.contains("secret-y") && !all.contains(header) && !all.contains(header.substring(7)));
        } catch (IOException e) {
            failures++;
            System.err.println("[central-portal] SELF-TEST FAILED: " + e);
        } finally {
            out = realOut;
            err = realErr;
            clock = SYSTEM_CLOCK;
        }
        if (failures > 0) {
            System.err.println("[central-portal] self-test FAILED - " + failures + " check(s)");
            return EXIT_FAIL;
        }
        System.out.println("[central-portal] self-test OK - drop (validated, failed, settling, stuck, refused, public, unreadable), publish (accepted, refused, not validated, rehearsal version), status and the"
                + " published check (no, repository, portal, every unknown case) behave as specified.");
        return EXIT_OK;
    }
}
