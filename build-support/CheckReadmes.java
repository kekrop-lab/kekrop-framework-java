// Documentation guard (Task #1057): the READMEs are a showcase for a newcomer and must stay true. Run as a JDK
// single-file source program from the root pom's `validate` phase via exec-maven-plugin, in the ordinary
// reactor `mvn verify`; it is NOT a compiled module and carries no business logic.
//
//     java build-support/CheckReadmes.java <repo-root>     scan the documents, fail on a violation
//     java build-support/CheckReadmes.java --self-test      prove every rule can fail, on a throwaway tree
//     java build-support/CheckReadmes.java --shown-version <repo-root>
//                                                           print the one kekrop.version the documents show (read by
//                                                           build-support/central-upload.sh); exit 1 when there is not
//                                                           exactly one released x.y.z
//
// The documents are every README.md, REFERENCE.md, SCHEMA-CHANGES.md and HANDLERS.md of the tree. The fact
// corpus under docs/, the vendored files under .claude/, build output and every other dot-directory are out of
// scope. The rules:
//
//   [readme]     every published module (a module of the root pom's top-level <modules> list that does not set
//                maven.deploy.skip) has a README.md;
//   [annotation] every `public @interface` of a published module's src/main/java is named in that module's README
//                (as `@Name` or `Name` in code font), or in a file of the module folder that README links;
//   [leak]       no document holds a fact ID (WEB-HANDLER-IDEMPOTENT-1), a tracker number (Task #12, MR !12, a bare
//                #123 outside code), or a version-history passage (v0.4.0, "since 0.4", "0.4.0 adds");
//   [link]       every relative link points at an existing file or directory;
//   [anchor]     every #fragment of a link to a Markdown file names a heading (GitHub's slug rule) or an
//                id/name attribute of that file;
//   [version]    every kekrop.version value a document shows is one and the same released version (x.y.z, never a
//                SNAPSHOT), and at least one document shows it; it is the newest version on Maven Central, so when the
//                root pom's <revision> is a release (not a SNAPSHOT), the documents show that release or an older one,
//                never a newer one (the parts x, y, z are compared as numbers);
//   [example]    the examples of the root README are the ones the end-to-end sandboxes run. Every Java block of the
//                README is one file: the sandbox file named after the type the block declares (kekrop-web-e2e/
//                src/it/readme-app for the route example, kekrop-maven-plugin/src/it/answer-handler-example for the
//                handler example) must equal it, imports included, whitespace aside, once its `package` line is
//                dropped. The properties block equals the sandbox kekrop.properties, and the dependency, plugin and
//                version elements of the pom block each appear in the sandbox pom (which has the build's version
//                where the README has the released one). Edit the README and the build fails until the sandbox
//                follows.
//
// Text inside a fenced code block is skipped for links and for the bare #123 form; a fact ID, a v-version or a
// version-history phrase is a leak wherever it stands. Exit code 0 when everything holds, 1 otherwise; each
// failure is printed as one line `FAIL [rule] file[:line]: what`.

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class CheckReadmes {

    private static final Set<String> DOCUMENT_NAMES =
            Set.of("README.md", "REFERENCE.md", "SCHEMA-CHANGES.md", "HANDLERS.md");
    private static final Set<String> SKIPPED_DIRECTORIES = Set.of("docs", "target", "node_modules");

    private static final Pattern FACT_ID = Pattern.compile("\\b[A-Z]{2,}(?:-[A-Z][A-Z0-9]*)+-\\d+\\b");
    private static final Pattern TRACKER_LABELLED =
            Pattern.compile("\\b(?:Task|Issue|MR|Merge request)\\s*[#!]\\d+|\\b(?:Task|Issue)\\s+\\d{3,}\\b");
    private static final Pattern TRACKER_BARE = Pattern.compile("(?<![\\w&/(])#\\d{3,5}\\b");
    private static final Pattern VERSION_V = Pattern.compile("\\bv\\d+\\.\\d+(?:\\.\\d+)?\\b");
    private static final Pattern VERSION_PHRASE = Pattern.compile(
            "(?i)\\b(?:since|added in|new in|introduced in|available from|changed in|removed in|deprecated in)"
                    + "\\s+(?:version\\s+)?\\d+\\.\\d+|\\b\\d+\\.\\d+(?:\\.\\d+)?\\s+"
                    + "(?:adds|added|introduces|introduced|brings)\\b");

    private static final Pattern LINK = Pattern.compile("\\]\\(<?([^)\\s>]+)>?(?:\\s+\"[^\"]*\")?\\)");
    private static final Pattern HEADING = Pattern.compile("^ {0,3}#{1,6}\\s+(.*?)(?:\\s+#+)?\\s*$");
    private static final Pattern HTML_ANCHOR = Pattern.compile("<a\\s[^>]*?(?:id|name)=\"([^\"]+)\"");
    private static final Pattern SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:.*");
    private static final Pattern VERSION_VALUE = Pattern.compile(
            "<kekrop\\.version>\\s*([^<\\s]+)\\s*</kekrop\\.version>|\\bkekrop\\.version\\s*=\\s*([\\w.\\-]+)");
    private static final Pattern REVISION = Pattern.compile("<revision>\\s*([^<\\s]+)\\s*</revision>");
    private static final Pattern RELEASE = Pattern.compile("\\d+\\.\\d+\\.\\d+");
    private static final Pattern ANNOTATION =
            Pattern.compile("(?m)\\bpublic\\s+(?:(?:static|abstract)\\s+)*@interface\\s+(\\w+)");

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--self-test")) {
            selfTest();
            return;
        }
        boolean printShown = args.length == 2 && args[0].equals("--shown-version");
        if (args.length != 1 && !printShown) {
            System.err.println("usage: java CheckReadmes.java <repo-root> | --self-test | --shown-version <repo-root>");
            System.exit(2);
        }
        Path root = Path.of(args[args.length - 1]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(root.resolve("pom.xml"))) {
            System.err.println("not a repository root (no pom.xml): " + root);
            System.exit(2);
        }
        if (printShown) {
            Optional<String> shown = shownRelease(root);
            if (shown.isEmpty()) {
                System.err.println("the documents show no single released kekrop.version: "
                        + shownVersions(findDocuments(root)));
                System.exit(1);
            }
            System.out.println(shown.get());
            return;
        }
        Report report = check(root);
        if (report.failures().isEmpty()) {
            System.out.println("CheckReadmes OK: " + report.documents() + " document(s), " + report.modules()
                    + " published module(s), " + report.annotations() + " annotation(s) checked.");
            return;
        }
        report.failures().forEach(f -> System.out.println("FAIL " + f));
        System.out.println("CheckReadmes FAILED: " + report.failures().size() + " problem(s).");
        System.exit(1);
    }

    private record Report(List<String> failures, int documents, int modules, int annotations) {
    }

    /** One document: its path relative to the root (forward slashes), its absolute path and its lines. */
    private record Doc(String name, Path path, List<String> lines) {
    }

    /** Runs every rule over the tree and returns the failures; changes nothing. */
    static Report check(Path root) throws IOException {
        List<String> failures = new ArrayList<>();
        List<Doc> docs = findDocuments(root);
        Map<Path, Set<String>> anchors = new HashMap<>();
        for (Doc doc : docs) {
            checkLeaks(doc, failures);
            checkLinks(root, doc, anchors, failures);
        }
        Map<String, Integer> counts = checkAnnotations(root, docs, failures);
        checkVersions(root, docs, failures);
        checkExample(root, docs, failures);
        return new Report(failures, docs.size(), counts.size(),
                counts.values().stream().mapToInt(Integer::intValue).sum());
    }

    private static List<Doc> findDocuments(Path root) throws IOException {
        List<Doc> docs = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                String name = dir.getFileName() == null ? "" : dir.getFileName().toString();
                boolean skip = !dir.equals(root) && (name.startsWith(".") || SKIPPED_DIRECTORIES.contains(name));
                return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (DOCUMENT_NAMES.contains(file.getFileName().toString())) {
                    docs.add(new Doc(relative(root, file), file, readLines(file)));
                }
                return FileVisitResult.CONTINUE;
            }
        });
        docs.sort((a, b) -> a.name().compareTo(b.name()));
        return docs;
    }

    private static List<String> readLines(Path file) throws IOException {
        return List.of(Files.readString(file, StandardCharsets.UTF_8).split("\\R", -1));
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    private static boolean fence(String line) {
        String t = line.stripLeading();
        return t.startsWith("```") || t.startsWith("~~~");
    }

    private static String withoutInlineCode(String line) {
        return line.replaceAll("`[^`]*`", "x");
    }

    // ---- [leak] ----------------------------------------------------------------------------------

    private static void checkLeaks(Doc doc, List<String> failures) {
        boolean inFence = false;
        for (int i = 0; i < doc.lines().size(); i++) {
            String line = doc.lines().get(i);
            if (fence(line)) {
                inFence = !inFence;
                continue;
            }
            String where = doc.name() + ":" + (i + 1);
            report(failures, "leak", where, "a fact ID", FACT_ID, line);
            report(failures, "leak", where, "a tracker number", TRACKER_LABELLED, line);
            report(failures, "leak", where, "a version-history passage", VERSION_V, line);
            report(failures, "leak", where, "a version-history passage", VERSION_PHRASE, line);
            if (!inFence) {
                report(failures, "leak", where, "a tracker number", TRACKER_BARE, withoutInlineCode(line));
            }
        }
    }

    private static void report(List<String> failures, String rule, String where, String what, Pattern pattern,
                               String text) {
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            failures.add("[" + rule + "] " + where + ": " + what + " '" + m.group() + "'");
        }
    }

    // ---- [link] and [anchor] ---------------------------------------------------------------------

    private static void checkLinks(Path root, Doc doc, Map<Path, Set<String>> anchors, List<String> failures)
            throws IOException {
        boolean inFence = false;
        for (int i = 0; i < doc.lines().size(); i++) {
            String line = doc.lines().get(i);
            if (fence(line)) {
                inFence = !inFence;
                continue;
            }
            if (inFence) {
                continue;
            }
            Matcher m = LINK.matcher(withoutInlineCode(line));
            while (m.find()) {
                String link = m.group(1);
                if (SCHEME.matcher(link).matches()) {
                    continue;
                }
                String where = doc.name() + ":" + (i + 1);
                int hash = link.indexOf('#');
                String pathPart = hash < 0 ? link : link.substring(0, hash);
                String fragment = hash < 0 ? "" : link.substring(hash + 1);
                int query = pathPart.indexOf('?');
                if (query >= 0) {
                    pathPart = pathPart.substring(0, query);
                }
                pathPart = pathPart.replace("%20", " ");
                Path target;
                if (pathPart.isEmpty()) {
                    target = doc.path();
                } else if (pathPart.startsWith("/")) {
                    target = root.resolve(pathPart.substring(1)).normalize();
                } else {
                    target = doc.path().getParent().resolve(pathPart).normalize();
                }
                if (!Files.exists(target)) {
                    failures.add("[link] " + where + ": '" + link + "' points at nothing");
                    continue;
                }
                if (!fragment.isEmpty() && Files.isRegularFile(target) && target.toString().endsWith(".md")) {
                    Set<String> known = anchors.computeIfAbsent(target, CheckReadmes::anchorsOf);
                    if (!known.contains(fragment.toLowerCase(Locale.ROOT))) {
                        failures.add("[anchor] " + where + ": '" + link + "' names no heading of "
                                + relative(root, target));
                    }
                }
            }
        }
    }

    /** The anchors of a Markdown file: GitHub's heading slugs (duplicates numbered) and HTML id/name attributes. */
    private static Set<String> anchorsOf(Path file) {
        Set<String> out = new LinkedHashSet<>();
        Map<String, Integer> seen = new HashMap<>();
        try {
            boolean inFence = false;
            for (String line : readLines(file)) {
                if (fence(line)) {
                    inFence = !inFence;
                    continue;
                }
                if (inFence) {
                    continue;
                }
                Matcher h = HEADING.matcher(line);
                if (h.matches()) {
                    String slug = slug(h.group(1));
                    int n = seen.merge(slug, 1, Integer::sum) - 1;
                    out.add(n == 0 ? slug : slug + "-" + n);
                }
                Matcher a = HTML_ANCHOR.matcher(line);
                while (a.find()) {
                    out.add(a.group(1).toLowerCase(Locale.ROOT));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + file, e);
        }
        return out;
    }

    static String slug(String heading) {
        String text = heading.replaceAll("\\[([^\\]]*)]\\([^)]*\\)", "$1").replaceAll("<[^>]+>", "")
                .strip().toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder();
        text.codePoints().forEach(cp -> {
            if (Character.isLetterOrDigit(cp) || cp == '_' || cp == '-') {
                out.appendCodePoint(cp);
            } else if (cp == ' ') {
                out.append('-');
            }
        });
        return out.toString();
    }

    // ---- [readme] and [annotation] ---------------------------------------------------------------

    /** Returns the number of public annotations found, per published module. */
    private static Map<String, Integer> checkAnnotations(Path root, List<Doc> docs, List<String> failures)
            throws IOException {
        Map<String, Doc> byName = new HashMap<>();
        docs.forEach(d -> byName.put(d.name(), d));
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String module : publishedModules(root)) {
            Doc readme = byName.get(module + "/README.md");
            if (readme == null) {
                failures.add("[readme] " + module + ": a published module has no README.md");
            }
            List<String> annotations = annotationsOf(root.resolve(module).resolve("src/main/java"));
            counts.put(module, annotations.size());
            if (readme == null) {
                continue;
            }
            String text = namedText(root, readme);
            for (String name : annotations) {
                Pattern named = Pattern.compile("@" + name + "\\b|`" + name + "`");
                if (!named.matcher(text).find()) {
                    failures.add("[annotation] " + module + ": @" + name
                            + " is not named in the README or in a file of the module it links");
                }
            }
        }
        return counts;
    }

    /** The README text plus the text of every Markdown file of the module folder that the README links. */
    private static String namedText(Path root, Doc readme) throws IOException {
        StringBuilder text = new StringBuilder(String.join("\n", readme.lines()));
        Path folder = readme.path().getParent();
        Set<Path> linked = new TreeSet<>();
        for (String line : readme.lines()) {
            Matcher m = LINK.matcher(line);
            while (m.find()) {
                String link = m.group(1);
                int hash = link.indexOf('#');
                String pathPart = hash < 0 ? link : link.substring(0, hash);
                if (pathPart.isEmpty() || SCHEME.matcher(pathPart).matches() || !pathPart.endsWith(".md")) {
                    continue;
                }
                Path target = folder.resolve(pathPart).normalize();
                if (target.startsWith(folder) && !target.equals(readme.path()) && Files.isRegularFile(target)) {
                    linked.add(target);
                }
            }
        }
        for (Path file : linked) {
            text.append('\n').append(Files.readString(file, StandardCharsets.UTF_8));
        }
        return text.toString();
    }

    private static List<String> annotationsOf(Path sources) throws IOException {
        List<String> names = new ArrayList<>();
        if (!Files.isDirectory(sources)) {
            return names;
        }
        try (Stream<Path> files = Files.walk(sources)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).sorted().toList()) {
                String code = Files.readString(file, StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "");
                Matcher m = ANNOTATION.matcher(code);
                while (m.find()) {
                    names.add(m.group(1));
                }
            }
        }
        return names;
    }

    /** The top-level modules of the root pom that are published: no maven.deploy.skip of their own. */
    private static List<String> publishedModules(Path root) throws IOException {
        String pom = Files.readString(root.resolve("pom.xml"), StandardCharsets.UTF_8)
                .replaceAll("(?s)<!--.*?-->", "").replaceAll("(?s)<profiles>.*?</profiles>", "");
        List<String> modules = new ArrayList<>();
        Matcher m = Pattern.compile("<module>\\s*([^<\\s]+)\\s*</module>").matcher(pom);
        while (m.find()) {
            Path modulePom = root.resolve(m.group(1)).resolve("pom.xml");
            String text = Files.isRegularFile(modulePom)
                    ? Files.readString(modulePom, StandardCharsets.UTF_8).replaceAll("(?s)<!--.*?-->", "") : "";
            if (!Pattern.compile("<maven\\.deploy\\.skip>\\s*true\\s*<").matcher(text).find()) {
                modules.add(m.group(1));
            }
        }
        return modules;
    }

    // ---- [version] -------------------------------------------------------------------------------

    /** Every kekrop.version value the documents show, with the places (file:line) it stands in. */
    private static Map<String, Set<String>> shownVersions(List<Doc> docs) {
        Map<String, Set<String>> shownIn = new LinkedHashMap<>();
        for (Doc doc : docs) {
            for (int i = 0; i < doc.lines().size(); i++) {
                Matcher m = VERSION_VALUE.matcher(doc.lines().get(i));
                while (m.find()) {
                    String value = m.group(1) != null ? m.group(1) : m.group(2);
                    shownIn.computeIfAbsent(value, k -> new TreeSet<>()).add(doc.name() + ":" + (i + 1));
                }
            }
        }
        return shownIn;
    }

    /** The answer of --shown-version: present only when the documents show exactly one value and it is a release. */
    static Optional<String> shownRelease(Path root) throws IOException {
        Set<String> shown = shownVersions(findDocuments(root)).keySet();
        return shown.size() == 1
                ? shown.stream().filter(value -> RELEASE.matcher(value).matches()).findFirst()
                : Optional.empty();
    }

    /** Compares two released x.y.z versions part by part, as numbers: 0.9.0 is older than 0.46.0. */
    private static int compareReleases(String left, String right) {
        String[] a = left.split("\\.");
        String[] b = right.split("\\.");
        for (int i = 0; i < 3; i++) {
            int order = new BigInteger(a[i]).compareTo(new BigInteger(b[i]));
            if (order != 0) {
                return order;
            }
        }
        return 0;
    }

    private static void checkVersions(Path root, List<Doc> docs, List<String> failures) throws IOException {
        Map<String, Set<String>> shownIn = shownVersions(docs);
        if (shownIn.isEmpty()) {
            failures.add("[version] no document shows a kekrop.version value");
            return;
        }
        shownIn.forEach((value, where) -> {
            if (!RELEASE.matcher(value).matches()) {
                failures.add("[version] " + where.iterator().next() + ": kekrop.version '" + value
                        + "' is not a released x.y.z");
            }
        });
        if (shownIn.size() > 1) {
            failures.add("[version] the documents show " + shownIn.size() + " different kekrop.version values; "
                    + "one value must stand everywhere: " + shownIn);
        }
        // On a build of a release (the root <revision> is not a SNAPSHOT) the documents name that release or an older
        // one: they show the newest version on Maven Central, and a release that is not sent there leaves them alone.
        Matcher revision = REVISION.matcher(Files.readString(root.resolve("pom.xml"), StandardCharsets.UTF_8));
        if (!revision.find() || !RELEASE.matcher(revision.group(1)).matches()) {
            return;
        }
        String built = revision.group(1);
        shownIn.forEach((value, where) -> {
            if (RELEASE.matcher(value).matches() && compareReleases(value, built) > 0) {
                Set<String> files = new TreeSet<>();
                where.forEach(place -> files.add(place.substring(0, place.lastIndexOf(':'))));
                failures.add("[version] the root pom builds release " + built + " but the documents show the newer "
                        + value + ", which can not be on Maven Central yet; lower kekrop.version to " + built
                        + " or to the newest version on Maven Central in: " + String.join(", ", files));
            }
        });
    }

    // ---- [example] -------------------------------------------------------------------------------

    /** The sandboxes that run the root README's examples: the route example, then the handler example. */
    private static final List<String> EXAMPLE_SANDBOXES =
            List.of("kekrop-web-e2e/src/it/readme-app", "kekrop-maven-plugin/src/it/answer-handler-example");
    private static final String POM_SANDBOX = EXAMPLE_SANDBOXES.get(0);
    private static final Pattern FENCED_BLOCK = Pattern.compile("(?ms)^[ \\t]*```(\\w*)[ \\t]*\\R(.*?)^[ \\t]*```");
    private static final Pattern POM_PIECE = Pattern.compile(
            "(?s)<dependency>.*?</dependency>|<plugin>.*?</plugin>|<kekrop\\.version>[^<]*</kekrop\\.version>");
    private static final Pattern POM_VERSION = Pattern.compile("<kekrop\\.version>[^<]*</kekrop\\.version>");
    private static final String BUILD_VERSION = "<kekrop.version>@project.version@</kekrop.version>";
    private static final Pattern DECLARATION = Pattern.compile("\\b(?:class|interface|record|enum)\\s+(\\w+)");
    private static final Pattern PACKAGE_LINE = Pattern.compile("(?m)^package\\s+[\\w.]+;[ \\t]*\\R?");

    private static String collapse(String text) {
        return text.replaceAll("\\s+", " ").strip();
    }

    private static void checkExample(Path root, List<Doc> docs, List<String> failures) throws IOException {
        Doc readme = docs.stream().filter(d -> d.name().equals("README.md")).findFirst().orElse(null);
        if (readme == null) {
            failures.add("[example] the root README.md does not exist");
            return;
        }
        for (String sandbox : EXAMPLE_SANDBOXES) {
            if (!Files.isDirectory(root.resolve(sandbox))) {
                failures.add("[example] the sandbox " + sandbox + " of a README example is missing");
                return;
            }
        }
        Map<String, List<String>> blocks = new LinkedHashMap<>();
        Matcher m = FENCED_BLOCK.matcher(String.join("\n", readme.lines()));
        while (m.find()) {
            blocks.computeIfAbsent(m.group(1), k -> new ArrayList<>()).add(m.group(2));
        }

        // Each Java block is one file: the sandbox file named after the type it declares must equal it.
        List<String> java = blocks.getOrDefault("java", List.of());
        if (java.isEmpty()) {
            failures.add("[example] README.md has no Java block");
        }
        for (String block : java) {
            String code = block.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
            Matcher declared = DECLARATION.matcher(code);
            if (!declared.find()) {
                failures.add("[example] README.md: a Java block declares no type: '" + abbreviate(collapse(block)) + "'");
                continue;
            }
            String type = declared.group(1);
            List<Path> files = new ArrayList<>();
            for (String sandbox : EXAMPLE_SANDBOXES) {
                try (Stream<Path> walk = Files.walk(root.resolve(sandbox))) {
                    walk.filter(f -> f.getFileName().toString().equals(type + ".java")).sorted().forEach(files::add);
                }
            }
            if (files.isEmpty()) {
                failures.add("[example] README.md: " + type + " has no file " + type + ".java in the sandboxes");
                continue;
            }
            String wanted = collapse(block);
            boolean equal = false;
            for (Path file : files) {
                String text = PACKAGE_LINE.matcher(Files.readString(file, StandardCharsets.UTF_8)).replaceAll("");
                equal |= collapse(text).equals(wanted);
            }
            if (!equal) {
                failures.add("[example] README.md: " + type + " differs from " + relative(root, files.get(0))
                        + ": '" + abbreviate(wanted) + "'");
            }
        }

        Path pom = root.resolve(POM_SANDBOX).resolve("pom.xml");
        String pomText = Files.isRegularFile(pom) ? collapse(Files.readString(pom, StandardCharsets.UTF_8)) : "";
        List<String> properties = blocks.getOrDefault("properties", List.of());
        Path propertiesFile = root.resolve(POM_SANDBOX).resolve("src/main/resources/kekrop.properties");
        if (properties.isEmpty()) {
            failures.add("[example] README.md has no properties block");
        } else if (!Files.isRegularFile(propertiesFile)
                || !collapse(Files.readString(propertiesFile, StandardCharsets.UTF_8))
                        .equals(collapse(properties.get(0)))) {
            failures.add("[example] README.md: the kekrop.properties block differs from the sandbox file");
        }
        List<String> xml = blocks.getOrDefault("xml", List.of());
        if (xml.isEmpty()) {
            failures.add("[example] README.md has no pom block");
        } else {
            Matcher piece = POM_PIECE.matcher(xml.get(0));
            while (piece.find()) {
                String text = collapse(POM_VERSION.matcher(piece.group())
                        .replaceAll(Matcher.quoteReplacement(BUILD_VERSION)));
                if (!pomText.contains(text)) {
                    failures.add("[example] README.md: the pom block differs from " + POM_SANDBOX + "/pom.xml: '"
                            + abbreviate(text) + "'");
                }
            }
        }
    }

    private static String abbreviate(String text) {
        return text.length() <= 70 ? text : text.substring(0, 70) + "...";
    }

    // ---- self-test -------------------------------------------------------------------------------

    private static final String POM = """
            <project>
              <modules>
                <module>mod-a</module>
                <module>mod-skip</module>
              </modules>
              <profiles><profile><modules><module>mod-e2e</module></modules></profile></profiles>
            </project>
            """;

    private static final String SANDBOX = EXAMPLE_SANDBOXES.get(0);
    private static final String HANDLER_SANDBOX = EXAMPLE_SANDBOXES.get(1);

    private static final String BOOK = """
            import a.Table;

            @Table                         // a table
            public class Book {
                String t;
            }
            """;

    private static final String VIEW = """
            public record View(long id) {
            }
            """;

    private static final String MAIN = """
            public final class Main {

                public static void main(String[] args) {
                }
            }
            """;

    private static final String MARK = """
            @Trigger
            public @interface Mark {
            }
            """;

    private static final String ROOT_README = "# Root\n\n```java\n" + BOOK + "```\n\n```java\n" + VIEW + "```\n\n"
            + """
            ```xml
            <kekrop.version>1.2.3</kekrop.version>
            <dependency>
              <artifactId>a</artifactId>
            </dependency>
            <plugin>
              <artifactId>p</artifactId>   <!-- note -->
            </plugin>
            ```

            ```properties
            a=b
            ```

            """
            + "```java\n" + MAIN + "```\n\n```java\n" + MARK + "```\n\n[a](mod-a/README.md)\n";

    private static final String SANDBOX_POM = """
            <project>
              <kekrop.version>@project.version@</kekrop.version>
              <dependency>
                <artifactId>a</artifactId>
              </dependency>
              <dependency>
                <artifactId>own-test-dependency</artifactId>
              </dependency>
              <plugin>
                <artifactId>p</artifactId> <!-- note -->
              </plugin>
            </project>
            """;

    private static final String README = """
            # Module A

            Put this in your pom: `<kekrop.version>1.2.3</kekrop.version>`

            ```xml
            <kekrop.version>1.2.3</kekrop.version>
            ```

            ## Usage

            | Annotation | Does |
            |---|---|
            | `@Seen` | one thing |
            | `@Gone` | another |

            See [the reference](REFERENCE.md#details), [usage](#usage) and [the root](../README.md).
            """;

    private static void write(Path root, String name, String content) throws IOException {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    /** The good fixture: a published module with two annotations, one skipped module, one profile module. */
    private static void goodTree(Path root) throws IOException {
        write(root, "pom.xml", POM);
        write(root, "README.md", ROOT_README);
        write(root, SANDBOX + "/pom.xml", SANDBOX_POM);
        write(root, SANDBOX + "/src/main/java/p/Book.java", "package p;\n\n" + BOOK);
        write(root, SANDBOX + "/src/main/java/p/View.java", "package p;\n\n" + VIEW);
        write(root, SANDBOX + "/src/main/java/p/Main.java", "package p;\n\n" + MAIN);
        write(root, SANDBOX + "/src/main/resources/kekrop.properties", "a=b\n");
        write(root, HANDLER_SANDBOX + "/src/main/java/p/Mark.java", "package p;\n\n" + MARK);
        write(root, "mod-a/pom.xml", "<project></project>");
        write(root, "mod-a/README.md", README);
        write(root, "mod-a/REFERENCE.md", "# Reference\n\n## Details\n\nMore.\n");
        write(root, "mod-a/src/main/java/p/Seen.java", "package p;\npublic @interface Seen {}\n");
        write(root, "mod-a/src/main/java/p/Gone.java", "package p;\n/** public @interface Fake */\n"
                + "public @interface Gone {}\n");
        write(root, "mod-skip/pom.xml", "<project><properties><maven.deploy.skip>true</maven.deploy.skip>"
                + "</properties></project>");
        write(root, "mod-skip/src/main/java/p/Hidden.java", "package p;\npublic @interface Hidden {}\n");
        write(root, "mod-e2e/pom.xml", "<project></project>");
        write(root, ".claude/vendored/README.md", "# Vendored\n\nFRAMEWORK-LOGGING-1 and Task #12 and v0.4.0.\n");
        write(root, "docs/fact.md", "# Fact\n\nWEB-HANDLER-IDEMPOTENT-1\n");
    }

    private static int cases;

    private static void selfTest() throws Exception {
        Path base = Files.createTempDirectory("check-readmes-selftest");
        try {
            expectClean(base, "the good fixture", root -> { });
            expectClean(base, "an annotation named only in a linked file of the module", root -> {
                write(root, "mod-a/README.md", README.replace("| `@Gone` | another |\n", ""));
                write(root, "mod-a/REFERENCE.md", "# Reference\n\n## Details\n\nThe `@Gone` annotation.\n");
            });
            expectClean(base, "an annotation name in a Javadoc comment is not an annotation", root ->
                    write(root, "mod-a/src/main/java/p/Fake.java", "package p;\n/** public @interface Nothing */\n"
                            + "class Fake {}\n"));
            expectClean(base, "an anchor-like #10 link and a link inside a fence", root ->
                    write(root, "mod-a/README.md", README + "\n## 10 things\n\n[ten](#10-things)\n\n"
                            + "```\n[x](missing.md) #1234\n```\n\n[web](https://example.com/a.md#nope)\n"));
            expectClean(base, "a heading with code and a duplicate heading", root ->
                    write(root, "mod-a/README.md", README + "\n## The `x` thing\n\n## Usage\n\n"
                            + "[a](#the-x-thing) [b](#usage-1)\n"));

            expectClean(base, "a README example in other whitespace, a sandbox pom with extra dependencies", root ->
                    write(root, "README.md", ROOT_README.replace("    String t;", "String   t;")));
            expectFail(base, "a README class that differs from its sandbox file", "[example] README.md: Book differs",
                    root -> write(root, "README.md", ROOT_README.replace("String t;", "String title;")));
            expectFail(base, "a README import that differs from the sandbox file", "[example] README.md: Book differs",
                    root -> write(root, "README.md", ROOT_README.replace("import a.Table;", "import b.Table;")));
            expectFail(base, "an extra member in the sandbox file", "[example] README.md: Book differs", root ->
                    write(root, SANDBOX + "/src/main/java/p/Book.java",
                            "package p;\n\n" + BOOK.replace("String t;", "String t;\n    String extra;")));
            expectFail(base, "a README type that differs from its sandbox file (a record)", "View differs", root ->
                    write(root, "README.md", ROOT_README.replace("long id", "long key")));
            expectFail(base, "a README block found only inside another sandbox file", "View has no file", root -> {
                Files.delete(root.resolve(SANDBOX + "/src/main/java/p/View.java"));
                write(root, SANDBOX + "/src/main/java/p/Book.java", "package p;\n\n" + BOOK + "\n" + VIEW);
            });
            expectFail(base, "a README main class that differs from the sandbox", "[example] README.md: Main differs",
                    root -> write(root, "README.md", ROOT_README.replace("String[] args) {", "String... args) {")));
            expectFail(base, "a README handler example that differs from its sandbox", "Mark differs", root ->
                    write(root, "README.md", ROOT_README.replace("@Trigger", "@Other")));
            expectFail(base, "a README properties block that differs from the sandbox", "the kekrop.properties block",
                    root -> write(root, "README.md", ROOT_README.replace("a=b", "a=c")));
            expectFail(base, "a README dependency that differs from the sandbox pom", "the pom block", root ->
                    write(root, "README.md", ROOT_README.replace("<artifactId>a</artifactId>",
                            "<artifactId>other</artifactId>")));
            expectFail(base, "a README plugin that differs from the sandbox pom", "the pom block", root ->
                    write(root, "README.md", ROOT_README.replace("<!-- note -->", "<!-- other note -->")));
            expectFail(base, "a sandbox pom whose version is not the build's", "the pom block", root ->
                    write(root, SANDBOX + "/pom.xml", SANDBOX_POM.replace("@project.version@", "1.2.3")));
            expectFail(base, "a missing sandbox", "[example] the sandbox", root ->
                    deleteTree(root.resolve(HANDLER_SANDBOX)));
            expectFail(base, "a root README without the example blocks", "[example] README.md has no", root ->
                    write(root, "README.md", "# Root\n\n<kekrop.version>1.2.3</kekrop.version>\n"));

            expectFail(base, "a published module without README", "[readme]", root ->
                    Files.delete(root.resolve("mod-a/README.md")));
            expectFail(base, "an annotation missing from the README", "[annotation] mod-a: @Gone", root ->
                    write(root, "mod-a/README.md", README.replace("| `@Gone` | another |\n", "")));
            expectFail(base, "an annotation named only in a file the README does not link", "@Gone", root -> {
                write(root, "mod-a/README.md", README.replace("| `@Gone` | another |\n", ""));
                write(root, "mod-a/OTHER.md", "The `@Gone` annotation.\n");
            });
            expectFail(base, "an annotation named only in a file of another module", "@Gone", root -> {
                write(root, "mod-a/README.md", README.replace("| `@Gone` | another |\n", "")
                        .replace("[the root](../README.md)", "[the root](../README.md) [x](../mod-skip/X.md)"));
                write(root, "mod-skip/X.md", "The `@Gone` annotation.\n");
            });
            expectFail(base, "an annotation whose name only starts like a named one", "@Gone", root ->
                    write(root, "mod-a/README.md", README.replace("`@Gone`", "`@GoneAway`")));
            for (String name : List.of("README.md", "mod-a/REFERENCE.md", "mod-a/SCHEMA-CHANGES.md", "HANDLERS.md")) {
                expectFail(base, "a fact ID in " + name, "[leak] " + name + ":", root ->
                        write(root, name, "# T\n\nSee WEB-HANDLER-IDEMPOTENT-1 for the rule.\n"));
            }
            expectFail(base, "a fact ID inside a code block", "[leak]", root ->
                    write(root, "mod-a/README.md", README + "\n```java\n// Pins DATABASE-E2E-SAMPLE-16\n```\n"));
            expectFail(base, "a labelled tracker number", "a tracker number 'Task #1052'", root ->
                    write(root, "mod-a/README.md", README + "\nDone in Task #1052.\n"));
            expectFail(base, "a merge request number", "a tracker number 'MR !12'", root ->
                    write(root, "mod-a/README.md", README + "\nSee MR !12.\n"));
            expectFail(base, "a bare tracker number in prose", "a tracker number '#1234'", root ->
                    write(root, "mod-a/README.md", README + "\nFixed by #1234.\n"));
            expectFail(base, "a v-prefixed version", "a version-history passage 'v0.4.0'", root ->
                    write(root, "mod-a/README.md", README + "\nv0.4.0 adds the thing.\n"));
            expectFail(base, "a 'since' passage", "a version-history passage", root ->
                    write(root, "mod-a/README.md", README + "\nAvailable since 0.4 only.\n"));
            expectFail(base, "an 'adds' passage with a bare version", "a version-history passage", root ->
                    write(root, "mod-a/README.md", README + "\n0.44.0 adds the thing.\n"));

            expectFail(base, "a link to a missing file", "[link] mod-a/README.md:", root ->
                    write(root, "mod-a/README.md", README + "\n[gone](NOPE.md)\n"));
            expectFail(base, "a link above the root", "[link]", root ->
                    write(root, "mod-a/README.md", README + "\n[gone](../../outside/README.md)\n"));
            expectFail(base, "a link to a missing anchor in the same file", "[anchor]", root ->
                    write(root, "mod-a/README.md", README + "\n[gone](#no-such-heading)\n"));
            expectFail(base, "a link to a missing anchor in another file", "[anchor]", root ->
                    write(root, "mod-a/README.md", README + "\n[gone](REFERENCE.md#no-such-heading)\n"));

            expectClean(base, "a release build whose revision is the documents' version", root ->
                    write(root, "pom.xml", POM.replace("<modules>", "<revision>1.2.3</revision><modules>")));
            expectClean(base, "a SNAPSHOT build of another version", root ->
                    write(root, "pom.xml", POM.replace("<modules>", "<revision>1.2.4-SNAPSHOT</revision><modules>")));
            expectClean(base, "a release build newer than the documents' version", root ->
                    write(root, "pom.xml", POM.replace("<modules>", "<revision>1.2.4</revision><modules>")));
            expectClean(base, "a release build newer by the number, not by the text (1.10.0 over 1.2.3)", root ->
                    write(root, "pom.xml", POM.replace("<modules>", "<revision>1.10.0</revision><modules>")));
            expectFail(base, "a release build older than the documents' version", "[version] the root pom", root ->
                    write(root, "pom.xml", POM.replace("<modules>", "<revision>1.2.2</revision><modules>")));
            expectFail(base, "a release build of 0.9.0 while the documents show 1.2.3",
                    "[version] the root pom",
                    root -> write(root, "pom.xml", POM.replace("<modules>", "<revision>0.9.0</revision><modules>")));
            expectFail(base, "two different kekrop.version values", "[version]", root ->
                    write(root, "README.md", "# Root\n\n<kekrop.version>1.2.4</kekrop.version>\n"));
            expectFail(base, "a SNAPSHOT kekrop.version", "[version]", root -> {
                write(root, "README.md", "# Root\n\n<kekrop.version>1.2.3-SNAPSHOT</kekrop.version>\n");
                write(root, "mod-a/README.md", README.replace("1.2.3", "1.2.3-SNAPSHOT"));
            });
            expectFail(base, "no kekrop.version at all", "[version] no document", root -> {
                write(root, "README.md", "# Root\n");
                write(root, "mod-a/README.md", README.replace("<kekrop.version>1.2.3</kekrop.version>", "none"));
            });

            expectShown(base, "one released version everywhere", Optional.of("1.2.3"), root -> { });
            expectShown(base, "two different released versions", Optional.empty(), root ->
                    write(root, "mod-a/REFERENCE.md", "<kekrop.version>1.2.4</kekrop.version>\n"));
            expectShown(base, "a single SNAPSHOT version", Optional.empty(), root -> {
                write(root, "README.md", "<kekrop.version>1.2.3-SNAPSHOT</kekrop.version>\n");
                write(root, "mod-a/README.md", "# Module A\n");
            });
            expectShown(base, "no version at all", Optional.empty(), root -> {
                write(root, "README.md", "# Root\n");
                write(root, "mod-a/README.md", "# Module A\n");
            });
        } finally {
            deleteTree(base);
        }
        System.out.println("CheckReadmes self-test OK: " + cases + " case(s): every rule passes a good tree and fails a bad one.");
    }

    private interface Mutation {
        void apply(Path root) throws IOException;
    }

    private static void expectClean(Path base, String label, Mutation mutation) throws Exception {
        List<String> failures = run(base, label, mutation);
        if (!failures.isEmpty()) {
            fail("expected a clean tree for '" + label + "' but got " + failures);
        }
        cases++;
    }

    private static void expectFail(Path base, String label, String fragment, Mutation mutation) throws Exception {
        List<String> failures = run(base, label, mutation);
        if (failures.stream().noneMatch(f -> f.contains(fragment))) {
            fail("expected a failure containing '" + fragment + "' for '" + label + "' but got " + failures);
        }
        cases++;
    }

    private static void expectShown(Path base, String label, Optional<String> expected, Mutation mutation)
            throws IOException {
        Path root = Files.createTempDirectory(base, "case");
        goodTree(root);
        mutation.apply(root);
        Optional<String> shown = shownRelease(root);
        if (!shown.equals(expected)) {
            fail("expected the shown version " + expected + " for '" + label + "' but got " + shown);
        }
        cases++;
    }

    private static List<String> run(Path base, String label, Mutation mutation) throws IOException {
        Path root = Files.createTempDirectory(base, "case");
        goodTree(root);
        mutation.apply(root);
        return check(root).failures();
    }

    private static void fail(String message) {
        System.err.println("CheckReadmes self-test FAILED: " + message);
        System.exit(1);
    }

    private static void deleteTree(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path p : files.sorted((a, b) -> b.compareTo(a)).toList()) {
                Files.delete(p);
            }
        }
    }
}
