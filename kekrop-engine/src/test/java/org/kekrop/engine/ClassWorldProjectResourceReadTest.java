package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The unit oracle for {@link Context#readResource(String)} /
 * {@link Context#listResourceNames(String)}, pinned against the engine-internal {@link ClassWorld} (the
 * production {@link Context} implementor) — the read-side counterpart of
 * {@link ClassWorldRegisterResourceTest}. See facts {@code ENGINE-RESOURCE-12} to {@code ENGINE-RESOURCE-19}
 * for the scope this capability is and is not designed to cover.
 * <p>
 * The behaviors this test pins:
 * <ul>
 *   <li><b>{@code readResource} returns a project resource's raw bytes verbatim</b>, relative to
 *       {@code classesDir}.</li>
 *   <li><b>Absence is data, never an exception</b> — a missing path, and a path naming a directory instead
 *       of a file, both return {@code null} from {@code readResource} / an empty list from
 *       {@code listResourceNames}.</li>
 *   <li><b>{@code listResourceNames} lists immediate children only, sorted, files and directories
 *       alike</b> — never recursive.</li>
 *   <li>The same trust-boundary validation {@code registerResource} already applies (blank, absolute, a
 *       path escaping {@code classesDir}) is enforced on both new methods too.</li>
 *   <li>The default {@link Context} methods throw {@link UnsupportedOperationException} for a fixture that
 *       never overrides them (no accidental silent "not found" for a fixture that never wired this in).</li>
 * </ul>
 */
@DisplayName(
        "ClassWorld.readResource/listResourceNames: reads/lists project resources under classesDir")
class ClassWorldProjectResourceReadTest {

    private static final String RESOURCE_PATH = "kekrop/schema-changes/mydb/current.yaml";

    // Pins ENGINE-RESOURCE-13.
    @Test
    @DisplayName("readResource returns the resource's raw bytes verbatim")
    void readResourceReturnsRawBytesVerbatim(@TempDir Path classesDir) throws IOException {
        // Arrange.
        Path file = classesDir.resolve(RESOURCE_PATH);
        Files.createDirectories(file.getParent());
        byte[] content = "- id: example\n".getBytes(StandardCharsets.UTF_8);
        Files.write(file, content);
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThat(world.readResource(RESOURCE_PATH)).isEqualTo(content);
    }

    // Pins ENGINE-RESOURCE-13.
    @Test
    @DisplayName("readResource on a missing path returns null, never an exception")
    void readResourceOnAMissingPathReturnsNull(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThat(world.readResource(RESOURCE_PATH)).isNull();
    }

    // Pins ENGINE-RESOURCE-13.
    @Test
    @DisplayName("readResource on a path naming a directory returns null, never an exception")
    void readResourceOnADirectoryReturnsNull(@TempDir Path classesDir) throws IOException {
        // Arrange.
        Path directory = classesDir.resolve("kekrop/schema-changes/mydb");
        Files.createDirectories(directory);
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThat(world.readResource("kekrop/schema-changes/mydb")).isNull();
    }

    // Pins ENGINE-RESOURCE-14.
    @Test
    @DisplayName(
            "listResourceNames lists immediate children only, sorted, files and directories alike")
    void listResourceNamesListsImmediateChildrenSorted(@TempDir Path classesDir)
            throws IOException {
        // Arrange: two database directories plus a stray file directly under the scanned root, and
        // a
        // nested file that must NOT surface (non-recursive).
        Path root = classesDir.resolve("kekrop/schema-changes");
        Files.createDirectories(root.resolve("zdb"));
        Files.createDirectories(root.resolve("adb"));
        Files.write(root.resolve("zdb").resolve("current.yaml"), new byte[0]);
        Files.write(root.resolve("README.txt"), new byte[0]);
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert: sorted lexicographically, immediate children only.
        assertThat(world.listResourceNames("kekrop/schema-changes"))
                .containsExactly("README.txt", "adb", "zdb");
    }

    // Pins ENGINE-RESOURCE-14.
    @Test
    @DisplayName(
            "listResourceNames on a missing directory returns an empty list, never an exception")
    void listResourceNamesOnAMissingDirectoryReturnsEmptyList(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThat(world.listResourceNames("kekrop/schema-changes")).isEmpty();
    }

    // Pins ENGINE-RESOURCE-14.
    @Test
    @DisplayName(
            "listResourceNames on a path naming an ordinary file returns an empty list, never an exception")
    void listResourceNamesOnAFileReturnsEmptyList(@TempDir Path classesDir) throws IOException {
        // Arrange.
        Path file = classesDir.resolve(RESOURCE_PATH);
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[0]);
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThat(world.listResourceNames(RESOURCE_PATH)).isEmpty();
    }

    // Pins ENGINE-RESOURCE-14.
    @Test
    @DisplayName("listResourceNames on a genuinely empty existing directory returns an empty list")
    void listResourceNamesOnAnEmptyDirectoryReturnsEmptyList(@TempDir Path classesDir)
            throws IOException {
        // Arrange.
        Path directory = classesDir.resolve("kekrop/schema-changes");
        Files.createDirectories(directory);
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThat(world.listResourceNames("kekrop/schema-changes")).isEmpty();
    }

    // Pins ENGINE-RESOURCE-15.
    @Test
    @DisplayName("readResource/listResourceNames on a blank path throw EngineException")
    void blankPathThrowsEngineException(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThatThrownBy(() -> world.readResource("")).isInstanceOf(EngineException.class);
        assertThatThrownBy(() -> world.readResource("   ")).isInstanceOf(EngineException.class);
        assertThatThrownBy(() -> world.listResourceNames("")).isInstanceOf(EngineException.class);
        assertThatThrownBy(() -> world.listResourceNames("   "))
                .isInstanceOf(EngineException.class);
    }

    // Pins ENGINE-RESOURCE-15.
    @Test
    @DisplayName("readResource/listResourceNames on an absolute path throw EngineException")
    void absolutePathThrowsEngineException(@TempDir Path classesDir) {
        // Arrange: a genuinely absolute path on whichever platform the test runs, the identical
        // trust-boundary probe ClassWorldRegisterResourceTest uses.
        String absolutePath =
                Path.of("x").toAbsolutePath().getRoot().resolve("evil.txt").toString();
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThatThrownBy(() -> world.readResource(absolutePath))
                .isInstanceOf(EngineException.class);
        assertThatThrownBy(() -> world.listResourceNames(absolutePath))
                .isInstanceOf(EngineException.class);
    }

    // Pins ENGINE-RESOURCE-15.
    @Test
    @DisplayName(
            "readResource/listResourceNames on a path escaping classesDir via '..' throw EngineException")
    void escapingPathThrowsEngineException(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThatThrownBy(() -> world.readResource("../evil.txt"))
                .isInstanceOf(EngineException.class);
        assertThatThrownBy(() -> world.listResourceNames("../evil"))
                .isInstanceOf(EngineException.class);
    }

    // Pins ENGINE-RESOURCE-15.
    @Test
    @DisplayName(
            "a path whose '..' segment cancels out WITHIN classesDir is legitimate (not rejected)")
    void aCancelingOutTraversalSegmentIsAccepted(@TempDir Path classesDir) throws IOException {
        // Arrange.
        Path file = classesDir.resolve("resource.txt");
        Files.writeString(file, "content", StandardCharsets.UTF_8);
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert: "sub/../resource.txt" normalizes to "resource.txt", still under classesDir.
        assertThat(world.readResource("sub/../resource.txt"))
                .isEqualTo("content".getBytes(StandardCharsets.UTF_8));
    }

    // Pins ENGINE-RESOURCE-15.
    @Test
    @DisplayName("readResource/listResourceNames are null-checked")
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void nullChecked(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThatThrownBy(() -> world.readResource(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> world.listResourceNames(null))
                .isInstanceOf(NullPointerException.class);
    }

    // Pins ENGINE-RESOURCE-16.
    @Test
    @DisplayName(
            "readResource NEVER falls back to the run's compile classpath — a resource "
                    + "absent from classesDir but genuinely resolvable through the supplied classLoader (unlike "
                    + "neighbor()) still reads as absent, never reached through any classloader "
                    + "delegation chain (Context#readResource's own documented scope limit)")
    void readResourceNeverFallsBackToTheCompileClasspath(@TempDir Path classesDir) {
        // Arrange: this test's own .class is genuinely resolvable via
        // getClassLoader().getResourceAsStream
        // (it sits on the real test classpath, target/test-classes) — proving the resource is not
        // simply
        // absent everywhere — yet classesDir is a fresh, empty temp directory that never held it.
        String ownClassResource =
                ClassWorldProjectResourceReadTest.class.getName().replace('.', '/') + ".class";
        assertThat(getClass().getClassLoader().getResourceAsStream(ownClassResource))
                .as(
                        "sanity check: the resource must be genuinely resolvable via the classLoader fallback "
                                + "neighbor() would use, or this test proves nothing")
                .isNotNull();
        ClassWorld world =
                new ClassWorld(classesDir, EngineLog.console(), getClass().getClassLoader());

        // Act + Assert: readResource/listResourceNames resolve against classesDir ONLY — the
        // classLoader
        // supplied here (which DOES carry the resource) is never consulted by either method.
        assertThat(world.readResource(ownClassResource)).isNull();
        assertThat(world.listResourceNames("org/kekrop/engine")).isEmpty();
    }

    // Pins ENGINE-SPI-4.
    @Test
    @DisplayName(
            "the default Context methods throw UnsupportedOperationException (no accidental silent 'not found')")
    void defaultContextMethodsThrowUnsupportedOperationException() {
        // Arrange: a bare-bones Context implementor that overrides nothing new — mirrors the other
        // modules' test fixtures these defaults exist to keep compiling unchanged.
        Context bareContext =
                new Context() {
                    @NotNull
                    @Override
                    public org.kekrop.model.ast.class_.KekropClass<?> currentClass() {
                        throw new UnsupportedOperationException();
                    }

                    @NotNull
                    @Override
                    public org.kekrop.model.ast.class_.KekropClassBuilder<?, ?, ?> editClass() {
                        throw new UnsupportedOperationException();
                    }

                    @NotNull
                    @Override
                    public org.kekrop.model.ast.class_.KekropClass<?> neighbor(
                            @NotNull String qName) {
                        throw new UnsupportedOperationException();
                    }

                    @NotNull
                    @Override
                    public org.kekrop.model.ast.class_.KekropClassBuilder<?, ?, ?> editNeighbor(
                            @NotNull String qName) {
                        throw new UnsupportedOperationException();
                    }

                    @NotNull
                    @Override
                    public org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder createClass(
                            @NotNull String qName) {
                        throw new UnsupportedOperationException();
                    }

                    @NotNull
                    @Override
                    public List<MethodTrigger> triggeringMethods() {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public void relocateBodyToHelper(
                            @NotNull org.kekrop.model.ast.method.plain.KekropPlainMethod method,
                            @NotNull String helperName) {
                        throw new UnsupportedOperationException();
                    }
                };

        // Act + Assert: the inherited defaults throw rather than silently answering "not found".
        assertThatThrownBy(() -> bareContext.readResource(RESOURCE_PATH))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> bareContext.listResourceNames("kekrop/schema-changes"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
