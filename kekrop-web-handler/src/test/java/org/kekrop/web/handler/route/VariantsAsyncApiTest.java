package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;

import java.nio.file.Path;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/**
 * Task #952, the AsyncAPI fragment of a socket whose message DTO is, or holds, the union {@code Change}: the same
 * {@code oneOf} + {@code discriminator} + {@code mapping} + variant schema shape as in OpenAPI, the message type
 * label still prose; and the unchanged fragment of a socket whose message DTO holds no union.
 */
class VariantsAsyncApiTest {

    private static final String SOCKET = "com.example.HeroSocket";

    // Pins WEB-HANDLER-VARIANTS-11, WEB-HANDLER-VARIANTS-8, WEB-HANDLER-VARIANTS-9.
    @Test
    @DisplayName(
            "the incoming message of the union Change and the outgoing message of it are documented with the "
                    + "oneOf, discriminator, mapping and variant schemas, the nested union included")
    void unionMessagesAreOneOfWithDiscriminator(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                VariantsFixtures.plus(
                        VariantsFixtures.unionSources(),
                        SOCKET,
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        import org.kekrop.web.OnMessage;
                        import org.kekrop.web.OnOpen;
                        import org.kekrop.web.Socket;
                        import org.kekrop.web.ToSender;
                        @Socket("/hero")
                        public class HeroSocket {
                            @OnOpen
                            @ToSender
                            public static @NotNull Change welcome() {
                                return new Strength(1);
                            }
                            @OnMessage("change")
                            public static void onChange(@NotNull Change msg) {
                            }
                            @OnMessage("wrapped")
                            public static void onWrapped(@NotNull Wrapper msg) {
                            }
                        }
                        """);
        Map<String, Object> fragment = fragment(dir, sources);

        Map<String, Object> messages = asMap(asMap(fragment.get("components")).get("messages"));

        assertThat(messages).containsKeys("in:change", "in:wrapped", "out:onOpen:sender");
        VariantsFixtures.assertChangeAndItemRefSchemas(
                fragment, asMap(messages.get("in:change")).get("payload"));
        VariantsFixtures.assertChangeAndItemRefSchemas(
                fragment, asMap(messages.get("out:onOpen:sender")).get("payload"));
        Map<String, Object> wrapper =
                VariantsFixtures.resolve(
                        fragment, asMap(messages.get("in:wrapped")).get("payload"));
        VariantsFixtures.assertChangeAndItemRefSchemas(
                fragment, asMap(wrapper.get("properties")).get("change"));
    }

    // Pins WEB-HANDLER-VARIANTS-11, WEB-HANDLER-ASYNCAPI-9.
    @Test
    @DisplayName(
            "the message type label of a union message stays prose: the receive operation describes it and the "
                    + "union schema does not declare a type label property of its own")
    void messageTypeLabelStaysProse(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                VariantsFixtures.plus(
                        VariantsFixtures.unionSources(),
                        SOCKET,
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        import org.kekrop.web.OnMessage;
                        import org.kekrop.web.Socket;
                        @Socket("/hero")
                        public class HeroSocket {
                            @OnMessage("change")
                            public static void onChange(@NotNull Change msg) {
                            }
                        }
                        """);
        Map<String, Object> fragment = fragment(dir, sources);

        Map<String, Object> operations = asMap(fragment.get("operations"));
        Map<String, Object> receive = asMap(operations.get("com.example.HeroSocket:receive"));
        Map<String, Object> messages = asMap(asMap(fragment.get("components")).get("messages"));

        assertThat(receive.get("description")).asString().contains("\"type\"");
        assertThat(asMap(messages.get("in:change")).get("summary"))
                .asString()
                .contains("\"change\"");
        VariantsFixtures.assertChangeAndItemRefSchemas(
                fragment, asMap(messages.get("in:change")).get("payload"));
    }

    // Pins WEB-HANDLER-VARIANTS-11.
    @Test
    @DisplayName(
            "a socket whose message DTO holds no union gives a byte-identical AsyncAPI fragment to the one of before")
    void dtoWithoutUnionsKeepsItsAsyncApiFragment(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                VariantsFixtures.plus(
                        VariantsOpenApiTest.plainSources(),
                        SOCKET,
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        import org.kekrop.web.OnMessage;
                        import org.kekrop.web.OnOpen;
                        import org.kekrop.web.Socket;
                        import org.kekrop.web.ToSender;
                        @Socket("/plain")
                        public class HeroSocket {
                            @OnOpen
                            @ToSender
                            public static @NotNull Plain welcome() {
                                return new Plain("w", 0);
                            }
                            @OnMessage("plain")
                            public static void onPlain(@NotNull Plain msg) {
                            }
                        }
                        """);
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, SOCKET),
                        VariantsFixtures.neighborsOf(compiled, SOCKET));

        SocketAsyncApiGenerator.generate(ctx);

        assertThat(ctx.rawFragment())
                .isEqualTo(VariantsOpenApiTest.golden("variants-plain-asyncapi-fragment.json"));
    }

    @NotNull
    private static Map<String, Object> fragment(
            @NotNull Path dir, @NotNull Map<String, String> sources) throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        FragmentContext ctx =
                new FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, SOCKET),
                        VariantsFixtures.neighborsOf(compiled, SOCKET));
        SocketAsyncApiGenerator.generate(ctx);
        return ctx.fragment();
    }
}
