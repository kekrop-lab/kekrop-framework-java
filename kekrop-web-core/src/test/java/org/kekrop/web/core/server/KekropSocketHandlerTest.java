package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.route.HttpVerb;

/**
 * Coverage for {@link KekropSocketHandler}'s own {@code default onConnect} — exercised
 * directly against a bare implementation that declares only the three pre-existing abstract methods, so
 * every dispatcher generated without interceptors (which declares no {@code onConnect} of its own either)
 * is proven to keep compiling and to accept every connection with no interceptor-produced values, with
 * no live Jetty server needed to observe it (see {@link SocketConnectEndToEndTest} for the wire-level
 * oracle covering a handler that DOES override {@code onConnect}).
 *
 * <p>Pins {@code WEB-CORE-REGISTRAR-4}.
 */
class KekropSocketHandlerTest {

    @Test
    void theDefaultImplementationAcceptsWithNoInterceptorValues() {
        KekropSocketHandler handler = new NoOverrideSocketHandler();

        SocketConnectOutcome outcome = handler.onConnect(newRequest());

        assertThat(outcome).isInstanceOf(SocketConnectOutcome.Accepted.class);
        assertThat(((SocketConnectOutcome.Accepted) outcome).interceptorValues()).isEmpty();
    }

    private static @NotNull KekropWebRequest newRequest() {
        KekropWebConfig config = KekropWebConfig.builder().port(0).build();
        return new KekropWebRequest(
                HttpVerb.GET,
                "/connect-test",
                "/connect-test",
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                InputStream.nullInputStream(),
                "127.0.0.1",
                config,
                null);
    }

    /** Declares only the three pre-existing methods - {@code onConnect} is deliberately never overridden. */
    private static final class NoOverrideSocketHandler implements KekropSocketHandler {

        @Override
        public void onOpen(
                @NotNull KekropSocketConnection connection, @NotNull KekropWebRequest request) {}

        @Override
        public void onMessage(
                @NotNull KekropSocketConnection connection, @NotNull String message) {}

        @Override
        public void onClose(@NotNull KekropSocketConnection connection) {}
    }

    @Test
    void theHandlerContractsAreJettyFreeAndHaveTheDocumentedShape() throws NoSuchMethodException {
        java.lang.reflect.Method handle =
                KekropWebHandler.class.getMethod(
                        "handle", KekropWebRequest.class, KekropWebResponse.class);
        assertThat(KekropWebHandler.class.isInterface()).isTrue();
        assertThat(KekropWebHandler.class.getMethods()).hasSize(1);
        assertThat(handle.getExceptionTypes()).containsExactly(Exception.class);

        assertThat(
                        java.util.Arrays.stream(KekropSocketHandler.class.getMethods())
                                .filter(m ->
                                        java.lang.reflect.Modifier.isAbstract(m.getModifiers()))
                                .map(java.lang.reflect.Method::getName))
                .containsExactlyInAnyOrder("onOpen", "onMessage", "onClose");
        assertThat(
                        KekropSocketHandler.class
                                .getMethod("onConnect", KekropWebRequest.class)
                                .isDefault())
                .isTrue();
        for (Class<?> contract :
                java.util.List.of(KekropWebHandler.class, KekropSocketHandler.class)) {
            for (java.lang.reflect.Method method : contract.getMethods()) {
                assertThat(method.toGenericString())
                        .as(method.getName())
                        .doesNotContain("org.eclipse.jetty");
            }
        }
    }
}
