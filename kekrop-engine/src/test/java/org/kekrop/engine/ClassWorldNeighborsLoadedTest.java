package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.kekrop.engine.e5.Outer;
import org.kekrop.model.ast.class_.KekropClass;

/**
 * The oracle for the engine-internal <b>neighbor-load counter</b> on {@link ClassWorld} — pinned
 * directly, against the package-private {@code ClassWorld} surface so the contract is anchored
 * regardless of how the count is later surfaced in the run summary (that is the run-level test; this slice
 * adds <b>no</b> public {@code Context} change).
 * <p>
 * The counter ({@code int neighborsLoaded()}, sitting beside {@link ClassWorld#size()} off the public
 * {@link Context} surface) reports how many neighbors were <b>actually read from disk</b> during the run —
 * the denominator of the additive "stitched N neighbor(s)" run summary. Its load-bearing semantics, pinned
 * here:
 * <ul>
 *   <li><b>One increment per real file read.</b> Two distinct neighbors loaded count as two; an
 *       idempotent reload of an already-registered neighbor (the early-return branch of
 *       {@link ClassWorld#loadNeighbor(String)}) does <b>not</b> re-read and does <b>not</b> double-count.</li>
 *   <li><b>An already-entered class reached as a neighbor is not counted.</b> When a neighbor's qName equals
 *       a class already {@link ClassWorld#enter entered}, {@code loadNeighbor} returns the entered
 *       {@code Entry} through the same early return — no disk read happens, so the count stays put.</li>
 * </ul>
 * Models are <b>real</b> instances read from compiled fixtures through {@code kekrop-bytecode} (mocking model AST
 * is prohibited). This test lives in {@code org.kekrop.engine} to reach the package-private
 * {@code ClassWorld} / {@code neighborsLoaded()}.
 * <p>
 * The test drives {@code ClassWorld.neighborsLoaded()} directly — unavoidable, as no other engine type
 * exposes the count.
 */
@DisplayName("ClassWorld.neighborsLoaded counts neighbors actually read from disk, once each")
class ClassWorldNeighborsLoadedTest {

    // --- one increment per real file read; an idempotent reload does not double-count
    // ------------------

    // Pins ENGINE-NEIGHBOR-19.
    @Test
    @DisplayName("two distinct neighbors loaded plus one reload count as exactly two reads")
    void twoDistinctNeighborsPlusOneReloadCountAsTwo(@TempDir Path classesDir) throws IOException {
        // Arrange: stage two distinct neighbors under classesDir.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        copyCompiledClassInto(classesDir, Outer.Inner.class);
        ClassWorld world = new ClassWorld(classesDir);

        // Act: load two distinct neighbors, then reload one of them (the idempotent early-return
        // branch).
        world.loadNeighbor(EditedAlpha.class.getName());
        world.loadNeighbor(Outer.Inner.class.getName());
        world.loadNeighbor(EditedAlpha.class.getName()); // reload: no re-read, no re-count

        // Assert: exactly two neighbors were actually read from disk.
        assertThat(world.neighborsLoaded()).isEqualTo(2);
    }

    // --- a neighbor whose qName equals an already-entered class is not counted (the early return
    // wins) --

    // Pins ENGINE-NEIGHBOR-19.
    @Test
    @DisplayName("a neighbor whose qName equals an already-entered class is not counted")
    void neighborEqualToEnteredClassIsNotCounted(@TempDir Path classesDir) throws IOException {
        // Arrange: enter a class directly (its model/bytes come from the test classpath, not from
        // classesDir, which stays EMPTY). A real file read for this qName would therefore FAIL —
        // proving the
        // count is driven only by the file-read branch, never by the entered-class early return.
        ClassWorld world = new ClassWorld(classesDir);
        KekropClass<?> entered = modelOf(EditedAlpha.class);
        world.enter(entered, bytesOf(EditedAlpha.class), pathFor(EditedAlpha.class));

        // Act: reach the entered class by its own qName as a neighbor — hits the idempotent early
        // return.
        world.editNeighbor(entered.getQName());

        // Assert: nothing was read from disk, so the neighbor-load count stays zero.
        assertThat(world.neighborsLoaded()).isZero();
    }

    // --- Fixture helpers (mirror ClassWorldNeighborLoaderTest / ClassWorldNeighborContextTest)
    // ---------

    /** Reads a real {@link KekropClass} model from {@code type}'s compiled bytes through {@code kekrop-bytecode}. */
    @NotNull
    private static KekropClass<?> modelOf(@NotNull Class<?> type) throws IOException {
        return new BytecodeMapper().read(bytesOf(type));
    }

    /** Reads {@code type}'s already-compiled {@code .class} bytes from the test classpath. */
    private static byte @NotNull [] bytesOf(@NotNull Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in =
                ClassWorldNeighborsLoadedTest.class
                        .getClassLoader()
                        .getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            return in.readAllBytes();
        }
    }

    /** A plausible target {@link Path} for {@code type}; the world only stores it, it is never read here. */
    @NotNull
    private static Path pathFor(@NotNull Class<?> type) {
        return Path.of(type.getName().replace('.', '/') + ".class");
    }

    /**
     * Copies the already-compiled {@code .class} of {@code type} from the test classpath into
     * {@code classesDir}, preserving its package path (the {@code $}-form name for a nested type), and
     * returns the written file.
     */
    @NotNull
    private Path copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
        return target;
    }
}
