// Build-time guard — permanent guard against the
// `@NotNull byte[]` regression. Run as a JDK single-file source program
// (`java build-support/CheckArrayNullability.java <repo-root>`) from the root pom's
// `validate` phase via exec-maven-plugin; it is NOT a compiled module and carries no
// business logic — it is a cross-platform build helper.
//
// It rejects ONLY the primitive-component modifier form of a nullability annotation:
//
//     @(NotNull|Nullable)  <primitive>  [ ]
//
// where the annotation is `org.jetbrains.annotations.@NotNull`/`@Nullable` (TYPE_USE).
// On a primitive component the annotation is meaningless, so `@NotNull byte[]` is
// UNCONDITIONALLY the bug: the annotation binds to the component (`(@NotNull byte)[]`)
// and the array's own nullability contract is silently absent. The correct form is the
// array-type position `byte @NotNull []`, which this guard does NOT match (there `@NotNull`
// is followed by `[`, not a primitive keyword).
//
// Deliberately NOT matched (do not widen):
//  * the correct array-type position `byte @NotNull []`;
//  * varargs `@NotNull int... x` (no `[]`);
//  * reference components `@NotNull Label[]` — legal Java (per-element annotation), not
//    mechanically distinguishable from a defect, so out of this guard's scope;
//  * Javadoc references such as `{@link #read(byte[])}` / `{@code byte[]}` (no adjacent
//    `@NotNull`/`@Nullable`).
//
// Scope: every module's `**/src/main/java/**/*.java` AND
// `**/src/test/java/**/*.java`, EXCLUDING the entire `kekrop-maven-plugin/src/main` tree
// (documented exception: the array-type position is unbuildable there because
// maven-plugin-plugin:descriptor parses source with QDox, which hard-errors on a type
// annotation in that position; its convention is no array annotation at all). That exclusion
// is checked FIRST, before any src/main-vs-src/test matching, so it
// applies to the whole `kekrop-maven-plugin/src/main` tree unconditionally — including a path
// that additionally contains `/src/test/java/` (e.g. a template or sandbox nested under
// `src/main/resources/...`), which stays excluded rather than falling through to the
// src/test branch. `kekrop-maven-plugin/src/test` itself carries no such reason and IS
// scanned, same as every other module's test tree (default to scanned unless a
// comparable reason emerges).
//
// Directory-level pruning (the walk never descends into these, so
// nothing under them is ever opened, not even to be filtered out per-file): every directory
// literally named `target` (build output, including maven-invoker-plugin's `src/it` sandbox
// clones under `<module>/target/it/**`) and the whole `.claude/` tree (agent worktree
// checkouts under `.claude/worktrees/**`, each a full nested copy of this repository) are
// pruned at the walk itself.

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CheckArrayNullability {

    // @(NotNull|Nullable) <primitive> [ ]  — primitive component only.
    private static final Pattern OFFENDER = Pattern.compile(
            "@(NotNull|Nullable)\\s+(byte|short|int|long|char|boolean|float|double)\\s*\\[\\s*]");

    // Path fragment (normalized to '/') of the documented exclusion.
    private static final String MAVEN_PLUGIN_MAIN = "kekrop-maven-plugin/src/main/";
    private static final String SRC_MAIN_JAVA = "/src/main/java/";
    private static final String SRC_TEST_JAVA = "/src/test/java/";

    // Directory names pruned at the walk itself: never descended into,
    // so a file underneath is never even opened for filtering. See the class-header comment.
    private static final String PRUNED_TARGET_DIR = "target";
    private static final String PRUNED_CLAUDE_DIR = ".claude";

    public static void main(String[] args) throws IOException {
        if (args.length < 1) {
            System.err.println("[array-nullability-guard] usage: CheckArrayNullability <repo-root>");
            System.exit(2);
            return;
        }
        Path root = Path.of(args[0]).toAbsolutePath().normalize();

        List<Path> targets = collectJavaFiles(root);
        targets.sort(null);

        List<String> violations = new ArrayList<>();
        for (Path file : targets) {
            scan(root, file, violations);
        }

        if (violations.isEmpty()) {
            System.out.println("[array-nullability-guard] OK — no primitive-component "
                    + "@NotNull/@Nullable array declarations found.");
            return;
        }
        System.err.println("[array-nullability-guard] FAILED — primitive-component modifier-position "
                + "nullability annotation(s) found (the primitive-component bug). Use the array-type position instead, "
                + "e.g. `byte @NotNull []` not `@NotNull byte[]`:");
        for (String v : violations) {
            System.err.println("  " + v);
        }
        System.exit(1);
    }

    private static List<Path> collectJavaFiles(Path root) throws IOException {
        List<Path> out = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                Path name = dir.getFileName();
                if (name != null) {
                    String n = name.toString();
                    if (n.equals(PRUNED_TARGET_DIR) || n.equals(PRUNED_CLAUDE_DIR)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (Files.isRegularFile(file) && file.getFileName().toString().endsWith(".java")
                        && inScope(file)) {
                    out.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return out;
    }

    private static boolean inScope(Path file) {
        String norm = file.toString().replace('\\', '/');
        if (norm.contains(MAVEN_PLUGIN_MAIN)) {
            // Checked FIRST, before any src/main-vs-src/test matching, so the
            // whole kekrop-maven-plugin/src/main tree is excluded unconditionally — including a path
            // that additionally contains /src/test/java/ (see the class-header comment).
            return false;
        }
        if (norm.contains(SRC_MAIN_JAVA)) {
            return true;
        }
        // src/test carries no such reason in any module, including kekrop-maven-plugin
        // (maven-plugin-plugin:descriptor parses only main sources) — always in scope.
        return norm.contains(SRC_TEST_JAVA);
    }

    private static void scan(Path root, Path file, List<String> violations) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        String rel = root.relativize(file).toString().replace('\\', '/');
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = OFFENDER.matcher(lines.get(i));
            if (m.find()) {
                violations.add(rel + ":" + (i + 1) + ": " + lines.get(i).trim());
            }
        }
    }
}
