package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.VariantsFixtures.asList;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * The AsyncAPI fragment of a socket compiled from real sources whose {@code @OnMessage} callbacks take a value made
 * by the server through an interceptor, with and without a message DTO.
 */
class SocketAsyncApiServerParametersTest {

    private static final String SOCKET = "com.example.RoomSocket";

    // Pins WEB-HANDLER-ASYNCAPI-6, WEB-HANDLER-ASYNCAPI-7, WEB-HANDLER-SOCKET-9.
    @Test
    @DisplayName(
            "the interceptor value of a compiled socket appears nowhere in the fragment, and both labels are "
                    + "received, the one without a DTO with an empty object payload")
    void interceptorValueIsNotDocumentedAndEveryLabelIsReceived(@TempDir Path dir)
            throws Exception {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Auth",
                """
                package com.example;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.lang.annotation.Target;
                @Target(ElementType.PARAMETER)
                @Retention(RetentionPolicy.CLASS)
                @org.kekrop.web.Intercepts(AuthInterceptor.class)
                public @interface Auth {
                }
                """);
        sources.put(
                "com.example.Session",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Session(@NotNull String token) {
                }
                """);
        sources.put(
                "com.example.AuthInterceptor",
                """
                package com.example;
                public final class AuthInterceptor implements org.kekrop.web.Interceptor<Session> {
                    public Session before() {
                        return new Session("s");
                    }
                }
                """);
        sources.put(
                "com.example.Note",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Note(@NotNull String text) {
                }
                """);
        sources.put(
                SOCKET,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.OnMessage;
                import org.kekrop.web.Socket;
                @Socket("/room")
                public class RoomSocket {
                    @OnMessage("note")
                    public static void onNote(@Auth @NotNull Session session, @NotNull Note note) {
                    }
                    @OnMessage("ping")
                    public static void onPing(@Auth @NotNull Session session) {
                    }
                }
                """);
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, SOCKET),
                        VariantsFixtures.neighborsOf(compiled, SOCKET));

        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> fragment = ctx.fragment();
        Map<String, Object> messages = asMap(asMap(fragment.get("components")).get("messages"));
        assertThat(ctx.rawFragment()).doesNotContain("com.example.Session");
        assertThat(messages).containsKeys("in:note", "in:ping");
        assertThat(asMap(messages.get("in:note")).get("payload"))
                .isEqualTo(Map.of("$ref", "#/components/schemas/com.example.Note"));
        assertThat(asMap(asMap(messages.get("in:ping")).get("payload")))
                .containsEntry("type", "object")
                .doesNotContainKeys("$ref", "properties");
        Map<String, Object> receive =
                asMap(asMap(fragment.get("operations")).get("com.example.RoomSocket:receive"));
        assertThat(asList(receive.get("messages"))).hasSize(2);
    }

    // Pins WEB-HANDLER-ASYNCAPI-12.
    @Test
    @DisplayName(
            "a segment bound only by before() is a channel parameter, its interceptor value taken by a callback")
    void aSegmentBoundOnlyByBeforeIsAChannelParameter(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                interceptedRoomSources(
                        "/rooms/{room}",
                        "public RoomPath before(RoomPath path) { return path; }",
                        """
                        @OnMessage("move")
                        public static void onMove(@Auth @NotNull RoomPath room) {
                        }
                        """);

        Map<String, Object> channel = handledChannel(dir, sources);

        assertThat(channel.get("parameters")).isEqualTo(Map.of("room", Map.of()));
    }

    // Pins WEB-HANDLER-ASYNCAPI-12.
    @Test
    @DisplayName(
            "a marker on the class documents what its before() binds, a segment a callback also binds only once")
    void aClassLevelMarkerDocumentsTheSegmentsOfItsBefore(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                interceptedRoomSources(
                        "/rooms/{room}/{seat}",
                        "public RoomPath before(RoomPath path, SeatPath seat) { return path; }",
                        """
                        @OnMessage("move")
                        public static void onMove(@NotNull SeatPath seat) {
                        }
                        """);
        sources.computeIfPresent(
                SOCKET, (name, source) -> source.replace("@Socket(", "@Auth @Socket("));
        sources.computeIfPresent(
                "com.example.Auth",
                (name, source) ->
                        source.replace(
                                "@Target(ElementType.PARAMETER)",
                                "@Target({ElementType.TYPE, ElementType.PARAMETER})"));

        Map<String, Object> channel = handledChannel(dir, sources);

        assertThat(channel.get("parameters")).isEqualTo(Map.of("seat", Map.of(), "room", Map.of()));
    }

    @NotNull
    private static Map<String, String> interceptedRoomSources(
            @NotNull String path, @NotNull String before, @NotNull String callback) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                "com.example.Auth",
                """
                package com.example;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.lang.annotation.Target;
                @Target(ElementType.PARAMETER)
                @Retention(RetentionPolicy.CLASS)
                @org.kekrop.web.Intercepts(AuthInterceptor.class)
                public @interface Auth {
                }
                """);
        sources.put(
                "com.example.RoomPath",
                """
                package com.example;
                @org.kekrop.web.PathGroup
                public interface RoomPath {
                    long room();
                }
                """);
        sources.put(
                "com.example.SeatPath",
                """
                package com.example;
                @org.kekrop.web.PathGroup
                public interface SeatPath {
                    long seat();
                }
                """);
        sources.put(
                "com.example.AuthInterceptor",
                """
                package com.example;
                public final class AuthInterceptor implements org.kekrop.web.Interceptor<RoomPath> {
                    %s
                }
                """
                        .formatted(before));
        sources.put(
                SOCKET,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.OnMessage;
                import org.kekrop.web.Socket;
                @Socket("%s")
                public class RoomSocket {
                %s
                }
                """
                        .formatted(path, callback));
        return sources;
    }

    /** The channel of the fragment the socket's whole handler writes, dispatcher first. */
    @NotNull
    private static Map<String, Object> handledChannel(
            @NotNull Path dir, @NotNull Map<String, String> sources) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, SOCKET),
                        VariantsFixtures.neighborsOf(compiled, SOCKET));

        new SocketDispatcherHandler().handle(ctx);

        return asMap(asMap(ctx.fragment().get("channels")).get(SOCKET));
    }
}
