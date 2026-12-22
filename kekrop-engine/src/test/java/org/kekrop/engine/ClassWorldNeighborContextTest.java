package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.e5.Outer;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * The oracle for the public {@link Context} <b>neighbor surface</b> — general neighbor-by-name,
 * pinned against the engine-internal {@link ClassWorld} (which implements {@link Context}) so
 * the locked method names are anchored regardless of internal wiring. The surface layers two thin public methods
 * over the on-demand loader:
 * <ul>
 *   <li>{@code KekropClass<?> neighbor(String qName)} — load on demand, return the neighbor's
 *       <b>accumulated</b> model ({@code Entry.currentModel()}); does <b>not</b> mark it changed; does
 *       <b>not</b> move the cursor.</li>
 *   <li>{@code KekropClassBuilder<?,?,?> editNeighbor(String qName)} — load on demand, return the
 *       neighbor's builder ({@code Entry.edit()}); requesting it does <b>not</b>, by itself, mark the
 * neighbor changed — only a real mutator call on the returned builder does; does
 *       <b>not</b> move the cursor.</li>
 * </ul>
 * The behaviors this test pins (the accumulated-read and the write-once-at-end change-tracking
 * invariants extend to neighbors, and the cursor is sacrosanct):
 * <ul>
 *   <li><b>Reach + read (accumulated).</b> {@code neighbor(qName)} returns the neighbor's model, and once a
 *       builder was already requested for it via {@code editNeighbor}, the read reflects those edits — the
 *       driving scenario: a handler on {@code Outer} reaches {@code Outer$Inner}.</li>
 *   <li><b>{@code editNeighbor} + a mutator marks changed exactly once.</b> Once the returned builder is
 *       actually mutated, the reached neighbor lands in {@link ClassWorld#changedEntries()} once, so the
 * engine writes it back once — {@code editNeighbor} alone does not.</li>
 *   <li><b>A pure {@code neighbor} read does not mark changed.</b> Reading is not a change — the neighbor
 *       stays absent from {@code changedEntries()}.</li>
 *   <li><b>Neighbor access never moves the cursor.</b> After {@code enter}ing {@code A} and then reaching
 *       {@code B} via {@code neighbor}/{@code editNeighbor}, {@code currentClass()}/{@code editClass()}
 *       still act on {@code A}.</li>
 *   <li><b>A neighbor equal to an entered class is the one shared entry/builder.</b> Reaching by the qName
 *       of an already-{@code enter}ed class resolves to the SAME {@code Entry}/builder (the loader's keying
 *       contract), so it is changed once, not twice.</li>
 *   <li><b>A missing neighbor surfaces a located {@link EngineException} through the {@code Context}
 *       method</b> — both {@code neighbor} and {@code editNeighbor} — whose message names the qName.</li>
 * </ul>
 * Models are <b>real</b> instances read from compiled fixtures through {@code kekrop-bytecode} (mocking model
 * AST is prohibited). This test lives in {@code org.kekrop.engine} to reach the package-private
 * {@code ClassWorld} / {@code Entry}.
 * <p>
 * <b>Surface under test.</b> The two method names/signatures above, plus the
 * structural change the surface makes to the loader: {@code ClassWorld} gains a {@code classesDir} constructor
 * arg ({@code new ClassWorld(Path)}) and {@code loadNeighbor(Path, String)} collapses to
 * {@code loadNeighbor(String)} resolving under that field. The test drives
 * the {@code Context.neighbor}/{@code editNeighbor} methods and the {@code ClassWorld(Path)} constructor
 * directly — unavoidable, as no other engine type carries the neighbor Context surface.
 */
@DisplayName(
        "Context neighbor surface: reach + read accumulated, edit marks changed once, cursor untouched")
class ClassWorldNeighborContextTest {

    // --- reach + read a neighbor: the accumulated model (an earlier editNeighbor's edits show)
    // ---------

    // Pins ENGINE-NEIGHBOR-7.
    @Test
    @DisplayName(
            "neighbor(qName) reaches and reads the neighbor, reflecting an earlier editNeighbor's accumulated edits")
    void neighborReadsTheReachedNeighborAccumulated(@TempDir Path classesDir) throws IOException {
        // Arrange: stage the nested neighbor Outer$Inner under classesDir (the driving Outer ->
        // Inner reach).
        copyCompiledClassInto(classesDir, Outer.Inner.class);
        ClassWorld world = new ClassWorld(classesDir);
        String innerQName = Outer.Inner.class.getName(); // org.kekrop.engine.e5.Outer$Inner

        // A bare read returns the neighbor's model with no methods of our own yet.
        assertThat(declaredMethodNames(world.neighbor(innerQName))).doesNotContain("reached");

        // Act: edit the neighbor through editNeighbor (add reached()), then read it back via
        // neighbor.
        addIntMethod(world, innerQName, "reached", 7);
        KekropClass<?> accumulated = world.neighbor(innerQName);

        // Assert: the pure read reflects the accumulated edit made through editNeighbor on the SAME
        // neighbor.
        assertThat(declaredMethodNames(accumulated)).contains("reached");
    }

    // --- editNeighbor() + a mutator marks the neighbor changed (request alone does not), landing
    // --
    // --- in the changed set exactly once
    // ---------------------------------------------------------------

    // Pins ENGINE-NEIGHBOR-7.
    // Pins FRAMEWORK-TRACKING-5
    @Test
    @DisplayName(
            "editNeighbor(qName) + a mutator marks the reached neighbor changed; it lands in changedEntries exactly once")
    void editNeighborMarksChangedExactlyOnce(@TempDir Path classesDir) throws IOException {
        // Arrange.
        Path innerFile = copyCompiledClassInto(classesDir, Outer.Inner.class);
        ClassWorld world = new ClassWorld(classesDir);
        String innerQName = Outer.Inner.class.getName();

        // Act: reach + edit the neighbor twice (a second edit must accumulate, not register a
        // second entry).
        world.editNeighbor(innerQName);
        KekropClassBuilder<?, ?, ?> builder = world.editNeighbor(innerQName);
        // Merely requesting the builder — even twice — does not mark it changed; a real mutator
        // does.
        builder.withAccessLevel(AccessLevel.PUBLIC);

        // Assert: the neighbor is changed and present exactly once, with its own resolved source
        // file.
        assertThat(world.changedEntries()).hasSize(1);
        assertThat(world.changedEntries().iterator().next().source()).isEqualTo(innerFile);
    }

    // --- a pure neighbor read does NOT mark the neighbor changed
    // --------------------------------------

    // Pins ENGINE-NEIGHBOR-7.
    // Pins FRAMEWORK-TRACKING-5
    @Test
    @DisplayName("neighbor(qName) is a pure read: it does not mark the reached neighbor changed")
    void neighborReadDoesNotMarkChanged(@TempDir Path classesDir) throws IOException {
        // Arrange.
        copyCompiledClassInto(classesDir, Outer.Inner.class);
        ClassWorld world = new ClassWorld(classesDir);

        // Act: reach + read the neighbor, never requesting a builder for it.
        KekropClass<?> reached = world.neighbor(Outer.Inner.class.getName());

        // Assert: reading is not a change — the neighbor is absent from the changed set.
        assertThat(reached).isNotNull();
        assertThat(world.changedEntries()).isEmpty();
    }

    // --- neighbor access never moves the cursor (currentClass()/editClass() still act on the
    // entered A)

    // Pins ENGINE-NEIGHBOR-6.
    @Test
    @DisplayName(
            "reaching a neighbor via neighbor()/editNeighbor() does not move the cursor off the entered class")
    void neighborAccessDoesNotMoveTheCursor(@TempDir Path classesDir) throws IOException {
        // Arrange: enter A = Outer (the handled class, the cursor); stage B = Outer$Inner as the
        // neighbor.
        copyCompiledClassInto(classesDir, Outer.Inner.class);
        ClassWorld world = new ClassWorld(classesDir);
        KekropClass<?> outer = modelOf(Outer.class);
        String outerQName = outer.getQName();
        world.enter(outer, bytesOf(Outer.class), pathFor(Outer.class));

        // Act: reach the neighbor B both ways — neither call may reposition the cursor.
        world.neighbor(Outer.Inner.class.getName());
        world.editNeighbor(Outer.Inner.class.getName());

        // Assert: the cursor still points at A — currentClass() reports A, and editClass() acts on
        // A.
        assertThat(world.currentClass().getQName()).isEqualTo(outerQName);
        assertThat(world.editClass().build().getQName()).isEqualTo(outerQName);
    }

    // --- a neighbor equal to an already-entered class is the one shared Entry/builder
    // -----------------

    // Pins ENGINE-NEIGHBOR-8.
    @Test
    @DisplayName(
            "a neighbor whose qName equals an entered class resolves to the one shared Entry/builder")
    void neighborEqualToEnteredClassSharesOneEntryAndBuilder(@TempDir Path classesDir)
            throws IOException {
        // Arrange: enter Outer, then take its builder via the cursor. classesDir stays empty:
        // editNeighbor by
        // the entered class's own qName must hit the already-registered entry (the loader's reload
        // short-circuit),
        // NOT re-read a file — proving the entered class and the neighbor are the ONE shared entry.
        ClassWorld world = new ClassWorld(classesDir);
        KekropClass<?> outer = modelOf(Outer.class);
        world.enter(outer, bytesOf(Outer.class), pathFor(Outer.class));
        KekropClassBuilder<?, ?, ?> viaCursor = world.editClass();

        // Act: reach the same class as a neighbor by its own qName.
        KekropClassBuilder<?, ?, ?> viaNeighbor = world.editNeighbor(outer.getQName());
        // A real mutator call — merely requesting the shared builder twice does not mark it
        // changed.
        viaNeighbor.withAccessLevel(AccessLevel.PUBLIC);

        // Assert: the very same builder is handed back (one shared Entry), and it is changed
        // exactly once.
        assertThat(viaNeighbor).isSameAs(viaCursor);
        assertThat(world.changedEntries()).hasSize(1);
    }

    // --- a missing neighbor surfaces a located EngineException through BOTH Context methods
    // -----------

    @Test
    @DisplayName(
            "a missing neighbor fails with a located EngineException naming the qName, via neighbor and editNeighbor")
    void missingNeighborSurfacesLocatedEngineExceptionThroughContextMethods(
            @TempDir Path classesDir) {
        // Arrange: an EMPTY classesDir, but a qName that DOES resolve as a loadable class on the
        // test
        // classpath. A classloaded fallback would "find" it; reading the .class via the Class-File
        // API must fail since the
        // file is absent here. The failure must surface through the public Context methods, naming
        // the qName.
        ClassWorld world = new ClassWorld(classesDir);
        String qName = EditedAlpha.class.getName();

        assertThatThrownBy(() -> world.neighbor(qName))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(qName);

        assertThatThrownBy(() -> world.editNeighbor(qName))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(qName);
    }

    // --- Fixture helpers (mirror ClassWorldNeighborLoaderTest / RunScopedClassWorldTest)
    // --------------

    /**
     * Edits the reached neighbor through {@code editNeighbor(qName)} by adding
     * {@code public int <methodName>() { return <value>; }}, built entirely as model AST (mirrors the
     * editing handlers). The neighbor's own model (read via {@code neighbor(qName)}) is the method's
     * owning class, exactly as a handler would pass {@code ctx.currentClass()}.
     */
    private static void addIntMethod(
            @NotNull ClassWorld world,
            @NotNull String qName,
            @NotNull String methodName,
            int value) {
        KekropPlainMethod method =
                new KekropPlainMethodBuilder(
                                methodName,
                                new KekropReturnTypeBuilder(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .withOwnClass(world.neighbor(qName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(value)
                                                        .build())
                                        .build())
                        .build();

        ((KekropPlainClassBuilder) world.editNeighbor(qName)).withMethod(method);
    }

    /** Returns the declared-method names of {@code model} (a plain class) in declaration order. */
    @NotNull
    private static List<String> declaredMethodNames(@NotNull KekropClass<?> model) {
        List<String> names = new ArrayList<>();
        for (KekropPlainMethod method : ((KekropPlainClass) model).getDeclaredMethods()) {
            names.add(method.getName());
        }
        return names;
    }

    /** Reads a real {@link KekropClass} model from {@code type}'s compiled bytes through {@code kekrop-bytecode}. */
    @NotNull
    private static KekropClass<?> modelOf(@NotNull Class<?> type) throws IOException {
        return new BytecodeMapper().read(bytesOf(type));
    }

    /** Reads {@code type}'s already-compiled {@code .class} bytes from the test classpath. */
    private static byte @NotNull [] bytesOf(@NotNull Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in =
                ClassWorldNeighborContextTest.class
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
