// Build-time guard (FRAMEWORK-LOGGING-2): production code of a runtime module logs only through
// KekropLogger. Run as a JDK single-file source program from the root pom's `validate` phase via
// exec-maven-plugin, in the ordinary reactor `mvn verify`; it is NOT a compiled module and carries no
// business logic.
//
//     java build-support/CheckRuntimeLogging.java <repo-root>     scan the tree, fail on a violation
//     java build-support/CheckRuntimeLogging.java --self-test      prove the guard both ways on a sandbox
//
// A violation is any of these in the code (comments and string/char literals are blanked first, so a
// Javadoc mention or a message text never trips it) of `<module>/src/main/java/**/*.java`:
//   * System.out / System.err
//   * System.getLogger / System.Logger
//   * java.util.logging (import or qualified use)
//   * a logging framework used directly: SLF4J, Log4j2 / Log4j, commons-logging, JBoss logging
//
// Which modules are scanned: every top-level directory holding `src/main/java` EXCEPT the exempt ones
// below. Exempting by name (not listing the runtime modules) means a new runtime module is checked from
// its first commit, and a new build-time module fails loudly until it is added to EXEMPT_MODULES.
//   * kekrop-logger: the facade itself, the one place that reaches a backend (LOGGER-STRUCTURE-2);
//   * build-time code: kekrop-model, kekrop-bytecode, kekrop-engine, kekrop-maven-plugin and every
//     `*-handler` module log through EngineLog / the Maven log (LOGGER-STRUCTURE-3);
//   * kekrop-sample, kekrop-broken-sample: fixtures the build tests run against, never shipped.
// Test sources (`src/test`), `src/it` sandboxes, `target` and `.claude` are never scanned.
//
// Exempt signatures (exact file + exact code line, nothing wider): see EXEMPT_LINES.

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class CheckRuntimeLogging {

    private static final Set<String> EXEMPT_MODULES = Set.of(
            "kekrop-logger",
            "kekrop-model", "kekrop-bytecode", "kekrop-engine", "kekrop-maven-plugin",
            "kekrop-sample", "kekrop-broken-sample");

    private static final String HANDLER_SUFFIX = "-handler";

    /**
     * A forbidden use that an interface forces on a runtime module. The file is the repo-relative path
     * and the line is the whitespace-collapsed code of the one line: JDBC's {@code DataSource} mandates
     * the {@code java.util.logging.Logger} return type of {@code getParentLogger}. The line is the
     * first line of the signature as Spotless (google-java-format AOSP) wraps it at 100 columns; the
     * {@code throws} clause sits on the next line, which is not part of the match.
     */
    private record ExemptLine(String file, String code) {
    }

    private static final List<ExemptLine> EXEMPT_LINES = List.of(
            new ExemptLine(
                    "kekrop-database-core/src/main/java/org/kekrop/database/core/connection/ConnectionPool.java",
                    "public java.util.logging.@NotNull Logger getParentLogger()"),
            new ExemptLine(
                    "kekrop-database-testkit/src/main/java/org/kekrop/database/testkit/RetryingDataSource.java",
                    "public java.util.logging.@NotNull Logger getParentLogger()"));

    private record Rule(String name, Pattern pattern) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule("System.out / System.err", Pattern.compile("\\bSystem\\s*\\.\\s*(out|err)\\b")),
            new Rule("System.getLogger / System.Logger", Pattern.compile("\\bSystem\\s*\\.\\s*(getLogger|Logger)\\b")),
            new Rule("java.util.logging", Pattern.compile("\\bjava\\s*\\.\\s*util\\s*\\.\\s*logging\\b")),
            new Rule("SLF4J", Pattern.compile("\\borg\\s*\\.\\s*slf4j\\b")),
            new Rule("Log4j2", Pattern.compile("\\borg\\s*\\.\\s*apache\\s*\\.\\s*logging\\s*\\.\\s*log4j\\b")),
            new Rule("Log4j", Pattern.compile("\\borg\\s*\\.\\s*apache\\s*\\.\\s*log4j\\b")),
            new Rule("commons-logging", Pattern.compile("\\borg\\s*\\.\\s*apache\\s*\\.\\s*commons\\s*\\.\\s*logging\\b")),
            new Rule("JBoss logging", Pattern.compile("\\borg\\s*\\.\\s*jboss\\s*\\.\\s*logging\\b")));

    public static void main(String[] args) throws IOException {
        if (args.length == 1 && args[0].equals("--self-test")) {
            selfTest();
            return;
        }
        if (args.length != 1) {
            System.err.println("[runtime-logging-guard] usage: CheckRuntimeLogging <repo-root> | --self-test");
            System.exit(2);
            return;
        }
        Path root = Path.of(args[0]).toAbsolutePath().normalize();
        List<String> violations = scan(root);
        if (violations.isEmpty()) {
            System.out.println("[runtime-logging-guard] OK - no runtime module's production code logs "
                    + "other than through KekropLogger.");
            return;
        }
        System.err.println("[runtime-logging-guard] FAILED - production code of a runtime module must log only "
                + "through KekropLogger (FRAMEWORK-LOGGING-1); build-time modules and kekrop-logger are exempt:");
        for (String violation : violations) {
            System.err.println("  " + violation);
        }
        System.exit(1);
    }

    /** Returns one {@code file:line: text [rule]} entry per violation under {@code root}, sorted. */
    static List<String> scan(Path root) throws IOException {
        List<Path> files = new ArrayList<>();
        try (Stream<Path> modules = Files.list(root)) {
            for (Path module : (Iterable<Path>) modules.sorted()::iterator) {
                String name = module.getFileName().toString();
                if (!Files.isDirectory(module) || !name.startsWith("kekrop-") || isExempt(name)) {
                    continue;
                }
                Path sources = module.resolve("src/main/java");
                if (!Files.isDirectory(sources)) {
                    continue;
                }
                try (Stream<Path> walk = Files.walk(sources)) {
                    walk.filter(p -> p.toString().endsWith(".java") && Files.isRegularFile(p)).sorted()
                            .forEach(files::add);
                }
            }
        }
        List<String> violations = new ArrayList<>();
        for (Path file : files) {
            scanFile(root, file, violations);
        }
        return violations;
    }

    private static boolean isExempt(String moduleName) {
        return EXEMPT_MODULES.contains(moduleName) || moduleName.endsWith(HANDLER_SUFFIX);
    }

    private static void scanFile(Path root, Path file, List<String> violations) throws IOException {
        String rel = root.relativize(file).toString().replace('\\', '/');
        String[] lines = blankCommentsAndLiterals(Files.readString(file, StandardCharsets.UTF_8)).split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String code = lines[i].replaceAll("\\s+", " ").trim();
            if (isExemptLine(rel, code)) {
                continue;
            }
            for (Rule rule : RULES) {
                Matcher m = rule.pattern().matcher(lines[i]);
                if (m.find()) {
                    violations.add(rel + ":" + (i + 1) + ": " + code + "  [" + rule.name() + "]");
                }
            }
        }
    }

    private static boolean isExemptLine(String rel, String code) {
        for (ExemptLine exempt : EXEMPT_LINES) {
            if (exempt.file().equals(rel) && exempt.code().equals(code)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Replaces the content of comments, string literals, text blocks and char literals with spaces,
     * keeping every newline so a line number stays valid. Escapes inside a literal are honoured.
     */
    static String blankCommentsAndLiterals(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            char next = i + 1 < n ? source.charAt(i + 1) : '\0';
            if (c == '/' && next == '/') {
                while (i < n && source.charAt(i) != '\n') {
                    out.append(' ');
                    i++;
                }
            } else if (c == '/' && next == '*') {
                out.append("  ");
                i += 2;
                while (i < n && !(source.charAt(i) == '*' && i + 1 < n && source.charAt(i + 1) == '/')) {
                    out.append(source.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
                if (i < n) {
                    out.append("  ");
                    i += 2;
                }
            } else if (c == '"' && source.startsWith("\"\"\"", i)) {
                out.append("   ");
                i += 3;
                while (i < n && !source.startsWith("\"\"\"", i)) {
                    if (source.charAt(i) == '\\' && i + 1 < n) {
                        out.append(' ');
                        i++;
                    }
                    out.append(source.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
                if (i < n) {
                    out.append("   ");
                    i += 3;
                }
            } else if (c == '"' || c == '\'') {
                out.append(c);
                i++;
                while (i < n && source.charAt(i) != c && source.charAt(i) != '\n') {
                    if (source.charAt(i) == '\\' && i + 1 < n) {
                        out.append(' ');
                        i++;
                    }
                    out.append(' ');
                    i++;
                }
                if (i < n && source.charAt(i) == c) {
                    out.append(c);
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    // ---------------------------------------------------------------------------------------------
    // Self-test: the guard proven both ways on a throwaway tree, on every build.
    // ---------------------------------------------------------------------------------------------

    private static void selfTest() throws IOException {
        Path sandbox = Files.createTempDirectory("runtime-logging-guard-selftest");
        try {
            List<String> failures = new ArrayList<>();

            // 1. A clean runtime module passes; a mention in a comment, a Javadoc or a string does not count.
            write(sandbox, "kekrop-fake-runtime/src/main/java/p/Clean.java", """
                    package p;
                    /** Mentions System.out and java.util.logging in a Javadoc only. */
                    class Clean {
                        // System.err in a line comment
                        String text = "System.out.println and org.slf4j.Logger in a string";
                        char quote = '"';
                        void run() { /* System.out.println("x"); */ }
                    }
                    """);
            expect(failures, "a clean runtime module", scan(sandbox).isEmpty());

            // 2. A forbidden call in a runtime module's src/main fails, and the message names the file.
            write(sandbox, "kekrop-fake-runtime/src/main/java/p/Bad.java", """
                    package p;
                    class Bad {
                        void run() { System.out.println("x"); }
                    }
                    """);
            List<String> bad = scan(sandbox);
            expect(failures, "System.out in a runtime module is reported with its file and line",
                    bad.size() == 1 && bad.getFirst().startsWith("kekrop-fake-runtime/src/main/java/p/Bad.java:3:"));

            // 3. Each forbidden family is caught.
            String[] snippets = {
                    "void a() { System.err.println(); }",
                    "System.Logger l = System.getLogger(\"x\");",
                    "java.util.logging.Logger l;",
                    "org.slf4j.Logger l;",
                    "org.apache.logging.log4j.Logger l;",
                    "org.apache.commons.logging.Log l;",
                    "org.jboss.logging.Logger l;"};
            for (String snippet : snippets) {
                write(sandbox, "kekrop-fake-runtime/src/main/java/p/Bad.java",
                        "package p;\nclass Bad {\n    " + snippet + "\n}\n");
                expect(failures, "forbidden use is reported: " + snippet, !scan(sandbox).isEmpty());
            }
            Files.delete(sandbox.resolve("kekrop-fake-runtime/src/main/java/p/Bad.java"));

            // 4. Test sources and exempt modules are never scanned.
            write(sandbox, "kekrop-fake-runtime/src/test/java/p/T.java", "class T { void a() { System.out.println(); } }\n");
            write(sandbox, "kekrop-logger/src/main/java/p/F.java", "class F { java.util.logging.Logger l; }\n");
            write(sandbox, "kekrop-fake-handler/src/main/java/p/H.java", "class H { void a() { System.out.println(); } }\n");
            write(sandbox, "kekrop-engine/src/main/java/p/E.java", "class E { void a() { System.err.println(); } }\n");
            expect(failures, "test sources and exempt modules are not scanned", scan(sandbox).isEmpty());

            // 5. The one exempt signature passes; any other java.util.logging use in that file fails.
            String pool = "kekrop-database-core/src/main/java/org/kekrop/database/core/connection/ConnectionPool.java";
            write(sandbox, pool, """
                    package org.kekrop.database.core.connection;
                    class ConnectionPool {
                        public java.util.logging.@NotNull Logger getParentLogger()
                                throws SQLFeatureNotSupportedException {
                            throw new SQLFeatureNotSupportedException("no");
                        }
                    }
                    """);
            expect(failures, "the JDBC getParentLogger signature is exempt", scan(sandbox).isEmpty());
            write(sandbox, pool, """
                    package org.kekrop.database.core.connection;
                    class ConnectionPool {
                        public java.util.logging.@NotNull Logger getParentLogger()
                                throws SQLFeatureNotSupportedException {
                            java.util.logging.Logger other = null;
                            throw new SQLFeatureNotSupportedException("no");
                        }
                    }
                    """);
            expect(failures, "any other java.util.logging use in the exempt file is still reported",
                    scan(sandbox).size() == 1);

            // The testkit's retrying DataSource is the second exempt file, with the same signature rule.
            write(sandbox, pool, "package org.kekrop.database.core.connection;\nclass ConnectionPool { }\n");
            String retrying = "kekrop-database-testkit/src/main/java/org/kekrop/database/testkit/RetryingDataSource.java";
            write(sandbox, retrying, """
                    package org.kekrop.database.testkit;
                    class RetryingDataSource {
                        public java.util.logging.@NotNull Logger getParentLogger()
                                throws SQLFeatureNotSupportedException {
                            throw new SQLFeatureNotSupportedException("no");
                        }
                    }
                    """);
            expect(failures, "the second file's getParentLogger signature is exempt", scan(sandbox).isEmpty());
            write(sandbox, retrying, """
                    package org.kekrop.database.testkit;
                    class RetryingDataSource {
                        java.util.logging.Logger other = null;
                    }
                    """);
            expect(failures, "any other java.util.logging use in the second exempt file is reported",
                    scan(sandbox).size() == 1);

            if (!failures.isEmpty()) {
                System.err.println("[runtime-logging-guard] SELF-TEST FAILED:");
                failures.forEach(f -> System.err.println("  " + f));
                System.exit(1);
            }
            System.out.println("[runtime-logging-guard] self-test OK - the guard fails on a forbidden call and "
                    + "passes on a clean tree.");
        } finally {
            try (Stream<Path> walk = Files.walk(sandbox)) {
                walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static void write(Path sandbox, String relative, String content) throws IOException {
        Path file = sandbox.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static void expect(List<String> failures, String what, boolean ok) {
        if (!ok) {
            failures.add(what);
        }
    }
}
