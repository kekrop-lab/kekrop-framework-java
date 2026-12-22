package org.kekrop.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Contract oracle for {@code IdempotencyScope} — the one-method interface whose implementation, produced by
 * an interceptor of the route, names whose {@code Idempotency-Key} it is.
 */
// Pins WEB-IDEMPOTENT-2
@DisplayName("IdempotencyScope contract")
class IdempotencyScopeContractTest {

    @Test
    @DisplayName("is a public interface")
    void isAPublicInterface() {
        assertThat(IdempotencyScope.class.isInterface()).isTrue();
        assertThat(Modifier.isPublic(IdempotencyScope.class.getModifiers())).isTrue();
    }

    @Test
    @DisplayName("declares the single method String idempotencyScope() and nothing else")
    void declaresTheSingleScopeMethod() throws NoSuchMethodException {
        Method scope = IdempotencyScope.class.getDeclaredMethod("idempotencyScope");

        assertThat(scope.getReturnType()).isEqualTo(String.class);
        assertThat(scope.getParameterCount()).isZero();
        assertThat(IdempotencyScope.class.getDeclaredMethods()).containsExactly(scope);
    }

    @Test
    @DisplayName("a value of an implementing type answers its own scope string")
    void anImplementingValueAnswersItsScope() {
        IdempotencyScope user = () -> "user-7";
        IdempotencyScope tenant = () -> "tenant-3";

        assertThat(user.idempotencyScope()).isEqualTo("user-7");
        assertThat(tenant.idempotencyScope()).isEqualTo("tenant-3");
    }
}
