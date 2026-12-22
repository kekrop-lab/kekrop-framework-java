package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.e5.Outer;

/**
 * The oracle for {@code ClassWorld.loadNeighbor}'s <b>compile-classpath fallback</b>: when a
 * neighbor is absent from {@code classesDir}, and only then, the loader now falls back to the run's
 * compile classpath ({@code classLoader.getResourceAsStream(binaryName + ".class")}) instead of failing
 * outright — read via the Class-File API exactly as a {@code classesDir} read, never a classload. This test drives the
 * package-private {@link ClassWorld} surface directly (the 3-arg constructor), so the four
 * cases are pinned independently of {@link KekropEngine#run(EngineInput)}'s own wiring:
 * <ul>
 *   <li><b>Unchanged:</b> a neighbor present under {@code classesDir} still resolves from there, even when
 *       a classpath {@code ClassLoader} is supplied — {@code classesDir} always wins.</li>
 *   <li><b>Fallback:</b> a neighbor absent from {@code classesDir} but present on the supplied classpath
 *       resolves through it.</li>
 *   <li><b>Absent from both:</b> a neighbor found in neither place still fails with a located
 * {@link EngineException} — the previous posture, unchanged in outcome.</li>
 *   <li><b>Read-only:</b> {@code editNeighbor} on a classpath-resolved neighbor fails fast with a message
 *       naming why, rather than silently no-opping or accepting a write that later vanishes.</li>
 * </ul>
 * The classesDir-only constructors ({@code ClassWorld(Path)} / {@code ClassWorld(Path, EngineLog)}) are
 * covered by the pre-existing {@code ClassWorldNeighborLoaderTest}, which this test does not duplicate —
 * that suite pins the "no classLoader supplied means no fallback at all" half of the contract (its
 * "even when the class is on the classpath" case), unaffected, since those constructors
 * default the fallback loader to {@code null}.
 */
@DisplayName(
        "ClassWorld.loadNeighbor falls back to the compile classpath, fallback-only and read-only")
class ClassWorldNeighborClasspathFallbackTest {

    // --- classesDir resolution stays unchanged, even with a classpath ClassLoader supplied
    // -------------

    // Pins ENGINE-NEIGHBOR-13.
    @Test
    @DisplayName(
            "classesDir resolution wins over the classpath fallback when the neighbor exists there")
    void classesDirResolutionUnchangedWhenClassLoaderSupplied(@TempDir Path classesDir)
            throws IOException {
        Path staged = copyCompiledClassInto(classesDir, EditedAlpha.class);
        ClassWorld world =
                new ClassWorld(classesDir, EngineLog.console(), getClass().getClassLoader());
        String qName = EditedAlpha.class.getName();

        ClassWorld.Entry entry = world.loadNeighbor(qName);

        assertThat(entry.source()).isEqualTo(staged);
        assertThat(entry.result().getQName()).isEqualTo(qName);
        assertThat(entry.readOnly()).isFalse();
        // A classesDir-resolved entry stays fully editable, exactly as before.
        assertThat(entry.edit()).isNotNull();
    }

    // --- fallback: absent from classesDir, present on the classpath
    // --------------------------------------

    // Pins ENGINE-NEIGHBOR-13, ENGINE-NEIGHBOR-19.
    @Test
    @DisplayName(
            "a neighbor absent from classesDir but present on the compile classpath is read through it via the Class-File API")
    void fallsBackToClasspathWhenAbsentFromClassesDir(@TempDir Path classesDir) {
        // classesDir stays EMPTY; the neighbor is reachable only via the supplied classpath
        // ClassLoader.
        ClassWorld world =
                new ClassWorld(classesDir, EngineLog.console(), getClass().getClassLoader());
        String qName = EditedAlpha.class.getName();

        ClassWorld.Entry entry = world.loadNeighbor(qName);

        assertThat(entry.result().getQName()).isEqualTo(qName);
        assertThat(entry.readOnly()).isTrue();
        assertThat(world.neighborsLoaded()).isEqualTo(1);
        // Registered but unchanged, exactly like a classesDir-resolved neighbor on load.
        assertThat(world.changedEntries()).isEmpty();
    }

    // --- absent from both: the previous failure posture is unchanged
    // -------------------------------------

    // Pins ENGINE-NEIGHBOR-16.
    // Pins FRAMEWORK-TRACKING-12
    @Test
    @DisplayName(
            "a neighbor absent from both classesDir and the compile classpath fails with a located EngineException")
    void absentFromBothFailsWithLocatedEngineException(@TempDir Path classesDir) {
        ClassWorld world =
                new ClassWorld(classesDir, EngineLog.console(), getClass().getClassLoader());
        String qName = "org.kekrop.engine.e5.DoesNotExistAnywhereAtAll";

        assertThatThrownBy(() -> world.loadNeighbor(qName))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(qName);
    }

    // --- read-only: editNeighbor on a classpath-resolved neighbor fails fast
    // -----------------------------

    // Pins ENGINE-NEIGHBOR-14.
    // Pins FRAMEWORK-TRACKING-12
    @Test
    @DisplayName(
            "editNeighbor on a classpath-resolved neighbor fails fast: read-only, never written back")
    void editNeighborOnClasspathResolvedNeighborFailsFast(@TempDir Path classesDir) {
        ClassWorld world =
                new ClassWorld(classesDir, EngineLog.console(), getClass().getClassLoader());
        String qName = EditedAlpha.class.getName();

        assertThatThrownBy(() -> world.editNeighbor(qName))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(qName)
                .hasMessageContaining("read-only");

        // The failed edit attempt must not have registered a change; a plain read still works
        // normally.
        assertThat(world.changedEntries()).isEmpty();
        assertThat(world.neighbor(qName).getQName()).isEqualTo(qName);
    }

    // --- additional edge cases: order of read/edit does not open a write path -------------------

    // Pins ENGINE-NEIGHBOR-14.
    // Pins FRAMEWORK-TRACKING-12
    @Test
    @DisplayName(
            "reading a classpath-resolved neighbor via neighbor() first, then calling editNeighbor(), "
                    + "still fails fast — the read-side reach must not hand back a writable entry on a later request")
    void neighborReadFirstThenEditNeighborStillFailsFastOnClasspathResolvedNeighbor(
            @TempDir Path classesDir) {
        ClassWorld world =
                new ClassWorld(classesDir, EngineLog.console(), getClass().getClassLoader());
        String qName = EditedAlpha.class.getName();

        // Read side first: registers the read-only classpath entry.
        assertThat(world.neighbor(qName).getQName()).isEqualTo(qName);
        assertThat(world.neighborsLoaded()).isEqualTo(1);

        // The SAME entry, reached a second time via the edit side, must still be closed for
        // writing.
        assertThatThrownBy(() -> world.editNeighbor(qName))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(qName)
                .hasMessageContaining("read-only");

        assertThat(world.changedEntries()).isEmpty();
        // The failed edit attempt is an idempotent-reload branch (the entry already existed from
        // the read
        // above), so it must not have re-read anything: the count stays at the ONE real read.
        assertThat(world.neighborsLoaded()).isEqualTo(1);
    }

    // Pins ENGINE-NEIGHBOR-14.
    // Pins FRAMEWORK-TRACKING-12
    @Test
    @DisplayName(
            "two independent editNeighbor() attempts on the same classpath-resolved neighbor both "
                    + "fail fast, and neighborsLoaded() still counts exactly one real read — the second request never "
                    + "hands back a writable entry, nor does it re-read")
    void repeatedEditNeighborAttemptsOnClasspathResolvedNeighborStayFailFastAndCountOnce(
            @TempDir Path classesDir) {
        ClassWorld world =
                new ClassWorld(classesDir, EngineLog.console(), getClass().getClassLoader());
        String qName = EditedAlpha.class.getName();

        assertThatThrownBy(() -> world.editNeighbor(qName))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("read-only");
        assertThatThrownBy(() -> world.editNeighbor(qName))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("read-only");

        assertThat(world.changedEntries()).isEmpty();
        assertThat(world.neighborsLoaded())
                .as(
                        "one real classpath read for the first attempt; the second is the idempotent-reload "
                                + "early return and must not re-read or double-count")
                .isEqualTo(1);
    }

    // --- nested binary name resolution through the classpath fallback specifically -------------

    // Pins ENGINE-NEIGHBOR-13.
    @Test
    @DisplayName(
            "a nested-class qName (Outer$Inner) absent from classesDir resolves through the classpath "
                    + "fallback exactly like a top-level one — the '$' of the binary name is preserved by the fallback's "
                    + "own path-mapping logic (readFromClasspath), not only classesDir's")
    void nestedClassQNameResolvesThroughClasspathFallbackWhenAbsentFromClassesDir(
            @TempDir Path classesDir) {
        // classesDir stays EMPTY; only the classpath ClassLoader carries Outer$Inner.
        ClassWorld world =
                new ClassWorld(classesDir, EngineLog.console(), getClass().getClassLoader());
        String nestedQName = Outer.Inner.class.getName(); // org.kekrop.engine.e5.Outer$Inner

        ClassWorld.Entry entry = world.loadNeighbor(nestedQName);

        assertThat(entry.result().getQName()).isEqualTo(nestedQName);
        assertThat(entry.readOnly()).isTrue();
        assertThat(world.neighborsLoaded()).isEqualTo(1);
    }

    // --- malformed bytes reachable ONLY via the classpath fallback ------------------------------

    // Pins ENGINE-NEIGHBOR-16.
    @Test
    @DisplayName(
            "malformed bytes reachable ONLY via the classpath fallback (absent from classesDir) fail "
                    + "with a located EngineException wrapping BytecodeException, and the message names the classpath "
                    + "as the source — distinguishing a corrupt classpath read from a corrupt classesDir read")
    void malformedBytesOnlyOnTheClasspathFailWithLocatedEngineExceptionNamingTheClasspathSource(
            @TempDir Path classesDir) {
        String qName = "org.kekrop.engine.e5.QaOnlyOnClasspathCorrupt";
        String resource = qName.replace('.', '/') + ".class";
        // A ClassLoader that serves deliberately corrupt bytes for exactly this one resource name
        // and
        // delegates every other lookup to the real test classloader — classesDir stays EMPTY, so
        // this is
        // the ONLY byte source the loader can reach for qName.
        ClassLoader corruptingLoader =
                new SingleResourceClassLoader(
                        getClass().getClassLoader(),
                        Map.of(resource, new byte[] {0x00, 0x01, 0x02, 0x03}));
        ClassWorld world = new ClassWorld(classesDir, EngineLog.console(), corruptingLoader);

        assertThatThrownBy(() -> world.loadNeighbor(qName))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(qName)
                .as(
                        "the message must say the byte source was the classpath fallback, not classesDir — the "
                                + "two failure sites are otherwise indistinguishable to a reader of the build log")
                .hasMessageContaining("resolved from the compile classpath")
                .hasCauseInstanceOf(BytecodeException.class);

        // A failed read must not register a usable entry: neither counted as loaded nor changed.
        assertThat(world.neighborsLoaded()).isZero();
        assertThat(world.changedEntries()).isEmpty();
    }

    /**
     * A {@link ClassLoader} serving fixed byte contents for a caller-supplied set of resource names
     * (simulating a corrupt/truncated {@code .class} reachable only via the compile-classpath fallback),
     * delegating every other resource lookup to its parent unchanged.
     */
    private static final class SingleResourceClassLoader extends ClassLoader {
        @NotNull private final Map<String, byte[]> resources;

        SingleResourceClassLoader(
                @NotNull ClassLoader parent, @NotNull Map<String, byte[]> resources) {
            super(parent);
            this.resources = Map.copyOf(resources);
        }

        @Nullable
        @Override
        public InputStream getResourceAsStream(String name) {
            byte[] bytes = resources.get(name);
            if (bytes != null) {
                return new ByteArrayInputStream(bytes);
            }
            return super.getResourceAsStream(name);
        }
    }

    // --- Fixture helper (mirrors ClassWorldNeighborLoaderTest)
    // -------------------------------------------

    /**
     * Copies the already-compiled {@code .class} of {@code type} from the test classpath into
     * {@code classesDir}, preserving its package path, and returns the written file.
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
