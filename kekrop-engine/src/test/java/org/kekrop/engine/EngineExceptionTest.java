package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Oracle for {@link EngineException} (so {@link HandlerLoader} can wrap a
 * discovery failure now): it is an unchecked, build-time hard failure that retains both a message and
 * the wrapped cause.
 */
class EngineExceptionTest {

    // Pins ENGINE-RUN-12.
    @Test
    void isAnUncheckedRuntimeException() {
        assertThat(RuntimeException.class).isAssignableFrom(EngineException.class);
    }

    // Pins ENGINE-RUN-12.
    @Test
    void retainsItsMessageAndCause() {
        Throwable cause = new IllegalStateException("root cause");

        EngineException exception = new EngineException("handler discovery failed", cause);

        assertThat(exception).hasMessage("handler discovery failed");
        assertThat(exception.getCause()).isSameAs(cause);
    }

    // Pins ENGINE-RUN-12.
    @Test
    void messageOnlyConstructorRetainsMessageAndHasNoCause() {
        // HandlerChain reports a duplicate handles() / ordering cycle as a hard failure that
        // wraps no underlying cause, so a message-only constructor is needed alongside (message,
        // cause).
        EngineException exception = new EngineException("ordering cycle detected");

        assertThat(exception).hasMessage("ordering cycle detected");
        assertThat(exception.getCause()).isNull();
    }
}
