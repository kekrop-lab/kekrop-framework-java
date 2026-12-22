// GitHub API helper of the github-publish and github-rehearsal CI jobs (Task #1058, facts INFRA-PUBLICATION-35, -37, -38,
// -41). A JDK single-file source program, NOT a compiled module; it has no dependency beyond the JDK.
//
//     java build-support/GithubApi.java repo                         the repository: default branch and push permission
//     java build-support/GithubApi.java release-get <tag>            is there a (published) Release for the tag?
//     java build-support/GithubApi.java release-create <tag> --name <text> --body-file <file> [--draft] [--target <branch>]
//     java build-support/GithubApi.java user                         who owns the token: id and login (GET /user)
//     java build-support/GithubApi.java release-list                 one line per Release: id, tag, draft or published
//     java build-support/GithubApi.java release-delete-draft <tag>   deletes the DRAFT Releases of exactly that tag
//     java build-support/GithubApi.java gitlab-notes <tag> --api-url <gitlab api> --project <id> --header-file <f> --out <file>
//                                                                    the description of this project's own GitLab Release
//     java build-support/GithubApi.java fake-server ...              a local stand-in for GitHub (tests only, see below)
//     java build-support/GithubApi.java --self-test
//
// Common options: --api-url <url> (default https://api.github.com), --repo <owner/name> (required), --header-file <file>
// (required: the request headers, one `Name: value` per line, written by the job into a private temporary directory
// outside the checkout; the token is in that file and nowhere else, never in an argument and never printed).
//
// Every question has THREE outcomes (INFRA-PUBLICATION-38): there, not there, or unknown. Exit 0 = there / done (the
// answer is printed as `key=value` lines on stdout), 20 = a definite "not there" (release-get only: a 404 for the tag
// after the repository itself was read with this credential), 1 = unknown or failed: a failed request, a timeout, a
// rejected credential, a redirect or any other status is NEVER read as "not there". The message names the question.
// Exit 2 is a usage error or, in CI (GITLAB_CI set), an API address other than https://api.github.com.
// gitlab-notes follows the same three outcomes for the GitLab Release (0 = written to --out, 20 = no such Release, 1 = unknown);
// it reads with the job token (a `JOB-TOKEN: ...` line of the header file) from the private instance and sends it nowhere else.
//
// FAKE SERVER (tests of the job script only; it never runs in a pipeline of a real release):
//     java build-support/GithubApi.java fake-server --root <dir> --repo <owner/name> --token <t> --port-file <file>
//                                                   [--default-branch <name>] [--no-push] [--api-status <n>]
// serves, on 127.0.0.1, (a) the GitHub REST calls above with an in-memory list of Releases, answering 401 unless the
// header is `Authorization: Bearer <t>`, and (b) smart-HTTP git for the bare repository <dir>/<owner>/<name>.git through
// `git http-backend`, answering 401 unless the Basic password is <t>; further options: --fail-create <status> (a POST of a
// Release answers that status), --fail-release-get <status> (the Release-by-tag read answers it), --delay-create <ms>, --gitlab-dir <dir> with --job-token <t> (the GitLab Release of a tag is
// the file <dir>/<tag>.md; no file = 404; the header must be `JOB-TOKEN: <t>`), --gitlab-status <n> (every GitLab call
// answers that status), --gitlab-hidden (the project is not visible: every GitLab call answers 404),
// --redirect-git <host> (every git request is redirected to that host name of the same server). It writes its port to <file> and runs until killed.

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public final class GithubApi {

    static final int EXIT_OK = 0;
    static final int EXIT_FAIL = 1;
    static final int EXIT_USAGE = 2;
    static final int EXIT_ABSENT = 20;

    private static final String DEFAULT_API = "https://api.github.com";
    private static final Pattern REPO = Pattern.compile("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+");
    private static final Pattern TAG = Pattern.compile("[A-Za-z0-9._-]+");

    private static PrintStream out = System.out;
    private static PrintStream err = System.err;

    /** Where to talk to and with which headers. The headers (the token) are held here only to be sent. */
    record Config(String apiUrl, String repo, List<String[]> headers) {}

    record Reply(int status, String body) {}

    // ---- a small JSON reader and writer (the GitHub answers are read, never trusted as text) -------------------------------

    static final class Json {
        private final String s;
        private int i;

        private Json(String s) {
            this.s = s;
        }

        static Object parse(String text) {
            Json p = new Json(text);
            p.ws();
            Object v = p.value();
            p.ws();
            if (p.i != p.s.length()) {
                throw new IllegalArgumentException("trailing text");
            }
            return v;
        }

        private void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
                i++;
            }
        }

        private Object value() {
            if (i >= s.length()) {
                throw new IllegalArgumentException("unexpected end");
            }
            char c = s.charAt(i);
            switch (c) {
                case '{': {
                    i++;
                    Map<String, Object> map = new LinkedHashMap<>();
                    ws();
                    if (s.charAt(i) == '}') {
                        i++;
                        return map;
                    }
                    while (true) {
                        ws();
                        String key = string();
                        ws();
                        expect(':');
                        ws();
                        map.put(key, value());
                        ws();
                        if (s.charAt(i) == ',') {
                            i++;
                            continue;
                        }
                        expect('}');
                        return map;
                    }
                }
                case '[': {
                    i++;
                    List<Object> list = new ArrayList<>();
                    ws();
                    if (s.charAt(i) == ']') {
                        i++;
                        return list;
                    }
                    while (true) {
                        ws();
                        list.add(value());
                        ws();
                        if (s.charAt(i) == ',') {
                            i++;
                            continue;
                        }
                        expect(']');
                        return list;
                    }
                }
                case '"':
                    return string();
                case 't':
                    return literal("true", Boolean.TRUE);
                case 'f':
                    return literal("false", Boolean.FALSE);
                case 'n':
                    return literal("null", null);
                default:
                    return number();
            }
        }

        private Object literal(String word, Object value) {
            if (!s.startsWith(word, i)) {
                throw new IllegalArgumentException("bad literal");
            }
            i += word.length();
            return value;
        }

        private Object number() {
            int start = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) {
                i++;
            }
            if (start == i) {
                throw new IllegalArgumentException("bad value");
            }
            String n = s.substring(start, i);
            return n.contains(".") || n.contains("e") || n.contains("E") ? (Object) Double.valueOf(n) : (Object) Long.valueOf(n);
        }

        private void expect(char c) {
            if (i >= s.length() || s.charAt(i) != c) {
                throw new IllegalArgumentException("expected " + c);
            }
            i++;
        }

        private String string() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (i >= s.length()) {
                    throw new IllegalArgumentException("unterminated string");
                }
                char c = s.charAt(i++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                char e = s.charAt(i++);
                switch (e) {
                    case 'n' -> sb.append('\n');
                    case 't' -> sb.append('\t');
                    case 'r' -> sb.append('\r');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'u' -> {
                        sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        i += 4;
                    }
                    default -> sb.append(e);
                }
            }
        }

        static String quote(String text) {
            StringBuilder sb = new StringBuilder("\"");
            for (int k = 0; k < text.length(); k++) {
                char c = text.charAt(k);
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> {
                        if (c < 0x20) {
                            sb.append(String.format("\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                    }
                }
            }
            return sb.append('"').toString();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        if (!(o instanceof Map)) {
            throw new IllegalArgumentException("not an object");
        }
        return (Map<String, Object>) o;
    }

    // ---- the requests -----------------------------------------------------------------------------------------------------

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();

    /** One request. A transport failure throws IOException; the caller decides what a status means. */
    static Reply call(Config config, String method, String path, String jsonBody) throws IOException {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(config.apiUrl() + path)).timeout(Duration.ofSeconds(45));
        b.header("Accept", "application/vnd.github+json");
        b.header("X-GitHub-Api-Version", "2022-11-28");
        b.header("User-Agent", "kekrop-github-publish");
        for (String[] h : config.headers()) {
            b.header(h[0], h[1]);
        }
        if (jsonBody != null) {
            b.header("Content-Type", "application/json");
            b.method(method, HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        try {
            HttpResponse<String> r = CLIENT.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new Reply(r.statusCode(), r.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }
    }

    private static String repoPath(Config c) {
        return "/repos/" + c.repo();
    }

    /** What the program says when a question could not be asked (never the body: it may echo what was sent). */
    private static int unknown(String question, String why) {
        err.println("[github-api] cannot answer the question '" + question + "': " + why
                + ". Nothing is read as 'not there' on this basis; the job fails and nothing is pushed or created on it.");
        return EXIT_FAIL;
    }

    static int repo(Config c) {
        try {
            Reply r = call(c, "GET", repoPath(c), null);
            if (r.status() != 200) {
                return unknown("repository " + c.repo(), "HTTP " + r.status());
            }
            Map<String, Object> m = asMap(Json.parse(r.body()));
            Object branch = m.get("default_branch");
            if (!(branch instanceof String name) || name.isBlank()) {
                return unknown("repository " + c.repo(), "the answer has no default branch");
            }
            Object perms = m.get("permissions");
            boolean push = perms instanceof Map<?, ?> pm && Boolean.TRUE.equals(pm.get("push"));
            out.println("default_branch=" + name);
            out.println("push=" + push);
            return EXIT_OK;
        } catch (IOException | RuntimeException e) {
            return unknown("repository " + c.repo(), "no usable answer (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** Who owns the token: GET /user, the numeric id and the login (the job builds the no-reply address from them). */
    static int user(Config c) {
        try {
            Reply r = call(c, "GET", "/user", null);
            if (r.status() != 200) {
                return unknown("owner of the token", "HTTP " + r.status());
            }
            Map<String, Object> m = asMap(Json.parse(r.body()));
            if (!(m.get("id") instanceof Long id) || !(m.get("login") instanceof String login) || login.isBlank()) {
                return unknown("owner of the token", "the answer has no id and login");
            }
            out.println("id=" + id);
            out.println("login=" + login);
            return EXIT_OK;
        } catch (IOException | RuntimeException e) {
            return unknown("owner of the token", "no usable answer (" + e.getClass().getSimpleName() + ")");
        }
    }

    static int releaseGet(Config c, String tag) {
        String question = "Release of tag " + tag;
        try {
            Reply r = call(c, "GET", repoPath(c) + "/releases/tags/" + tag, null);
            if (r.status() == 404) {
                return EXIT_ABSENT;
            }
            if (r.status() != 200) {
                return unknown(question, "HTTP " + r.status());
            }
            Map<String, Object> m = asMap(Json.parse(r.body()));
            if (!tag.equals(m.get("tag_name")) || !(m.get("id") instanceof Long id)) {
                return unknown(question, "the answer is not the Release asked for");
            }
            out.println("id=" + id);
            out.println("draft=" + Boolean.TRUE.equals(m.get("draft")));
            return EXIT_OK;
        } catch (IOException | RuntimeException e) {
            return unknown(question, "no usable answer (" + e.getClass().getSimpleName() + ")");
        }
    }

    static int releaseCreate(Config c, String tag, String name, String body, boolean draft, String target) {
        String question = "create the " + (draft ? "draft " : "") + "Release of tag " + tag;
        StringBuilder json = new StringBuilder("{\"tag_name\":").append(Json.quote(tag))
                .append(",\"name\":").append(Json.quote(name))
                .append(",\"body\":").append(Json.quote(body))
                .append(",\"draft\":").append(draft).append(",\"prerelease\":false,\"generate_release_notes\":false");
        if (target != null) {
            json.append(",\"target_commitish\":").append(Json.quote(target));
        }
        json.append('}');
        try {
            Reply r = call(c, "POST", repoPath(c) + "/releases", json.toString());
            if (r.status() != 201) {
                err.println("[github-api] " + question + " failed: HTTP " + r.status());
                return EXIT_FAIL;
            }
            Map<String, Object> m = asMap(Json.parse(r.body()));
            if (!tag.equals(m.get("tag_name")) || !(m.get("id") instanceof Long id)
                    || Boolean.TRUE.equals(m.get("draft")) != draft) {
                err.println("[github-api] " + question + ": the answer is not the Release asked for");
                return EXIT_FAIL;
            }
            out.println("id=" + id);
            return EXIT_OK;
        } catch (IOException | RuntimeException e) {
            err.println("[github-api] " + question + " failed: no usable answer (" + e.getClass().getSimpleName() + ")");
            return EXIT_FAIL;
        }
    }

    /** All Releases (drafts included), up to 10 pages of 100. A page that cannot be read is a failure, never a short list. */
    private static List<Map<String, Object>> listReleases(Config c) throws IOException {
        List<Map<String, Object>> all = new ArrayList<>();
        for (int page = 1; page <= 10; page++) {
            Reply r = call(c, "GET", repoPath(c) + "/releases?per_page=100&page=" + page, null);
            if (r.status() != 200) {
                throw new IOException("HTTP " + r.status());
            }
            Object parsed = Json.parse(r.body());
            if (!(parsed instanceof List<?> list)) {
                throw new IOException("not a list");
            }
            for (Object o : list) {
                all.add(asMap(o));
            }
            if (list.size() < 100) {
                return all;
            }
        }
        throw new IOException("more than 1000 Releases");
    }

    static int releaseList(Config c) {
        try {
            for (Map<String, Object> m : listReleases(c)) {
                out.println(m.get("id") + " " + m.get("tag_name") + " " + (Boolean.TRUE.equals(m.get("draft")) ? "draft" : "published"));
            }
            return EXIT_OK;
        } catch (IOException | RuntimeException e) {
            return unknown("list of Releases", e.getMessage() == null ? "no usable answer" : e.getMessage());
        }
    }

    static int releaseDeleteDraft(Config c, String tag) {
        String question = "delete the draft Release of tag " + tag;
        try {
            int deleted = 0;
            for (Map<String, Object> m : listReleases(c)) {
                if (tag.equals(m.get("tag_name")) && Boolean.TRUE.equals(m.get("draft")) && m.get("id") instanceof Long id) {
                    Reply r = call(c, "DELETE", repoPath(c) + "/releases/" + id, null);
                    if (r.status() != 204 && r.status() != 404) {
                        err.println("[github-api] " + question + " failed: the draft Release " + id + " is left behind (HTTP "
                                + r.status() + ")");
                        return EXIT_FAIL;
                    }
                    deleted++;
                }
            }
            out.println("deleted=" + deleted);
            return EXIT_OK;
        } catch (IOException | RuntimeException e) {
            err.println("[github-api] " + question + " failed: " + (e.getMessage() == null ? "no usable answer" : e.getMessage())
                    + "; a draft Release of that tag may be left behind");
            return EXIT_FAIL;
        }
    }

    static int gitlabNotes(Config c, String project, String tag, Path outFile) {
        String question = "GitLab Release of tag " + tag;
        try {
            // A 404 on the Release means "none" only when the Releases of the project are readable with this credential: GitLab
            // answers 404 for a project the token does not see, a wrong path or a wrong project id as well. The LIST of the Releases
            // is asked (it is of the same family as the endpoint that is needed, and a job token is accepted by a short list of
            // endpoints only, which GET /projects/<id> itself is probably not on): 200, also with an empty list, proves that the
            // project is visible with this credential; anything else is unknown.
            Reply pr = call(c, "GET", "/projects/" + project + "/releases?per_page=1", null);
            if (pr.status() != 200) {
                return unknown(question, "the Releases of project " + project + " cannot be listed (HTTP " + pr.status() + ")");
            }
            if (!(Json.parse(pr.body()) instanceof List<?>)) {
                return unknown(question, "the answer to the list of Releases of project " + project + " is not a list");
            }
            Reply r = call(c, "GET", "/projects/" + project + "/releases/" + tag, null);
            if (r.status() == 404) {
                return EXIT_ABSENT;
            }
            if (r.status() != 200) {
                return unknown(question, "HTTP " + r.status());
            }
            Map<String, Object> m = asMap(Json.parse(r.body()));
            if (!tag.equals(m.get("tag_name"))) {
                return unknown(question, "the answer is not the Release asked for");
            }
            Object description = m.get("description");
            String text = description instanceof String d ? d : "";
            Files.writeString(outFile, text.endsWith("\n") || text.isEmpty() ? text : text + "\n", StandardCharsets.UTF_8);
            return EXIT_OK;
        } catch (IOException | RuntimeException e) {
            return unknown(question, "no usable answer (" + e.getClass().getSimpleName() + ")");
        }
    }

    // ---- command line ---------------------------------------------------------------------------------------------------------

    public static void main(String[] args) {
        System.exit(run(args));
    }

    static List<String[]> readHeaders(Path file) throws IOException {
        List<String[]> headers = new ArrayList<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.isBlank()) {
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new IOException("the header file holds a line that is not 'Name: value'");
            }
            headers.add(new String[] {line.substring(0, colon).trim(), line.substring(colon + 1).trim()});
        }
        if (headers.isEmpty()) {
            throw new IOException("the header file is empty");
        }
        return headers;
    }

    private static int usage() {
        err.println("[github-api] usage: GithubApi repo | release-get <tag> | release-create <tag> --name <t> --body-file <f>"
                + " [--draft] [--target <branch>] | release-list | release-delete-draft <tag>"
                + " (with --repo <owner/name> --header-file <f> [--api-url <url>]) | fake-server ... | --self-test");
        return EXIT_USAGE;
    }

    static int run(String[] args) {
        if (args.length == 1 && args[0].equals("--self-test")) {
            return selfTest();
        }
        if (args.length == 0) {
            return usage();
        }
        String command = args[0];
        String apiUrl = DEFAULT_API;
        String repo = null;
        String headerFile = null;
        String name = null;
        String bodyFile = null;
        String target = null;
        boolean draft = false;
        String project = null;
        String outFile = null;
        Map<String, String> fake = new LinkedHashMap<>();
        List<String> positional = new ArrayList<>();
        try {
            for (int i = 1; i < args.length; i++) {
                switch (args[i]) {
                    case "--api-url" -> apiUrl = args[++i];
                    case "--repo" -> repo = args[++i];
                    case "--header-file" -> headerFile = args[++i];
                    case "--name" -> name = args[++i];
                    case "--body-file" -> bodyFile = args[++i];
                    case "--target" -> target = args[++i];
                    case "--draft" -> draft = true;
                    case "--project" -> project = args[++i];
                    case "--out" -> outFile = args[++i];
                    case "--no-push" -> fake.put("no-push", "true");
                    case "--gitlab-hidden" -> fake.put("gitlab-hidden", "true");
                    case "--root", "--token", "--port-file", "--default-branch", "--api-status", "--fail-create", "--delay-create",
                            "--gitlab-dir", "--job-token", "--gitlab-status", "--fail-release-get", "--user-id", "--user-login",
                            "--fail-user", "--redirect-git" ->
                        fake.put(args[i].substring(2), args[++i]);
                    default -> positional.add(args[i]);
                }
            }
        } catch (RuntimeException e) {
            return usage();
        }
        if (command.equals("fake-server")) {
            if (repo == null || !REPO.matcher(repo).matches() || !fake.containsKey("root") || !fake.containsKey("token")
                    || !fake.containsKey("port-file")) {
                return usage();
            }
            return fakeServer(repo, fake);
        }
        if (command.equals("gitlab-notes")) {
            if (project == null || !project.matches("[0-9]+") || outFile == null || headerFile == null || positional.size() != 1
                    || !TAG.matcher(positional.get(0)).matches()) {
                return usage();
            }
            try {
                return gitlabNotes(new Config(trimSlash(apiUrl), null, readHeaders(Paths.get(headerFile))), project,
                        positional.get(0), Paths.get(outFile));
            } catch (IOException e) {
                err.println("[github-api] " + e.getMessage());
                return EXIT_USAGE;
            }
        }
        if (repo == null || !REPO.matcher(repo).matches() || headerFile == null) {
            return usage();
        }
        if (System.getenv("GITLAB_CI") != null && !trimSlash(apiUrl).equals(DEFAULT_API)) {
            err.println("[github-api] Refusing: in CI the API address must be " + DEFAULT_API + ".");
            return EXIT_USAGE;
        }
        Config config;
        try {
            config = new Config(trimSlash(apiUrl), repo, readHeaders(Paths.get(headerFile)));
        } catch (IOException e) {
            err.println("[github-api] " + e.getMessage());
            return EXIT_USAGE;
        }
        switch (command) {
            case "repo":
                return positional.isEmpty() ? repo(config) : usage();
            case "user":
                return positional.isEmpty() ? user(config) : usage();
            case "release-list":
                return positional.isEmpty() ? releaseList(config) : usage();
            case "release-get":
                return positional.size() == 1 && TAG.matcher(positional.get(0)).matches() ? releaseGet(config, positional.get(0)) : usage();
            case "release-delete-draft":
                return positional.size() == 1 && TAG.matcher(positional.get(0)).matches()
                        ? releaseDeleteDraft(config, positional.get(0)) : usage();
            case "release-create":
                if (positional.size() != 1 || !TAG.matcher(positional.get(0)).matches() || name == null || bodyFile == null) {
                    return usage();
                }
                try {
                    String body = Files.readString(Paths.get(bodyFile), StandardCharsets.UTF_8);
                    return releaseCreate(config, positional.get(0), name, body, draft, target);
                } catch (IOException e) {
                    err.println("[github-api] cannot read the notes file");
                    return EXIT_FAIL;
                }
            default:
                return usage();
        }
    }

    private static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    // ---- the fake GitHub ------------------------------------------------------------------------------------------------------

    /** A stand-in for GitHub: the REST calls above over an in-memory list, and smart-HTTP git over `git http-backend`. */
    static final class Fake implements AutoCloseable {
        record Release(long id, String tag, String name, String body, boolean draft) {}

        record Seen(String method, String path, String authorization) {}

        final HttpServer server;
        final String repo;
        final String token;
        final Path root;
        volatile String defaultBranch = "master";
        volatile boolean pushPermission = true;
        volatile int apiStatus;
        volatile int failCreate;
        volatile int failReleaseGet;
        volatile int failUser;
        volatile String userId = "12345";
        volatile String userLogin = "tester";
        volatile long delayCreate;
        volatile Path gitlabDir;
        volatile String jobToken = "job-token-test";
        volatile int gitlabStatus;
        volatile boolean gitlabHidden;
        volatile String redirectGit;
        final List<Release> releases = new CopyOnWriteArrayList<>();
        final List<Seen> seen = new CopyOnWriteArrayList<>();
        private long nextId = 1000;

        Fake(String repo, String token, Path root) throws IOException {
            this.repo = repo;
            this.token = token;
            this.root = root;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(Executors.newCachedThreadPool());
            server.createContext("/", this::handle);
            server.start();
        }

        int port() {
            return server.getAddress().getPort();
        }

        String url() {
            return "http://127.0.0.1:" + port();
        }

        private void send(HttpExchange ex, int status, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(status, status == 204 ? -1 : bytes.length);
            if (status != 204) {
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(bytes);
                }
            }
            ex.close();
        }

        private String releaseJson(Release r) {
            return "{\"url\":\"x\",\"id\":" + r.id() + ",\"author\":{\"id\":7,\"login\":\"bot\"},\"tag_name\":" + Json.quote(r.tag())
                    + ",\"name\":" + Json.quote(r.name()) + ",\"body\":" + Json.quote(r.body()) + ",\"draft\":" + r.draft()
                    + ",\"prerelease\":false}";
        }

        private void handle(HttpExchange ex) throws IOException {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            String auth = ex.getRequestHeaders().getFirst("Authorization");
            seen.add(new Seen(method, path, auth));
            if (path.startsWith("/" + repo + ".git/")) {
                if (redirectGit != null) {
                    // every git request is answered with a redirect to another host name of this same server
                    String query = ex.getRequestURI().getRawQuery();
                    ex.getResponseHeaders().set("Location", "http://" + redirectGit + ":" + port() + path + (query == null ? "" : "?" + query));
                    ex.sendResponseHeaders(302, -1);
                    ex.close();
                    return;
                }
                git(ex, path, auth);
                return;
            }
            if (path.startsWith("/api/v4/projects/")) {
                gitlab(ex, path);
                return;
            }
            if (apiStatus != 0) {
                send(ex, apiStatus, "{\"message\":\"injected\"}");
                return;
            }
            if (!("Bearer " + token).equals(auth)) {
                send(ex, 401, "{\"message\":\"Bad credentials\"}");
                return;
            }
            String base = "/repos/" + repo;
            if (path.equals("/user") && method.equals("GET")) {
                if (failUser != 0) {
                    send(ex, failUser, "{\"message\":\"injected\"}");
                    return;
                }
                send(ex, 200, "{\"login\":" + Json.quote(userLogin) + ",\"id\":" + userId + "}");
            } else if (path.equals(base) && method.equals("GET")) {
                send(ex, 200, "{\"id\":1,\"default_branch\":" + Json.quote(defaultBranch)
                        + ",\"permissions\":{\"admin\":false,\"push\":" + pushPermission + "}}");
            } else if (path.startsWith(base + "/releases/tags/") && method.equals("GET")) {
                if (failReleaseGet != 0) {
                    send(ex, failReleaseGet, "{\"message\":\"injected\"}");
                    return;
                }
                String tag = path.substring((base + "/releases/tags/").length());
                for (Release r : releases) {
                    if (r.tag().equals(tag) && !r.draft()) {
                        send(ex, 200, releaseJson(r));
                        return;
                    }
                }
                send(ex, 404, "{\"message\":\"Not Found\"}");
            } else if (path.equals(base + "/releases") && method.equals("POST")) {
                if (delayCreate > 0) {
                    try {
                        Thread.sleep(delayCreate);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                if (failCreate != 0) {
                    send(ex, failCreate, "{\"message\":\"injected\"}");
                    return;
                }
                Map<String, Object> m = asMap(Json.parse(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                String tag = (String) m.get("tag_name");
                boolean draft = Boolean.TRUE.equals(m.get("draft"));
                if (!draft && releases.stream().anyMatch(r -> r.tag().equals(tag) && !r.draft())) {
                    send(ex, 422, "{\"message\":\"Validation Failed\"}");
                    return;
                }
                Release r;
                synchronized (this) {
                    r = new Release(nextId++, tag, (String) m.get("name"), (String) m.get("body"), draft);
                }
                releases.add(0, r);
                send(ex, 201, releaseJson(r));
            } else if (path.equals(base + "/releases") && method.equals("GET")) {
                String q = ex.getRequestURI().getQuery() == null ? "" : ex.getRequestURI().getQuery();
                int page = 1;
                int perPage = 30;
                for (String kv : q.split("&")) {
                    if (kv.startsWith("page=")) {
                        page = Integer.parseInt(kv.substring(5));
                    } else if (kv.startsWith("per_page=")) {
                        perPage = Integer.parseInt(kv.substring(9));
                    }
                }
                StringBuilder sb = new StringBuilder("[");
                List<Release> list = new ArrayList<>(releases);
                for (int i = (page - 1) * perPage; i < Math.min(list.size(), page * perPage); i++) {
                    if (sb.length() > 1) {
                        sb.append(',');
                    }
                    sb.append(releaseJson(list.get(i)));
                }
                send(ex, 200, sb.append(']').toString());
            } else if (path.startsWith(base + "/releases/") && method.equals("DELETE")) {
                long id = Long.parseLong(path.substring((base + "/releases/").length()));
                boolean removed = releases.removeIf(r -> r.id() == id);
                send(ex, removed ? 204 : 404, "{\"message\":\"Not Found\"}");
            } else {
                send(ex, 404, "{\"message\":\"Not Found\"}");
            }
        }

        /** The private GitLab's Release read: /api/v4/projects/<id>/releases/<tag>, job token only. */
        private void gitlab(HttpExchange ex, String path) throws IOException {
            if (gitlabStatus != 0) {
                send(ex, gitlabStatus, "{\"message\":\"injected\"}");
                return;
            }
            if (!jobToken.equals(ex.getRequestHeaders().getFirst("JOB-TOKEN"))) {
                send(ex, 401, "{\"message\":\"401 Unauthorized\"}");
                return;
            }
            String[] parts = path.split("/");
            if (gitlabHidden) {
                send(ex, 404, "{\"message\":\"404 Project Not Found\"}");
                return;
            }
            if (parts.length == 6 && parts[5].equals("releases")) {
                // /api/v4/projects/<id>/releases: the list that comes before a missing Release is believed to be absent; the Releases
                // of the project are the files <tag>.md of the directory (the list may well be empty)
                StringBuilder list = new StringBuilder("[");
                if (gitlabDir != null && Files.isDirectory(gitlabDir)) {
                    try (var names = Files.list(gitlabDir)) {
                        for (Path f : names.sorted().toList()) {
                            String name = f.getFileName().toString();
                            if (name.endsWith(".md")) {
                                list.append(list.length() > 1 ? "," : "").append("{\"tag_name\":")
                                        .append(Json.quote(name.substring(0, name.length() - 3))).append('}');
                            }
                        }
                    }
                }
                send(ex, 200, list.append(']').toString());
                return;
            }
            String tag = parts[parts.length - 1];
            Path file = gitlabDir == null ? null : gitlabDir.resolve(tag + ".md");
            if (parts.length != 7 || !parts[5].equals("releases") || file == null || !Files.isRegularFile(file)) {
                send(ex, 404, "{\"message\":\"404 Not found\"}");
                return;
            }
            send(ex, 200, "{\"tag_name\":" + Json.quote(tag) + ",\"description\":"
                    + Json.quote(Files.readString(file, StandardCharsets.UTF_8)) + "}");
        }

        /** Smart-HTTP git through the CGI of `git http-backend`; Basic credentials whose password is the token. */
        private void git(HttpExchange ex, String path, String auth) throws IOException {
            boolean ok = false;
            if (auth != null && auth.startsWith("Basic ")) {
                String decoded = new String(Base64.getDecoder().decode(auth.substring(6)), StandardCharsets.UTF_8);
                ok = decoded.endsWith(":" + token);
            }
            if (!ok) {
                ex.getResponseHeaders().set("WWW-Authenticate", "Basic realm=\"fake\"");
                send(ex, 401, "{\"message\":\"Bad credentials\"}");
                return;
            }
            ProcessBuilder pb = new ProcessBuilder("git", "http-backend");
            Map<String, String> env = pb.environment();
            env.put("GIT_PROJECT_ROOT", root.toString());
            env.put("GIT_HTTP_EXPORT_ALL", "1");
            env.put("REQUEST_METHOD", ex.getRequestMethod());
            env.put("PATH_INFO", path);
            env.put("QUERY_STRING", ex.getRequestURI().getRawQuery() == null ? "" : ex.getRequestURI().getRawQuery());
            env.put("REMOTE_USER", "x-access-token");
            env.put("REMOTE_ADDR", "127.0.0.1");
            String ct = ex.getRequestHeaders().getFirst("Content-Type");
            if (ct != null) {
                env.put("CONTENT_TYPE", ct);
            }
            String cl = ex.getRequestHeaders().getFirst("Content-Length");
            if (cl != null) {
                env.put("CONTENT_LENGTH", cl);
            }
            String ce = ex.getRequestHeaders().getFirst("Content-Encoding");
            if (ce != null) {
                env.put("HTTP_CONTENT_ENCODING", ce);
            }
            String gp = ex.getRequestHeaders().getFirst("Git-Protocol");
            if (gp != null) {
                env.put("HTTP_GIT_PROTOCOL", gp);
            }
            pb.redirectError(ProcessBuilder.Redirect.DISCARD);
            Process p = pb.start();
            Thread feeder = new Thread(() -> {
                try (InputStream in = ex.getRequestBody(); OutputStream os = p.getOutputStream()) {
                    in.transferTo(os);
                } catch (IOException ignored) {
                    // the process may exit before it read everything (an early refusal)
                }
            });
            feeder.start();
            InputStream cgi = p.getInputStream();
            int status = 200;
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            while (true) {
                int b = cgi.read();
                if (b < 0 || b == '\n') {
                    String h = line.toString(StandardCharsets.ISO_8859_1).trim();
                    line.reset();
                    if (h.isEmpty()) {
                        break;
                    }
                    int colon = h.indexOf(':');
                    if (colon > 0) {
                        String key = h.substring(0, colon);
                        String value = h.substring(colon + 1).trim();
                        if (key.equalsIgnoreCase("Status")) {
                            status = Integer.parseInt(value.split(" ")[0]);
                        } else {
                            ex.getResponseHeaders().add(key, value);
                        }
                    }
                    if (b < 0) {
                        break;
                    }
                } else {
                    line.write(b);
                }
            }
            ex.sendResponseHeaders(status, 0);
            try (OutputStream os = ex.getResponseBody()) {
                cgi.transferTo(os);
            }
            try {
                p.waitFor();
                feeder.join(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static int fakeServer(String repo, Map<String, String> opts) {
        try {
            Fake fake = new Fake(repo, opts.get("token"), Paths.get(opts.get("root")));
            fake.defaultBranch = opts.getOrDefault("default-branch", "master");
            fake.pushPermission = !"true".equals(opts.get("no-push"));
            fake.apiStatus = Integer.parseInt(opts.getOrDefault("api-status", "0"));
            fake.failCreate = Integer.parseInt(opts.getOrDefault("fail-create", "0"));
            fake.failReleaseGet = Integer.parseInt(opts.getOrDefault("fail-release-get", "0"));
            fake.failUser = Integer.parseInt(opts.getOrDefault("fail-user", "0"));
            fake.gitlabHidden = "true".equals(opts.get("gitlab-hidden"));
            fake.redirectGit = opts.get("redirect-git");
            fake.userId = opts.getOrDefault("user-id", "12345");
            fake.userLogin = opts.getOrDefault("user-login", "tester");
            fake.delayCreate = Long.parseLong(opts.getOrDefault("delay-create", "0"));
            fake.gitlabStatus = Integer.parseInt(opts.getOrDefault("gitlab-status", "0"));
            fake.jobToken = opts.getOrDefault("job-token", "job-token-test");
            if (opts.containsKey("gitlab-dir")) {
                fake.gitlabDir = Paths.get(opts.get("gitlab-dir"));
            }
            Files.writeString(Paths.get(opts.get("port-file")), Integer.toString(fake.port()));
            Thread.currentThread().join();
            return EXIT_OK;
        } catch (IOException | InterruptedException | RuntimeException e) {
            err.println("[github-api] the fake server failed: " + e.getMessage());
            return EXIT_FAIL;
        }
    }

    // ---- self-test ---------------------------------------------------------------------------------------------------------------

    private static int failures;

    private static void check(String name, boolean ok) {
        if (!ok) {
            failures++;
            System.err.println("[github-api] SELF-TEST FAILED: " + name);
        }
    }

    private static int selfTest() {
        PrintStream realOut = out;
        PrintStream realErr = err;
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        failures = 0;
        String token = "tok-" + "self-test-" + "value";
        Path tmp = null;
        try (Fake fake = new Fake("o/n", token, Paths.get("."))) {
            out = new PrintStream(stdout, true, StandardCharsets.UTF_8);
            err = new PrintStream(stderr, true, StandardCharsets.UTF_8);
            tmp = Files.createTempDirectory("github-api-self-test");
            Path header = tmp.resolve("headers");
            Files.writeString(header, "Authorization: Bearer " + token + "\n");
            Config config = new Config(fake.url(), "o/n", readHeaders(header));
            Config bad = new Config(fake.url(), "o/n", List.<String[]>of(new String[] {"Authorization", "Bearer wrong"}));
            Config dead = new Config("http://127.0.0.1:1", "o/n", readHeaders(header));

            // the repository
            check("repo answers 0", repo(config) == EXIT_OK);
            check("repo prints the default branch and the push permission",
                    stdout.toString(StandardCharsets.UTF_8).contains("default_branch=master")
                            && stdout.toString(StandardCharsets.UTF_8).contains("push=true"));
            check("a rejected credential is unknown (1)", repo(bad) == EXIT_FAIL);
            check("an unreachable API is unknown (1)", repo(dead) == EXIT_FAIL);
            Config other = new Config(fake.url(), "o/other", config.headers());
            check("a repository that is not there is unknown (1), never 'empty'", repo(other) == EXIT_FAIL);
            fake.apiStatus = 500;
            check("a failing API is unknown (1)", repo(config) == EXIT_FAIL);
            fake.apiStatus = 0;

            // the Release question: there, not there, unknown
            check("no Release: 20 (not there)", releaseGet(config, "v1.0.0") == EXIT_ABSENT);
            check("a rejected credential on release-get is 1, not 20", releaseGet(bad, "v1.0.0") == EXIT_FAIL);
            for (int status : new int[] {500, 403, 301, 429}) {
                fake.apiStatus = status;
                check("HTTP " + status + " on release-get is unknown (1), not 20", releaseGet(config, "v1.0.0") == EXIT_FAIL);
            }
            fake.apiStatus = 0;
            check("an unreachable API on release-get is 1, not 20", releaseGet(dead, "v1.0.0") == EXIT_FAIL);

            // create, with a body that needs escaping, then find it
            stdout.reset();
            String notes = "Line \"one\"\n\tTab, back\\slash, unicode \u00e9\u4e2d\nlast";
            check("release-create answers 0", releaseCreate(config, "v1.0.0", "v1.0.0", notes, false, "master") == EXIT_OK);
            check("the body survived the round trip",
                    fake.releases.size() == 1 && fake.releases.get(0).body().equals(notes));
            check("release-get now answers 0 and prints the id", releaseGet(config, "v1.0.0") == EXIT_OK
                    && stdout.toString(StandardCharsets.UTF_8).contains("id=1000"));
            check("a second create of the same tag fails", releaseCreate(config, "v1.0.0", "v1.0.0", "x", false, null) == EXIT_FAIL);

            // drafts: not seen by release-get, deleted only by exact tag
            check("a draft is created", releaseCreate(config, "v1.0.0-rehearsal.7", "r", "d", true, "master") == EXIT_OK);
            check("a draft is created for another pipeline", releaseCreate(config, "v1.0.0-rehearsal.8", "r", "d", true, null) == EXIT_OK);
            check("a draft is not a published Release", releaseGet(config, "v1.0.0-rehearsal.7") == EXIT_ABSENT);
            stdout.reset();
            check("release-delete-draft answers 0", releaseDeleteDraft(config, "v1.0.0-rehearsal.7") == EXIT_OK);
            check("it deleted exactly one draft", stdout.toString(StandardCharsets.UTF_8).contains("deleted=1"));
            check("the other draft and the published Release stay",
                    fake.releases.size() == 2 && fake.releases.stream().anyMatch(r -> r.tag().equals("v1.0.0-rehearsal.8"))
                            && fake.releases.stream().anyMatch(r -> r.tag().equals("v1.0.0") && !r.draft()));
            check("a delete of a published tag deletes nothing", releaseDeleteDraft(config, "v1.0.0") == EXIT_OK
                    && fake.releases.stream().anyMatch(r -> r.tag().equals("v1.0.0") && !r.draft()));
            for (int i = 0; i < 120; i++) {
                releaseCreate(config, "v9.9." + i + "-rehearsal.1", "r", "d", true, null);
            }
            check("a draft on the second page of the list is found and deleted",
                    releaseDeleteDraft(config, "v1.0.0-rehearsal.8") == EXIT_OK
                            && fake.releases.stream().noneMatch(r -> r.tag().equals("v1.0.0-rehearsal.8")));
            fake.apiStatus = 500;
            check("a failing list fails the delete (1)", releaseDeleteDraft(config, "v1.0.0-rehearsal.7") == EXIT_FAIL);
            fake.apiStatus = 0;

            // who owns the token
            stdout.reset();
            check("user answers 0 with id and login", user(config) == EXIT_OK
                    && stdout.toString(StandardCharsets.UTF_8).contains("id=12345")
                    && stdout.toString(StandardCharsets.UTF_8).contains("login=tester"));
            check("a rejected credential on user is unknown (1)", user(bad) == EXIT_FAIL);
            fake.failUser = 500;
            check("a failing /user is unknown (1)", user(config) == EXIT_FAIL);
            fake.failUser = 0;
            check("an unreachable API on user is 1", user(dead) == EXIT_FAIL);

            // the notes of the private GitLab Release: written, none (20), a rejected job token and a failing API (1)
            Path glDir = Files.createDirectories(tmp.resolve("gitlab"));
            Files.writeString(glDir.resolve("v2.0.0.md"), "Notes \"two\"\nsecond line", StandardCharsets.UTF_8);
            fake.gitlabDir = glDir;
            Config gitlab = new Config(fake.url() + "/api/v4", null, List.<String[]>of(new String[] {"JOB-TOKEN", fake.jobToken}));
            Path notesOut = tmp.resolve("notes.md");
            check("gitlab-notes writes the description", gitlabNotes(gitlab, "1", "v2.0.0", notesOut) == EXIT_OK
                    && Files.readString(notesOut, StandardCharsets.UTF_8).equals("Notes \"two\"\nsecond line\n"));
            check("a tag with no GitLab Release is 20", gitlabNotes(gitlab, "1", "v3.0.0", notesOut) == EXIT_ABSENT);
            Config wrongJob = new Config(fake.url() + "/api/v4", null, List.<String[]>of(new String[] {"JOB-TOKEN", "nope"}));
            check("a job token the instance does not accept is unknown (1), not 20", gitlabNotes(wrongJob, "1", "v2.0.0", notesOut) == EXIT_FAIL);
            fake.gitlabStatus = 500;
            check("a failing GitLab is unknown (1)", gitlabNotes(gitlab, "1", "v2.0.0", notesOut) == EXIT_FAIL);
            fake.gitlabStatus = 0;
            fake.gitlabHidden = true;
            check("a project that is not visible makes a missing Release unknown (1), never 20",
                    gitlabNotes(gitlab, "1", "v3.0.0", notesOut) == EXIT_FAIL);
            fake.gitlabHidden = false;
            Path emptyDir = Files.createDirectories(tmp.resolve("gitlab-empty"));
            fake.gitlabDir = emptyDir;
            check("an empty list of Releases proves the project is visible: a missing Release is 20",
                    gitlabNotes(gitlab, "1", "v3.0.0", notesOut) == EXIT_ABSENT);
            fake.gitlabDir = glDir;

            // the credential: every request carries the header, and it is never printed
            check("every API request carried the credential",
                    fake.seen.stream().filter(s -> s.path().startsWith("/repos/o/n") && s.authorization() != null
                            && s.authorization().equals("Bearer " + token)).count() > 10);
            check("the credential is never printed",
                    !stdout.toString(StandardCharsets.UTF_8).contains(token) && !stderr.toString(StandardCharsets.UTF_8).contains(token));
            check("a header file with a bad line is refused", failsToRead(tmp, "no colon here\n"));
            check("an empty header file is refused", failsToRead(tmp, "\n"));
        } catch (IOException | RuntimeException e) {
            check("self-test I/O: " + e, false);
        } finally {
            out = realOut;
            err = realErr;
            if (tmp != null) {
                try (var walk = Files.walk(tmp)) {
                    walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                } catch (IOException ignored) {
                    // a leftover temporary directory is not a test result
                }
            }
        }
        if (failures > 0) {
            System.err.println("[github-api] self-test FAILED: " + failures + " check(s)");
            return EXIT_FAIL;
        }
        System.out.println("[github-api] self-test OK - there / not there / unknown told apart (a rejected credential, a failing"
                + " API, a redirect and an unreachable host are unknown), create with an escaped body, drafts deleted only by"
                + " exact tag across pages, the credential sent on every request and never printed");
        return EXIT_OK;
    }

    private static boolean failsToRead(Path tmp, String content) throws IOException {
        Path f = tmp.resolve("bad-headers");
        Files.writeString(f, content);
        try {
            readHeaders(f);
            return false;
        } catch (IOException e) {
            return true;
        }
    }
}
