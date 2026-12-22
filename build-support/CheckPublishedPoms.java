// Publication check - the published POMs must be self-contained (Task #1054). Run as a JDK
// single-file source program; it is NOT a compiled module and carries no business logic.
//
//     java build-support/CheckPublishedPoms.java <directory>   scan every POM under <directory>
//     java build-support/CheckPublishedPoms.java --self-test   prove the check both ways on a sandbox
//
// <directory> is a Maven repository layout produced by a deploy, e.g.
//
//     mvn -B -ntp deploy -DskipTests -DskipITs -Dinvoker.skip=true -Drevision=<version> \
//         -DaltDeploymentRepository=local::file:///<directory>
//     java build-support/CheckPublishedPoms.java <directory>
//
// It reads every `*.pom` file under <directory> (the POM as published, never a source pom.xml) and
// fails (exit 1, one `file:line` per offence) when a line contains
//
//   * `agent-core` (case-insensitive): the published parent chain or any text of it, e.g. a
//     <parent> naming com.kekrop-lab.agent-core:agent-core-parent, or a description/url inherited
//     from it;
//   * `localhost` (case-insensitive): the private GitLab instance (a deploy URL, a distributionManagement
//     block, a scm/url pointing at it).
//
// It also fails when <directory> holds no POM at all (a wrong path must never read as a pass).
// Exit codes: 0 clean, 1 offence found or no POM found, 2 usage error.
//
// The scan of a directory is not bound into `mvn verify`: the source POMs keep agent-core-parent, so it only
// makes sense over the output of a deploy, and no CI job runs it. Only `--self-test` runs on every build, as the
// `check-published-poms-self-test` execution in the `validate` phase of the root pom.

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

public final class CheckPublishedPoms {

    private static final String[] FORBIDDEN = {"agent-core", "localhost"};
    private static final String TAG = "[published-poms-check]";

    private CheckPublishedPoms() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 1 && args[0].equals("--self-test")) {
            selfTest();
            return;
        }
        if (args.length != 1) {
            System.err.println(TAG + " usage: CheckPublishedPoms <directory> | --self-test");
            System.exit(2);
        }
        Path dir = Paths.get(args[0]);
        if (!Files.isDirectory(dir)) {
            System.err.println(TAG + " not a directory: " + dir);
            System.exit(2);
        }
        List<String> offences = new ArrayList<>();
        int poms = scan(dir, offences);
        if (poms == 0) {
            System.err.println(TAG + " FAILED: no *.pom file under " + dir);
            System.exit(1);
        }
        if (!offences.isEmpty()) {
            offences.forEach(System.err::println);
            System.err.println(TAG + " FAILED: " + offences.size() + " offence(s) in " + poms
                    + " published POM(s); a published POM must name neither agent-core nor localhost");
            System.exit(1);
        }
        System.out.println(TAG + " OK: " + poms + " published POM(s) under " + dir
                + " contain neither agent-core nor localhost");
    }

    /** Scans every {@code *.pom} under {@code dir}; returns how many POMs were read. */
    private static int scan(Path dir, List<String> offences) throws IOException {
        List<Path> poms;
        try (Stream<Path> walk = Files.walk(dir)) {
            poms = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".pom"))
                    .sorted()
                    .toList();
        }
        for (Path pom : poms) {
            List<String> lines = Files.readAllLines(pom, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String lower = lines.get(i).toLowerCase(Locale.ROOT);
                for (String word : FORBIDDEN) {
                    if (lower.contains(word)) {
                        offences.add(TAG + " " + dir.relativize(pom) + ":" + (i + 1) + " contains '" + word + "'");
                    }
                }
            }
        }
        return poms.size();
    }

    private static void selfTest() throws IOException {
        Path root = Files.createTempDirectory("published-poms-self-test");
        try {
            Path good = Files.createDirectories(root.resolve("good"));
            Files.writeString(good.resolve("a.pom"), "<project><artifactId>a</artifactId></project>\n");
            List<String> offences = new ArrayList<>();
            if (scan(good, offences) != 1 || !offences.isEmpty()) {
                fail("a clean POM was reported");
            }
            Path bad = Files.createDirectories(root.resolve("bad"));
            Files.writeString(bad.resolve("b.pom"),
                    "<project>\n<parent><artifactId>agent-core-parent</artifactId></parent>\n"
                            + "<url>http://localhost:8929/x</url>\n</project>\n");
            offences.clear();
            scan(bad, offences);
            if (offences.size() != 2) {
                fail("expected 2 offences (agent-core, localhost), got " + offences.size());
            }
            Path empty = Files.createDirectories(root.resolve("empty"));
            offences.clear();
            if (scan(empty, offences) != 0) {
                fail("an empty directory was reported as holding POMs");
            }
            System.out.println(TAG + " self-test OK - the check passes a clean POM, flags agent-core and localhost, "
                    + "and sees an empty directory as zero POMs");
        } finally {
            try (Stream<Path> walk = Files.walk(root)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static void fail(String message) {
        System.err.println(TAG + " self-test FAILED: " + message);
        System.exit(1);
    }
}
