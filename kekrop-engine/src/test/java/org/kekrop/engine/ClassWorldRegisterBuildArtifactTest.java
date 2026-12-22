package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The unit oracle for {@link Context#registerBuildArtifact(String,
 * byte[])}, pinned against the engine-internal {@link ClassWorld} (the production {@link Context}
 * implementor) — the same shape {@link ClassWorldRegisterResourceTest} pins for its {@code
 * registerResource} sibling, EXCEPT where this capability's own contract deliberately differs: no
 * collision guard beyond overwrite-own-output (the whole point of moving this artifact OUTSIDE
 * {@code classesDir}), and a {@code kekrop} sibling directory as the resolution root instead of
 * {@code classesDir} itself.
 * <p>
 * The behaviors this test pins:
 * <ul>
 *   <li><b>A registered build artifact is exposed under {@code classesDir.resolveSibling("kekrop")}
 *       joined with the caller-supplied relative path</b> — never under {@code classesDir} itself.</li>
 *   <li><b>Registering the same path twice OVERWRITES, never collides</b> — deliberately narrower than
 *       {@code registerResource}'s own unconditional-collision contract.</li>
 *   <li><b>A path already occupied by a file already on disk is NOT a collision</b> — the on-disk check
 *       {@code registerResource} applies never runs here at all.</li>
 *   <li>The identical trust-boundary validation (blank/absolute/traversal) as {@code registerResource}.</li>
 * </ul>
 */
@DisplayName("ClassWorld.registerBuildArtifact: writes outside classesDir, overwrite-own-output")
class ClassWorldRegisterBuildArtifactTest {

    private static final String ARTIFACT_PATH = "schema-changes/some-db/snapshot";

    // Pins ENGINE-ARTIFACT-2.
    @Test
    @DisplayName(
            "registerBuildArtifact exposes the artifact under classesDir.resolveSibling(\"kekrop\").resolve(path), content verbatim")
    void registerBuildArtifactExposesTheArtifactUnderTheSiblingKekropDirectory(@TempDir Path root) {
        // Arrange.
        Path classesDir = root.resolve("classes");
        ClassWorld world = new ClassWorld(classesDir);
        byte[] content = "table t\n  column a".getBytes(StandardCharsets.UTF_8);

        // Act.
        world.registerBuildArtifact(ARTIFACT_PATH, content);

        // Assert: resolved under the SIBLING "kekrop" directory, never under classesDir itself.
        Path expectedTarget = classesDir.resolveSibling("kekrop").resolve(ARTIFACT_PATH);
        assertThat(world.registeredBuildArtifacts()).containsOnlyKeys(expectedTarget);
        assertThat(world.registeredBuildArtifacts().get(expectedTarget)).isEqualTo(content);
        assertThat(expectedTarget).isNotEqualTo(classesDir.resolve(ARTIFACT_PATH));
    }

    // Pins ENGINE-ARTIFACT-4.
    @Test
    @DisplayName(
            "registerBuildArtifact defensively copies content: mutating the caller's array afterward does not change what is stored")
    void registerBuildArtifactDefensivelyCopiesContent(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);
        byte[] original = "original content".getBytes(StandardCharsets.UTF_8);
        byte[] mutable = original.clone();

        // Act: register, THEN mutate the caller's own array.
        world.registerBuildArtifact(ARTIFACT_PATH, mutable);
        mutable[0] = (byte) 'X';

        // Assert: unaffected — cloned at registration time.
        Path expectedTarget = classesDir.resolveSibling("kekrop").resolve(ARTIFACT_PATH);
        assertThat(world.registeredBuildArtifacts().get(expectedTarget)).isEqualTo(original);
    }

    // Pins ENGINE-ARTIFACT-3.
    @Test
    @DisplayName(
            "registering the same path twice OVERWRITES with the latest content — never a collision")
    void registeringTheSamePathTwiceOverwrites(@TempDir Path classesDir) {
        // Arrange: register once.
        ClassWorld world = new ClassWorld(classesDir);
        world.registerBuildArtifact(ARTIFACT_PATH, "first".getBytes(StandardCharsets.UTF_8));

        // Act: register again, same path, different content — must NOT throw.
        world.registerBuildArtifact(ARTIFACT_PATH, "second".getBytes(StandardCharsets.UTF_8));

        // Assert: the SECOND content wins, last-write-wins, exactly one entry.
        Path expectedTarget = classesDir.resolveSibling("kekrop").resolve(ARTIFACT_PATH);
        assertThat(world.registeredBuildArtifacts()).hasSize(1);
        assertThat(world.registeredBuildArtifacts().get(expectedTarget))
                .isEqualTo("second".getBytes(StandardCharsets.UTF_8));
    }

    // Pins ENGINE-ARTIFACT-3.
    @Test
    @DisplayName(
            "registerBuildArtifact on a path whose file already exists on disk does NOT throw (no on-disk collision guard)")
    void registerBuildArtifactOverAnExistingOnDiskFileDoesNotThrow(@TempDir Path root)
            throws Exception {
        // Arrange: simulate a real, already-present file at the same resolved target — WITHOUT
        // going
        // through registerBuildArtifact — proving the on-disk check registerResource applies is
        // deliberately absent here (overwrite-own-output, Context#registerBuildArtifact's own
        // contract).
        Path classesDir = root.resolve("classes");
        Path existing = classesDir.resolveSibling("kekrop").resolve(ARTIFACT_PATH);
        java.nio.file.Files.createDirectories(existing.getParent());
        java.nio.file.Files.write(existing, new byte[0]);
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert: no exception.
        world.registerBuildArtifact(ARTIFACT_PATH, "content".getBytes(StandardCharsets.UTF_8));
        assertThat(world.registeredBuildArtifacts()).hasSize(1);
    }

    // Pins ENGINE-ARTIFACT-4.
    @Test
    @DisplayName("registerBuildArtifact on a blank path throws EngineException")
    void registerBuildArtifactOnABlankPathThrowsEngineException(@TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);

        assertThatThrownBy(
                        () -> world.registerBuildArtifact("", "x".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(EngineException.class);
        assertThatThrownBy(() ->
                        world.registerBuildArtifact("   ", "x".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(EngineException.class);
    }

    // Pins ENGINE-ARTIFACT-4.
    @Test
    @DisplayName(
            "registerBuildArtifact on an absolute path throws EngineException (trust-boundary validation)")
    void registerBuildArtifactOnAnAbsolutePathThrowsEngineException(@TempDir Path classesDir) {
        String absolutePath =
                Path.of("x").toAbsolutePath().getRoot().resolve("evil.txt").toString();
        ClassWorld world = new ClassWorld(classesDir);

        assertThatThrownBy(() ->
                        world.registerBuildArtifact(
                                absolutePath, "x".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(EngineException.class);
    }

    // Pins ENGINE-ARTIFACT-4.
    @Test
    @DisplayName(
            "registerBuildArtifact on a path escaping the build artifacts directory via '..' throws EngineException")
    void registerBuildArtifactEscapingTheDirectoryThrowsEngineException(@TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);

        assertThatThrownBy(() ->
                        world.registerBuildArtifact(
                                "../evil.txt", "x".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(EngineException.class);
    }

    // Pins ENGINE-ARTIFACT-4.
    @Test
    @DisplayName(
            "registerBuildArtifact on a path whose '..' segment cancels out WITHIN the directory is legitimate")
    void registerBuildArtifactWithACancelingOutTraversalSegmentIsAccepted(
            @TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);

        world.registerBuildArtifact(
                "sub/../artifact.txt", "content".getBytes(StandardCharsets.UTF_8));

        assertThat(world.registeredBuildArtifacts())
                .containsOnlyKeys(classesDir.resolveSibling("kekrop").resolve("artifact.txt"));
    }

    // Pins ENGINE-ARTIFACT-4.
    @Test
    @DisplayName("registerBuildArtifact is null-checked on both parameters")
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void registerBuildArtifactIsNullChecked(@TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);

        assertThatThrownBy(() -> world.registerBuildArtifact(null, new byte[0]))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> world.registerBuildArtifact(ARTIFACT_PATH, null))
                .isInstanceOf(NullPointerException.class);
    }

    // Pins ENGINE-SPI-4.
    @Test
    @DisplayName(
            "the default Context.registerBuildArtifact throws UnsupportedOperationException (no accidental silent no-op)")
    void defaultContextRegisterBuildArtifactThrowsUnsupportedOperationException() {
        // Arrange: a bare-bones Context implementor that overrides nothing new — mirrors the other
        // modules' test fixtures this default exists to keep compiling unchanged.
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
                    public java.util.List<MethodTrigger> triggeringMethods() {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public void relocateBodyToHelper(
                            @NotNull org.kekrop.model.ast.method.plain.KekropPlainMethod method,
                            @NotNull String helperName) {
                        throw new UnsupportedOperationException();
                    }
                };

        // Act + Assert.
        assertThatThrownBy(() -> bareContext.registerBuildArtifact(ARTIFACT_PATH, new byte[0]))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
