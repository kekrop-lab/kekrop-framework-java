package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.BeanProperty;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.BeanSerializerModifier;
import com.fasterxml.jackson.databind.ser.ContextualSerializer;
import com.fasterxml.jackson.databind.ser.DefaultSerializerProvider;
import com.fasterxml.jackson.databind.ser.ResolvableSerializer;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.problem.ProblemDetails;

/**
 * Oracle for the outer fallback of the request dispatcher: when a direct-response path (404, 405,
 * OPTIONS, unrecognized verb) fails to build or serialize its problem body, the answer is a hard-coded
 * 500 body that touches neither {@code KekropJson} nor {@code ProblemDetails}.
 *
 * <p>The failure is injected into the module's one shared mapper through a serializer for
 * {@code ProblemDetails} that fails only while armed; the wrapper delegates to the real serializer
 * otherwise, so every other test in the JVM sees unchanged output.
 *
 * <p>Pins {@code WEB-CORE-DISPATCH-6}.
 */
@DisplayName("Dispatch fallback body")
class DispatchFallbackEndToEndTest {

    private static final String LITERAL_BODY =
            "{\"status\":500,\"title\":\"Internal Server Error\","
                    + "\"detail\":\"An unexpected error occurred.\",\"code\":\"INTERNAL_ERROR\"}";

    private static volatile boolean armed;
    private static boolean installed;

    private KekropWeb web;

    @AfterEach
    void tearDown() {
        armed = false;
        if (web != null) {
            web.close();
        }
    }

    private static final class ArmedSerializer extends StdSerializer<Object>
            implements ContextualSerializer, ResolvableSerializer {

        @java.io.Serial private static final long serialVersionUID = 1L;

        private final transient JsonSerializer<Object> delegate;

        @SuppressWarnings("unchecked")
        ArmedSerializer(JsonSerializer<?> delegate) {
            super(Object.class);
            this.delegate = (JsonSerializer<Object>) delegate;
        }

        @Override
        public void serialize(Object value, JsonGenerator generator, SerializerProvider provider)
                throws java.io.IOException {
            if (armed) {
                throw new IllegalStateException(
                        "deliberate serialization failure for ProblemDetails");
            }
            delegate.serialize(value, generator, provider);
        }

        @Override
        public void resolve(SerializerProvider provider)
                throws com.fasterxml.jackson.databind.JsonMappingException {
            if (delegate instanceof ResolvableSerializer resolvable) {
                resolvable.resolve(provider);
            }
        }

        @Override
        public JsonSerializer<?> createContextual(
                SerializerProvider provider, BeanProperty property)
                throws com.fasterxml.jackson.databind.JsonMappingException {
            return new ArmedSerializer(provider.handlePrimaryContextualization(delegate, property));
        }
    }

    private static synchronized void installFailureInjection() throws Exception {
        if (installed) {
            return;
        }
        Field field = KekropJson.class.getDeclaredField("MAPPER");
        field.setAccessible(true);
        ObjectMapper mapper = (ObjectMapper) field.get(null);
        SimpleModule module = new SimpleModule("armed-problem-details");
        module.setSerializerModifier(
                new BeanSerializerModifier() {
                    @Override
                    public JsonSerializer<?> modifySerializer(
                            SerializationConfig config,
                            BeanDescription description,
                            JsonSerializer<?> serializer) {
                        return description.getBeanClass() == ProblemDetails.class
                                ? new ArmedSerializer(serializer)
                                : serializer;
                    }
                });
        mapper.registerModule(module);
        ((DefaultSerializerProvider) mapper.getSerializerProviderInstance())
                .flushCachedSerializers();
        installed = true;
    }

    private static @NotNull KekropWebConfig config() {
        return KekropWebConfig.builder().port(0).build();
    }

    @Test
    @DisplayName(
            "a direct-response path whose problem body cannot be written answers the hard-coded 500 body")
    void directResponsePathFallsBackToTheLiteralBody() throws Exception {
        installFailureInjection();
        CapturingLog log = new CapturingLog();
        web = KekropWeb.start(config());
        String base = "http://localhost:" + web.port();

        try (HttpClient client = HttpClient.newHttpClient()) {
            armed = true;
            HttpResponse<String> notFound =
                    client.send(
                            HttpRequest.newBuilder(URI.create(base + "/no-such-route")).build(),
                            HttpResponse.BodyHandlers.ofString());
            HttpResponse<String> notAllowed =
                    client.send(
                            HttpRequest.newBuilder(URI.create(base + "/greet"))
                                    .POST(HttpRequest.BodyPublishers.noBody())
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
            armed = false;

            for (HttpResponse<String> response : List.of(notFound, notAllowed)) {
                assertThat(response.statusCode()).isEqualTo(500);
                assertThat(response.headers().firstValue("Content-Type"))
                        .hasValue("application/problem+json; charset=UTF-8");
                assertThat(response.body()).isEqualTo(LITERAL_BODY);
            }
        }
        assertThat(log.warnings).hasSize(2);
        assertThat(log.warnings.getFirst()).contains("Unhandled").contains("GET /no-such-route");
    }

    @Test
    @DisplayName(
            "an unrecognized verb takes the same fallback, and the next request is answered normally again")
    void unrecognizedVerbAndRecovery() throws Exception {
        installFailureInjection();
        web = KekropWeb.start(config());

        armed = true;
        String raw;
        try (Socket socket = new Socket("localhost", web.port())) {
            OutputStream out = socket.getOutputStream();
            out.write(
                    "BREW /greet HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            raw = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
        armed = false;

        assertThat(raw).startsWith("HTTP/1.1 500").endsWith(LITERAL_BODY);
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> normal =
                    client.send(
                            HttpRequest.newBuilder(
                                            URI.create(
                                                    "http://localhost:"
                                                            + web.port()
                                                            + "/no-such-route"))
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());

            assertThat(normal.statusCode()).isEqualTo(404);
        }
    }
}
