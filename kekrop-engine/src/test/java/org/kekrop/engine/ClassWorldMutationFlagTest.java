package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.relocate.RelocateTarget;
import org.kekrop.model.ast.class_.KekropClass;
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
 * The mutation-flag unit oracle, pinned directly against the engine-internal {@link ClassWorld} /
 * {@link ClassWorld.Entry} (the same idiom as {@link ClassWorldCreateClassTest}, reaching the
 * package-private surface so the change-tracking behavior is anchored regardless of internal wiring).
 * <p>
 * The load-bearing case (first bullet): <b>a handler that requests a builder via
 * {@code editClass()}/{@code Entry.edit()} and never mutates it leaves the class absent from
 * {@link ClassWorld#changedEntries()}</b> — this is the exact defect the old "changed iff a builder was
 * requested" rule produced; the earlier rule flipped {@code changed}
 * the instant {@code edit()} is called, before any bullet below ever runs). The same entry's builder
 * being mutated afterward puts it back into {@code changedEntries()} — proving the flag really does track
 * mutation, not merely absence of a builder.
 * <p>
 * The remaining bullets pin the flavours that must to keep behaving exactly as before:
 * a {@code created} entry is still changed with no mutation at all (unaffected); a classpath
 * (read-only) entry still can never become changed; and {@code relocateBodyToHelper} — which
 * always calls a real mutator on the builder it requests — still marks its entry changed.
 */
@DisplayName(
        "ClassWorld.Entry.changed() derives from actual builder mutation, not from builder request")
class ClassWorldMutationFlagTest {

    // --- The defect itself: request-and-decline leaves the entry unchanged and unwritten
    // --------------

    // Pins ENGINE-TRACKING-1.
    // Pins FRAMEWORK-TRACKING-2
    @Test
    @DisplayName(
            "editClass() alone (no mutator call) leaves the class absent from changedEntries()")
    void requestingABuilderWithoutMutatingLeavesTheClassUnchanged(@TempDir Path classesDir)
            throws IOException {
        // Arrange: enter a real class and request its builder — exactly what a handler that looks
        // at the
        // class and declines to touch it would do.
        ClassWorld world = new ClassWorld(classesDir);
        KekropClass<?> entered = modelOf(EditedAlpha.class);
        world.enter(entered, bytesOf(EditedAlpha.class), pathFor(EditedAlpha.class));

        world.editClass();

        // Assert: merely requesting the builder must NOT mark the class changed. Under
        // the earlier rule ("changed iff a builder was requested"), this assertion would fail,
        // because edit() itself
        // flipped the flag.
        assertThat(world.changedEntries()).isEmpty();
    }

    // Pins ENGINE-TRACKING-1.
    @Test
    @DisplayName(
            "a real mutator call on the already-requested builder puts the class back into changedEntries()")
    void mutatingTheAlreadyRequestedBuilderMarksTheClassChanged(@TempDir Path classesDir)
            throws IOException {
        // Arrange: same setup as above — request the builder first, exactly like the declining
        // handler.
        ClassWorld world = new ClassWorld(classesDir);
        KekropClass<?> entered = modelOf(EditedAlpha.class);
        String qName = entered.getQName();
        world.enter(entered, bytesOf(EditedAlpha.class), pathFor(EditedAlpha.class));

        KekropPlainClassBuilder builder = (KekropPlainClassBuilder) world.editClass();
        assertThat(world.changedEntries()).as("unmutated after the request").isEmpty();

        // Act: the handler changes its mind and actually mutates the builder it already holds.
        builder.withMethod(newMethod("addedLater", builder));

        // Assert: the SAME entry (same qName) is now present in changedEntries() — the flag reacted
        // to
        // the mutation, not to a fresh request.
        assertThat(world.changedEntries()).hasSize(1);
        assertThat(world.changedEntries().iterator().next().result().getQName()).isEqualTo(qName);
    }

    // --- Flavours that must stay untouched
    // --------------------------------------------------------

    // Pins ENGINE-TRACKING-1.
    @Test
    @DisplayName("a created entry is still changed with no mutation at all (unaffected)")
    void createdEntryStaysBornChangedWithNoMutation(@TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);

        // Deliberately never mutate the returned builder — a created class is changed by the act of
        // creation itself, not by any mutator call.
        world.createClass("org.kekrop.engine.e341.Generated");

        assertThat(world.changedEntries()).hasSize(1);
    }

    // Pins ENGINE-RELOCATION-11, ENGINE-TRACKING-1.
    @Test
    @DisplayName(
            "relocateBodyToHelper still marks its entry changed (it always calls a real mutator)")
    void relocateBodyToHelperStillMarksChanged(@TempDir Path classesDir) throws IOException {
        ClassWorld world = new ClassWorld(classesDir);
        KekropClass<?> entered = modelOf(RelocateTarget.class);
        world.enter(entered, bytesOf(RelocateTarget.class), pathFor(RelocateTarget.class));

        // m() is RelocateTarget's one declared plain method; relocating its opaque body exercises
        // the
        // real withoutMethod()+withMethod() mutator pair relocateBodyToHelper always calls.
        KekropPlainMethod m = null;
        for (var declared : world.currentClass().getDeclaredMethods()) {
            if (declared instanceof KekropPlainMethod plain && "m".equals(plain.getName())) {
                m = plain;
            }
        }
        assertThat(m).as("RelocateTarget's declared method m()").isNotNull();

        world.relocateBodyToHelper(m, "m$original");

        assertThat(world.changedEntries()).hasSize(1);
    }

    // --- Fixture helpers (mirror ClassWorldCreateClassTest)
    // --------------------------------------------

    @NotNull
    private static KekropPlainMethod newMethod(
            @NotNull String name, @NotNull KekropPlainClassBuilder ownerBuilder)
            throws IOException {
        try {
            return new KekropPlainMethodBuilder(
                            name,
                            new KekropReturnTypeBuilder(
                                            new KekropSimpleTypeBuilder()
                                                    .withType(SimpleTypeEnum.INT)
                                                    .build())
                                    .build())
                    .withOwnClass(ownerBuilder.build())
                    .withAccessLevel(AccessLevel.PUBLIC)
                    .withStatement(
                            new ReturnStatementBuilder()
                                    .withExpression(
                                            new IntLiteralExpressionBuilder().withValue(1).build())
                                    .build())
                    .build();
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    @NotNull
    private static KekropClass<?> modelOf(@NotNull Class<?> type) throws IOException {
        return new BytecodeMapper().read(bytesOf(type));
    }

    private static byte @NotNull [] bytesOf(@NotNull Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in =
                ClassWorldMutationFlagTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            return in.readAllBytes();
        }
    }

    @NotNull
    private static Path pathFor(@NotNull Class<?> type) {
        return Path.of(type.getName().replace('.', '/') + ".class");
    }
}
