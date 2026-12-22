package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * Oracle for the {@link Context} half of the engine SPI scaffold: a hand-written
 * {@link Context} backed by real model instances (no mocking of the model, per the project's testing
 * contract) is implementable from outside the SPI, and a {@link Handler} can consume it to read the
 * current class model and request a builder. There is no engine to run yet, so the assertions prove
 * only that the contract is usable, not any orchestration behavior.
 */
class ContextSpiTest {

    /**
     * A sample annotation a handler can own, standing in for a real feature annotation.
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface Sample {}

    /**
     * A minimal {@link Context} written purely against the public SPI and backed by a real
     * {@link KekropPlainClass}, proving the contract is implementable from outside. {@code editClass}
     * hands back a builder derived from that same class.
     */
    static final class FixtureContext implements Context {
        @NotNull private final KekropPlainClass currentClass;

        FixtureContext(@NotNull KekropPlainClass currentClass) {
            this.currentClass = currentClass;
        }

        @NotNull
        @Override
        public KekropClass<?> currentClass() {
            return currentClass;
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editClass() {
            return currentClass.createBuilder();
        }

        @NotNull
        @Override
        public KekropClass<?> neighbor(@NotNull String qName) {
            // This fixture is the SPI-implementability oracle: it has no run-scoped world /
            // classesDir to
            // resolve a neighbor from, and proves only that currentClass/editClass round-trip. The
            // honest
            // stub rejects neighbor access rather than fabricate a world.
            throw new UnsupportedOperationException(
                    "FixtureContext is the SPI-implementability oracle and does not resolve neighbors");
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editNeighbor(@NotNull String qName) {
            throw new UnsupportedOperationException(
                    "FixtureContext is the SPI-implementability oracle and does not resolve neighbors");
        }

        @NotNull
        @Override
        public KekropPlainClassBuilder createClass(@NotNull String qName) {
            throw new UnsupportedOperationException(
                    "FixtureContext is the SPI-implementability oracle and does not create classes");
        }

        @NotNull
        @Override
        public List<MethodTrigger> triggeringMethods() {
            // This fixture drives no engine dispatch, so there is no triggering member: the honest
            // answer
            // is the empty list the contract specifies for a non-member (class-level-only) trigger,
            // not a
            // thrown stub — the query is answerable without a run-scoped world.
            return List.of();
        }

        @Override
        public void relocateBodyToHelper(
                @NotNull KekropPlainMethod method, @NotNull String helperName) {
            // Relocation records into a run-scoped per-class remap table this SPI-implementability
            // fixture
            // has no world to hold, so the honest stub rejects it rather than fabricate one
            // (mirrors the
            // neighbor/createClass stubs above).
            throw new UnsupportedOperationException(
                    "FixtureContext is the SPI-implementability oracle and does not relocate bodies");
        }
    }

    /**
     * A handler that actually consumes the {@link Context}: it reads the current class and requests a
     * builder for it, capturing both so a test can assert the contract round-trips.
     */
    static final class ConsumingHandler implements Handler {
        private KekropClass<?> observedClass;
        private KekropClassBuilder<?, ?, ?> observedBuilder;

        @NotNull
        @Override
        public Class<? extends Annotation> handles() {
            return Sample.class;
        }

        @Override
        public void handle(@NotNull Context ctx) {
            this.observedClass = ctx.currentClass();
            this.observedBuilder = ctx.editClass();
        }
    }

    // Pins ENGINE-RUNSTATE-6.
    @Test
    void defaultRunStateThrowsUnsupportedOperationNamingTheImplementor()
            throws KekropStructureException {
        Context ctx =
                new FixtureContext(
                        new KekropPlainClassBuilder().withQName("com.example.Target").build());

        assertThatThrownBy(() -> ctx.runState(StringBuilder.class, StringBuilder::new))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining(FixtureContext.class.getName());
    }

    // Pins ENGINE-SPI-5.
    @Test
    void contextExposesTheReadOnlyModelOfTheCurrentClass() throws KekropStructureException {
        KekropPlainClass modelClass =
                new KekropPlainClassBuilder().withQName("com.example.Target").build();
        Context ctx = new FixtureContext(modelClass);

        KekropClass<?> current = ctx.currentClass();

        assertThat(current).isSameAs(modelClass);
        assertThat(current.getQName()).isEqualTo("com.example.Target");
    }

    // Pins ENGINE-SPI-5.
    @Test
    void editClassReturnsABuilderForTheCurrentClass() throws KekropStructureException {
        KekropPlainClass modelClass =
                new KekropPlainClassBuilder().withQName("com.example.Target").build();
        Context ctx = new FixtureContext(modelClass);

        KekropClassBuilder<?, ?, ?> builder = ctx.editClass();

        assertThat(builder).isNotNull();
        assertThat(builder.build().getQName()).isEqualTo("com.example.Target");
    }

    @Test
    void handlerConsumesContextToReadModelAndRequestBuilder() throws KekropStructureException {
        KekropPlainClass modelClass =
                new KekropPlainClassBuilder().withQName("com.example.Target").build();
        ConsumingHandler handler = new ConsumingHandler();

        handler.handle(new FixtureContext(modelClass));

        assertThat(handler.observedClass).isSameAs(modelClass);
        assertThat(handler.observedBuilder).isNotNull();
        assertThat(handler.observedBuilder.build().getQName()).isEqualTo("com.example.Target");
    }

    // Context.log() is a `default` method (additive, non-breaking) that
    // falls back to EngineLog.console() for any implementor that does not override it.
    // FixtureContext above
    // is exactly such an implementor — written purely against the public SPI, it never overrides
    // log() —
    // so it proves both halves of the claim at once: it still compiles unchanged against the
    // widened
    // interface, AND ctx.log() resolves to the console default rather than throwing/returning null.
    // Pins ENGINE-LOGGING-4.
    @Test
    void logDefaultsToTheConsoleLogWhenNotOverriddenByTheImplementor()
            throws KekropStructureException {
        KekropPlainClass modelClass =
                new KekropPlainClassBuilder().withQName("com.example.Target").build();
        Context ctx = new FixtureContext(modelClass);

        assertThat(ctx.log()).isSameAs(EngineLog.console());
    }
}
