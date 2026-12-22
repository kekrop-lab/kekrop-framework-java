package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.e4.EditedBeta;
import org.kekrop.engine.e4.ReadOnlyTarget;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;

/**
 * The unit oracle for the run-scoped {@link ClassWorld} engine-internal API — pinned directly,
 * so the contract is anchored regardless of how {@link KekropEngine#run(EngineInput)} wires it.
 * <p>
 * {@code ClassWorld} stops being one-class and becomes a single run-scoped world: it holds an
 * insertion-ordered {@code qualifiedName -> Entry} map plus a "current class" cursor. The engine-internal
 * surface this test pins:
 * <ul>
 *   <li>{@code enter(model, originalBytes, source)} registers an {@code Entry} keyed by
 *       {@code model.getQName()} and positions the cursor on it; {@code currentClass()} then returns that
 *       model.</li>
 * <li>{@code editClass()} acts on the <b>cursor's</b> entry, but — narrowed, see
 *       {@code ClassWorldMutationFlagTest} for the dedicated oracle — no longer marks it changed by
 *       itself; that entry becomes changed only once a mutator is actually called on the returned
 *       builder. An entry only ever read (cursor moved on without editing, or edited-but-not-mutated)
 *       stays unchanged.</li>
 *   <li>{@code changedEntries()} returns the changed entries in <b>registration order</b>, and excludes
 *       the untouched ones — the run-scoped accumulation that lets the engine write each changed class back
 *       exactly once after the whole pass.</li>
 *   <li>each {@code Entry} carries its target {@code source} {@link Path}, its {@code originalBytes}, and a
 *       {@code result()} that is the built edit when changed — the write-back uses
 *       {@code mapper.write(entry.result(), entry.originalBytes())} onto {@code entry.source()}.</li>
 *   <li>edits accumulate on ONE shared builder per entry (a second {@code editClass()} on the same cursor
 *       returns the same builder).</li>
 * </ul>
 * Models are <b>real</b> instances read from compiled fixtures through {@code kekrop-bytecode} (mocking model
 * AST is prohibited). This test lives in {@code org.kekrop.engine} to reach the package-private
 * {@code ClassWorld} / {@code Entry}.
 */
@DisplayName(
        "ClassWorld is run-scoped: registers entries, marks the cursor's, accumulates the changed set")
class RunScopedClassWorldTest {

    // --- enter + cursor: the entered model is the current class
    // -------------------------------------

    @Test
    @DisplayName("enter registers an entry keyed by qualified name and positions the cursor on it")
    void enterRegistersEntryAndPositionsCursor() throws IOException {
        // Arrange.
        KekropClass<?> alpha = modelOf(EditedAlpha.class);
        ClassWorld world = new ClassWorld(Path.of("classes"));

        // Act: register and position the cursor on the entered class.
        world.enter(alpha, bytesOf(EditedAlpha.class), pathFor(EditedAlpha.class));

        // Assert: currentClass() reflects the entered model.
        assertThat(world.currentClass().getQName()).isEqualTo(alpha.getQName());
    }

    // --- editClass() + a mutator marks ONLY the cursor's entry changed (request alone does not)
    // ---

    // Pins ENGINE-TRACKING-3.
    @Test
    @DisplayName(
            "editClass accumulates onto one shared builder; a mutator on it marks the cursor's entry changed")
    void editClassMarksCursorEntryAndSharesOneBuilder() throws IOException {
        // Arrange.
        KekropClass<?> alpha = modelOf(EditedAlpha.class);
        ClassWorld world = new ClassWorld(Path.of("classes"));
        world.enter(alpha, bytesOf(EditedAlpha.class), pathFor(EditedAlpha.class));

        // Act: two edit requests on the same cursor must return the SAME builder (accumulation, not
        // reset).
        KekropClassBuilder<?, ?, ?> firstBuilder = world.editClass();
        KekropClassBuilder<?, ?, ?> secondBuilder = world.editClass();

        // Assert: same shared builder, and merely requesting it twice does NOT mark it changed —
        // only an actual mutator call does.
        assertThat(secondBuilder).isSameAs(firstBuilder);
        assertThat(world.changedEntries()).isEmpty();

        // Act: a real mutator call on the already-shared builder.
        secondBuilder.withAccessLevel(AccessLevel.PUBLIC);

        // Assert: NOW the entry is in the changed set.
        assertThat(world.changedEntries()).hasSize(1);
    }

    // --- the run-scoped accumulation: >1 changed entry, in registration order, untouched excluded
    // ---

    // Pins ENGINE-TRACKING-2.
    @Test
    @DisplayName(
            "changedEntries holds every edited entry in registration order and excludes the untouched")
    void changedEntriesAccumulatesEditedInOrderAndExcludesUntouched() throws IOException {
        // Arrange: register THREE entries in a fixed order: alpha (edited), read-only (untouched),
        // beta
        // (edited). Each enter() re-positions the cursor, so editing right after entering edits
        // that entry.
        ClassWorld world = new ClassWorld(Path.of("classes"));

        Path alphaPath = pathFor(EditedAlpha.class);
        Path betaPath = pathFor(EditedBeta.class);

        world.enter(modelOf(EditedAlpha.class), bytesOf(EditedAlpha.class), alphaPath);
        // A mutator call, not merely editClass(), is what marks alpha changed.
        world.editClass().withAccessLevel(AccessLevel.PUBLIC);

        world.enter(
                modelOf(ReadOnlyTarget.class),
                bytesOf(ReadOnlyTarget.class),
                pathFor(ReadOnlyTarget.class));
        // read-only: cursor moved on without editing -> stays unchanged

        world.enter(modelOf(EditedBeta.class), bytesOf(EditedBeta.class), betaPath);
        world.editClass().withAccessLevel(AccessLevel.PUBLIC); // beta is changed

        // Act.
        List<Path> changedSources = new java.util.ArrayList<>();
        for (ClassWorld.Entry entry : world.changedEntries()) {
            changedSources.add(entry.source());
        }

        // Assert: exactly the two EDITED entries, in registration order (alpha before beta); the
        // untouched
        // read-only entry is absent. Each entry exposes the source Path the engine writes back to.
        assertThat(changedSources).containsExactly(alphaPath, betaPath);
    }

    // --- an entry exposes its originalBytes and a result() for the write-once-at-end write
    // -----------

    @Test
    @DisplayName(
            "a changed entry exposes originalBytes and result() for mapper.write(result, originalBytes)")
    void changedEntryExposesOriginalBytesAndResult() throws IOException {
        // Arrange.
        byte[] originalBytes = bytesOf(EditedAlpha.class);
        ClassWorld world = new ClassWorld(Path.of("classes"));
        world.enter(modelOf(EditedAlpha.class), originalBytes, pathFor(EditedAlpha.class));
        // A mutator call, not merely editClass(), is what marks the entry changed.
        world.editClass().withAccessLevel(AccessLevel.PUBLIC);

        // Act.
        ClassWorld.Entry entry = world.changedEntries().iterator().next();

        // Assert: the entry carries exactly the bytes it was entered with (the opaque-body copy
        // source) and
        // a non-null built result — the two arguments of the write-once-at-end mapper.write(...)
        // call.
        assertThat(entry.originalBytes()).isEqualTo(originalBytes);
        assertThat(entry.result()).isNotNull();
    }

    // --- Fixture helpers
    // ----------------------------------------------------------------------------

    /** Reads a real {@link KekropClass} model from {@code type}'s compiled bytes through {@code kekrop-bytecode}. */
    @NotNull
    private static KekropClass<?> modelOf(@NotNull Class<?> type) throws IOException {
        return new BytecodeMapper().read(bytesOf(type));
    }

    /** Reads {@code type}'s already-compiled {@code .class} bytes from the test classpath. */
    private static byte @NotNull [] bytesOf(@NotNull Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in =
                RunScopedClassWorldTest.class.getClassLoader().getResourceAsStream(resource)) {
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
