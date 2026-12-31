package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClassBuilder;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * {@link SocketAsyncApiGenerator}'s own oracle: every fragment shape the generator
 * must derive, proven against a hand-built model universe and a {@link FakeContext} test double — the
 * same "build model fixtures directly, no live engine run needed" style {@link
 * OpenApiFragmentGeneratorTest} already uses for its own HTTP-side sibling, since this generator, like
 * that one, only ever reads the model and registers one JSON resource; it never emits bytecode (that
 * stays {@link SocketDispatcherGenerator}'s own job, proven by {@link SocketDispatcherGeneratorTest}'s
 * heavier real-bytecode harness).
 */
class SocketAsyncApiGeneratorTest {

    private static final String STRING_TYPE_QNAME = "java.lang.String";

    // Pins WEB-HANDLER-ASYNCAPI-1, WEB-HANDLER-ASYNCAPI-5, WEB-HANDLER-ASYNCAPI-6,
    // WEB-HANDLER-ASYNCAPI-7.
    @Test
    @DisplayName(
            "a @PathGroup-bound socket with an @OnOpen @ToSender and an @OnMessage label produces a "
                    + "channel with parameters, one subscribe message and a publish oneOf (the event plus the "
                    + "fixed error message)")
    void happyPath() {
        KekropInterface campaignPath =
                groupInterface(
                        "com.example.CampaignPath",
                        "org.kekrop.web.PathGroup",
                        plainMethod("campaignId", longType()));
        KekropPlainClass item = dto("com.example.Item", "id", longType());
        KekropPlainClass moveMessage =
                dto("com.example.MoveMessage", "direction", complexType(STRING_TYPE_QNAME));

        KekropMethodParameter welcomePathParam =
                new KekropMethodParameterBuilder("path", complexType(campaignPath.getQName()))
                        .build();
        KekropPlainMethod welcome =
                staticMethod("welcome", complexType(item.getQName()), welcomePathParam)
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .build();

        KekropMethodParameter movePathParam =
                new KekropMethodParameterBuilder("path", complexType(campaignPath.getQName()))
                        .build();
        KekropMethodParameter moveMessageParam =
                new KekropMethodParameterBuilder("msg", complexType(moveMessage.getQName()))
                        .build();
        KekropPlainMethod onMove =
                staticMethod("onMove", voidType(), movePathParam, moveMessageParam)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.OnMessage"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), "move")
                                        .build())
                        .build();

        KekropPlainClass socketClass =
                socketClassOf("com.example.GameSocket", "/game/{campaignId}", welcome, onMove);

        FakeContext ctx = new FakeContext(socketClass, campaignPath, item, moveMessage);
        SocketAsyncApiGenerator.generate(ctx);

        assertThat(ctx.registeredPath())
                .isEqualTo("META-INF/kekrop/asyncapi/com/example/GameSocket.json");

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> channels = asMap(fragment.get("channels"));
        assertThat(channels).containsOnlyKeys("com.example.GameSocket");
        Map<String, Object> channel = asMap(channels.get("com.example.GameSocket"));
        assertThat(channel.get("address")).isEqualTo("/game/{campaignId}");

        Map<String, Object> parameters = asMap(channel.get("parameters"));
        assertThat(parameters).containsOnlyKeys("campaignId");
        Map<String, Object> campaignIdParam = asMap(parameters.get("campaignId"));
        // A 3.x Parameter Object has no "schema" member; this member has no @Doc, so it is empty.
        assertThat(campaignIdParam).isEmpty();

        Map<String, Object> operations = asMap(fragment.get("operations"));
        assertThat(operations)
                .containsOnlyKeys("com.example.GameSocket:receive", "com.example.GameSocket:send");

        Map<String, Object> receive = asMap(operations.get("com.example.GameSocket:receive"));
        assertThat(receive.get("action")).isEqualTo("receive");
        assertThat(receive.get("description")).asString().contains("\"type\"");
        assertThat(asMap(receive.get("channel")).get("$ref"))
                .isEqualTo("#/channels/com.example.GameSocket");
        assertThat(refsOf(receive.get("messages")))
                .containsExactly("#/channels/com.example.GameSocket/messages/in:move");

        Map<String, Object> send = asMap(operations.get("com.example.GameSocket:send"));
        assertThat(send.get("action")).isEqualTo("send");
        assertThat(asMap(send.get("channel")).get("$ref"))
                .isEqualTo("#/channels/com.example.GameSocket");
        assertThat(refsOf(send.get("messages")))
                .containsExactlyInAnyOrder(
                        "#/channels/com.example.GameSocket/messages/out:onOpen:sender",
                        "#/channels/com.example.GameSocket/messages/SocketError");

        assertThat(asMap(channel.get("messages")))
                .containsOnlyKeys("in:move", "out:onOpen:sender", "SocketError");
        assertThat(asMap(asMap(channel.get("messages")).get("in:move")).get("$ref"))
                .isEqualTo("#/components/messages/in:move");

        Map<String, Object> components = asMap(fragment.get("components"));
        Map<String, Object> messages = asMap(components.get("messages"));
        assertThat(messages).containsOnlyKeys("in:move", "out:onOpen:sender", "SocketError");

        Map<String, Object> incoming = asMap(messages.get("in:move"));
        assertThat(incoming.get("name")).isEqualTo("move");
        assertThat(incoming.get("summary")).asString().contains("\"move\"");
        assertThat(incoming.get("payload"))
                .isEqualTo(Map.of("$ref", "#/components/schemas/com.example.MoveMessage"));

        Map<String, Object> outgoing = asMap(messages.get("out:onOpen:sender"));
        assertThat(outgoing.get("summary")).asString().startsWith("Sent to the sender on onOpen.");
        assertThat(outgoing.get("payload"))
                .isEqualTo(Map.of("$ref", "#/components/schemas/com.example.Item"));

        Map<String, Object> error = asMap(messages.get("SocketError"));
        assertThat(error.get("name")).isEqualTo("error");
        Map<String, Object> errorPayload = asMap(error.get("payload"));
        Map<String, Object> errorProperties = asMap(errorPayload.get("properties"));
        Map<String, Object> errorTypeProperty = asMap(errorProperties.get("type"));
        assertThat(errorTypeProperty.get("const")).isEqualTo("error");

        Map<String, Object> schemas = asMap(components.get("schemas"));
        assertThat(schemas).containsOnlyKeys("com.example.Item", "com.example.MoveMessage");
    }

    // Pins WEB-HANDLER-ASYNCAPI-6, WEB-HANDLER-ASYNCAPI-17.
    @Test
    @DisplayName(
            "a socket with no @OnMessage method and no outgoing sends still documents the address and "
                    + "the fixed error message, with no receive operation at all")
    void noOnMessageOmitsReceiveButKeepsSend() {
        KekropPlainMethod onClose =
                staticMethod("goodbye", voidType())
                        .withAnnotation(annotation("org.kekrop.web.OnClose"))
                        .build();
        KekropPlainClass socketClass = socketClassOf("com.example.QuietSocket", "/quiet", onClose);

        FakeContext ctx = new FakeContext(socketClass);
        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> channel =
                asMap(asMap(fragment.get("channels")).get("com.example.QuietSocket"));
        assertThat(channel).doesNotContainKey("parameters");
        assertThat(channel.get("address")).isEqualTo("/quiet");

        Map<String, Object> operations = asMap(fragment.get("operations"));
        assertThat(operations).containsOnlyKeys("com.example.QuietSocket:send");
        Map<String, Object> send = asMap(operations.get("com.example.QuietSocket:send"));
        // Exactly one ref: the fixed error message.
        assertThat(refsOf(send.get("messages")))
                .containsExactly("#/channels/com.example.QuietSocket/messages/SocketError");

        Map<String, Object> components = asMap(fragment.get("components"));
        assertThat(components).doesNotContainKey("schemas");
        assertThat(asMap(components.get("messages"))).containsOnlyKeys("SocketError");
    }

    // Pins WEB-HANDLER-ASYNCAPI-5.
    @Test
    @DisplayName(
            "a class-level @Doc becomes both the channel's own description and the fragment's tag")
    void classDocBecomesChannelDescriptionAndTag() {
        KekropAnnotation doc =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Doc"))
                        .withParameter(
                                "value", complexType(STRING_TYPE_QNAME), "a chat room socket")
                        .build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder("com.example.ChatSocket")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), "/chat")
                                        .build())
                        .withAnnotation(doc);
        KekropPlainClass socketClass = builder.build();

        FakeContext ctx = new FakeContext(socketClass);
        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> channel =
                asMap(asMap(fragment.get("channels")).get("com.example.ChatSocket"));
        assertThat(channel.get("description")).isEqualTo("a chat room socket");

        // 3.x has no root-level tags: the tag rides on each operation.
        assertThat(fragment).doesNotContainKey("tags");
        Map<String, Object> operations = asMap(fragment.get("operations"));
        assertThat(operations).containsOnlyKeys("com.example.ChatSocket:send");
        List<?> tags = (List<?>) asMap(operations.get("com.example.ChatSocket:send")).get("tags");
        assertThat(tags).hasSize(1);
        assertThat(asMap(tags.getFirst()))
                .containsEntry("name", "ChatSocket")
                .containsEntry("description", "a chat room socket");
    }

    @Test
    @DisplayName(
            "an @Example on the outgoing DTO's own field becomes that message's own specimen example")
    void exampleFieldBecomesMessageExample() {
        KekropAnnotation example =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Example"))
                        .withParameter("value", complexType(STRING_TYPE_QNAME), "hello")
                        .build();
        KekropClassField textField =
                new KekropClassFieldBuilder("text", complexType(STRING_TYPE_QNAME))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(example)
                        .build();
        KekropPlainClass greeting =
                new KekropPlainClassBuilder("com.example.Greeting")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(textField)
                        .build();

        KekropPlainMethod welcome =
                staticMethod("welcome", complexType(greeting.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .build();
        KekropPlainClass socketClass =
                socketClassOf("com.example.GreetingSocket", "/greet", welcome);

        FakeContext ctx = new FakeContext(socketClass, greeting);
        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> components = asMap(fragment.get("components"));
        Map<String, Object> messages = asMap(components.get("messages"));
        Map<String, Object> outgoing = asMap(messages.get("out:onOpen:sender"));
        List<?> examples = (List<?>) outgoing.get("examples");
        assertThat(examples).hasSize(1);
        Map<String, Object> examplePayload = asMap(asMap(examples.getFirst()).get("payload"));
        assertThat(examplePayload).isEqualTo(Map.of("text", "hello"));
    }

    // Pins WEB-HANDLER-RECORDS-11, WEB-HANDLER-RECORDS-6.
    @Test
    @DisplayName(
            "a message DTO's schema in the AsyncAPI document carries the same required list as in OpenAPI")
    void messageDtoSchemaCarriesRequired() {
        KekropPlainClass message =
                new KekropPlainClassBuilder("com.example.StateMessage810")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(
                                new KekropClassFieldBuilder("text", complexType(STRING_TYPE_QNAME))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withAnnotation(
                                                annotation("org.jetbrains.annotations.NotNull"))
                                        .build())
                        .withField(
                                new KekropClassFieldBuilder("count", longType())
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .build())
                        .withField(
                                new KekropClassFieldBuilder("hint", complexType(STRING_TYPE_QNAME))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withAnnotation(
                                                annotation("org.jetbrains.annotations.Nullable"))
                                        .build())
                        .build();
        KekropPlainMethod welcome =
                staticMethod("welcome", complexType(message.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .build();
        KekropPlainClass socketClass =
                socketClassOf("com.example.StateSocket810", "/state", welcome);

        FakeContext ctx = new FakeContext(socketClass, message);
        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> components = asMap(ctx.singleFragmentJson().get("components"));
        Map<String, Object> schema =
                asMap(asMap(components.get("schemas")).get("com.example.StateMessage810"));
        assertThat(schema).containsEntry("required", List.of("text", "count"));
    }

    // Pins WEB-HANDLER-ASYNCAPI-10.
    @Test
    @DisplayName(
            "the fixed error message's own schema requires only \"type\", never \"reason\" — pinned "
                    + "against SocketDispatcherGenerator#buildErrorBlockFromException's actual runtime shape "
                    + "(a documented-required field the runtime legitimately omits)")
    void errorMessageSchemaOnlyRequiresType() {
        // SocketDispatcherGenerator#buildErrorBlockFromException fills the "reason" field from the
        // caught exception's own getMessage(), which is legitimately null for many ordinary
        // exceptions
        // (e.g. a bare "new NullPointerException()"); KekropJson's NON_NULL inclusion then OMITS
        // the
        // key entirely rather than sending it as null. A client validating against this document
        // must
        // therefore never be told "reason" is required — this test pins that against a regression
        // the
        // same way the "reason" property's own presence is pinned below.
        KekropPlainClass socketClass = socketClassOf("com.example.QuietSocket", "/quiet");

        FakeContext ctx = new FakeContext(socketClass);
        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> components = asMap(fragment.get("components"));
        Map<String, Object> error = asMap(asMap(components.get("messages")).get("SocketError"));
        Map<String, Object> errorPayload = asMap(error.get("payload"));

        assertThat(errorPayload.get("required")).isEqualTo(List.of("type"));
        Map<String, Object> errorProperties = asMap(errorPayload.get("properties"));
        assertThat(errorProperties).containsOnlyKeys("type", "reason", "errors");
        assertThat(asMap(errorProperties.get("reason")).get("type")).isEqualTo("string");
    }

    // Pins WEB-HANDLER-ASYNCAPI-10, WEB-HANDLER-SOCKET-14.
    @Test
    @DisplayName(
            "the SocketError schema documents errors as an optional array of objects with a required code and a "
                    + "required field, both strings, and no other member of an item")
    void errorMessageSchemaListsErrorsAsOptionalArrayOfCodeAndField() {
        KekropPlainClass socketClass = socketClassOf("com.example.ViolationSocket", "/violation");

        FakeContext ctx = new FakeContext(socketClass);
        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> components = asMap(ctx.singleFragmentJson().get("components"));
        Map<String, Object> error = asMap(asMap(components.get("messages")).get("SocketError"));
        Map<String, Object> errorPayload = asMap(error.get("payload"));
        Map<String, Object> errors = asMap(asMap(errorPayload.get("properties")).get("errors"));
        Map<String, Object> item = asMap(errors.get("items"));
        assertThat(errorPayload.get("required"))
                .as("errors is optional: present only for a message missing required members")
                .isEqualTo(List.of("type"));
        assertThat(errors.get("type")).isEqualTo("array");
        assertThat(item.get("type")).isEqualTo("object");
        assertThat(asMap(item.get("properties"))).containsOnlyKeys("code", "field");
        assertThat(asMap(asMap(item.get("properties")).get("code")).get("type"))
                .isEqualTo("string");
        assertThat(asMap(asMap(item.get("properties")).get("field")).get("type"))
                .isEqualTo("string");
        assertThat(item.get("required")).isEqualTo(List.of("code", "field"));
    }

    // Pins WEB-HANDLER-ASYNCAPI-10, WEB-HANDLER-SOCKET-5.
    @Test
    @DisplayName(
            "the SocketError summary names the missing-required-members case and says only that case carries errors")
    void errorMessageSummaryNamesMissingRequiredMembersAndErrorsOnlyForIt() {
        KekropPlainClass socketClass = socketClassOf("com.example.SummarySocket", "/summary");

        FakeContext ctx = new FakeContext(socketClass);
        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> components = asMap(ctx.singleFragmentJson().get("components"));
        Map<String, Object> error = asMap(asMap(components.get("messages")).get("SocketError"));
        String summary = String.valueOf(error.get("summary"));
        assertThat(summary).contains("missing required member");
        assertThat(summary).contains("errors");
        int errorsAt = summary.indexOf("errors");
        assertThat(
                        summary.substring(
                                Math.max(0, errorsAt - 80),
                                Math.min(summary.length(), errorsAt + 80)))
                .as("the summary says that only the missing-required-members case carries errors")
                .containsIgnoringCase("only");
    }

    // Pins WEB-HANDLER-ASYNCAPI-11.
    @Test
    @DisplayName(
            "a \"/\" or \"~\" inside an @OnMessage label is escaped per RFC 6901 in the $ref value, "
                    + "but never in the components.messages map key itself")
    void messageRefEscapesJsonPointerReservedCharacters() {
        KekropPlainClass dto = dto("com.example.Payload", "value", complexType(STRING_TYPE_QNAME));
        KekropMethodParameter dtoParam =
                new KekropMethodParameterBuilder("msg", complexType(dto.getQName())).build();
        KekropPlainMethod onMove =
                staticMethod("onMove", voidType(), dtoParam)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.OnMessage"))
                                        .withParameter(
                                                "value",
                                                complexType(STRING_TYPE_QNAME),
                                                "chat/send~x")
                                        .build())
                        .build();
        KekropPlainClass socketClass = socketClassOf("com.example.ChatSocket", "/chat", onMove);

        FakeContext ctx = new FakeContext(socketClass, dto);
        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> channel =
                asMap(asMap(fragment.get("channels")).get("com.example.ChatSocket"));
        Map<String, Object> receive =
                asMap(asMap(fragment.get("operations")).get("com.example.ChatSocket:receive"));
        // "~" escapes first (-> "~0"), then "/" (-> "~1") — RFC 6901 §3's own escaping order.
        assertThat(refsOf(receive.get("messages")))
                .containsExactly("#/channels/com.example.ChatSocket/messages/in:chat~1send~0x");
        assertThat(asMap(asMap(channel.get("messages")).get("in:chat/send~x")).get("$ref"))
                .isEqualTo("#/components/messages/in:chat~1send~0x");

        Map<String, Object> components = asMap(fragment.get("components"));
        Map<String, Object> messages = asMap(components.get("messages"));
        // The map KEY is never escaped — a JSON object member name has no such restriction.
        assertThat(messages).containsKey("in:chat/send~x");
    }

    // === fact-corpus coverage: rules of docs/kekrop-web-handler no test pinned before ======

    @NotNull
    private static KekropAnnotation onMessage(@NotNull String label) {
        return new KekropAnnotationBuilder(complexType("org.kekrop.web.OnMessage"))
                .withParameter("value", complexType(STRING_TYPE_QNAME), label)
                .build();
    }

    // Pins WEB-HANDLER-ASYNCAPI-7.
    @Test
    @DisplayName(
            "outgoing messages are keyed by event and recipient, incoming ones by label; several incoming labels "
                    + "become a oneOf; a void return or a missing recipient contributes no outgoing message")
    void messageKeysFollowEventAndRecipientAndSeveralLabelsBecomeAOneOf() {
        KekropPlainClass item = dto("com.example.Item", "id", longType());
        KekropPlainClass moveMessage =
                dto("com.example.MoveMessage", "direction", complexType(STRING_TYPE_QNAME));
        KekropPlainMethod onA =
                staticMethod(
                                "onA",
                                complexType(item.getQName()),
                                new KekropMethodParameterBuilder(
                                                "msg", complexType(moveMessage.getQName()))
                                        .build())
                        .withAnnotation(onMessage("a"))
                        .withAnnotation(annotation("org.kekrop.web.ToAddress"))
                        .build();
        KekropPlainMethod onB =
                staticMethod(
                                "onB",
                                voidType(),
                                new KekropMethodParameterBuilder(
                                                "msg", complexType(moveMessage.getQName()))
                                        .build())
                        .withAnnotation(onMessage("b"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .build();
        KekropPlainMethod onClose =
                staticMethod("bye", complexType(item.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.OnClose"))
                        .build();
        KekropPlainClass socketClass =
                socketClassOf("com.example.KeySocket", "/keys", onA, onB, onClose);

        FakeContext ctx = new FakeContext(socketClass, item, moveMessage);
        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> operations = asMap(fragment.get("operations"));
        assertThat(refsOf(asMap(operations.get("com.example.KeySocket:receive")).get("messages")))
                .containsExactlyInAnyOrder(
                        "#/channels/com.example.KeySocket/messages/in:a",
                        "#/channels/com.example.KeySocket/messages/in:b");
        Map<String, Object> messages = asMap(asMap(fragment.get("components")).get("messages"));
        assertThat(messages)
                .containsOnlyKeys("in:a", "in:b", "out:onMessage(\"a\"):address", "SocketError");
        assertThat(refsOf(asMap(operations.get("com.example.KeySocket:send")).get("messages")))
                .hasSize(2);
    }

    // Pins WEB-HANDLER-ASYNCAPI-8.
    @Test
    @DisplayName(
            "when two recipients declare one label with different message types, only the first one is documented")
    void whenTwoRecipientsShareALabelWithDifferentTypesOnlyTheFirstIsDocumented() {
        KekropPlainClass first =
                dto("com.example.FirstPayload", "a", complexType(STRING_TYPE_QNAME));
        KekropPlainClass second =
                dto("com.example.SecondPayload", "b", complexType(STRING_TYPE_QNAME));
        KekropPlainMethod toSender =
                staticMethod(
                                "toSender",
                                voidType(),
                                new KekropMethodParameterBuilder(
                                                "msg", complexType(first.getQName()))
                                        .build())
                        .withAnnotation(onMessage("x"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .build();
        KekropPlainMethod toAddress =
                staticMethod(
                                "toAddress",
                                voidType(),
                                new KekropMethodParameterBuilder(
                                                "msg", complexType(second.getQName()))
                                        .build())
                        .withAnnotation(onMessage("x"))
                        .withAnnotation(annotation("org.kekrop.web.ToAddress"))
                        .build();
        KekropPlainClass socketClass =
                socketClassOf("com.example.SharedLabelSocket", "/shared", toSender, toAddress);

        FakeContext ctx = new FakeContext(socketClass, first, second);
        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> components = asMap(ctx.singleFragmentJson().get("components"));
        assertThat(asMap(asMap(components.get("messages")).get("in:x")).get("payload"))
                .isEqualTo(Map.of("$ref", "#/components/schemas/com.example.FirstPayload"));
        assertThat(asMap(components.get("schemas"))).containsOnlyKeys("com.example.FirstPayload");
    }

    // Pins WEB-HANDLER-ASYNCAPI-12.
    @Test
    @DisplayName(
            "channel parameters cover the path members only: a bound query, header or cookie group adds nothing")
    void channelParametersCoverPathMembersOnly() {
        KekropAnnotation doc =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Doc"))
                        .withParameter("value", complexType(STRING_TYPE_QNAME), "the room")
                        .build();
        KekropInterface roomPath =
                groupInterface(
                        "com.example.RoomPath",
                        "org.kekrop.web.PathGroup",
                        new KekropPlainMethodBuilder("roomId")
                                .withReturnType(longType())
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withModifier(KekropModifier.ABSTRACT)
                                .withOwnClass(dummyOwner())
                                .withAnnotation(doc)
                                .build());
        KekropInterface search =
                groupInterface(
                        "com.example.SearchQuery",
                        "org.kekrop.web.QueryGroup",
                        new KekropPlainMethodBuilder("searchTerm")
                                .withReturnType(complexType(STRING_TYPE_QNAME))
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withModifier(KekropModifier.ABSTRACT)
                                .withOwnClass(dummyOwner())
                                .withAnnotation(annotation("org.kekrop.web.Query"))
                                .build());
        KekropInterface tenant =
                groupInterface(
                        "com.example.TenantHeaders",
                        "org.kekrop.web.HeaderGroup",
                        new KekropPlainMethodBuilder("xTenantId")
                                .withReturnType(complexType(STRING_TYPE_QNAME))
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withModifier(KekropModifier.ABSTRACT)
                                .withOwnClass(dummyOwner())
                                .withAnnotation(annotation("org.kekrop.web.Header"))
                                .build());
        KekropInterface visits =
                groupInterface(
                        "com.example.VisitCookies",
                        "org.kekrop.web.CookieGroup",
                        new KekropPlainMethodBuilder("visitCount")
                                .withReturnType(longType())
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withModifier(KekropModifier.ABSTRACT)
                                .withOwnClass(dummyOwner())
                                .withAnnotation(annotation("org.kekrop.web.Cookie"))
                                .build());
        KekropPlainMethod welcome =
                staticMethod(
                                "welcome",
                                voidType(),
                                new KekropMethodParameterBuilder(
                                                "room", complexType(roomPath.getQName()))
                                        .build(),
                                new KekropMethodParameterBuilder(
                                                "q", complexType(search.getQName()))
                                        .build(),
                                new KekropMethodParameterBuilder(
                                                "h", complexType(tenant.getQName()))
                                        .build(),
                                new KekropMethodParameterBuilder(
                                                "c", complexType(visits.getQName()))
                                        .build())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .build();
        KekropPlainClass socketClass =
                socketClassOf("com.example.RoomSocket", "/room/{roomId}", welcome);

        FakeContext ctx = new FakeContext(socketClass, roomPath, search, tenant, visits);
        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> channel =
                asMap(asMap(fragment.get("channels")).get("com.example.RoomSocket"));
        Map<String, Object> parameters = asMap(channel.get("parameters"));
        assertThat(parameters).containsOnlyKeys("roomId");
        assertThat(asMap(parameters.get("roomId")))
                .containsOnlyKeys("description")
                .containsEntry("description", "the room");
        assertThat(fragment.toString())
                .doesNotContain("searchTerm")
                .doesNotContain("X-Tenant-Id")
                .doesNotContain("visitCount");
    }

    // Pins WEB-HANDLER-ASYNCAPI-10.
    @Test
    @DisplayName("the SocketError message is identical in the fragments of two different sockets")
    void theSocketErrorMessageIsIdenticalAcrossFragments() {
        FakeContext first = new FakeContext(socketClassOf("com.example.OneSocket", "/one"));
        FakeContext second =
                new FakeContext(
                        socketClassOf(
                                "com.example.TwoSocket",
                                "/two",
                                staticMethod("bye", voidType())
                                        .withAnnotation(annotation("org.kekrop.web.OnClose"))
                                        .build()));

        SocketAsyncApiGenerator.generate(first);
        SocketAsyncApiGenerator.generate(second);

        Object firstError =
                asMap(
                        asMap(asMap(first.singleFragmentJson().get("components")).get("messages"))
                                .get("SocketError"));
        Object secondError =
                asMap(
                        asMap(asMap(second.singleFragmentJson().get("components")).get("messages"))
                                .get("SocketError"));
        assertThat(firstError).isEqualTo(secondError);
    }

    // Pins WEB-HANDLER-ASYNCAPI-17.
    @Test
    @DisplayName(
            "one socket yields one channel, a send operation and a receive operation only with an "
                    + "@OnMessage; every listed message is a member of the channel's messages; ids come from the class "
                    + "alone and differ between two classes; no 2.x member appears")
    void oneChannelOneSendAndReceiveOnlyWithOnMessage() {
        KekropPlainClass dto = dto("com.example.Payload", "value", complexType(STRING_TYPE_QNAME));
        KekropPlainMethod onJoin =
                staticMethod(
                                "onJoin",
                                voidType(),
                                new KekropMethodParameterBuilder("msg", complexType(dto.getQName()))
                                        .build())
                        .withAnnotation(onMessage("join"))
                        .build();
        FakeContext withMessage =
                new FakeContext(socketClassOf("com.example.LobbySocket", "/lobby", onJoin), dto);
        FakeContext otherWithMessage =
                new FakeContext(socketClassOf("com.example.OtherSocket", "/other", onJoin), dto);
        FakeContext without = new FakeContext(socketClassOf("com.example.SilentSocket", "/silent"));
        SocketAsyncApiGenerator.generate(withMessage);
        SocketAsyncApiGenerator.generate(otherWithMessage);
        SocketAsyncApiGenerator.generate(without);

        Map<String, Object> fragment = withMessage.singleFragmentJson();
        Map<String, Object> channels = asMap(fragment.get("channels"));
        assertThat(channels).hasSize(1);
        Map<String, Object> channel = asMap(channels.values().iterator().next());
        Map<String, Object> channelMessages = asMap(channel.get("messages"));
        Map<String, Object> operations = asMap(fragment.get("operations"));
        assertThat(operations)
                .containsOnlyKeys(
                        "com.example.LobbySocket:receive", "com.example.LobbySocket:send");
        for (Object operation : operations.values()) {
            for (String ref : refsOf(asMap(operation).get("messages"))) {
                String member = ref.substring(ref.lastIndexOf('/') + 1);
                assertThat(channelMessages).containsKey(member);
            }
        }

        assertThat(asMap(without.singleFragmentJson().get("operations")))
                .containsOnlyKeys("com.example.SilentSocket:send");
        assertThat(otherWithMessage.singleFragmentJson().get("operations"))
                .isNotEqualTo(fragment.get("operations"));
        assertThat(asMap(otherWithMessage.singleFragmentJson().get("channels")))
                .doesNotContainKey("com.example.LobbySocket");
        assertThat(withMessage.rawFragment())
                .doesNotContain("\"publish\"")
                .doesNotContain("\"subscribe\"");
    }

    // Pins WEB-HANDLER-ASYNCAPI-5. The same fixture file is merged by kekrop-web-core's
    // FragmentMergerTest: the fragment format is the contract between the two modules, and neither
    // module
    // can depend on the other, so each side is tested against one shared copy of a real generator
    // output.
    @Test
    @DisplayName(
            "the fragment of a sample socket equals the contract fixture the merger is tested against")
    void theFragmentEqualsTheSharedContractFixture() throws java.io.IOException {
        KekropAnnotation doc =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Doc"))
                        .withParameter(
                                "value", complexType(STRING_TYPE_QNAME), "a chat room socket")
                        .build();
        KekropInterface roomPath =
                groupInterface(
                        "com.example.RoomPath",
                        "org.kekrop.web.PathGroup",
                        new KekropPlainMethodBuilder("roomId")
                                .withReturnType(longType())
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withModifier(KekropModifier.ABSTRACT)
                                .withOwnClass(dummyOwner())
                                .withAnnotation(
                                        new KekropAnnotationBuilder(
                                                        complexType("org.kekrop.web.Doc"))
                                                .withParameter(
                                                        "value",
                                                        complexType(STRING_TYPE_QNAME),
                                                        "the room")
                                                .build())
                                .build());
        KekropPlainClass chatMessage =
                dto("com.example.ChatMessage", "text", complexType(STRING_TYPE_QNAME));
        KekropPlainMethod onSay =
                staticMethod(
                                "onSay",
                                complexType(chatMessage.getQName()),
                                new KekropMethodParameterBuilder(
                                                "room", complexType(roomPath.getQName()))
                                        .build(),
                                new KekropMethodParameterBuilder(
                                                "msg", complexType(chatMessage.getQName()))
                                        .build())
                        .withAnnotation(onMessage("say"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder("com.example.ChatSocket")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value",
                                                complexType(STRING_TYPE_QNAME),
                                                "/chat/{roomId}")
                                        .build())
                        .withAnnotation(doc)
                        .withMethod(onSay);

        FakeContext ctx = new FakeContext(builder.build(), roomPath, chatMessage);
        SocketAsyncApiGenerator.generate(ctx);

        String fixture;
        try (java.io.InputStream in =
                SocketAsyncApiGeneratorTest.class.getResourceAsStream(
                        "/socket-fragment-3.1.0.json")) {
            fixture =
                    new String(
                            Objects.requireNonNull(in, "fixture missing").readAllBytes(),
                            StandardCharsets.UTF_8);
        }
        assertThat(ctx.singleFragmentJson()).isEqualTo(MiniJsonReader.parse(fixture));
    }

    // Pins WEB-HANDLER-SOCKET-16.
    @Test
    @DisplayName(
            "the fragment of a socket whose callbacks declare a connection parameter is byte for byte the "
                    + "fragment of the same socket without it")
    void theConnectionParameterDoesNotAppearInTheFragment() {
        String without = fragmentOf(false);

        String with = fragmentOf(true);

        assertThat(with).isEqualTo(without);
    }

    // Pins WEB-HANDLER-SOCKET-26.
    @Test
    @DisplayName("the fragment is the same with and without the keep-alive members of @Socket")
    void theKeepAliveDoesNotAppearInTheFragment() {
        String without = fragmentOfKeepAlive(false);

        String with = fragmentOfKeepAlive(true);

        assertThat(with).isEqualTo(without);
    }

    @NotNull
    private static String fragmentOfKeepAlive(boolean withKeepAlive) {
        KekropAnnotationBuilder socket =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                        .withParameter("value", complexType(STRING_TYPE_QNAME), "/alive");
        if (withKeepAlive) {
            KekropType intType = new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
            socket.withParameter("pingIntervalSeconds", intType, 5)
                    .withParameter("pongTimeoutSeconds", intType, 7)
                    .withParameter("pongTimeoutCloseCode", intType, 4123);
        }
        KekropPlainClass socketClass =
                new KekropPlainClassBuilder("com.example.AliveSocket")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(socket.build())
                        .withMethod(
                                staticMethod("onPing", voidType())
                                        .withAnnotation(onMessage("ping"))
                                        .build())
                        .build();
        FakeContext ctx = new FakeContext(socketClass);

        SocketAsyncApiGenerator.generate(ctx);

        return new String(ctx.registered.get(ctx.registeredPath()), StandardCharsets.UTF_8);
    }

    @NotNull
    private static String fragmentOf(boolean withConnection) {
        KekropPlainClass item = dto("com.example.Item", "id", longType());
        KekropPlainClass moveMessage =
                dto("com.example.MoveMessage", "direction", complexType(STRING_TYPE_QNAME));
        KekropPlainMethod welcome =
                staticMethod("welcome", complexType(item.getQName()), connectionIf(withConnection))
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .build();
        KekropMethodParameter message =
                new KekropMethodParameterBuilder("msg", complexType(moveMessage.getQName()))
                        .build();
        KekropMethodParameter[] moveParameters =
                withConnection
                        ? new KekropMethodParameter[] {connectionIf(true)[0], message}
                        : new KekropMethodParameter[] {message};
        KekropPlainMethod move =
                staticMethod("onMove", voidType(), moveParameters)
                        .withAnnotation(onMessage("move"))
                        .build();
        KekropPlainMethod ping =
                staticMethod("onPing", voidType(), connectionIf(withConnection))
                        .withAnnotation(onMessage("ping"))
                        .build();
        KekropPlainMethod leave =
                staticMethod("leave", voidType(), connectionIf(withConnection))
                        .withAnnotation(annotation("org.kekrop.web.OnClose"))
                        .build();
        KekropPlainClass socketClass =
                socketClassOf("com.example.GameSocket", "/game", welcome, move, ping, leave);
        FakeContext ctx = new FakeContext(socketClass, item, moveMessage);

        SocketAsyncApiGenerator.generate(ctx);

        return new String(ctx.registered.get(ctx.registeredPath()), StandardCharsets.UTF_8);
    }

    @NotNull
    private static KekropMethodParameter[] connectionIf(boolean present) {
        if (!present) {
            return new KekropMethodParameter[0];
        }
        return new KekropMethodParameter[] {
            new KekropMethodParameterBuilder(
                            "connection",
                            complexType("org.kekrop.web.core.server.KekropSocketConnection"))
                    .build()
        };
    }

    // Pins WEB-HANDLER-ASYNCAPI-6, WEB-HANDLER-ASYNCAPI-7, WEB-HANDLER-SOCKET-9.
    @Test
    @DisplayName(
            "an interceptor value standing before the DTO is not the payload: the fragment is byte for byte "
                    + "the fragment of the same socket without it")
    void anInterceptorValueBeforeTheDtoIsNotDocumented() {
        FakeContext without = interceptorSocket(false, true);
        FakeContext with = interceptorSocket(true, true);

        SocketAsyncApiGenerator.generate(without);
        SocketAsyncApiGenerator.generate(with);

        assertThat(incomingMessage(with, "move").get("payload"))
                .isEqualTo(Map.of("$ref", "#/components/schemas/com.example.MoveMessage"));
        assertThat(with.rawFragment()).isEqualTo(without.rawFragment());
    }

    // Pins WEB-HANDLER-ASYNCAPI-6, WEB-HANDLER-ASYNCAPI-7, WEB-HANDLER-SOCKET-9.
    @Test
    @DisplayName(
            "an @OnMessage method with an interceptor value and no DTO documents an object payload without "
                    + "properties, never the interceptor value's type")
    void anInterceptorValueWithoutADtoGivesAnEmptyObjectPayload() {
        FakeContext ctx = interceptorSocket(true, false);

        SocketAsyncApiGenerator.generate(ctx);

        assertEmptyObjectPayload(incomingMessage(ctx, "move"));
        assertThat(ctx.rawFragment()).doesNotContain("com.example.Session");
    }

    // Pins WEB-HANDLER-ASYNCAPI-6, WEB-HANDLER-ASYNCAPI-7, WEB-HANDLER-ASYNCAPI-9.
    @Test
    @DisplayName(
            "every @OnMessage label without a DTO (no parameter, a client address, a group, the connection) "
                    + "is a message of the channel and of the receive operation with an empty object payload")
    void messagesWithoutADtoAreDocumented() {
        KekropInterface filter = filterGroup();
        KekropPlainClass moveMessage =
                dto("com.example.MoveMessage", "direction", complexType(STRING_TYPE_QNAME));
        KekropPlainClass socketClass =
                socketClassOf(
                        "com.example.GameSocket",
                        "/game",
                        onMessageMethod("onMove", "move", parameter("msg", moveMessage.getQName())),
                        onMessageMethod("onBare", "bare"),
                        onMessageMethod("onIp", "ip", clientIpParameter()),
                        onMessageMethod("onGroup", "group", parameter("filter", filter.getQName())),
                        onMessageMethod("onConnection", "connection", connectionIf(true)));
        FakeContext ctx = new FakeContext(socketClass, filter, moveMessage);

        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> channel =
                asMap(asMap(fragment.get("channels")).get("com.example.GameSocket"));
        assertThat(asMap(channel.get("messages")))
                .containsKeys("in:move", "in:bare", "in:ip", "in:group", "in:connection");
        Map<String, Object> receive =
                asMap(asMap(fragment.get("operations")).get("com.example.GameSocket:receive"));
        String prefix = "#/channels/com.example.GameSocket/messages/in:";
        assertThat(refsOf(receive.get("messages")))
                .containsExactly(
                        prefix + "move",
                        prefix + "bare",
                        prefix + "ip",
                        prefix + "group",
                        prefix + "connection");
        String moveSummary = (String) incomingMessage(ctx, "move").get("summary");
        for (String label : List.of("bare", "ip", "group", "connection")) {
            Map<String, Object> message = incomingMessage(ctx, label);
            assertEmptyObjectPayload(message);
            assertThat(message.get("name")).isEqualTo(label);
            assertThat(message.get("summary"))
                    .isEqualTo(moveSummary.replace("\"move\"", "\"" + label + "\""));
        }
    }

    // Pins WEB-HANDLER-ASYNCAPI-6, WEB-HANDLER-ASYNCAPI-7.
    @Test
    @DisplayName(
            "a socket whose every @OnMessage method has a DTO and no interceptor value keeps its fragment "
                    + "byte for byte")
    void aSocketWithADtoInEveryMessageAndNoInterceptorKeepsItsFragment() throws Exception {
        KekropInterface filter = filterGroup();
        KekropPlainClass moveMessage =
                dto("com.example.MoveMessage", "direction", complexType(STRING_TYPE_QNAME));
        KekropPlainClass socketClass =
                socketClassOf(
                        "com.example.GameSocket",
                        "/game",
                        onMessageMethod(
                                "onMove",
                                "move",
                                clientIpParameter(),
                                parameter("filter", filter.getQName()),
                                parameter(
                                        "connection",
                                        "org.kekrop.web.core.server.KekropSocketConnection"),
                                parameter("msg", moveMessage.getQName())));
        FakeContext ctx = new FakeContext(socketClass, filter, moveMessage);

        SocketAsyncApiGenerator.generate(ctx);

        assertThat(ctx.rawFragment())
                .isEqualTo(VariantsOpenApiTest.golden("socket-dto-asyncapi-fragment.json"));
    }

    // Pins WEB-HANDLER-ASYNCAPI-7.
    @Test
    @DisplayName(
            "a label whose first recipient takes no DTO is documented with the DTO of the recipient that does")
    void theDtoOfALaterRecipientDocumentsTheLabel() {
        KekropPlainClass moveMessage =
                dto("com.example.MoveMessage", "direction", complexType(STRING_TYPE_QNAME));
        KekropPlainClass socketClass =
                socketClassOf(
                        "com.example.GameSocket",
                        "/game",
                        onMessageMethod("onBare", "move"),
                        onMessageMethod(
                                "onMove", "move", parameter("msg", moveMessage.getQName())));
        FakeContext ctx = new FakeContext(socketClass, moveMessage);

        SocketAsyncApiGenerator.generate(ctx);

        assertThat(incomingMessage(ctx, "move").get("payload"))
                .isEqualTo(Map.of("$ref", "#/components/schemas/com.example.MoveMessage"));
    }

    // Pins WEB-HANDLER-SOCKET-9.
    @Test
    @DisplayName("an interceptor value whose type is a path group adds no channel parameter")
    void anInterceptorValueOfAGroupTypeAddsNoChannelParameter() {
        KekropInterface room =
                groupInterface(
                        "com.example.Room",
                        "org.kekrop.web.PathGroup",
                        plainMethod("room", longType()));
        KekropAnnotationClass marker = authMarker();
        KekropMethodParameter value =
                new KekropMethodParameterBuilder("room", complexType(room.getQName()))
                        .withAnnotation(annotation(marker.getQName()))
                        .build();
        KekropPlainClass socketClass =
                socketClassOf(
                        "com.example.GameSocket",
                        "/game",
                        onMessageMethod("onMove", "move", value));
        FakeContext ctx = new FakeContext(socketClass, marker, room);

        SocketAsyncApiGenerator.generate(ctx);

        Map<String, Object> channels = asMap(ctx.singleFragmentJson().get("channels"));
        assertThat(asMap(channels.get("com.example.GameSocket"))).doesNotContainKey("parameters");
    }

    @NotNull
    private static KekropAnnotationClass authMarker() {
        return new KekropAnnotationClassBuilder("com.example.Auth")
                .withAccessLevel(AccessLevel.PUBLIC)
                .withAnnotation(
                        new KekropAnnotationBuilder(complexType("org.kekrop.web.Intercepts"))
                                .withParameter(
                                        "value",
                                        complexType("java.lang.Class"),
                                        complexType("com.example.AuthInterceptor"))
                                .build())
                .build();
    }

    /**
     * A socket with one {@code @OnMessage("move")} method that, optionally, takes an interceptor value of type
     * {@code com.example.Session} and, after it, a message DTO.
     */
    @NotNull
    private static FakeContext interceptorSocket(boolean withInterceptorValue, boolean withDto) {
        KekropAnnotationClass marker = authMarker();
        KekropPlainClass session =
                dto("com.example.Session", "token", complexType(STRING_TYPE_QNAME));
        KekropPlainClass moveMessage =
                dto("com.example.MoveMessage", "direction", complexType(STRING_TYPE_QNAME));
        List<KekropMethodParameter> parameters = new ArrayList<>();
        if (withInterceptorValue) {
            parameters.add(
                    new KekropMethodParameterBuilder("session", complexType(session.getQName()))
                            .withAnnotation(annotation(marker.getQName()))
                            .build());
        }
        if (withDto) {
            parameters.add(parameter("msg", moveMessage.getQName()));
        }
        KekropPlainClass socketClass =
                socketClassOf(
                        "com.example.GameSocket",
                        "/game",
                        onMessageMethod(
                                "onMove",
                                "move",
                                parameters.toArray(KekropMethodParameter[]::new)));
        return new FakeContext(socketClass, marker, session, moveMessage);
    }

    @NotNull
    private static KekropInterface filterGroup() {
        return groupInterface(
                "com.example.Filter", "org.kekrop.web.QueryGroup", plainMethod("page", longType()));
    }

    @NotNull
    private static KekropMethodParameter clientIpParameter() {
        return new KekropMethodParameterBuilder("ip", complexType(STRING_TYPE_QNAME))
                .withAnnotation(annotation("org.kekrop.web.ClientIp"))
                .build();
    }

    @NotNull
    private static KekropPlainMethod onMessageMethod(
            @NotNull String name,
            @NotNull String label,
            @NotNull KekropMethodParameter... parameters) {
        return staticMethod(name, voidType(), parameters).withAnnotation(onMessage(label)).build();
    }

    @NotNull
    private static KekropMethodParameter parameter(
            @NotNull String name, @NotNull String typeQName) {
        return new KekropMethodParameterBuilder(name, complexType(typeQName)).build();
    }

    @NotNull
    private static Map<String, Object> incomingMessage(
            @NotNull FakeContext ctx, @NotNull String label) {
        Map<String, Object> components = asMap(ctx.singleFragmentJson().get("components"));
        Map<String, Object> messages = asMap(components.get("messages"));
        assertThat(messages).containsKey("in:" + label);
        return asMap(messages.get("in:" + label));
    }

    private static void assertEmptyObjectPayload(@NotNull Map<String, Object> message) {
        Map<String, Object> payload = asMap(message.get("payload"));
        assertThat(payload)
                .containsEntry("type", "object")
                .doesNotContainKeys("$ref", "properties");
    }

    @NotNull
    private static List<String> refsOf(@Nullable Object refList) {
        return ((List<?>) Objects.requireNonNull(refList))
                .stream().map(ref -> (String) asMap(ref).get("$ref")).toList();
    }

    // === fixtures
    // =======================================================================================

    @NotNull
    private static KekropPlainClass socketClassOf(
            @NotNull String qName, @NotNull String path, @NotNull KekropPlainMethod... methods) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), path)
                                        .build());
        for (KekropPlainMethod method : methods) {
            builder.withMethod(method);
        }
        return builder.build();
    }

    @NotNull
    private static KekropPlainMethodBuilder staticMethod(
            @NotNull String name,
            @NotNull KekropType returnType,
            @NotNull KekropMethodParameter... parameters) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name)
                        .withReturnType(returnType)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withStatement(new ReturnStatementBuilder().build());
        for (KekropMethodParameter parameter : parameters) {
            builder.withParameter(parameter);
        }
        return builder;
    }

    @NotNull
    private static KekropInterface groupInterface(
            @NotNull String qName,
            @NotNull String markerAnnotationQName,
            @NotNull KekropPlainMethod... methods) {
        KekropInterfaceBuilder builder =
                new KekropInterfaceBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation(markerAnnotationQName));
        for (KekropPlainMethod method : methods) {
            builder.withMethod(method);
        }
        return builder.build();
    }

    @NotNull
    private static KekropPlainMethod plainMethod(
            @NotNull String name, @NotNull KekropType returnType) {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(returnType)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.ABSTRACT)
                .withOwnClass(dummyOwner())
                .build();
    }

    @NotNull
    private static KekropPlainClass dto(
            @NotNull String qName, @NotNull String fieldName, @NotNull KekropType fieldType) {
        KekropClassField field =
                new KekropClassFieldBuilder(fieldName, fieldType)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withField(field)
                .build();
    }

    @NotNull
    private static KekropAnnotation annotation(@NotNull String qName) {
        return new KekropAnnotationBuilder(complexType(qName)).build();
    }

    @NotNull
    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @NotNull
    private static KekropType longType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.LONG).build();
    }

    @NotNull
    private static KekropType voidType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build();
    }

    @NotNull
    private static KekropClass<?> dummyOwner() {
        return new KekropPlainClassBuilder("com.example.Owner").build();
    }

    @SuppressWarnings("unchecked")
    @NotNull
    private static Map<String, Object> asMap(@NotNull Object value) {
        return (Map<String, Object>) value;
    }

    /**
     * A minimal {@link Context} test double: a fixed, hand-supplied class universe (never a real
     * {@code classesDir}/classpath), a single "current class" cursor, and a captured
     * {@link #registerResource} call — enough for {@link SocketAsyncApiGenerator}, which only ever reads
     * {@link #currentClass()}/{@link #neighbor(String)} and registers exactly one resource. Deliberately
     * a private copy, not shared with {@link OpenApiFragmentGeneratorTest}'s own identical-looking one —
     * the established convention every test file in this package already follows for this fixture.
     */
    private static final class FakeContext implements Context {

        @NotNull private final KekropPlainClass current;
        @NotNull private final Map<String, KekropClass<?>> universe = new HashMap<>();
        @NotNull private final Map<String, byte[]> registered = new HashMap<>();

        FakeContext(@NotNull KekropPlainClass current, @NotNull KekropClass<?>... neighbors) {
            this.current = current;
            universe.put(current.getQName(), current);
            for (KekropClass<?> neighbor : neighbors) {
                universe.put(neighbor.getQName(), neighbor);
            }
        }

        @NotNull
        @Override
        public KekropClass<?> currentClass() {
            return current;
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editClass() {
            throw new UnsupportedOperationException("not needed by SocketAsyncApiGenerator");
        }

        @NotNull
        @Override
        public KekropClass<?> neighbor(@NotNull String qName) {
            KekropClass<?> found = universe.get(qName);
            if (found == null) {
                throw new EngineException("no such neighbor in this fixture universe: " + qName);
            }
            return found;
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editNeighbor(@NotNull String qName) {
            throw new UnsupportedOperationException("not needed by SocketAsyncApiGenerator");
        }

        @NotNull
        @Override
        public org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder createClass(
                @NotNull String qName) {
            throw new UnsupportedOperationException("not needed by SocketAsyncApiGenerator");
        }

        @Override
        public void registerResource(@NotNull String path, byte @NotNull [] content) {
            if (registered.containsKey(path)) {
                throw new EngineException("resource already registered this run: " + path);
            }
            registered.put(path, content.clone());
        }

        @NotNull
        @Override
        public List<MethodTrigger> triggeringMethods() {
            return List.of();
        }

        @Override
        public void relocateBodyToHelper(
                @NotNull org.kekrop.model.ast.method.plain.KekropPlainMethod method,
                @NotNull String helperName) {
            throw new UnsupportedOperationException("not needed by SocketAsyncApiGenerator");
        }

        @NotNull
        String registeredPath() {
            assertThat(registered).as("exactly one resource registered").hasSize(1);
            return registered.keySet().iterator().next();
        }

        @NotNull
        String rawFragment() {
            return new String(registered.get(registeredPath()), StandardCharsets.UTF_8);
        }

        @SuppressWarnings("unchecked")
        @NotNull
        Map<String, Object> singleFragmentJson() {
            byte[] content = registered.get(registeredPath());
            String json = new String(content, StandardCharsets.UTF_8);
            return (Map<String, Object>) MiniJsonReader.parse(json);
        }
    }

    /**
     * The read-back half of {@link JsonWriter}'s own value tree (Map/List/String/Number/Boolean/null),
     * used only by this test to assert on the fragment {@link SocketAsyncApiGenerator} registered — never
     * shipped as production code, and deliberately as small as {@link JsonWriter} itself. Deliberately a
     * private copy of {@code OpenApiFragmentGeneratorTest}'s own identical reader, the established
     * per-test-file convention this package already follows.
     */
    private static final class MiniJsonReader {

        private final String text;
        private int pos;

        private MiniJsonReader(@NotNull String text) {
            this.text = text;
        }

        @NotNull
        static Object parse(@NotNull String text) {
            MiniJsonReader reader = new MiniJsonReader(text);
            // Every caller of parse() in this file parses a JSON object, never the bare literal
            // null.
            Object value =
                    Objects.requireNonNull(
                            reader.readValue(), "parse() is only ever called on a JSON object");
            reader.skipWhitespace();
            return value;
        }

        // A JSON value can genuinely be the literal null (readNull()), so this cannot be @NotNull.
        @org.jetbrains.annotations.Nullable
        private Object readValue() {
            skipWhitespace();
            char c = text.charAt(pos);
            return switch (c) {
                case '{' -> readObject();
                case '[' -> readArray();
                case '"' -> readString();
                case 't', 'f' -> readBoolean();
                case 'n' -> readNull();
                default -> readNumber();
            };
        }

        @NotNull
        private Map<String, Object> readObject() {
            Map<String, Object> result = new java.util.LinkedHashMap<>();
            pos++; // '{'
            skipWhitespace();
            if (text.charAt(pos) == '}') {
                pos++;
                return result;
            }
            while (true) {
                skipWhitespace();
                String key = readString();
                skipWhitespace();
                pos++; // ':'
                Object value = readValue();
                result.put(key, value);
                skipWhitespace();
                char next = text.charAt(pos++);
                if (next == '}') {
                    break;
                }
            }
            return result;
        }

        @NotNull
        private List<Object> readArray() {
            List<Object> result = new java.util.ArrayList<>();
            pos++; // '['
            skipWhitespace();
            if (text.charAt(pos) == ']') {
                pos++;
                return result;
            }
            while (true) {
                Object value = readValue();
                result.add(value);
                skipWhitespace();
                char next = text.charAt(pos++);
                if (next == ']') {
                    break;
                }
            }
            return result;
        }

        @NotNull
        private String readString() {
            pos++; // opening quote
            StringBuilder sb = new StringBuilder();
            while (true) {
                char c = text.charAt(pos++);
                if (c == '"') {
                    break;
                }
                if (c == '\\') {
                    char escaped = text.charAt(pos++);
                    switch (escaped) {
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        case 'u' -> {
                            String hex = text.substring(pos, pos + 4);
                            pos += 4;
                            sb.append((char) Integer.parseInt(hex, 16));
                        }
                        default -> sb.append(escaped);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        @NotNull
        private Object readNumber() {
            int start = pos;
            while (pos < text.length() && "-+.0123456789eE".indexOf(text.charAt(pos)) >= 0) {
                pos++;
            }
            String raw = text.substring(start, pos);
            if (raw.contains(".") || raw.contains("e") || raw.contains("E")) {
                return Double.parseDouble(raw);
            }
            long asLong = Long.parseLong(raw);
            return asLong == (int) asLong ? (Object) (int) asLong : (Object) asLong;
        }

        @NotNull
        private Boolean readBoolean() {
            if (text.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            pos += 5;
            return Boolean.FALSE;
        }

        @Nullable
        private Object readNull() {
            pos += 4;
            return null;
        }

        private void skipWhitespace() {
            while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
                pos++;
            }
        }
    }
}
