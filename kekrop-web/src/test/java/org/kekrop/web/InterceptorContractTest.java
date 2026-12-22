package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link Interceptor}: it carries no members of its own any more — which
 * interceptor serves a marker, and that interceptor's ordering, are declared by
 * {@link Intercepts @Intercepts} on the <b>marker annotation's own declaration</b>, never on the
 * interceptor implementation itself (see {@link InterceptsContractTest} for that annotation's own
 * oracle, and both types' javadoc for why the direction matters). {@code before(...)} is deliberately
 * not part of this interface's own method set (see the interface's own javadoc for why) and is
 * therefore not asserted here as an interface member — a minimal implementation below still declares
 * its own, proving the shape compiles and runs.
 *
 * <p>Pins {@code WEB-INTERCEPTOR-1}.
 */
@DisplayName("Interceptor<T> contract")
class InterceptorContractTest {

    private static final class FakeSecuredInterceptor implements Interceptor<String> {
        public @NotNull String before() {
            return "authenticated-user";
        }
    }

    @Test
    @DisplayName("carries no members of its own")
    void carriesNoMembers() {
        assertThat(Interceptor.class.getDeclaredMethods()).isEmpty();
    }

    @Test
    @DisplayName(
            "a concrete implementation's own before(...) is callable, proving the shape compiles")
    void concreteBeforeIsCallable() {
        FakeSecuredInterceptor interceptor = new FakeSecuredInterceptor();

        assertThat(interceptor.before()).isEqualTo("authenticated-user");
    }

    @Test
    @DisplayName("is a public generic interface with exactly one type parameter")
    void isPublicGenericInterfaceWithOneTypeParameter() {
        assertThat(Interceptor.class.isInterface()).isTrue();
        assertThat(java.lang.reflect.Modifier.isPublic(Interceptor.class.getModifiers())).isTrue();
        assertThat(Interceptor.class.getTypeParameters()).hasSize(1);
    }
}
