package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit oracle for {@link Context#runState} as implemented by {@link ClassWorld}: get-or-create by
 * class token, a fresh instance per world (run), fail-fast on a null factory result, and independence of
 * different keys.
 */
@DisplayName("ClassWorld#runState is get-or-create by class token")
class ClassWorldRunStateTest {

    private static final Path CLASSES_ROOT = Path.of("classes");

    // Pins ENGINE-RUNSTATE-1.
    @Test
    @DisplayName(
            "the first call creates through the factory; later calls return the same instance without it")
    void firstCallCreatesLaterCallsReuse() {
        ClassWorld world = new ClassWorld(CLASSES_ROOT);
        AtomicInteger factoryCalls = new AtomicInteger();

        StringBuilder first =
                world.runState(
                        StringBuilder.class,
                        () -> {
                            factoryCalls.incrementAndGet();
                            return new StringBuilder("x");
                        });
        StringBuilder second =
                world.runState(
                        StringBuilder.class,
                        () -> {
                            factoryCalls.incrementAndGet();
                            return new StringBuilder("other");
                        });

        assertThat(second).isSameAs(first);
        assertThat(second.toString()).isEqualTo("x");
        assertThat(factoryCalls).hasValue(1);
    }

    // Pins ENGINE-RUNSTATE-3.
    @Test
    @DisplayName("a second world (a second run) starts empty and gets a fresh instance")
    void secondWorldGetsFreshInstance() {
        StringBuilder inFirstRun =
                new ClassWorld(CLASSES_ROOT).runState(StringBuilder.class, StringBuilder::new);
        StringBuilder inSecondRun =
                new ClassWorld(CLASSES_ROOT).runState(StringBuilder.class, StringBuilder::new);

        assertThat(inSecondRun).isNotSameAs(inFirstRun);
    }

    // Pins ENGINE-RUNSTATE-4.
    @Test
    @DisplayName(
            "a factory returning null throws EngineException naming the key and stores nothing")
    void nullFactoryResultThrowsNamingTheKey() {
        ClassWorld world = new ClassWorld(CLASSES_ROOT);

        assertThatThrownBy(() -> world.runState(StringBuilder.class, () -> null))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(StringBuilder.class.getName());

        // Nothing was stored: the next call runs its factory and succeeds.
        StringBuilder created = new StringBuilder("ok");
        assertThat(world.runState(StringBuilder.class, () -> created)).isSameAs(created);
    }

    // Pins ENGINE-RUNSTATE-5.
    @Test
    @DisplayName("different key classes address independent objects in the same run")
    void differentKeysAreIndependent() {
        ClassWorld world = new ClassWorld(CLASSES_ROOT);

        StringBuilder builder = world.runState(StringBuilder.class, StringBuilder::new);
        StringBuffer buffer = world.runState(StringBuffer.class, StringBuffer::new);

        assertThat(world.runState(StringBuilder.class, StringBuilder::new)).isSameAs(builder);
        assertThat(world.runState(StringBuffer.class, StringBuffer::new)).isSameAs(buffer);
        assertThat((Object) builder).isNotSameAs(buffer);
    }
}
