// Release-publication check (Task #1055): every published jar carries its sources, a real Javadoc and a PGP
// signature, and every deployed file is signed. A JDK single-file source program, NOT a compiled module; it
// carries no business logic.
//
//     java build-support/CheckPublishedArtifacts.java <repository-dir>             presence checks
//     java build-support/CheckPublishedArtifacts.java <repository-dir> --verify    plus `gpg --verify` of every signature
//     java build-support/CheckPublishedArtifacts.java --self-test                  prove the check both ways on a sandbox
//
// <repository-dir> is a Maven repository layout as written by a deploy, for example the result of
//     mvn -Prelease-artifacts,release-signing -DskipTests -Dinvoker.skip=true \
//         -DaltDeploymentRepository=local::file:<repository-dir> deploy
// with the signing key in MAVEN_GPG_KEY / MAVEN_GPG_PASSPHRASE (the release-signing profile of the root pom).
//
// In every version directory (one holding `<artifactId>-<version>.jar` or `.pom`):
//   * every deployed file except checksums and maven-metadata* has a non-empty `<file>.asc` signature;
//   * a main jar `<artifactId>-<version>.jar` has `-sources.jar` (holding at least one .java file) and
//     `-javadoc.jar` (holding an index.html, so a placeholder jar fails);
//   * with --verify, `gpg --batch --verify <file>.asc <file>` must succeed against the keyring of the
//     current GNUPGHOME (import the public key first).
// An empty repository directory is a failure too: it means nothing was deployed.

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class CheckPublishedArtifacts {

    private static final List<String> UNSIGNED_SUFFIXES = List.of(".asc", ".md5", ".sha1", ".sha256", ".sha512");

    public static void main(String[] args) throws IOException, InterruptedException {
        if (args.length == 1 && args[0].equals("--self-test")) {
            selfTest();
            return;
        }
        boolean verify = args.length == 2 && args[1].equals("--verify");
        if (args.length != 1 && !verify) {
            System.err.println("[published-artifacts] usage: CheckPublishedArtifacts <repository-dir> [--verify] | --self-test");
            System.exit(2);
            return;
        }
        Path root = Path.of(args[0]).toAbsolutePath().normalize();
        int[] counts = new int[2];
        List<String> problems = scan(root, verify, counts);
        if (problems.isEmpty()) {
            System.out.println("[published-artifacts] OK - " + counts[0] + " version directories, " + counts[1]
                    + " deployed files, each signed" + (verify ? " (gpg --verify passed)" : "") + "; every main jar"
                    + " has sources and Javadoc.");
            return;
        }
        System.err.println("[published-artifacts] FAILED - " + problems.size() + " problem(s) under " + root + ":");
        problems.stream().limit(40).forEach(p -> System.err.println("  " + p));
        if (problems.size() > 40) {
            System.err.println("  ... " + (problems.size() - 40) + " more");
        }
        System.exit(1);
    }

    /** Returns one entry per problem; counts[0] = version directories, counts[1] = signed-or-required files. */
    static List<String> scan(Path root, boolean verify, int[] counts) throws IOException, InterruptedException {
        List<String> problems = new ArrayList<>();
        List<Path> versionDirs = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isDirectory).sorted().forEach(dir -> {
                if (isVersionDir(dir)) {
                    versionDirs.add(dir);
                }
            });
        }
        if (versionDirs.isEmpty()) {
            problems.add(root + ": no deployed artifact found");
        }
        for (Path dir : versionDirs) {
            counts[0]++;
            String version = dir.getFileName().toString();
            String base = dir.getParent().getFileName() + "-" + version;
            List<Path> files = new ArrayList<>();
            try (Stream<Path> list = Files.list(dir)) {
                list.filter(Files::isRegularFile).sorted().forEach(files::add);
            }
            for (Path file : files) {
                String name = file.getFileName().toString();
                if (name.startsWith("maven-metadata") || UNSIGNED_SUFFIXES.stream().anyMatch(name::endsWith)) {
                    continue;
                }
                counts[1]++;
                Path sig = dir.resolve(name + ".asc");
                if (!Files.isRegularFile(sig) || Files.size(sig) == 0) {
                    problems.add(root.relativize(file) + ": no PGP signature (" + name + ".asc)");
                } else if (verify) {
                    String failure = gpgVerifyFailure(sig, file);
                    if (failure != null) {
                        problems.add(root.relativize(file) + ": gpg --verify failed: " + failure);
                    }
                }
            }
            if (Files.isRegularFile(dir.resolve(base + ".jar"))) {
                requireJarContent(root, dir.resolve(base + "-sources.jar"), ".java", "sources", problems);
                requireJarContent(root, dir.resolve(base + "-javadoc.jar"), "index.html", "Javadoc", problems);
            }
        }
        return problems;
    }

    private static boolean isVersionDir(Path dir) {
        if (dir.getParent() == null || dir.getParent().equals(dir)) {
            return false;
        }
        String base = dir.getParent().getFileName() + "-" + dir.getFileName();
        return Files.isRegularFile(dir.resolve(base + ".jar")) || Files.isRegularFile(dir.resolve(base + ".pom"));
    }

    private static void requireJarContent(Path root, Path jar, String entrySuffix, String what, List<String> problems)
            throws IOException {
        if (!Files.isRegularFile(jar)) {
            problems.add(root.relativize(jar) + ": missing " + what + " jar");
            return;
        }
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            boolean found = zip.stream().map(ZipEntry::getName).anyMatch(n -> n.endsWith(entrySuffix));
            if (!found) {
                problems.add(root.relativize(jar) + ": " + what + " jar holds no " + entrySuffix + " entry");
            }
        }
    }

    /** Returns null when {@code gpg --verify} accepts the signature, else the last line gpg printed. */
    private static String gpgVerifyFailure(Path sig, Path file) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder("gpg", "--batch", "--verify", sig.toString(), file.toString())
                .redirectErrorStream(true);
        // Git for Windows' gpg is an MSYS program: handed a "C:/..." GNUPGHOME by a native process (this
        // JVM) it reads it as a relative path. Give it the "/c/..." form.
        String home = System.getenv("GNUPGHOME");
        if (home != null && home.length() > 2 && Character.isLetter(home.charAt(0)) && home.charAt(1) == ':') {
            builder.environment().put("GNUPGHOME",
                    "/" + Character.toLowerCase(home.charAt(0)) + home.substring(2).replace('\\', '/'));
        }
        Process p = builder.start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        if (p.waitFor() == 0) {
            return null;
        }
        int cut = output.lastIndexOf('\n');
        return cut < 0 ? output : output.substring(cut + 1);
    }

    private static void selfTest() throws IOException, InterruptedException {
        Path sandbox = Files.createTempDirectory("published-artifacts-selftest");
        try {
            Path dir = Files.createDirectories(sandbox.resolve("org/example/lib/1.0"));
            writeJar(dir.resolve("lib-1.0.jar"), "a/B.class");
            writeJar(dir.resolve("lib-1.0-sources.jar"), "a/B.java");
            writeJar(dir.resolve("lib-1.0-javadoc.jar"), "index.html");
            Files.writeString(dir.resolve("lib-1.0.pom"), "<project/>", StandardCharsets.UTF_8);
            for (String f : List.of("lib-1.0.jar", "lib-1.0-sources.jar", "lib-1.0-javadoc.jar", "lib-1.0.pom")) {
                Files.writeString(dir.resolve(f + ".asc"), "-----BEGIN PGP SIGNATURE-----", StandardCharsets.UTF_8);
            }
            expect(scan(sandbox, false, new int[2]).isEmpty(), "a complete directory must pass");

            Files.delete(dir.resolve("lib-1.0-javadoc.jar.asc"));
            expect(scan(sandbox, false, new int[2]).size() == 1, "an unsigned Javadoc jar must fail");
            Files.writeString(dir.resolve("lib-1.0-javadoc.jar.asc"), "x", StandardCharsets.UTF_8);

            writeJar(dir.resolve("lib-1.0-javadoc.jar"), "placeholder.txt");
            expect(scan(sandbox, false, new int[2]).size() == 1, "a Javadoc jar without index.html must fail");
            writeJar(dir.resolve("lib-1.0-javadoc.jar"), "index.html");

            Files.delete(dir.resolve("lib-1.0-sources.jar"));
            expect(scan(sandbox, false, new int[2]).size() == 1, "a missing sources jar must fail");

            Path empty = Files.createDirectories(sandbox.resolve("empty"));
            expect(scan(empty, false, new int[2]).size() == 1, "an empty repository must fail");
        } finally {
            try (Stream<Path> walk = Files.walk(sandbox)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        System.out.println("[published-artifacts] self-test OK - the check fails on every missing piece and passes a complete set.");
    }

    private static void writeJar(Path jar, String entry) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new ZipEntry(entry));
            out.write(1);
            out.closeEntry();
        }
    }

    private static void expect(boolean condition, String message) {
        if (!condition) {
            System.err.println("[published-artifacts] self-test FAILED: " + message);
            System.exit(1);
        }
    }

    private CheckPublishedArtifacts() {
    }
}
