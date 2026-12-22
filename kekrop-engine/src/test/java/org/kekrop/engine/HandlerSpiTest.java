package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Collections;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

/**
 * Oracle for the engine SPI scaffold: a hand-written {@link Handler} compiles against the
 * contract from outside the SPI package's production code and can be instantiated. There is no
 * engine to run yet, so there is no behavioral assertion on {@link Handler#handle(Context)} — only
 * proof that the contract is usable.
 */
class HandlerSpiTest {

    /**
     * A sample annotation a handler can own, standing in for a real feature annotation.
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface Sample {}

    /**
     * A second sample annotation, used to express a relative-ordering target in {@link Handler#after()}.
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    @interface Other {}

    /**
     * A minimal handler written purely against the public SPI, proving it is implementable.
     */
    static final class SampleHandler implements Handler {
        @NotNull
        @Override
        public Class<? extends Annotation> handles() {
            return Sample.class;
        }

        @Override
        public void handle(@NotNull Context ctx) {
            // No-op: there is no engine to drive a real Context in this scaffold slice.
        }
    }

    /**
     * A handler that overrides {@link Handler#after()} to declare a relative-ordering target,
     * proving the open ordering contract is expressible from outside the SPI.
     */
    static final class OrderedHandler implements Handler {
        @NotNull
        @Override
        public Class<? extends Annotation> handles() {
            return Sample.class;
        }

        @NotNull
        @Override
        public Set<Class<? extends Annotation>> after() {
            return Collections.singleton(Other.class);
        }

        @Override
        public void handle(@NotNull Context ctx) {
            // No-op: ordering is consumed by the HandlerChain, not exercised here.
        }
    }

    @Test
    void handlerImplementsTheSpiAndExposesItsOwnedAnnotation() {
        Handler handler = new SampleHandler();

        assertThat(handler.handles()).isEqualTo(Sample.class);
    }

    // Pins ENGINE-SPI-2.
    @Test
    void afterDefaultsToNoOrderingConstraint() {
        Handler handler = new SampleHandler();

        Set<Class<? extends Annotation>> after = handler.after();

        assertThat(after).isEmpty();
    }

    // Pins ENGINE-SPI-2.
    @Test
    void afterCanDeclareRelativeOrderingTargets() {
        Handler handler = new OrderedHandler();

        Set<Class<? extends Annotation>> after = handler.after();

        assertThat(after).containsExactly(Other.class);
    }
}
