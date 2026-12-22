package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.model.ast.class_.KekropClass;

/**
 * The unit oracle for {@link ClassWorld#beginRunComplete()} — the
 * package-private mechanism behind {@link Handler#runComplete(Context)} having no "current" class: pinned
 * directly against {@link ClassWorld}, the same way {@link RunScopedClassWorldTest} pins the ordinary
 * per-class cursor/dispatch behaviour it is a deliberate departure from. Lives in {@code org.kekrop.engine}
 * to reach the package-private {@code beginRunComplete()}/{@code enter}/{@code beginDispatch}.
 */
@DisplayName("ClassWorld#beginRunComplete clears the cursor and per-dispatch triggers")
class ClassWorldRunCompleteTest {

    // Pins ENGINE-RUNCOMPLETE-5.
    // Pins FRAMEWORK-ORDERING-13
    @Test
    @DisplayName(
            "currentClass()/editClass() throw after beginRunComplete(), even though a class was entered")
    void currentClassAndEditClassFailFastAfterBeginRunComplete() throws IOException {
        KekropClass<?> alpha = modelOf(EditedAlpha.class);
        ClassWorld world = new ClassWorld(Path.of("classes"));
        world.enter(alpha, bytesOf(EditedAlpha.class), pathFor(EditedAlpha.class));
        // Sanity: before beginRunComplete(), the ordinary per-class contract still holds.
        assertThat(world.currentClass().getQName()).isEqualTo(alpha.getQName());

        world.beginRunComplete();

        assertThatThrownBy(world::currentClass)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("runComplete");
        assertThatThrownBy(world::editClass)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("runComplete");
    }

    // Pins ENGINE-RUNCOMPLETE-6.
    // Pins FRAMEWORK-ORDERING-13
    @Test
    @DisplayName(
            "triggeringMethods() answers empty after beginRunComplete(), even with a prior non-empty dispatch")
    void triggeringMethodsIsEmptyAfterBeginRunComplete() throws IOException {
        KekropClass<?> alpha = modelOf(EditedAlpha.class);
        ClassWorld world = new ClassWorld(Path.of("classes"));
        world.enter(alpha, bytesOf(EditedAlpha.class), pathFor(EditedAlpha.class));
        world.beginDispatch(List.of());
        assertThat(world.triggeringMethods()).isEmpty();

        world.beginRunComplete();

        assertThat(world.triggeringMethods()).isEmpty();
    }

    @Test
    @DisplayName(
            "beginRunComplete() with nothing ever entered still leaves currentClass()/editClass() failing "
                    + "fast (the same guard as a genuinely empty run)")
    void beginRunCompleteWithNoPriorEntry() {
        ClassWorld world = new ClassWorld(Path.of("classes"));

        world.beginRunComplete();

        assertThatThrownBy(world::currentClass).isInstanceOf(IllegalStateException.class);
    }

    // --- fixture helpers (mirror RunScopedClassWorldTest)
    // --------------------------------------------

    @NotNull
    private static KekropClass<?> modelOf(@NotNull Class<?> type) throws IOException {
        return new BytecodeMapper().read(bytesOf(type));
    }

    private static byte @NotNull [] bytesOf(@NotNull Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in =
                ClassWorldRunCompleteTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            return in.readAllBytes();
        }
    }

    @NotNull
    private static Path pathFor(@NotNull Class<?> type) {
        return Path.of(type.getName().replace('.', '/') + ".class");
    }
}
