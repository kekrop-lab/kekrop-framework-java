package org.kekrop.database.core.dialect;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins the default of {@link Dialect#trigramSupportDdl()}: a dialect that does not override it refuses.
 */
@DisplayName("Dialect.trigramSupportDdl default")
class DialectTrigramSupportDefaultTest {

    // Pins DATABASE-CORE-DIALECT-29.
    @Test
    @DisplayName(
            "a dialect that does not override trigramSupportDdl throws UnsupportedOperationException "
                    + "naming its class")
    void defaultTrigramSupportDdlRefusesNamingTheDialectClass() {
        InvocationHandler defaultsOnly = InvocationHandler::invokeDefault;
        Dialect minimal =
                (Dialect)
                        Proxy.newProxyInstance(
                                Dialect.class.getClassLoader(),
                                new Class<?>[] {Dialect.class},
                                defaultsOnly);

        assertThatThrownBy(minimal::trigramSupportDdl)
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining(minimal.getClass().getName());
    }
}
