package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * The unit oracle for the new-class creation surface, pinned against the engine-internal
 * {@link ClassWorld} (which implements {@link Context}) so the locked method name and behavior are anchored
 * regardless of internal wiring. The creation surface adds one method to the {@link Context} contract:
 * <ul>
 *   <li>{@code KekropPlainClassBuilder createClass(String qName)} — registers a <b>brand-new</b> class
 *       (born from scratch, no opaque body) and returns the concrete {@link KekropPlainClassBuilder} that
 *       builds it; editing that builder builds the new class.</li>
 * </ul>
 * The behaviors this test pins (variant A, user-approved 2026-06-30):
 * <ul>
 *   <li><b>The returned builder IS the new class's builder.</b> {@code createClass(qName)} hands back a
 *       {@link KekropPlainClassBuilder} whose built class carries exactly the requested qualified name.</li>
 *   <li><b>A created class is changed from creation.</b> The new entry lands in
 *       {@link ClassWorld#changedEntries()} with <b>no</b> {@code editClass()} / {@code edit()} call — the
 *       act of creation is the change (a from-scratch class is always written).</li>
 *   <li><b>The write target is the qName-derived path.</b> The created entry's {@code source()} is
 *       {@code classesDir/pkg/Name.class}, the path the engine writes the new {@code .class} to.</li>
 *   <li><b>A qName collision throws {@link EngineException}.</b> Creating a class whose qName equals an
 *       already-{@code enter}ed class, or an already-created class, fails fast (name collision).</li>
 * </ul>
 * Models are <b>real</b> instances (read from a compiled fixture through {@code kekrop-bytecode}, or freshly
 * built); mocking model AST is prohibited. This test lives in {@code org.kekrop.engine} to reach the
 * package-private {@code ClassWorld} / {@code Entry}.
 * <p>
 * <b>API surface.</b> The test is written directly against {@code ClassWorld.createClass(String)} (and
 * {@code Context.createClass}).
 */
@DisplayName(
        "ClassWorld.createClass: returns the new class's builder, registers it changed, derives its source, rejects collisions")
class ClassWorldCreateClassTest {

    private static final String NEW_QNAME = "org.kekrop.engine.e7.Generated";

    // --- the returned builder builds exactly the requested new class
    // ----------------------------------

    @Test
    @DisplayName(
            "createClass(qName) returns a KekropPlainClassBuilder that builds the new class with that qName")
    void createClassReturnsTheNewClassBuilder(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);

        // Act: create a brand-new class from scratch.
        KekropPlainClassBuilder builder = world.createClass(NEW_QNAME);

        // Assert: the returned builder is the new class's builder — building it yields exactly that
        // qName.
        assertThat(builder).isNotNull();
        assertThat(builder.build().getQName()).isEqualTo(NEW_QNAME);
    }

    // --- a created class is changed from creation, with NO edit() call
    // --------------------------------

    // Pins ENGINE-CREATION-2.
    // Pins FRAMEWORK-TRACKING-4
    @Test
    @DisplayName(
            "createClass registers a changed entry without any editClass()/edit(): it lands in changedEntries once")
    void createClassRegistersAChangedEntryWithoutAnyEdit(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);

        // Act: create the class; deliberately never request a builder via editClass()/edit().
        world.createClass(NEW_QNAME);

        // Assert: a from-scratch class is changed from creation — present exactly once, carrying
        // that qName.
        assertThat(world.changedEntries()).hasSize(1);
        assertThat(world.changedEntries().iterator().next().result().getQName())
                .isEqualTo(NEW_QNAME);
    }

    // --- the created entry's write target is the qName-derived path
    // ------------------------------------

    // Pins ENGINE-CREATION-2.
    @Test
    @DisplayName("the created entry's source is the qName-derived path classesDir/pkg/Name.class")
    void createdEntrySourceIsTheQNameDerivedPath(@TempDir Path classesDir) {
        // Arrange.
        ClassWorld world = new ClassWorld(classesDir);

        // Act.
        world.createClass(NEW_QNAME);

        // Assert: the new .class is targeted at classesDir/org/kekrop/engine/e7/Generated.class.
        Path expectedSource = classesDir.resolve("org/kekrop/engine/e7/Generated.class");
        assertThat(world.changedEntries().iterator().next().source()).isEqualTo(expectedSource);
    }

    // --- a qName collision with an already-ENTERED class throws EngineException
    // ------------------------

    // Pins ENGINE-CREATION-6.
    @Test
    @DisplayName(
            "createClass on a qName equal to an already-entered class throws EngineException (name collision)")
    void createClassCollidingWithAnEnteredClassThrowsEngineException(@TempDir Path classesDir)
            throws IOException {
        // Arrange: enter a real class, then try to create a new class under its very qName.
        ClassWorld world = new ClassWorld(classesDir);
        KekropClass<?> entered = modelOf(EditedAlpha.class);
        String enteredQName = entered.getQName();
        world.enter(entered, bytesOf(EditedAlpha.class), pathFor(EditedAlpha.class));

        // Act + Assert: the collision is a hard, located build-time failure naming the colliding
        // qName.
        assertThatThrownBy(() -> world.createClass(enteredQName))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(enteredQName);
    }

    // --- a qName collision with an already-CREATED class throws EngineException
    // ------------------------

    // Pins ENGINE-CREATION-6.
    @Test
    @DisplayName(
            "createClass twice on the same qName throws EngineException on the second call (name collision)")
    void createClassCollidingWithAnAlreadyCreatedClassThrowsEngineException(
            @TempDir Path classesDir) {
        // Arrange: create the class once.
        ClassWorld world = new ClassWorld(classesDir);
        world.createClass(NEW_QNAME);

        // Act + Assert: a second creation under the same qName collides.
        assertThatThrownBy(() -> world.createClass(NEW_QNAME))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(NEW_QNAME);
    }

    // --- a qName whose .class already exists on disk throws EngineException (order-independent
    // collision) -

    // Pins ENGINE-CREATION-6.
    @Test
    @DisplayName(
            "createClass on a qName whose .class already exists under classesDir throws EngineException (collision)")
    void createClassOverAnExistingCompiledClassThrowsEngineException(@TempDir Path classesDir)
            throws IOException {
        // Arrange: simulate a real, already-compiled class on disk at the qName-derived path
        // WITHOUT entering
        // it into the world — the order-dependent hole the guard closes. The guard only checks
        // Files.exists,
        // so a dummy (empty) .class at the derived path suffices; no real compile is needed.
        ClassWorld world = new ClassWorld(classesDir);
        Path existing = classesDir.resolve(NEW_QNAME.replace('.', '/') + ".class");
        Files.createDirectories(existing.getParent());
        Files.write(existing, new byte[0]);

        // Act + Assert: creating over an existing on-disk class is a hard, located collision naming
        // the qName,
        // so write-back cannot silently overwrite the genuine class.
        assertThatThrownBy(() -> world.createClass(NEW_QNAME))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(NEW_QNAME);
    }

    // --- Fixture helpers (mirror ClassWorldNeighborContextTest)
    // ---------------------------------------

    /** Reads a real {@link KekropClass} model from {@code type}'s compiled bytes through {@code kekrop-bytecode}. */
    @NotNull
    private static KekropClass<?> modelOf(@NotNull Class<?> type) throws IOException {
        return new BytecodeMapper().read(bytesOf(type));
    }

    /** Reads {@code type}'s already-compiled {@code .class} bytes from the test classpath. */
    private static byte @NotNull [] bytesOf(@NotNull Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in =
                ClassWorldCreateClassTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            return in.readAllBytes();
        }
    }

    /** A plausible target {@link Path} for {@code type}; the world only stores it, it is never read here. */
    @NotNull
    private static Path pathFor(@NotNull Class<?> type) {
        return Path.of(type.getName().replace('.', '/') + ".class");
    }
}
