// Release check (Task #1053): the POMs and jars exactly as published carry the metadata Maven Central
// requires. It reads what `mvn deploy` wrote to a local directory, never the source POMs, so it sees
// the values after inheritance and after the flatten step. JDK single-file source program:
//
//     mvn -B -ntp -DskipTests -Dinvoker.skip=true -Drevision=<x.y.z> \
//         -DaltDeploymentRepository=local::file:<published-dir> deploy
//     java build-support/CheckPublishedMetadata.java <repo-root> <published-dir>   check published artifacts
//     java build-support/CheckPublishedMetadata.java --self-test                     prove the check on a sandbox
//
// The check itself needs a deployed directory, so it is run over the real published artifacts by the
// release publishing job (Task #1056), not by the ordinary `mvn verify`. The self-test needs nothing: it
// runs in the root POM's `validate` phase beside CheckRuntimeLogging, so the check cannot rot unnoticed.
//
// What is checked:
//   * no other module is there: a POM of an artifactId that is not a published module (one that sets maven.deploy.skip)
//     fails, so the directory holds exactly the published set;
//   * every published module has a POM and, unless its packaging is `pom`, its own jar, found by the
//     exact Maven repository file name `<artifactId>-<version>.jar` beside its POM (a jar of another
//     module whose name merely extends this one does not count). "Published module" = the root POM
//     plus every module of the root `<modules>` list whose own POM does not set `maven.deploy.skip`
//     (profile modules such as the e2e suites never publish);
//   * every published POM holds a non-empty name, description, url, licenses/license (name and url),
//     developers/developer (name) and scm (connection, developerConnection, url);
//   * the published values are the intended ones: a module description of its own (Maven inherits the
//     parent's, so a module equal to the root description lost its own), a module url that is
//     `<repository>/tree/master/<artifactId>` (Maven appends the artifactId to an inherited url, so the
//     check reads the published value), scm values equal to the exact expected strings, the Apache 2.0
//     license, the developer Andrei Lomakin, and no e-mail address anywhere in the POM (outside
//     comments; the "git@github.com" of the SSH scm URL is not an address);
//   * every jar in the directory (main, test-jar, any classifier) holds META-INF/LICENSE, byte-identical
//     to the root LICENSE file.
// Exit code 0 when everything holds, 1 otherwise; each failure is printed as one line.

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

public final class CheckPublishedMetadata {

    private static final String REPOSITORY = "https://github.com/kekrop-lab/kekrop-framework-java";
    private static final String ROOT_ID = "kekrop-framework";
    private static final String DEVELOPER = "Andrei Lomakin";
    private static final String LICENSE_NAME = "Apache License, Version 2.0";
    private static final String LICENSE_URL = "https://www.apache.org/licenses/LICENSE-2.0.txt";
    private static final String SCM_CONNECTION = "scm:git:https://github.com/kekrop-lab/kekrop-framework-java.git";
    private static final String SCM_DEVELOPER_CONNECTION = "scm:git:git@github.com:kekrop-lab/kekrop-framework-java.git";
    private static final String JAR_LICENSE_ENTRY = "META-INF/LICENSE";
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.-]+");

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--self-test")) {
            selfTest();
            return;
        }
        if (args.length != 2) {
            System.err.println("usage: java CheckPublishedMetadata.java <repo-root> <published-dir> | --self-test");
            System.exit(2);
        }
        Path repoRoot = Path.of(args[0]).toAbsolutePath().normalize();
        Path published = Path.of(args[1]).toAbsolutePath().normalize();
        if (!Files.isDirectory(published)) {
            System.err.println("not a directory: " + published);
            System.exit(2);
        }
        Result result = check(repoRoot, published);
        if (result.failures.isEmpty()) {
            System.out.println("CheckPublishedMetadata OK: " + result.poms + " POM(s) and " + result.jars
                    + " jar(s) checked, " + result.modules + " published module(s) all present.");
            return;
        }
        result.failures.forEach(f -> System.out.println("FAIL " + f));
        System.out.println("CheckPublishedMetadata FAILED: " + result.failures.size() + " problem(s).");
        System.exit(1);
    }

    private record Result(List<String> failures, int poms, int jars, int modules) {
    }

    /** Runs every check and returns the failures; touches nothing outside the two directories. */
    static Result check(Path repoRoot, Path published) throws Exception {
        List<String> failures = new ArrayList<>();
        byte[] license = Files.readAllBytes(repoRoot.resolve("LICENSE"));
        Set<String> expected = publishedArtifactIds(repoRoot);
        List<Path> poms = new ArrayList<>();
        List<Path> jars = new ArrayList<>();
        try (Stream<Path> files = Files.walk(published)) {
            files.filter(Files::isRegularFile).sorted().forEach(f -> {
                String n = f.getFileName().toString();
                if (n.endsWith(".pom")) {
                    poms.add(f);
                } else if (n.endsWith(".jar")) {
                    jars.add(f);
                }
            });
        }

        // The root description is what a module inherits when it has none of its own.
        String rootDescription = null;
        for (Path pom : poms) {
            Element project = parse(Files.readAllBytes(pom)).getDocumentElement();
            if (ROOT_ID.equals(text(project, "artifactId"))) {
                rootDescription = text(project, "description");
            }
        }

        Set<String> seen = new TreeSet<>();
        for (Path pom : poms) {
            seen.add(checkPom(pom, published, rootDescription, failures));
        }
        for (String id : expected) {
            if (!seen.contains(id)) {
                failures.add(id + ": no published POM found under " + published);
            }
        }
        for (String id : seen) {
            if (!expected.contains(id)) {
                failures.add(id + ": published but not a published module (a module with maven.deploy.skip, or a module not in the root modules list)");
            }
        }
        for (Path pom : poms) {
            Element project = parse(Files.readAllBytes(pom)).getDocumentElement();
            String packaging = text(project, "packaging");
            if ("pom".equals(packaging)) {
                continue;
            }
            String name = pom.getFileName().toString();
            Path jar = pom.resolveSibling(name.substring(0, name.length() - ".pom".length()) + ".jar");
            if (!Files.isRegularFile(jar)) {
                failures.add(published.relativize(pom).toString().replace('\\', '/') + ": its jar "
                        + jar.getFileName() + " is not published beside it");
            }
        }
        for (Path jar : jars) {
            checkJar(jar, license, published, failures);
        }
        return new Result(failures, poms.size(), jars.size(), expected.size());
    }

    /** The artifactIds that must be published: the root plus every default module without deploy.skip. */
    private static Set<String> publishedArtifactIds(Path repoRoot) throws Exception {
        Set<String> ids = new TreeSet<>();
        ids.add(ROOT_ID);
        Document root = parse(Files.readAllBytes(repoRoot.resolve("pom.xml")));
        NodeList modules = root.getDocumentElement().getElementsByTagName("module");
        for (int i = 0; i < modules.getLength(); i++) {
            Element module = (Element) modules.item(i);
            // Only the top-level <modules>, never the ones nested in a <profile>.
            if (!module.getParentNode().getParentNode().equals(root.getDocumentElement())) {
                continue;
            }
            String dir = module.getTextContent().trim();
            Document pom = parse(Files.readAllBytes(repoRoot.resolve(dir).resolve("pom.xml")));
            Element props = child(pom.getDocumentElement(), "properties");
            String skip = props == null ? null : text(props, "maven.deploy.skip");
            if (!"true".equals(skip)) {
                ids.add(dir);
            }
        }
        return ids;
    }

    /** Checks one published POM; returns its artifactId. */
    private static String checkPom(Path file, Path published, String rootDescription, List<String> failures)
            throws Exception {
        byte[] bytes = Files.readAllBytes(file);
        Element project = parse(bytes).getDocumentElement();
        String id = text(project, "artifactId");
        String where = published.relativize(file).toString().replace('\\', '/');
        String label = (id == null ? where : id) + " (" + where + ")";
        if (id == null) {
            failures.add(label + ": no artifactId");
            return "?";
        }
        nonEmpty(failures, label, "name", text(project, "name"));
        String description = text(project, "description");
        nonEmpty(failures, label, "description", description);
        if (!id.equals(ROOT_ID) && description != null && description.equals(rootDescription)) {
            failures.add(label + ": description is inherited from the parent, the module has none of its own");
        }
        String url = text(project, "url");
        nonEmpty(failures, label, "url", url);
        String expectedUrl = id.equals(ROOT_ID) ? REPOSITORY : REPOSITORY + "/tree/master/" + id;
        if (url != null && !url.equals(expectedUrl)) {
            failures.add(label + ": url is '" + url + "', expected '" + expectedUrl + "'");
        }

        Element licenses = child(project, "licenses");
        Element license = licenses == null ? null : child(licenses, "license");
        if (license == null) {
            failures.add(label + ": no licenses/license");
        } else {
            nonEmpty(failures, label, "licenses/license/name", text(license, "name"));
            nonEmpty(failures, label, "licenses/license/url", text(license, "url"));
            if (!LICENSE_NAME.equals(text(license, "name")) || !LICENSE_URL.equals(text(license, "url"))) {
                failures.add(label + ": license is not Apache 2.0 (" + LICENSE_NAME + ", " + LICENSE_URL + ")");
            }
        }

        Element developers = child(project, "developers");
        Element developer = developers == null ? null : child(developers, "developer");
        if (developer == null) {
            failures.add(label + ": no developers/developer");
        } else {
            nonEmpty(failures, label, "developers/developer/name", text(developer, "name"));
            if (!DEVELOPER.equals(text(developer, "name"))) {
                failures.add(label + ": developer name is not '" + DEVELOPER + "'");
            }
        }

        Element scm = child(project, "scm");
        if (scm == null) {
            failures.add(label + ": no scm");
        } else {
            scmValue(failures, label, scm, "connection", SCM_CONNECTION);
            scmValue(failures, label, scm, "developerConnection", SCM_DEVELOPER_CONNECTION);
            scmValue(failures, label, scm, "url", REPOSITORY);
        }

        // Comments are not published content, and the "git@github.com" user of an SSH scm URL is not an address.
        String content = new String(bytes, StandardCharsets.UTF_8).replaceAll("(?s)<!--.*?-->", "")
                .replace("git@github.com", "");
        if (EMAIL.matcher(content).find()) {
            failures.add(label + ": an e-mail address appears in the POM");
        }
        return id;
    }

    private static void scmValue(List<String> failures, String label, Element scm, String tag, String expected) {
        String v = text(scm, tag);
        nonEmpty(failures, label, "scm/" + tag, v);
        if (v != null && !v.isBlank() && !v.equals(expected)) {
            failures.add(label + ": scm/" + tag + " is '" + v + "', expected '" + expected
                    + "' (no appended module name, no other host)");
        }
    }

    private static void checkJar(Path jar, byte[] license, Path published, List<String> failures) throws IOException {
        String label = published.relativize(jar).toString().replace('\\', '/');
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(JAR_LICENSE_ENTRY);
            if (entry == null) {
                failures.add(label + ": no " + JAR_LICENSE_ENTRY);
                return;
            }
            byte[] actual = zip.getInputStream(entry).readAllBytes();
            if (!Arrays.equals(license, actual)) {
                failures.add(label + ": " + JAR_LICENSE_ENTRY + " differs from the root LICENSE");
            }
        }
    }

    private static void nonEmpty(List<String> failures, String label, String what, String value) {
        if (value == null || value.isBlank()) {
            failures.add(label + ": " + what + " is missing or empty");
        }
    }

    private static Document parse(byte[] bytes) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
    }

    /** The first direct child element with this tag name, or null. */
    private static Element child(Element parent, String tag) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals(tag)) {
                return e;
            }
        }
        return null;
    }

    /** The trimmed text of the first direct child element with this tag name, or null when absent. */
    private static String text(Element parent, String tag) {
        Element e = child(parent, tag);
        return e == null ? null : e.getTextContent().trim();
    }

    // ---------------------------------------------------------------------------------------------
    // Self-test: the check proven both ways on throwaway trees, on every build. One mutation per defect
    // kind named in the header, each applied to a fresh good tree and expected to be reported.
    // ---------------------------------------------------------------------------------------------

    private static final String FIXTURE_VERSION = "1.2.3";
    private static final String FIXTURE_LICENSE = "the license text\n";
    // kekrop-web and kekrop-web-core: the name of one extends the other, the prefix-match trap.
    private static final List<String> FIXTURE_MODULES = List.of("kekrop-web", "kekrop-web-core");

    private static void selfTest() throws Exception {
        Path sandbox = Files.createTempDirectory("published-metadata-selftest");
        try {
            List<String> failures = new ArrayList<>();
            int n = 0;

            // 1. A good tree passes (the skipped module is neither required nor checked).
            Path good = fixture(sandbox, n++);
            Result ok = check(sandbox.resolve("case-0/repo"), good);
            expect(failures, "a good tree passes: " + ok.failures, ok.failures.isEmpty());

            // 2. Each defect is reported, naming the problem.
            String[][] pomMutations = {
                    {"kekrop-web", "<name>Web</name>", "<name></name>", "name is missing or empty"},
                    {"kekrop-web", "<description>Web module.</description>", "", "description is missing or empty"},
                    {"kekrop-web", "<description>Web module.</description>",
                            "<description>Root.</description>", "description is inherited from the parent"},
                    {"kekrop-web", "/tree/master/kekrop-web</url>", "</url>", "url is"},
                    {"kekrop-web", "<url>" + REPOSITORY + "/tree/master/kekrop-web", "<url>https://example.org/x",
                            "url is"},
                    {"kekrop-web", "licenses>", "licenses-x>", "no licenses/license"},
                    {"kekrop-web", LICENSE_NAME, "MIT", "license is not Apache 2.0"},
                    {"kekrop-web", "developers>", "developers-x>", "no developers/developer"},
                    {"kekrop-web", "<name>" + DEVELOPER + "</name>", "<name>Someone Else</name>",
                            "developer name is not"},
                    {"kekrop-web", "scm>", "scm-x>", "no scm"},
                    {"kekrop-web", "<connection>" + SCM_CONNECTION + "</connection>", "<connection></connection>",
                            "scm/connection is missing or empty"},
                    {"kekrop-web", SCM_CONNECTION, SCM_CONNECTION.replace(".git", "/kekrop-web.git"),
                            "scm/connection is"},
                    {"kekrop-web", SCM_CONNECTION, "scm:git:https://evil.example/x/kekrop-lab/kekrop-framework-java.git",
                            "scm/connection is"},
                    {"kekrop-web", "<url>" + REPOSITORY + "</url>\n    </scm>",
                            "<url>" + REPOSITORY + "/kekrop-web</url>\n    </scm>", "scm/url is"},
                    {"kekrop-web", "<developer>", "<developer><email>a@b.org</email>", "e-mail address"},
                    {"kekrop-framework", "<name>Root</name>", "<name></name>", "name is missing or empty"}};
            for (String[] m : pomMutations) {
                Path published = fixture(sandbox, n);
                Path pom = pom(published, m[0]);
                String before = Files.readString(pom);
                String after = before.replace(m[1], m[2]);
                expect(failures, "mutation applies: " + m[1], !before.equals(after));
                Files.writeString(pom, after);
                expectFailure(failures, sandbox, n, published, m[3] + "  [" + m[1] + " -> " + m[2] + "]", m[3]);
                n++;
            }

            // 3. A missing POM, a missing jar, and the prefix trap: the jar of kekrop-web removed while
            // kekrop-web-core's stays must be reported.
            Path published = fixture(sandbox, n);
            Files.delete(pom(published, "kekrop-web-core"));
            expectFailure(failures, sandbox, n++, published, "missing POM", "kekrop-web-core: no published POM");

            published = fixture(sandbox, n);
            Files.delete(jar(published, "kekrop-web"));
            expectFailure(failures, sandbox, n++, published, "jar of kekrop-web removed, kekrop-web-core kept",
                    "kekrop-web-" + FIXTURE_VERSION + ".jar is not published");

            // 4. A jar without the license, with a changed one, and a classifier jar without it.
            published = fixture(sandbox, n);
            writeJar(jar(published, "kekrop-web-core"), null);
            expectFailure(failures, sandbox, n++, published, "jar without LICENSE", "no META-INF/LICENSE");

            published = fixture(sandbox, n);
            writeJar(jar(published, "kekrop-web-core"), "another text\n");
            expectFailure(failures, sandbox, n++, published, "jar with a changed LICENSE", "differs from the root");

            published = fixture(sandbox, n);
            Path tests = jar(published, "kekrop-web").resolveSibling("kekrop-web-" + FIXTURE_VERSION + "-tests.jar");
            writeJar(tests, null);
            expectFailure(failures, sandbox, n++, published, "classifier jar without LICENSE", "no META-INF/LICENSE");

            // 5. A module that sets maven.deploy.skip must not be in the published directory.
            published = fixture(sandbox, n);
            writePom(published, "kekrop-skipped", "Skipped", "A rig.", "jar", REPOSITORY + "/tree/master/kekrop-skipped");
            writeJar(jar(published, "kekrop-skipped"), FIXTURE_LICENSE);
            expectFailure(failures, sandbox, n++, published, "a deploy.skip module in the directory", "kekrop-skipped: published but not a published module");

            if (!failures.isEmpty()) {
                System.err.println("[published-metadata-check] SELF-TEST FAILED:");
                failures.forEach(f -> System.err.println("  " + f));
                System.exit(1);
            }
            System.out.println("[published-metadata-check] self-test OK - the check passes a good tree and "
                    + "reports each of " + (pomMutations.length + 6) + " defects.");
        } finally {
            try (Stream<Path> walk = Files.walk(sandbox)) {
                walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static void expectFailure(List<String> failures, Path sandbox, int n, Path published, String what,
            String expectedPart) throws Exception {
        Result r = check(sandbox.resolve("case-" + n + "/repo"), published);
        boolean named = r.failures.stream().anyMatch(f -> f.contains(expectedPart));
        expect(failures, "defect reported (" + what + ") with '" + expectedPart + "', got " + r.failures, named);
    }

    private static void expect(List<String> failures, String what, boolean holds) {
        if (!holds) {
            failures.add(what);
        }
    }

    /** Builds a good repo root and published directory for case {@code n}; returns the published directory. */
    private static Path fixture(Path sandbox, int n) throws IOException {
        Path repo = sandbox.resolve("case-" + n + "/repo");
        Path published = sandbox.resolve("case-" + n + "/published");
        Files.createDirectories(repo);
        Files.writeString(repo.resolve("LICENSE"), FIXTURE_LICENSE);
        StringBuilder modules = new StringBuilder();
        for (String m : FIXTURE_MODULES) {
            modules.append("<module>").append(m).append("</module>");
            Files.createDirectories(repo.resolve(m));
            Files.writeString(repo.resolve(m).resolve("pom.xml"), "<project></project>");
        }
        modules.append("<module>kekrop-skipped</module>");
        Files.createDirectories(repo.resolve("kekrop-skipped"));
        Files.writeString(repo.resolve("kekrop-skipped/pom.xml"),
                "<project><properties><maven.deploy.skip>true</maven.deploy.skip></properties></project>");
        Files.writeString(repo.resolve("pom.xml"), "<project><modules>" + modules + "</modules></project>");

        writePom(published, ROOT_ID, "Root", "Root.", "pom", REPOSITORY);
        for (String m : FIXTURE_MODULES) {
            String shortName = m.equals("kekrop-web") ? "Web" : "Web Core";
            String desc = m.equals("kekrop-web") ? "Web module." : "Web core module.";
            writePom(published, m, shortName, desc, "jar", REPOSITORY + "/tree/master/" + m);
            writeJar(jar(published, m), FIXTURE_LICENSE);
        }
        return published;
    }

    private static Path pom(Path published, String id) {
        return published.resolve("org/kekrop/framework").resolve(id).resolve(FIXTURE_VERSION)
                .resolve(id + "-" + FIXTURE_VERSION + ".pom");
    }

    private static Path jar(Path published, String id) {
        return pom(published, id).resolveSibling(id + "-" + FIXTURE_VERSION + ".jar");
    }

    private static void writePom(Path published, String id, String name, String description, String packaging,
            String url) throws IOException {
        Path file = pom(published, id);
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                <project>
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>org.kekrop.framework</groupId>
                    <artifactId>%s</artifactId>
                    <version>%s</version>
                    <packaging>%s</packaging>
                    <name>%s</name>
                    <description>%s</description>
                    <url>%s</url>
                    <licenses>
                        <license>
                            <name>%s</name>
                            <url>%s</url>
                        </license>
                    </licenses>
                    <developers>
                        <developer>
                            <name>%s</name>
                        </developer>
                    </developers>
                    <scm>
                        <connection>%s</connection>
                        <developerConnection>%s</developerConnection>
                        <url>%s</url>
                    </scm>
                </project>
                """.formatted(id, FIXTURE_VERSION, packaging, name, description, url, LICENSE_NAME, LICENSE_URL,
                DEVELOPER, SCM_CONNECTION, SCM_DEVELOPER_CONNECTION, REPOSITORY));
    }

    /** Writes a jar with one class-like entry and, when {@code license} is not null, META-INF/LICENSE. */
    private static void writeJar(Path file, String license) throws IOException {
        Files.createDirectories(file.getParent());
        try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("p/A.class"));
            zip.write(1);
            zip.closeEntry();
            if (license != null) {
                zip.putNextEntry(new ZipEntry(JAR_LICENSE_ENTRY));
                zip.write(license.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
    }
}
