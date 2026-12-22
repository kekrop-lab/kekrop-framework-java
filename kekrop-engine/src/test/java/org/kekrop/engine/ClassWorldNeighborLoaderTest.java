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
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.e5.Outer;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;

/**
 * The oracle for the engine-internal <b>on-demand neighbor loader</b> — pinned directly,
 * against the engine-internal {@code ClassWorld} surface so the contract is anchored
 * regardless of how the loader is later wired into a public {@code Context} reach (that is a separate test; this
 * slice adds <b>no</b> public {@code Context} change).
 * <p>
 * What the loader must do, given a class's qualified name: resolve its {@code .class} file under the engine's
 * {@code classesDir}, read it through the {@code kekrop-bytecode} facade ({@code BytecodeMapper.read}), and
 * register it as a flat {@link ClassWorld.Entry} keyed by the qualified name with its own {@code source}
 * {@link Path}, <b>reusing the existing change-tracking machinery</b> (a class counts as changed iff its
 * entry's builder was actually mutated — narrowed from "iff a builder was requested"; a
 * request alone no longer marks it, only a real mutator call on the returned builder does). The
 * behaviors this test pins:
 * <ul>
 *   <li><b>qName &rarr; path &rarr; model.</b> A qualified name resolves to {@code classesDir/pkg/Name.class},
 *       the file is read via the Class-File API into a real model, and an {@code Entry} carrying that {@code source} path
 *       and that model is registered.</li>
 *   <li><b>Nested-class mapping.</b> {@code pkg.Outer$Inner} maps to {@code classesDir/pkg/Outer$Inner.class}
 *       — the {@code $} of a binary nested name is preserved in the file path.</li>
 *   <li><b>Change-tracking reused.</b> A freshly loaded neighbor is registered but <b>unchanged</b> (absent
 *       from {@link ClassWorld#changedEntries()}); requesting a builder for it ({@code Entry.edit()}) does
 * <b>not</b>, by itself, mark it changed — only a real mutator call on that builder
 *       does, exactly like an entered class.</li>
 *   <li><b>Read via the Class-File API, never classloaded; missing &rarr; located {@link EngineException}.</b> The neighbor
 *       is resolved from a file on disk, not from a class loader: a qualified name whose {@code .class} is
 *       absent from {@code classesDir} fails with an {@link EngineException} whose message locates the
 *       missing neighbor — <i>even when that class is present on the test classpath</i>, proving the loader
 *       does not fall back to classloading.</li>
 * </ul>
 * Models are <b>real</b> instances read from compiled fixtures through {@code kekrop-bytecode} (mocking model
 * AST is prohibited). This test lives in {@code org.kekrop.engine} to reach the package-private
 * {@code ClassWorld} / {@code Entry}.
 * <p>
 * <b>Minimal contract surface.</b> The loader's exact
 * placement is a design freedom; to make the <i>outcome</i> observable this test drives a single
 * engine-internal entry point on {@code ClassWorld}:
 * {@code ClassWorld.Entry loadNeighbor(Path classesDir, String qName)} — resolve + Class-File API read + register,
 * returning the registered {@code Entry}. It is deliberately the thinnest surface that exposes the
 * registration outcome: one new method, no constructor change (a {@code BytecodeMapper} is stateless and
 * can be created internally), and it reuses the existing {@code Entry} type and change-tracking. The test
 * intentionally makes <b>no</b> assertion about the world's cursor ({@code currentClass()}), since whether
 * loading a neighbor repositions the cursor is an undecided design point this test need not fix. If the
 * loader moves into a separate {@code NeighborLoader} collaborator, the behavioral assertions below (path
 * mapping, the Class-File API read, unchanged-on-load, located {@code EngineException}) transfer unchanged — only the
 * call site differs.
 * <p>
 * The test drives {@code ClassWorld.loadNeighbor(...)} directly — unavoidable, as no other engine type
 * carries neighbor-loading behavior.
 */
@DisplayName(
        "engine-internal on-demand neighbor loader: resolve under classesDir, Class-File API read, register a flat Entry")
class ClassWorldNeighborLoaderTest {

    // --- qName -> path -> model: resolve under classesDir, read via the Class-File API, register
    // the Entry -----------

    // Pins ENGINE-NEIGHBOR-3.
    @Test
    @DisplayName(
            "loadNeighbor resolves the qName to classesDir/pkg/Name.class, reads it via the Class-File API, and registers an Entry")
    void loadNeighborResolvesUnderClassesDirReadsViaAsmAndRegistersEntry(@TempDir Path classesDir)
            throws IOException {
        // Arrange: stage a neighbor's compiled .class under its package path inside classesDir.
        Path neighborFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        ClassWorld world = new ClassWorld(classesDir);
        String qName = EditedAlpha.class.getName();

        // Act: load the neighbor by qualified name.
        ClassWorld.Entry entry = world.loadNeighbor(qName);

        // Assert: the entry carries the resolved source path and a real model read from the file
        // via the Class-File API.
        assertThat(entry.source()).isEqualTo(neighborFile);
        assertThat(entry.result().getQName()).isEqualTo(qName);
        assertThat(world.size()).isEqualTo(1);
    }

    // --- nested-class qName mapping: pkg.Outer$Inner -> classesDir/pkg/Outer$Inner.class
    // --------------

    // Pins ENGINE-NEIGHBOR-2.
    @Test
    @DisplayName("a nested-class qName (pkg.Outer$Inner) maps to classesDir/pkg/Outer$Inner.class")
    void nestedClassQNameMapsToDollarFile(@TempDir Path classesDir) throws IOException {
        // Arrange: stage the nested type's own artifact (Outer$Inner.class) under its package path.
        Path innerFile = copyCompiledClassInto(classesDir, Outer.Inner.class);
        ClassWorld world = new ClassWorld(classesDir);
        String nestedQName = Outer.Inner.class.getName(); // org.kekrop.engine.e5.Outer$Inner

        // Act.
        ClassWorld.Entry entry = world.loadNeighbor(nestedQName);

        // Assert: the $-form binary name resolved to the Outer$Inner.class file, and a model was
        // read.
        assertThat(entry.source()).isEqualTo(innerFile);
        assertThat(entry.result()).isNotNull();
    }

    // --- change-tracking reused: registered-but-unchanged on load, changed only once a builder is
    // asked

    // Pins ENGINE-NEIGHBOR-3.
    @Test
    @DisplayName(
            "a freshly loaded neighbor is registered but unchanged; mutating its builder marks it changed")
    void freshlyLoadedNeighborIsUnchangedAndReusesChangeTracking(@TempDir Path classesDir)
            throws IOException {
        // Arrange: load a neighbor.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        ClassWorld world = new ClassWorld(classesDir);
        ClassWorld.Entry entry = world.loadNeighbor(EditedAlpha.class.getName());

        // Assert (on load): registered, but NOT changed — it is absent from the changed set.
        assertThat(entry.changed()).isFalse();
        assertThat(world.changedEntries()).isEmpty();

        // Act: request a builder for the neighbor's entry. This alone no longer marks it
        // changed — only an actual mutator call on the returned builder does.
        KekropClassBuilder<?, ?, ?> builder = entry.edit();
        assertThat(entry.changed())
                .as("requesting the builder alone must not mark it changed")
                .isFalse();

        builder.withAccessLevel(AccessLevel.PUBLIC);

        // Assert: now changed, and present exactly once in the changed set with its own source.
        assertThat(entry.changed()).isTrue();
        assertThat(world.changedEntries()).hasSize(1);
        assertThat(world.changedEntries().iterator().next().source()).isEqualTo(entry.source());
    }

    // --- idempotent reload: a second load returns the same Entry, preserving accumulated edits
    // ---------

    // Pins ENGINE-NEIGHBOR-4.
    @Test
    @DisplayName(
            "a second loadNeighbor for the same qName returns the already-registered Entry, preserving accumulated edits")
    void secondLoadReturnsSameEntryAndPreservesAccumulatedEdits(@TempDir Path classesDir)
            throws IOException {
        // Arrange: load a neighbor, then request a builder so the entry becomes changed.
        Path staged = copyCompiledClassInto(classesDir, EditedAlpha.class);
        ClassWorld world = new ClassWorld(classesDir);
        String qName = EditedAlpha.class.getName();
        ClassWorld.Entry first = world.loadNeighbor(qName);
        first.edit()
                .withAccessLevel(
                        AccessLevel
                                .PUBLIC); // mark it changed between the two loads (a real mutator)
        // The reload short-circuit touches neither disk nor classpath: deleting the file must not
        // break it.
        Files.delete(staged);

        // Act: load the same neighbor again.
        ClassWorld.Entry second = world.loadNeighbor(qName);

        // Assert: the very same Entry is returned (no re-read, no replacement), and the
        // accumulated/changed
        // state survives — the neighbor is registered once and still present once in the changed
        // set.
        assertThat(second).isSameAs(first);
        assertThat(second.changed()).isTrue();
        assertThat(world.size()).isEqualTo(1);
        assertThat(world.changedEntries()).hasSize(1);
        assertThat(world.changedEntries().iterator().next()).isSameAs(first);
    }

    // --- malformed .class on disk -> located EngineException wrapping the facade's
    // BytecodeException -----

    // Pins ENGINE-NEIGHBOR-5.
    @Test
    @DisplayName(
            "a malformed .class under classesDir fails with a located EngineException caused by BytecodeException")
    void malformedNeighborThrowsLocatedEngineExceptionCausedByBytecodeException(
            @TempDir Path classesDir) throws IOException {
        // Arrange: stage corrupt bytes at the exact path the qName resolves to, so the file IS
        // found but
        // the kekrop-bytecode facade rejects it on read.
        ClassWorld world = new ClassWorld(classesDir);
        String qName = EditedAlpha.class.getName();
        Path corrupt = classesDir.resolve(qName.replace('.', '/') + ".class");
        Files.createDirectories(corrupt.getParent());
        Files.write(corrupt, new byte[] {0x00, 0x01, 0x02, 0x03});

        // Act + Assert: a located EngineException naming the neighbor, caused by the facade's
        // BytecodeException.
        assertThatThrownBy(() -> world.loadNeighbor(qName))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(qName)
                .hasCauseInstanceOf(BytecodeException.class);
    }

    // --- read via the Class-File API, never classloaded; missing neighbor -> located
    // EngineException -----------------

    // Pins ENGINE-NEIGHBOR-5.
    @Test
    @DisplayName(
            "a neighbor absent from classesDir fails with a located EngineException, even when the class is on the classpath")
    void missingNeighborThrowsLocatedEngineExceptionAndDoesNotClassload(@TempDir Path classesDir) {
        // Arrange: an EMPTY classesDir, but request a qName that DOES resolve as a loadable class
        // on the
        // test classpath. A loader that classloaded by name would "find" it; one that reads the
        // .class
        // file via the Class-File API must fail because the file is absent here.
        ClassWorld world = new ClassWorld(classesDir);
        String qName = EditedAlpha.class.getName();

        // Act + Assert: a located EngineException naming the missing neighbor — not a classloaded
        // fallback.
        assertThatThrownBy(() -> world.loadNeighbor(qName))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(qName);
    }

    // --- Fixture helpers (mirrors KekropEngineRunScopedWorldTest)
    // -------------------------------------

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
