package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The unit oracle for {@link Context#registerResource(String, byte[])}, pinned against the
 * engine-internal {@link ClassWorld} (the production {@link Context} implementor), the same way
 * {@link ClassWorldCreateClassTest} pins {@code createClass}. The capability adds one method to the
 * {@link Context} contract, plus the engine-internal {@link ClassWorld#registeredResources()} materialized
 * by {@link KekropEngine} at the end of a run.
 * <p>
 * The behaviors this test pins:
 * <ul>
 *   <li><b>A registered resource is exposed under its resolved write-back target</b> — {@code classesDir}
 *       joined with the caller-supplied relative path — carrying its content verbatim.</li>
 *   <li><b>Registering the same path twice is a collision</b>, unconditionally: it fails fast with an
 *       {@link EngineException} naming the path, even when the content is byte-identical (never
 *       last-writer-wins, never merged) — the {@code createClass} collision-rule precedent.</li>
 *   <li><b>A path already occupied by a file already on disk under {@code classesDir} is a collision
 *       too</b> — the order-independent, on-disk check mirroring {@code createClass}'s own.</li>
 *   <li><b>A failed registration leaves the world's registered-resource set untouched</b> — no partial
 *       registration survives a rejected call.</li>
 * </ul>
 */
@DisplayName(
        "ClassWorld.registerResource: registers a resource, rejects a duplicate/on-disk path collision")
class ClassWorldRegisterResourceTest {

    private static final String RESOURCE_PATH = "META-INF/kekrop/openapi.json";

    // Pins ENGINE-RESOURCE-2.
    @Test
    @DisplayName(
            "registerResource exposes the resource under classesDir.resolve(path), content verbatim")
    void registerResourceExposesTheResourceUnderItsResolvedPath(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);
        byte[] content = "{\"openapi\":\"3.1.0\"}".getBytes(StandardCharsets.UTF_8);

        // Act.
        world.registerResource(RESOURCE_PATH, content);

        // Assert: the resource is keyed by the resolved path and carries the content verbatim.
        Path expectedTarget = classesDir.resolve(RESOURCE_PATH);
        assertThat(world.registeredResources()).containsOnlyKeys(expectedTarget);
        assertThat(world.registeredResources().get(expectedTarget)).isEqualTo(content);
    }

    // Pins ENGINE-RESOURCE-6.
    @Test
    @DisplayName(
            "registerResource defensively copies content: mutating the caller's array afterward does not change what is stored")
    void registerResourceDefensivelyCopiesContent(@TempDir Path classesDir) {
        // Arrange: a mutable array the caller keeps a live reference to (the
        // accumulate-once-per-run
        // shape Context.registerResource's own javadoc describes) — the exact scenario of an
        // aliased
        // caller-held array.
        ClassWorld world = new ClassWorld(classesDir);
        byte[] original = "original content".getBytes(StandardCharsets.UTF_8);
        byte[] mutable = original.clone();

        // Act: register, THEN mutate the caller's own array.
        world.registerResource(RESOURCE_PATH, mutable);
        mutable[0] = (byte) 'X';

        // Assert: the stored/materializable content is unaffected — it was cloned at registration
        // time,
        // not stored by reference.
        Path expectedTarget = classesDir.resolve(RESOURCE_PATH);
        assertThat(world.registeredResources().get(expectedTarget)).isEqualTo(original);
    }

    // Pins ENGINE-RESOURCE-3.
    @Test
    @DisplayName(
            "registering the same path twice throws EngineException naming the path (collision, never last-writer-wins)")
    void registeringTheSamePathTwiceThrowsEngineException(@TempDir Path classesDir) {
        // Arrange: register once.
        ClassWorld world = new ClassWorld(classesDir);
        world.registerResource(RESOURCE_PATH, "first".getBytes(StandardCharsets.UTF_8));

        // Act + Assert: a second registration under the same path collides — even with different
        // content,
        // and even though nothing about the first registration is being contradicted content-wise.
        assertThatThrownBy(() ->
                        world.registerResource(
                                RESOURCE_PATH, "second".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(RESOURCE_PATH);
    }

    // Pins ENGINE-RESOURCE-3.
    @Test
    @DisplayName(
            "registering the same path twice with byte-identical content STILL collides (no same-handler exception)")
    void registeringTheSamePathTwiceWithIdenticalContentStillCollides(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);
        byte[] content = "identical".getBytes(StandardCharsets.UTF_8);
        world.registerResource(RESOURCE_PATH, content);

        // Act + Assert: unconditional collision — byte-identical content is not an escape hatch.
        assertThatThrownBy(() -> world.registerResource(RESOURCE_PATH, content.clone()))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(RESOURCE_PATH);
    }

    // Pins ENGINE-RESOURCE-3.
    @Test
    @DisplayName(
            "a failed (colliding) registration leaves the world's registered-resource set unchanged")
    void aFailedRegistrationLeavesTheWorldUnchanged(@TempDir Path classesDir) {
        // Arrange: register once, then attempt (and fail) a collision.
        ClassWorld world = new ClassWorld(classesDir);
        byte[] content = "first".getBytes(StandardCharsets.UTF_8);
        world.registerResource(RESOURCE_PATH, content);
        assertThatThrownBy(() ->
                        world.registerResource(
                                RESOURCE_PATH, "second".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(EngineException.class);

        // Assert: exactly the first registration survives, untouched.
        Path expectedTarget = classesDir.resolve(RESOURCE_PATH);
        assertThat(world.registeredResources()).hasSize(1);
        assertThat(world.registeredResources().get(expectedTarget)).isEqualTo(content);
    }

    // Pins ENGINE-RESOURCE-4.
    @Test
    @DisplayName(
            "registerResource on a path whose file already exists under classesDir throws EngineException (on-disk collision)")
    void registerResourceOverAnExistingOnDiskFileThrowsEngineException(@TempDir Path classesDir)
            throws IOException {
        // Arrange: simulate a real, already-present build-output file at the same path — WITHOUT
        // going
        // through registerResource — the order-dependent hole the on-disk check closes (createClass
        // precedent).
        Path existing = classesDir.resolve(RESOURCE_PATH);
        Files.createDirectories(existing.getParent());
        Files.write(existing, new byte[0]);
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThatThrownBy(() ->
                        world.registerResource(
                                RESOURCE_PATH, "content".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(RESOURCE_PATH);
    }

    // Pins ENGINE-RESOURCE-5.
    @Test
    @DisplayName(
            "registerResource on a blank path throws EngineException (never resolves to classesDir itself)")
    void registerResourceOnABlankPathThrowsEngineException(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert: an empty (or whitespace-only) path is rejected up front, before it ever
        // resolves
        // to classesDir itself.
        assertThatThrownBy(() -> world.registerResource("", "x".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(EngineException.class);
        assertThatThrownBy(
                        () -> world.registerResource("   ", "x".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(EngineException.class);
    }

    // Pins ENGINE-RESOURCE-5.
    @Test
    @DisplayName(
            "registerResource on an absolute path throws EngineException (trust-boundary validation)")
    void registerResourceOnAnAbsolutePathThrowsEngineException(@TempDir Path classesDir) {
        // Arrange: a genuinely absolute path on whichever platform the test runs (a Windows
        // drive-rooted
        // path, or a Unix root-rooted one) — Path#resolve(String)'s own documented contract is "if
        // the
        // argument is absolute, resolve returns it verbatim, ignoring classesDir entirely", so this
        // must
        // be rejected before it ever reaches Files.exists or the write side
        // .
        String absolutePath =
                Path.of("x").toAbsolutePath().getRoot().resolve("evil.txt").toString();
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThatThrownBy(() ->
                        world.registerResource(absolutePath, "x".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(EngineException.class);
    }

    // Pins ENGINE-RESOURCE-5.
    @Test
    @DisplayName(
            "registerResource on a path escaping classesDir via '..' throws EngineException (path-traversal guard)")
    void registerResourceEscapingClassesDirThrowsEngineException(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert: a relative path whose ".." segment resolves OUTSIDE classesDir once
        // normalized is
        // rejected — the general form of the trust-boundary check, catching what the isAbsolute()
        // check
        // alone cannot.
        assertThatThrownBy(() ->
                        world.registerResource("../evil.txt", "x".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(EngineException.class);
    }

    // Pins ENGINE-RESOURCE-5.
    @Test
    @DisplayName(
            "registerResource on a path whose '..' segment cancels out WITHIN classesDir is legitimate (not rejected)")
    void registerResourceWithACancelingOutTraversalSegmentIsAccepted(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);

        // Act: "sub/../resource.txt" normalizes to "resource.txt", still under classesDir — only an
        // ACTUAL escape is rejected, not any occurrence of "..".
        world.registerResource("sub/../resource.txt", "content".getBytes(StandardCharsets.UTF_8));

        // Assert: registered under the normalized target.
        assertThat(world.registeredResources())
                .containsOnlyKeys(classesDir.resolve("resource.txt"));
    }

    // Pins ENGINE-RESOURCE-3.
    @Test
    @DisplayName(
            "two different raw path spellings resolving to the SAME real file still collide (keyed by resolved path)")
    void twoDifferentSpellingsResolvingToTheSameFileStillCollide(@TempDir Path classesDir) {
        // Arrange: register once under the plain spelling.
        ClassWorld world = new ClassWorld(classesDir);
        world.registerResource(RESOURCE_PATH, "first".getBytes(StandardCharsets.UTF_8));

        // Act + Assert: a DIFFERENT raw string that resolves to the identical real Path once
        // normalized
        // ("META-INF/other/../kekrop/openapi.json" -> "META-INF/kekrop/openapi.json") must still
        // collide —
        // the intra-run duplicate check is keyed by the resolved, normalized Path, not the raw
        // caller
        // string.
        String differentSpellingSameTarget = "META-INF/other/../kekrop/openapi.json";
        assertThatThrownBy(() ->
                        world.registerResource(
                                differentSpellingSameTarget,
                                "second".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(EngineException.class);
    }

    @Test
    @DisplayName("registerResource is null-checked on both parameters")
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void registerResourceIsNullChecked(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);

        // Act + Assert.
        assertThatThrownBy(() -> world.registerResource(null, new byte[0]))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> world.registerResource(RESOURCE_PATH, null))
                .isInstanceOf(NullPointerException.class);
    }

    // Pins ENGINE-SPI-4.
    @Test
    @DisplayName(
            "the default Context.registerResource throws UnsupportedOperationException (no accidental silent no-op)")
    void defaultContextRegisterResourceThrowsUnsupportedOperationException() {
        // Arrange: a bare-bones Context implementor that overrides nothing new — mirrors the other
        // modules' test fixtures this default exists to keep compiling unchanged (Context.java's
        // own
        // javadoc on registerResource).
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

        // Act + Assert: the inherited default throws rather than silently accepting the call.
        assertThatThrownBy(() -> bareContext.registerResource(RESOURCE_PATH, new byte[0]))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
