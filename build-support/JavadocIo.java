// Loads the Javadoc of a released version to javadoc.io: the body of the CI job javadoc-io (Task #1090). A JDK
// single-file source program, NOT a compiled module; it carries no business logic and has no dependency beyond the JDK.
//
//     java build-support/JavadocIo.java publish <X.Y.Z>
//     java build-support/JavadocIo.java modules
//     java build-support/JavadocIo.java --self-test
//
// Options: --root <dir> (the reactor, default "."), --site-url <url> (default https://javadoc.io),
// --repo-url <url> (default https://repo1.maven.org/maven2), --central-wait-seconds <n> (default 2700),
// --central-poll-seconds <n> (default 60), --upload-wait-seconds <n> (default 1800), --poll-seconds <n> (the pause
// between two rounds over the unfinished modules, default 30), --interval-millis <n> (the pause between two requests
// to the site, default 1100; below 1000 is refused for the real site). It reads no secret and no token variable.
//
// The modules are derived from the reactor: every <module> of the root POM (recursively, profiles excluded, as the
// release build activates none) whose packaging is not pom and which does not set maven.deploy.skip to true.
//
// javadoc.io documents no API and no automatic pickup of new versions, so this drives the web forms of the page
// <site>/versions/<groupId>/<artifactId>, as observed on 2026-12-23: the page holds a hidden csrfToken and sets the
// session cookie, "POST .../sync" makes the version known, "POST .../upload" with versionId loads it, and the badge of
// the version row carries the state in its title (DISCOVERED, PENDING, UPLOADED, NO_JAVADOC). The requests are sent one
// at a time.
//
// First it waits, bounded, until the -javadoc.jar of every module is served by the repository; if one is still missing
// at the limit, the site gets no request at all. Then it works in rounds, one step per unfinished module: a module
// that is UPLOADED is left alone (so a repeated run sends no POST for it), an unknown version is synced once, a
// DISCOVERED one is uploaded once, any other state is awaited. The time limit is checked before every module, so the
// final list is printed also when the site is slow. A page without the expected form, a NO_JAVADOC or a refused POST
// fails that module at once; an unreachable site, a 5xx or a 429 fails it after three attempts in a row. The other
// modules go on either way.
//
// Exit 0 = every module is UPLOADED, 1 = at least one is not (each one is named with its last state), 20 = the version
// is not on the repository (nothing was sent to the site), 2 = usage error.

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.CookieManager;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

public final class JavadocIo {

    static final int EXIT_OK = 0;
    static final int EXIT_FAIL = 1;
    static final int EXIT_USAGE = 2;
    static final int EXIT_NOT_PUBLISHED = 20;

    private static final String DEFAULT_SITE = "https://javadoc.io";
    private static final String DEFAULT_REPO = "https://repo1.maven.org/maven2";
    private static final String USER_AGENT = "release-javadoc-loader";
    private static final int ATTEMPTS = 3;
    private static final Pattern TOKEN = Pattern.compile("name=\"csrfToken\"\\s+value=\"([^\"]+)\"");
    private static final Pattern ROW = Pattern.compile("<tr[\\s>].*?</tr>", Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL);
    private static final Pattern BADGE = Pattern.compile("<span\\s[^>]*class=\"badge[^>]*>");
    private static final Pattern TITLE = Pattern.compile("title=\"([A-Z_]+)\"");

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

    record Config(String siteUrl, String repoUrl, long centralWaitMillis, long centralPollMillis, long uploadWaitMillis,
            long pollMillis, long intervalMillis) {}

    record Coordinates(String groupId, String artifactId) {}

    record Reply(int status, String body) {}

    /** A failure worth another attempt: the site is unreachable, overloaded or broken for the moment. */
    static final class Transient extends Exception {
        private static final long serialVersionUID = 1L;

        Transient(String message) {
            super(message);
        }
    }

    /** A failure another attempt cannot repair. */
    static final class Permanent extends Exception {
        private static final long serialVersionUID = 1L;

        Permanent(String message) {
            super(message);
        }
    }

    /** What is known about one module while it is processed. */
    private static final class Module {
        final Coordinates coordinates;
        String state = "not checked";
        boolean syncSent;
        boolean uploadSent;
        int failedAttempts;
        boolean done;
        boolean failed;

        Module(Coordinates coordinates) {
            this.coordinates = coordinates;
        }
    }

    public static void main(String[] args) {
        System.exit(run(args));
    }

    static int run(String[] args) {
        if (args.length == 1 && args[0].equals("--self-test")) {
            return selfTest();
        }
        String root = ".";
        String site = DEFAULT_SITE;
        String repo = DEFAULT_REPO;
        long centralWait = 2700;
        long centralPoll = 60;
        long uploadWait = 1800;
        long poll = 30;
        long interval = 1100;
        List<String> positional = new ArrayList<>();
        try {
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--root" -> root = args[++i];
                    case "--site-url" -> site = args[++i];
                    case "--repo-url" -> repo = args[++i];
                    case "--central-wait-seconds" -> centralWait = Long.parseLong(args[++i]);
                    case "--central-poll-seconds" -> centralPoll = Long.parseLong(args[++i]);
                    case "--upload-wait-seconds" -> uploadWait = Long.parseLong(args[++i]);
                    case "--poll-seconds" -> poll = Long.parseLong(args[++i]);
                    case "--interval-millis" -> interval = Long.parseLong(args[++i]);
                    default -> positional.add(args[i]);
                }
            }
        } catch (RuntimeException e) {
            return usage();
        }
        boolean modules = positional.equals(List.of("modules"));
        boolean publish = positional.size() == 2 && positional.get(0).equals("publish")
                && positional.get(1).matches("[0-9]+\\.[0-9]+\\.[0-9]+");
        site = trimSlash(site);
        if (!modules && !publish || centralWait < 0 || uploadWait < 0 || centralPoll < 1 || poll < 1 || interval < 0
                || site.equals(DEFAULT_SITE) && interval < 1000) {
            return usage();
        }
        try {
            List<Coordinates> reactor = modules(Path.of(root));
            if (modules) {
                reactor.forEach(c -> out.println(c.groupId() + ":" + c.artifactId()));
                return EXIT_OK;
            }
            Config config = new Config(site, trimSlash(repo), centralWait * 1000, centralPoll * 1000, uploadWait * 1000,
                    poll * 1000, interval);
            return publish(config, reactor, positional.get(1));
        } catch (IOException e) {
            err.println("[javadoc-io] " + e.getMessage());
            return EXIT_FAIL;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            err.println("[javadoc-io] interrupted");
            return EXIT_FAIL;
        }
    }

    private static int usage() {
        err.println("[javadoc-io] usage: JavadocIo publish <X.Y.Z> | modules | --self-test [--root d] [--site-url u] [--repo-url u]"
                + " [--central-wait-seconds n] [--central-poll-seconds n] [--upload-wait-seconds n] [--poll-seconds n]"
                + " [--interval-millis n, at least 1000 for the real site]");
        return EXIT_USAGE;
    }

    private static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    // ---------------------------------------------------------------- the reactor

    static List<Coordinates> modules(Path root) throws IOException {
        List<Coordinates> result = new ArrayList<>();
        collect(root, null, false, result);
        if (result.isEmpty()) {
            throw new IOException("no published module found under " + root.toAbsolutePath());
        }
        return result;
    }

    private static void collect(Path directory, String inheritedGroup, boolean inheritedSkip, List<Coordinates> result)
            throws IOException {
        Element project = parse(directory.resolve("pom.xml"));
        String group = text(project, "groupId");
        if (group == null) {
            group = text(child(project, "parent"), "groupId");
        }
        if (group == null) {
            group = inheritedGroup;
        }
        String skipValue = text(child(project, "properties"), "maven.deploy.skip");
        boolean skip = skipValue == null ? inheritedSkip : Boolean.parseBoolean(skipValue);
        String packaging = text(project, "packaging");
        // The root itself is an aggregator (packaging pom), so only its modules can end up in the list.
        if (!skip && !"pom".equals(packaging)) {
            String artifact = text(project, "artifactId");
            if (group == null || artifact == null) {
                throw new IOException("no groupId or artifactId in " + directory.resolve("pom.xml"));
            }
            result.add(new Coordinates(group, artifact));
        }
        Element modules = child(project, "modules");
        if (modules != null) {
            for (Node node = modules.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element module && module.getTagName().equals("module")) {
                    collect(directory.resolve(module.getTextContent().trim()), group, skip, result);
                }
            }
        }
    }

    private static Element parse(Path pom) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            return factory.newDocumentBuilder().parse(pom.toFile()).getDocumentElement();
        } catch (IOException e) {
            throw new IOException("cannot read " + pom + ": " + e.getMessage(), e);
        } catch (Exception e) {
            throw new IOException("cannot parse " + pom + ": " + e.getMessage(), e);
        }
    }

    private static Element child(Element parent, String name) {
        if (parent == null) {
            return null;
        }
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && element.getTagName().equals(name)) {
                return element;
            }
        }
        return null;
    }

    private static String text(Element parent, String name) {
        Element element = child(parent, name);
        return element == null ? null : element.getTextContent().trim();
    }

    // ---------------------------------------------------------------- publish

    static int publish(Config config, List<Coordinates> reactor, String version) throws InterruptedException {
        out.println("[javadoc-io] version " + version + ", " + reactor.size() + " published modules.");
        Map<Coordinates, String> missing = awaitRepository(config, reactor, version);
        if (!missing.isEmpty()) {
            err.println("[javadoc-io] version " + version + " is not on Maven Central after " + config.centralWaitMillis() / 1000
                    + " s, so nothing was sent to " + config.siteUrl() + ". Not UPLOADED (" + reactor.size() + " modules):");
            for (Coordinates c : reactor) {
                err.println("[javadoc-io]   " + c.artifactId() + ": " + missing.getOrDefault(c, "not attempted, its Javadoc jar is served"));
            }
            err.println("[javadoc-io] When the version is published, start the job again.");
            return EXIT_NOT_PUBLISHED;
        }
        out.println("[javadoc-io] every Javadoc jar of " + version + " is on the repository.");

        Site site = new Site(config);
        List<Module> modules = reactor.stream().map(Module::new).toList();
        long deadline = clock.millis() + config.uploadWaitMillis();
        while (true) {
            for (Module module : modules) {
                if (!module.done && !module.failed && clock.millis() < deadline) {
                    step(site, module, version);
                }
            }
            long open = modules.stream().filter(m -> !m.done && !m.failed).count();
            long left = deadline - clock.millis();
            if (open == 0 || left <= 0) {
                break;
            }
            out.println("[javadoc-io] waiting for " + open + " module(s).");
            clock.sleep(Math.min(config.pollMillis(), left));
        }

        List<Module> bad = modules.stream().filter(m -> !m.done).toList();
        out.println("[javadoc-io] " + (modules.size() - bad.size()) + " of " + modules.size() + " modules are UPLOADED; "
                + site.posts + " POST request(s) sent.");
        if (bad.isEmpty()) {
            return EXIT_OK;
        }
        err.println("[javadoc-io] not UPLOADED (" + bad.size() + " modules):");
        for (Module m : bad) {
            err.println("[javadoc-io]   " + m.coordinates.artifactId() + ": " + m.state
                    + (m.failed ? "" : " (still so after " + config.uploadWaitMillis() / 1000 + " s)"));
        }
        return EXIT_FAIL;
    }

    /** Waits for the Javadoc jars; returns the modules whose jar is still not served, with the last answer. */
    private static Map<Coordinates, String> awaitRepository(Config config, List<Coordinates> reactor, String version)
            throws InterruptedException {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        long deadline = clock.millis() + config.centralWaitMillis();
        Map<Coordinates, String> missing = new LinkedHashMap<>();
        reactor.forEach(c -> missing.put(c, "not checked"));
        while (true) {
            for (Coordinates c : List.copyOf(missing.keySet())) {
                String url = config.repoUrl() + "/" + c.groupId().replace('.', '/') + "/" + c.artifactId() + "/" + version
                        + "/" + c.artifactId() + "-" + version + "-javadoc.jar";
                try {
                    Reply reply = send(client, request(url).method("HEAD", HttpRequest.BodyPublishers.noBody()));
                    if (reply.status() == 200) {
                        missing.remove(c);
                    } else {
                        missing.put(c, "Javadoc jar answers HTTP " + reply.status() + " on the repository");
                    }
                } catch (Transient e) {
                    missing.put(c, "repository " + e.getMessage());
                }
            }
            long left = deadline - clock.millis();
            if (missing.isEmpty() || left <= 0) {
                return missing;
            }
            out.println("[javadoc-io] " + missing.size() + " Javadoc jar(s) not on the repository yet, waiting.");
            clock.sleep(Math.min(config.centralPollMillis(), left));
        }
    }

    /** One step of one module: read its page and, where the state asks for it, send one form. */
    private static void step(Site site, Module module, String version) throws InterruptedException {
        String name = module.coordinates.artifactId();
        String base = site.config.siteUrl() + "/versions/" + module.coordinates.groupId() + "/" + name;
        try {
            Page page = site.read(base, version);
            if (page.state() == null && !module.syncSent) {
                out.println("[javadoc-io] " + name + ": version not listed, sync.");
                site.post(base + "/sync", "csrfToken=" + enc(page.token()));
                module.syncSent = true;
                page = site.read(base, version);
            }
            module.state = page.state() == null ? "version not listed after a sync" : page.state();
            if ("DISCOVERED".equals(page.state()) && !module.uploadSent) {
                out.println("[javadoc-io] " + name + ": DISCOVERED, upload.");
                site.post(base + "/upload", "csrfToken=" + enc(page.token()) + "&versionId=" + enc(version));
                module.uploadSent = true;
                page = site.read(base, version);
                module.state = page.state() == null ? "version not listed after the upload request" : page.state();
            }
            module.failedAttempts = 0;
            if ("UPLOADED".equals(module.state)) {
                module.done = true;
                out.println("[javadoc-io] " + name + ": UPLOADED.");
            } else if ("NO_JAVADOC".equals(module.state)) {
                module.failed = true;
                err.println("[javadoc-io] " + name + ": NO_JAVADOC although the repository serves its Javadoc jar.");
            }
        } catch (Transient e) {
            module.failedAttempts++;
            module.state = "last attempt failed: " + e.getMessage();
            module.failed = module.failedAttempts >= ATTEMPTS;
            err.println("[javadoc-io] " + name + ": attempt " + module.failedAttempts + " of " + ATTEMPTS + " failed: " + e.getMessage());
        } catch (Permanent e) {
            module.failed = true;
            module.state = e.getMessage();
            err.println("[javadoc-io] " + name + ": " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- the site

    /** The token of one read of the version page and the state of the version, null when it has no row. */
    record Page(String token, String state) {}

    /** The only way to the site: one request at a time, spaced, with the session cookie. */
    private static final class Site {
        final Config config;
        final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .cookieHandler(new CookieManager()).followRedirects(HttpClient.Redirect.NEVER).build();
        int posts;
        private long lastAnswered;
        private boolean used;

        Site(Config config) {
            this.config = config;
        }

        private Reply exchange(HttpRequest.Builder request) throws Transient, InterruptedException {
            if (used) {
                long pause = lastAnswered + config.intervalMillis() - clock.millis();
                if (pause > 0) {
                    clock.sleep(pause);
                }
            }
            used = true;
            try {
                return send(client, request);
            } finally {
                lastAnswered = clock.millis();
            }
        }

        Page read(String url, String version) throws Transient, Permanent, InterruptedException {
            Reply reply = exchange(request(url).GET());
            require(reply, 200, "GET " + url);
            Matcher token = TOKEN.matcher(reply.body());
            if (!token.find()) {
                throw new Permanent("no csrfToken on the page " + url + " (the layout changed?)");
            }
            Matcher rows = ROW.matcher(reply.body());
            while (rows.find()) {
                String row = rows.group();
                if (CELL.matcher(row).results().noneMatch(c -> c.group(1).replaceAll("<[^>]*>", "").trim().equals(version))) {
                    continue;
                }
                Matcher badge = BADGE.matcher(row);
                Matcher title = badge.find() ? TITLE.matcher(badge.group()) : null;
                if (title == null || !title.find()) {
                    throw new Permanent("no status badge in the row of " + version + " on " + url + " (the layout changed?)");
                }
                return new Page(token.group(1), title.group(1));
            }
            return new Page(token.group(1), null);
        }

        void post(String url, String form) throws Transient, Permanent, InterruptedException {
            posts++;
            Reply reply = exchange(request(url).header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form)));
            require(reply, 303, "POST " + url);
        }

        private static void require(Reply reply, int status, String what) throws Transient, Permanent {
            if (reply.status() == status) {
                return;
            }
            String message = what + " answered HTTP " + reply.status();
            if (reply.status() >= 500 || reply.status() == 429) {
                throw new Transient(message);
            }
            throw new Permanent(message);
        }
    }

    private static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).header("User-Agent", USER_AGENT);
    }

    private static Reply send(HttpClient client, HttpRequest.Builder request) throws Transient, InterruptedException {
        try {
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body() == null ? "" : response.body());
        } catch (IOException e) {
            throw new Transient("unreachable: " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage()));
        }
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    // ---------------------------------------------------------------- self-test

    private static final String VERSION = "1.2.3";

    /** One request the fake server saw. */
    private record Seen(String method, String path, long at) {}

    /** A throwaway repository and site on a loopback port; each artifact answers from its own settings. */
    private static final class Fake implements AutoCloseable {
        final HttpServer server;
        final List<Seen> seen = new CopyOnWriteArrayList<>();
        /** artifact -> state of the version on the site; absent = not listed. */
        final Map<String, String> states = new HashMap<>();
        /** artifact -> how the site misbehaves: 503, 404, hang, no-token, no-badge, post-403, stuck, slow, sync-blind, no-javadoc. */
        final Map<String, String> faults = new HashMap<>();
        final Map<String, Integer> pendingReads = new HashMap<>();
        /** artifact -> statuses for its next requests to the site, one each; 0 lets that request through. */
        final Map<String, Deque<Integer>> injected = new HashMap<>();
        volatile long delayMillis;
        volatile int jarAbsentAnswers;

        Fake() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", this::handle);
            server.start();
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        void reset() {
            seen.clear();
            states.clear();
            faults.clear();
            pendingReads.clear();
            injected.clear();
            delayMillis = 0;
            jarAbsentAnswers = 0;
        }

        private synchronized void handle(HttpExchange exchange) throws IOException {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            seen.add(new Seen(method, path, clock.millis()));
            if (method.equals("HEAD")) {
                int status = 200;
                if (jarAbsentAnswers > 0 && path.contains("/beta/")) {
                    jarAbsentAnswers--;
                    status = 404;
                }
                exchange.sendResponseHeaders(status, -1);
                exchange.close();
                return;
            }
            String[] parts = path.split("/");
            String artifact = parts.length > 3 ? parts[3] : "";
            String fault = faults.getOrDefault(artifact, "");
            if (fault.equals("hang")) {
                exchange.close();
                return;
            }
            if (fault.equals("503") || fault.equals("404")) {
                answer(exchange, Integer.parseInt(fault), "down");
                return;
            }
            // a slow answer: the time the program sees passes, nothing is waited for
            if (delayMillis > 0) {
                try {
                    clock.sleep(delayMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            Deque<Integer> statuses = injected.get(artifact);
            Integer status = statuses == null ? null : statuses.poll();
            if (status != null && status != 0) {
                answer(exchange, status, "for a moment");
                return;
            }
            String token = "token-" + artifact;
            if (method.equals("POST")) {
                String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String cookie = exchange.getRequestHeaders().getFirst("Cookie");
                if (fault.equals("post-403") || !form.contains("csrfToken=" + token) || cookie == null || !cookie.contains("SESSION=" + artifact)) {
                    answer(exchange, 403, "refused");
                    return;
                }
                if (path.endsWith("/sync")) {
                    if (!fault.equals("sync-blind")) {
                        states.putIfAbsent(artifact, "DISCOVERED");
                    }
                } else if (form.contains("versionId=" + VERSION)) {
                    states.put(artifact, fault.equals("no-javadoc") ? "NO_JAVADOC" : "PENDING");
                    pendingReads.put(artifact, fault.equals("slow") ? 3 : 1);
                }
                exchange.getResponseHeaders().add("Location", "/versions/g/" + artifact);
                exchange.sendResponseHeaders(303, -1);
                exchange.close();
                return;
            }
            if ("PENDING".equals(states.get(artifact)) && !fault.equals("stuck")
                    && pendingReads.merge(artifact, -1, Integer::sum) < 0) {
                states.put(artifact, "UPLOADED");
            }
            exchange.getResponseHeaders().add("Set-Cookie", "SESSION=" + artifact + "; Path=/; HttpOnly");
            String state = states.get(artifact);
            String badge = fault.equals("no-badge") ? "<b>?</b>" : "<span class=\"badge badge-success\" title=\"" + state + "\">x</span>";
            String body = (fault.equals("no-token") ? "<html>new design" : "<form><input type=\"hidden\" name=\"csrfToken\" value=\"" + token + "\"/></form>")
                    + "<table><tr><th>Version</th></tr><tr><td></td><td>0.0.1</td><td><span class=\"badge\" title=\"UPLOADED\">x</span></td></tr>"
                    + (state == null ? "" : "<tr>\n<td></td>\n<td>" + VERSION + "</td>\n<td>\n" + badge + "\n</td>\n</tr>")
                    + "</table>";
            answer(exchange, 200, body);
        }

        private static void answer(HttpExchange exchange, int status, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        }

        long count(String method, String pathPart) {
            return seen.stream().filter(s -> s.method().equals(method) && s.path().contains(pathPart)).count();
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
            System.err.println("[javadoc-io] SELF-TEST FAILED: " + name);
        }
    }

    private static int selfTest() {
        PrintStream realOut = out;
        PrintStream realErr = err;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        PrintStream sink = new PrintStream(captured, true, StandardCharsets.UTF_8);
        failures = 0;
        try (Fake fake = new Fake()) {
            out = sink;
            err = sink;
            clock = new VirtualClock();
            selfTestModules();
            selfTestPublish(fake, captured);
        } catch (IOException | InterruptedException e) {
            failures++;
            System.err.println("[javadoc-io] SELF-TEST FAILED: " + e);
        } finally {
            out = realOut;
            err = realErr;
            clock = SYSTEM_CLOCK;
        }
        if (failures > 0) {
            System.err.println("[javadoc-io] self-test FAILED - " + failures + " check(s)");
            return EXIT_FAIL;
        }
        System.out.println("[javadoc-io] self-test OK - module list, repository wait, sync and upload, repeat without a POST,"
                + " unreachable, 5xx, changed layout, stuck upload, refused POST and one failing module behave as specified.");
        return EXIT_OK;
    }

    private static void selfTestModules() throws IOException {
        Path tree = Files.createTempDirectory("javadoc-io");
        try {
            pom(tree, "<groupId>g</groupId><artifactId>root</artifactId><packaging>pom</packaging>"
                    + "<modules><module>a</module><module>skipped</module><module>group</module><module>plugin</module></modules>"
                    + "<profiles><profile><modules><module>optional</module></modules></profile></profiles>");
            String parent = "<parent><groupId>g</groupId><artifactId>root</artifactId></parent>";
            pom(tree.resolve("a"), parent + "<artifactId>a</artifactId><dependencies><dependency><groupId>x</groupId>"
                    + "<artifactId>y</artifactId></dependency></dependencies>");
            pom(tree.resolve("skipped"), parent + "<artifactId>skipped</artifactId><properties><maven.deploy.skip>true</maven.deploy.skip></properties>");
            pom(tree.resolve("group"), parent + "<artifactId>group</artifactId><packaging>pom</packaging><modules><module>inner</module></modules>");
            pom(tree.resolve("group/inner"), parent + "<artifactId>inner</artifactId><packaging>jar</packaging>");
            pom(tree.resolve("plugin"), parent + "<artifactId>plugin</artifactId><packaging>maven-plugin</packaging>");
            check("the module list leaves out skipped, pom and profile modules",
                    modules(tree).equals(List.of(new Coordinates("g", "a"), new Coordinates("g", "inner"), new Coordinates("g", "plugin"))));
        } finally {
            try (Stream<Path> files = Files.walk(tree)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(file);
                }
            }
        }
    }

    private static void pom(Path directory, String body) throws IOException {
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("pom.xml"), "<project>" + body + "</project>");
    }

    private static void selfTestPublish(Fake fake, ByteArrayOutputStream captured) throws InterruptedException {
        List<Coordinates> two = List.of(new Coordinates("g.h", "alpha"), new Coordinates("g.h", "beta"));
        Config config = new Config(fake.url(), fake.url(), 2000, 10, 2000, 10, 0);
        Config brief = new Config(fake.url(), fake.url(), 100, 10, 300, 10, 0);

        // a new version: the jar appears late, then sync, upload, PENDING, UPLOADED
        fake.jarAbsentAnswers = 2;
        fake.faults.put("alpha", "slow");
        check("a new version ends with exit 0", publish(config, two, VERSION) == EXIT_OK);
        check("each module is synced and uploaded once", fake.count("POST", "/sync") == 2 && fake.count("POST", "/upload") == 2);
        check("the repository is asked for the Javadoc jar", fake.count("HEAD", "/g/h/alpha/1.2.3/alpha-1.2.3-javadoc.jar") == 1
                && fake.count("HEAD", "/g/h/beta/1.2.3/beta-1.2.3-javadoc.jar") == 3);
        check("no request reaches the site before the last jar is there",
                fake.seen.stream().map(Seen::method).toList().lastIndexOf("HEAD") < fake.seen.stream().map(Seen::method).toList().indexOf("GET"));

        // repeated: nothing to post
        fake.seen.clear();
        check("a repeated run exits 0", publish(config, two, VERSION) == EXIT_OK);
        check("a repeated run sends no POST", fake.count("POST", "/") == 0);

        // requests are spaced
        fake.seen.clear();
        publish(new Config(fake.url(), fake.url(), 2000, 10, 2000, 10, 60), two, VERSION);
        List<Seen> site = fake.seen.stream().filter(s -> s.path().startsWith("/versions/")).toList();
        check("two requests to the site are at least the interval apart",
                site.size() == 2 && site.get(1).at() - site.get(0).at() >= 60);

        // not on the repository: nothing is sent to the site
        fake.reset();
        fake.jarAbsentAnswers = Integer.MAX_VALUE;
        captured.reset();
        check("a version that is not on the repository exits 20", publish(brief, two, VERSION) == EXIT_NOT_PUBLISHED);
        check("then the site gets no request", fake.count("GET", "/versions/") == 0 && fake.count("POST", "/") == 0);
        check("then the log says so and names the modules", log(captured).contains("is not on Maven Central")
                && log(captured).contains("beta: Javadoc jar answers HTTP 404") && log(captured).contains("alpha: not attempted"));

        // one module fails in every way; the other one is still uploaded
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("503", "answered HTTP 503");
        expected.put("404", "answered HTTP 404");
        expected.put("hang", "unreachable");
        expected.put("no-token", "no csrfToken");
        expected.put("no-badge", "no status badge");
        expected.put("post-403", "answered HTTP 403");
        expected.put("stuck", "PENDING (still so after");
        expected.put("sync-blind", "version not listed after a sync");
        expected.put("no-javadoc", "NO_JAVADOC");
        for (Map.Entry<String, String> fault : expected.entrySet()) {
            fake.reset();
            fake.faults.put("alpha", fault.getKey());
            if (fault.getKey().equals("no-badge")) {
                fake.states.put("alpha", "UPLOADED");
            }
            captured.reset();
            check(fault.getKey() + ": exit 1", publish(brief, two, VERSION) == EXIT_FAIL);
            check(fault.getKey() + ": the other module is uploaded", "UPLOADED".equals(fake.states.get("beta")));
            check(fault.getKey() + ": the failed module and its last state are named",
                    log(captured).contains("not UPLOADED (1 modules)") && log(captured).lines()
                            .anyMatch(l -> l.startsWith("[javadoc-io]   alpha: ") && l.contains(fault.getValue())));
            if (fault.getKey().equals("503")) {
                check("a 5xx is tried three times", fake.count("GET", "/alpha") == ATTEMPTS);
            }
            if (fault.getKey().equals("sync-blind")) {
                check("a version that stays unlisted is synced once", fake.count("POST", "/alpha/sync") == 1);
            }
            if (fault.getKey().equals("stuck")) {
                check("an upload that stays PENDING is not sent again", fake.count("POST", "/alpha/upload") == 1);
            }
        }

        // a failure that goes away is not held against the module: two in a row, then good steps, then two more
        fake.reset();
        fake.injected.put("alpha", new ArrayDeque<>(List.of(503, 503, 0, 0, 0, 0, 0, 503, 429)));
        check("failures that are not three in a row, a 429 among them, end with exit 0", publish(config, two, VERSION) == EXIT_OK);
        check("every injected failure was met", fake.injected.get("alpha").isEmpty() && "UPLOADED".equals(fake.states.get("alpha")));

        // the time limit cuts a slow round short and the list is still printed
        fake.reset();
        fake.delayMillis = 200;
        captured.reset();
        check("a slow site ends with exit 1",
                publish(new Config(fake.url(), fake.url(), 100, 10, 100, 10, 0), two, VERSION) == EXIT_FAIL);
        check("no module is started after the time limit", fake.count("GET", "/beta") == 0);
        check("a module that was never reached is named", log(captured).contains("beta: not checked (still so after"));

        // no wait for the repository: one look per jar
        fake.reset();
        fake.jarAbsentAnswers = Integer.MAX_VALUE;
        check("without a wait an absent version exits 20",
                publish(new Config(fake.url(), fake.url(), 0, 10, 2000, 10, 0), two, VERSION) == EXIT_NOT_PUBLISHED);
        check("and each jar is asked for once", fake.count("HEAD", "-javadoc.jar") == 2);

        fake.reset();
        fake.states.put("alpha", "PENDING");
        fake.pendingReads.put("alpha", 2);
        check("a PENDING upload of an earlier run is awaited", publish(config, two, VERSION) == EXIT_OK);
        check("and not uploaded again", fake.count("POST", "/alpha/") == 0);
    }

    private static String log(ByteArrayOutputStream captured) {
        return captured.toString(StandardCharsets.UTF_8);
    }
}
