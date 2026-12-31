package org.kekrop.web.handler.route;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.Context;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;

/**
 * Turns one {@code @Socket} class into an AsyncAPI fragment — the socket half's counterpart
 * to {@link OpenApiFragmentGenerator}. OpenAPI does not describe a socket at all, so the
 * socket half is documented in AsyncAPI instead: its own standard, own viewer (AsyncAPI Studio), own
 * client generators — the identical "a standard, never a private format" reasoning already
 * applies to OpenAPI and to RFC 7807.
 *
 * <p><b>Called from {@link SocketDispatcherHandler}, never its own {@code Handler}.</b> {@code
 * @Socket} carries {@code @KekropTrigger} itself and the engine's "one annotation, one handler"
 * rule is a hard architecture invariant: a second {@code Handler} claiming {@code Socket.class}
 * would be a build-time conflict. {@link SocketDispatcherHandler#handle} therefore calls both
 * generators, {@link SocketDispatcherGenerator} first — this class never re-runs, weakens or
 * replaces any of that generator's own build-time checks (static callbacks, unique recipients,
 * path-template consistency, ...); by the time this generator runs, the class has already passed
 * every one of them.
 *
 * <p><b>Schema derivation is reused from {@link OpenApiFragmentGenerator}, never re-derived.</b> Per
 * the design ("the two documents differ in vocabulary, never in how they are derived
 * or written"): {@link OpenApiFragmentGenerator#scalarSchema}, {@code
 * OpenApiFragmentGenerator.typeSchema} (the package-private overloads; the one with a naming mode
 * is private), {@link OpenApiFragmentGenerator#kekropTypeSchema} (the {@code List<T>}-aware form,
 * used here for both an incoming message-DTO parameter and an outgoing return type) and {@link
 * OpenApiFragmentGenerator#specimenForType} (the {@code @Example}-assembled specimen) are all
 * widened package-private there and called here unchanged — a Java type becomes the identical JSON
 * Schema fragment whichever document is asking. The small per-class annotation-reading helpers
 * ({@code hasAnnotationNamed}/{@code findAnnotation}/{@code readStringParam}) stay duplicated on
 * purpose, the same established convention {@link SocketDispatcherGenerator}'s own copies already
 * follow: a five-line lookup carries none of the drift risk a genuinely shared derivation rule
 * would.
 *
 * <p><b>One fragment per socket class</b> (WEB-HANDLER-ASYNCAPI-1), since a handler sees one class
 * at a time: it is written to {@code META-INF/kekrop/asyncapi/<qName-with-slashes>.json} via {@link
 * Context#registerResource(String, byte[])}, collision-free because a socket class's qualified name
 * is unique. Merging the fragments into one document is the job of {@code kekrop-web-core}, not of
 * this class.
 *
 * <p><b>Channel direction, from THIS APPLICATION's own point of view (AsyncAPI's own convention, not a
 * choice made here).</b> The {@code receive} operation — the application receives a message — is
 * every {@code @OnMessage} label a client sends; the {@code send} operation — the application sends a message on
 * this channel — is every {@code @ToSender}/{@code @ToAddress} return value plus the runtime's own fixed
 * error shape, always present since any handler can fail. An {@code @OnOpen}/{@code @OnClose} event has
 * no client-sent payload of its own (a WebSocket connect/close, not a JSON message the client authored),
 * so neither ever appears on the {@code receive} side.
 *
 * <p><b>The {@code type}-discriminator convention is stated explicitly, in prose, never encoded as a
 * schema property.</b> {@code OnMessage}'s own javadoc: an incoming message is read once for a top-level
 * {@code "type"} field that selects which callback receives it, and {@code KekropJson}'s reader ignores
 * unknown properties, so that field is a wire-level convention a client author must
 * reproduce, never one of the payload schema's own declared properties (unless a DTO happens to declare
 * a field literally named {@code type}). The {@code receive} operation's own description states this
 * once for the whole channel; each incoming message's own summary restates the exact label it expects,
 * so a reader never has to cross-reference the two.
 *
 * <p><b>Channel {@code parameters} covers PATH-sourced {@code @PathGroup} members only</b> — the AsyncAPI
 * channel address itself uses the identical {@code {name}} template syntax this framework's own path
 * templates already use ({@code Socket}'s own javadoc), so no translation is needed, and every {@code
 * {name}} segment gets a channel parameter with the description of the bound {@code @PathGroup}
 * member, if it has one, and no type (WEB-HANDLER-ASYNCAPI-12), reusing {@link
 * RouteTableBuilder#gatherGroupMembers}/{@link RouteTableBuilder#deriveKey} directly (the same
 * "reused, not re-derived" precedent
 * WEB-HANDLER-BINDING-8/WEB-HANDLER-GROUPS-1/WEB-HANDLER-DISPATCHER-1/WEB-HANDLER-SOCKET-1 already
 * follow). A segment bound only by the {@code before(...)} of a connect-time interceptor is
 * documented too: the dispatcher hands over the groups it resolved.
 * <p>
 * {@code @QueryGroup}/{@code @HeaderGroup}/{@code @CookieGroup} connect-time bindings are deliberately NOT
 * documented at the channel level — AsyncAPI's own channel-parameter mechanism only covers
 * address-template segments, and modelling a connect-time query/header/cookie binding would need this
 * document's own protocol-binding extension, out of scope.
 *
 * <p><b>Static callbacks and the connection registry are invisible on the wire, so invisible in
 * this document too</b> (WEB-HANDLER-ASYNCAPI-13).
 *
 * <p><b>Build-time only, never {@code kekrop-web-core} (WEB-HANDLER-CLASSPATH-2).</b>
 * The AsyncAPI document is a JSON tree this generator composes by hand via {@link JsonWriter}, exactly
 * like {@link OpenApiFragmentGenerator} — never a value serialized through the app runtime's own mapper.
 */
final class SocketAsyncApiGenerator {

    // === qualified names — referenced by NAME only, never a real Java import of the annotation
    // type
    // (this module depends on kekrop-web, never kekrop-web-core, WEB-HANDLER-CLASSPATH-2) =

    private static final String RESOURCE_PREFIX = "META-INF/kekrop/asyncapi/";

    private static final String SOCKET_QNAME = "org.kekrop.web.Socket";
    private static final String ON_OPEN_QNAME = "org.kekrop.web.OnOpen";
    private static final String ON_MESSAGE_QNAME = "org.kekrop.web.OnMessage";
    private static final String ON_CLOSE_QNAME = "org.kekrop.web.OnClose";
    private static final String TO_SENDER_QNAME = "org.kekrop.web.ToSender";
    private static final String TO_ADDRESS_QNAME = "org.kekrop.web.ToAddress";
    private static final String CLIENT_IP_QNAME = "org.kekrop.web.ClientIp";

    /** The component key the fixed runtime error message is always registered under — a stable name
     * (never derived from anything class-specific), so a future cross-fragment merge can dedup it by
     * identical content the same way {@link OpenApiFragmentGenerator}'s own {@code components.schemas}
     * already does (WEB-HANDLER-SCHEMAS-1) — every socket's error shape is byte-for-byte the same. */
    private static final String ERROR_MESSAGE_ID = "SocketError";

    private static final String RECEIVE_DESCRIPTION =
            "Messages this socket receives from a connected client. Convention, not part of any declared"
                    + " payload schema below: every message's own JSON object must additionally carry a"
                    + " top-level \"type\" field naming the @OnMessage label it targets — read once, before"
                    + " the rest of the object is parsed against that label's own payload schema.";

    private static final String SEND_DESCRIPTION =
            "Messages this socket sends to a connected client.";

    private SocketAsyncApiGenerator() {}

    /**
     * Builds the AsyncAPI fragment for the {@code @Socket} class currently being handled, and registers
     * it via {@link Context#registerResource(String, byte[])}.
     *
     * @param ctx the mediator for the class currently being handled, never {@code null}
     * @throws RouteTableException if a callback's parameter or reply has a refused type: a {@code
     *                             PatchField}, one the mapper can never read or write, or a generic
     *                             type that grows without end
     */
    static void generate(@NotNull Context ctx) {
        generate(ctx, Set.of());
    }

    /**
     * As {@link #generate(Context)}, for a socket whose groups are not all bound by its callbacks: a
     * connect-time interceptor's {@code before(...)} binds path segments too.
     *
     * @param ctx              the mediator for the class currently being handled, never {@code null}
     * @param boundGroupQNames the groups {@link SocketDispatcherGenerator#generate} resolved for this class,
     *                         never {@code null}
     */
    static void generate(@NotNull Context ctx, @NotNull Set<String> boundGroupQNames) {
        Objects.requireNonNull(ctx, "ctx");
        Objects.requireNonNull(boundGroupQNames, "boundGroupQNames");
        KekropClass<?> current = ctx.currentClass();
        if (!(current instanceof KekropPlainClass socketClass)) {
            return;
        }
        Function<String, KekropClass<?>> resolver =
                qName -> OpenApiFragmentGenerator.resolveOrNull(ctx, qName);

        String socketPath = readSocketPath(socketClass);
        String tagName = OpenApiFragmentGenerator.simpleName(socketClass.getQName());
        String tagDoc = RouteTableBuilder.docTextOf(socketClass.getAnnotationMap());

        List<KekropPlainMethod> onOpenMethods = new ArrayList<>();
        List<KekropPlainMethod> onCloseMethods = new ArrayList<>();
        Map<String, List<KekropPlainMethod>> onMessageMethodsByLabel = new LinkedHashMap<>();
        for (KekropPlainMethod method : socketClass.getDeclaredMethods()) {
            boolean isOpen = hasAnnotationNamed(method.getAnnotationMap(), ON_OPEN_QNAME);
            boolean isClose = hasAnnotationNamed(method.getAnnotationMap(), ON_CLOSE_QNAME);
            KekropAnnotation onMessage =
                    findAnnotation(method.getAnnotationMap(), ON_MESSAGE_QNAME);
            if (!isOpen && !isClose && onMessage == null) {
                // Not an event callback at all (a private helper, e.g.) — outside this generator's
                // scope,
                // the identical line SocketDispatcherGenerator#generate already draws.
                continue;
            }
            // A PatchField exists only in a JSON request body, never in a socket message or its
            // reply
            // (WEB-HANDLER-PATCHFIELD-3).
            String site = siteOf(socketClass, method);
            for (KekropMethodParameter parameter : method.getParameterList()) {
                PatchFieldRules.checkAbsent(
                        site,
                        "the parameter '" + parameter.getName() + "'",
                        parameter.getType(),
                        resolver);
            }
            PatchFieldRules.checkAbsent(
                    site, "the return type", method.getReturnType().getType(), resolver);
            if (isOpen) {
                onOpenMethods.add(method);
            }
            if (isClose) {
                onCloseMethods.add(method);
            }
            if (onMessage != null) {
                checkMessageTypes(site, method, resolver);
                String label = readStringParam(onMessage);
                onMessageMethodsByLabel
                        .computeIfAbsent(label, ignored -> new ArrayList<>())
                        .add(method);
            }
        }

        Map<String, Object> schemas = new LinkedHashMap<>();
        Map<String, Object> messages = new LinkedHashMap<>();

        Map<String, Object> parameters = new LinkedHashMap<>();
        collectPathParameters(onOpenMethods, resolver, parameters);
        collectPathParameters(onCloseMethods, resolver, parameters);
        for (List<KekropPlainMethod> methods : onMessageMethodsByLabel.values()) {
            collectPathParameters(methods, resolver, parameters);
        }
        // After the callbacks, so that only the segments none of them binds are added here.
        for (String qName : boundGroupQNames) {
            collectGroupParameters(resolver.apply(qName), resolver, parameters);
        }

        List<String> receiveMessageIds = new ArrayList<>();
        for (Map.Entry<String, List<KekropPlainMethod>> entry :
                onMessageMethodsByLabel.entrySet()) {
            String label = entry.getKey();
            // Every recipient sharing this label is dispatched the SAME raw message, and a single
            // AsyncAPI message per label is what the format models: the first declared method that
            // takes a DTO documents the payload (a well-formed socket class declares the same DTO
            // for every recipient that takes one). A label no recipient takes a DTO for is still a
            // message a client may send (WEB-HANDLER-ASYNCAPI-6), so it is documented too.
            KekropPlainMethod documented = entry.getValue().getFirst();
            KekropMethodParameter dtoParameter = null;
            for (KekropPlainMethod method : entry.getValue()) {
                dtoParameter = findMessageDtoParameter(method, resolver);
                if (dtoParameter != null) {
                    documented = method;
                    break;
                }
            }
            String messageId = "in:" + label;
            try {
                messages.put(
                        messageId, buildIncomingMessage(label, dtoParameter, resolver, schemas));
            } catch (OpenApiFragmentGenerator.GrowingTypeException e) {
                throw e.at(siteOf(socketClass, documented));
            }
            receiveMessageIds.add(messageId);
        }

        List<String> sendMessageIds = new ArrayList<>();
        addOutgoingMessages(
                socketClass, "onOpen", onOpenMethods, messages, sendMessageIds, resolver, schemas);
        for (Map.Entry<String, List<KekropPlainMethod>> entry :
                onMessageMethodsByLabel.entrySet()) {
            addOutgoingMessages(
                    socketClass,
                    "onMessage(\"" + entry.getKey() + "\")",
                    entry.getValue(),
                    messages,
                    sendMessageIds,
                    resolver,
                    schemas);
        }
        addOutgoingMessages(
                socketClass,
                "onClose",
                onCloseMethods,
                messages,
                sendMessageIds,
                resolver,
                schemas);
        messages.put(ERROR_MESSAGE_ID, buildErrorMessage());
        sendMessageIds.add(ERROR_MESSAGE_ID);

        String channelId = channelId(socketClass.getQName());
        Map<String, Object> channel = new LinkedHashMap<>();
        channel.put("address", socketPath);
        if (tagDoc != null) {
            channel.put("description", tagDoc);
        }
        if (!parameters.isEmpty()) {
            channel.put("parameters", parameters);
        }
        // The channel's own messages map: every operation references a message through it (AsyncAPI
        // 3.x
        // requires an operation's messages to be members of the referenced channel's messages), and
        // each
        // entry in turn points into components.messages, where the content lives.
        Map<String, Object> channelMessages = new LinkedHashMap<>();
        for (String messageId : messages.keySet()) {
            channelMessages.put(messageId, componentMessageRef(messageId));
        }
        channel.put("messages", channelMessages);

        Map<String, Object> channels = new LinkedHashMap<>();
        channels.put(channelId, channel);

        Map<String, Object> operations = new LinkedHashMap<>();
        if (!receiveMessageIds.isEmpty()) {
            operations.put(
                    operationId(socketClass.getQName(), "receive"),
                    buildOperation(
                            "receive",
                            RECEIVE_DESCRIPTION,
                            channelId,
                            receiveMessageIds,
                            tagName,
                            tagDoc));
        }
        // Always present: the fixed error message means this socket can always send SOMETHING, even
        // for
        // a socket class declaring no @ToSender/@ToAddress return value anywhere.
        operations.put(
                operationId(socketClass.getQName(), "send"),
                buildOperation(
                        "send", SEND_DESCRIPTION, channelId, sendMessageIds, tagName, tagDoc));

        Map<String, Object> fragment = new LinkedHashMap<>();
        fragment.put("channels", channels);
        fragment.put("operations", operations);
        Map<String, Object> components = new LinkedHashMap<>();
        if (!schemas.isEmpty()) {
            components.put("schemas", schemas);
        }
        components.put("messages", messages);
        fragment.put("components", components);

        ctx.registerResource(fragmentPath(socketClass.getQName()), JsonWriter.toBytes(fragment));
    }

    // === channel parameters (PATH-sourced @PathGroup members only — see class javadoc)
    // ================

    private static void collectPathParameters(
            @NotNull List<KekropPlainMethod> methods,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> parameters) {
        for (KekropPlainMethod method : methods) {
            for (KekropMethodParameter parameter : method.getParameterList()) {
                // Not a group binding, even where the declared type is a group interface.
                if (isBoundByDeclaredType(parameter, resolver)) {
                    collectGroupParameters(
                            resolver.apply(parameter.getType().getName()), resolver, parameters);
                }
            }
        }
    }

    /** Adds one channel parameter per segment a path group binds; any other type adds nothing. */
    private static void collectGroupParameters(
            @Nullable KekropClass<?> type,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> parameters) {
        if (!(type instanceof KekropInterface iface)
                || RouteTableBuilder.groupSource(iface) != ParameterSource.PATH) {
            return;
        }
        Map<String, RouteTableBuilder.Owned> members = new LinkedHashMap<>();
        RouteTableBuilder.gatherGroupMembers(
                iface, ParameterSource.PATH, resolver, members, new HashSet<>());
        for (RouteTableBuilder.Owned owned : members.values()) {
            String key =
                    RouteTableBuilder.deriveKey(owned.method().getName(), ParameterSource.PATH);
            if (parameters.containsKey(key)) {
                // Two bindings of one template segment read the identical raw pathVariables() entry
                // (the connect-time binding) — documented once, from whichever is reached first.
                continue;
            }
            Map<String, Object> parameterObject = new LinkedHashMap<>();
            // An AsyncAPI 3.x Parameter Object has no "schema" member (2.x only): the segment's
            // Java type is deliberately not written (WEB-HANDLER-ASYNCAPI-12).
            String doc = RouteTableBuilder.docTextOf(owned.method().getAnnotationMap());
            if (doc != null) {
                parameterObject.put("description", doc);
            }
            parameters.put(key, parameterObject);
        }
    }

    // === the incoming (receive) side: one message per @OnMessage label
    // ===============================

    @Nullable
    private static KekropMethodParameter findMessageDtoParameter(
            @NotNull KekropPlainMethod method, @NotNull Function<String, KekropClass<?>> resolver) {
        // The dispatcher has already accepted the class, so the one parameter the server does not
        // make, if there is one, is the message DTO.
        for (KekropMethodParameter parameter : method.getParameterList()) {
            if (isReadFromMessage(parameter, resolver)) {
                return parameter;
            }
        }
        return null;
    }

    /**
     * Whether {@code parameter}'s value is read from the message. It is not when the server makes the
     * value itself: a {@code @ClientIp}, the connection, an interceptor's value or a group
     * (WEB-HANDLER-SOCKET-9).
     */
    private static boolean isReadFromMessage(
            @NotNull KekropMethodParameter parameter,
            @NotNull Function<String, KekropClass<?>> resolver) {
        return isBoundByDeclaredType(parameter, resolver)
                && !(resolver.apply(parameter.getType().getName()) instanceof KekropInterface iface
                        && RouteTableBuilder.groupSource(iface) != null);
    }

    /**
     * Whether {@code parameter}'s declared type says what it binds: a path group or the message DTO. It
     * does not for a {@code @ClientIp}, the connection or an interceptor's value.
     */
    private static boolean isBoundByDeclaredType(
            @NotNull KekropMethodParameter parameter,
            @NotNull Function<String, KekropClass<?>> resolver) {
        return !hasAnnotationNamed(parameter.getAnnotationMap(), CLIENT_IP_QNAME)
                && !SocketDispatcherGenerator.isConnection(parameter)
                && RouteTableBuilder.findInterceptorMarkerAnnotation(
                                parameter.getAnnotationMap(), resolver)
                        == null;
    }

    /**
     * Refuses a message DTO that reaches a type the mapper can never read (WEB-HANDLER-BODYTYPES-5). A
     * parameter not read from the message ({@link #isReadFromMessage}) is not judged.
     */
    private static void checkMessageTypes(
            @NotNull String site,
            @NotNull KekropPlainMethod method,
            @NotNull Function<String, KekropClass<?>> resolver) {
        for (KekropMethodParameter parameter : method.getParameterList()) {
            if (isReadFromMessage(parameter, resolver)) {
                BodyTypeRefusals.checkRequest(site, parameter.getType(), resolver);
            }
        }
    }

    @NotNull
    private static Map<String, Object> buildIncomingMessage(
            @NotNull String label,
            @Nullable KekropMethodParameter dtoParameter,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("name", label.isEmpty() ? "(default)" : label);
        message.put(
                "summary",
                "The incoming JSON object's own \"type\" field must equal "
                        + jsonQuote(label)
                        + " for this message to reach its declared @OnMessage callback(s).");
        if (dtoParameter == null) {
            message.put("payload", Map.of("type", "object"));
            return message;
        }
        KekropType type = dtoParameter.getType();
        message.put("payload", OpenApiFragmentGenerator.kekropTypeSchema(type, resolver, schemas));
        Object specimen = OpenApiFragmentGenerator.specimenForType(type, resolver, false);
        if (specimen != null) {
            message.put("examples", List.of(Map.of("payload", specimen)));
        }
        return message;
    }

    // === the outgoing (send) side: one message per (event, recipient) with a non-void return
    // =======

    private static void addOutgoingMessages(
            @NotNull KekropPlainClass socketClass,
            @NotNull String eventLabel,
            @NotNull List<KekropPlainMethod> methods,
            @NotNull Map<String, Object> messages,
            @NotNull List<String> refs,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas) {
        for (KekropPlainMethod method : methods) {
            String recipientWord = recipientWordOf(method);
            if (recipientWord == null || isVoidReturn(method.getReturnType())) {
                // No recipient, or nothing to send (void, or no recipient,
                // sends nothing) — the identical rule SocketDispatcherGenerator#emitInvocation
                // applies.
                continue;
            }
            String messageId = "out:" + eventLabel + ":" + recipientWord;
            try {
                messages.put(
                        messageId,
                        buildOutgoingMessage(eventLabel, method, recipientWord, resolver, schemas));
            } catch (OpenApiFragmentGenerator.GrowingTypeException e) {
                throw e.at(siteOf(socketClass, method));
            }
            refs.add(messageId);
        }
    }

    /** How a build error names a socket callback. */
    @NotNull
    private static String siteOf(
            @NotNull KekropPlainClass socketClass, @NotNull KekropPlainMethod method) {
        return "socket " + socketClass.getQName() + "#" + method.getName() + "()";
    }

    /** {@code null} means "sends nothing" — {@code @ToSender}/{@code @ToAddress} together is a build
     * ERROR {@link SocketDispatcherGenerator#generate} already rejects before this generator ever runs,
     * so "sender" winning defensively here (rather than re-throwing) is never actually reachable. */
    @Nullable
    private static String recipientWordOf(@NotNull KekropPlainMethod method) {
        boolean sender = hasAnnotationNamed(method.getAnnotationMap(), TO_SENDER_QNAME);
        boolean address = hasAnnotationNamed(method.getAnnotationMap(), TO_ADDRESS_QNAME);
        if (sender) {
            return "sender";
        }
        return address ? "address" : null;
    }

    private static boolean isVoidReturn(@NotNull KekropReturnType returnType) {
        KekropType type = returnType.getType();
        return type instanceof org.kekrop.model.ast.type.simple.KekropSimpleType simple
                && simple.is(SimpleTypeEnum.VOID);
    }

    @NotNull
    private static Map<String, Object> buildOutgoingMessage(
            @NotNull String eventLabel,
            @NotNull KekropPlainMethod method,
            @NotNull String recipientWord,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Map<String, Object> schemas) {
        Map<String, Object> message = new LinkedHashMap<>();
        StringBuilder summary =
                new StringBuilder("Sent to the ")
                        .append(recipientWord)
                        .append(" on ")
                        .append(eventLabel)
                        .append('.');
        String methodDoc = RouteTableBuilder.docTextOf(method.getAnnotationMap());
        if (methodDoc != null) {
            summary.append(' ').append(methodDoc);
        }
        message.put("summary", summary.toString());
        KekropType type = method.getReturnType().getType();
        message.put("payload", OpenApiFragmentGenerator.kekropTypeSchema(type, resolver, schemas));
        Object specimen = OpenApiFragmentGenerator.specimenForType(type, resolver, false);
        if (specimen != null) {
            message.put("examples", List.of(Map.of("payload", specimen)));
        }
        return message;
    }

    // === the runtime's own fixed error message ============================

    /**
     * The runtime's fixed {@code error} message: a payload with a required {@code type}, an optional
     * {@code reason} and an optional {@code errors} array ({@link #buildErrorsProperty}).
     *
     * @return the message definition, a new mutable map, never {@code null}
     */
    @NotNull
    private static Map<String, Object> buildErrorMessage() {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("name", "error");
        message.put(
                "summary",
                "The runtime's own fixed error shape: sent to the sender, connection never"
                        + " closed, whenever a handler throws, an unrecognized \"type\" label arrives, the"
                        + " incoming message is not parseable JSON, or an incoming message has a missing required"
                        + " member — \"type\" is always the literal \"error\","
                        + " never one of this socket's own declared labels. \"reason\" is OPTIONAL: it is"
                        + " populated from the thrown exception's own getMessage(), which is legitimately null"
                        + " for many exceptions, and KekropJson's NON_NULL inclusion then omits the key entirely"
                        + " rather than sending it as null — a client MUST NOT assume \"reason\" is always"
                        + " present. Only the missing-required-member case additionally carries \"errors\".");
        Map<String, Object> typeProperty = new LinkedHashMap<>();
        typeProperty.put("type", "string");
        typeProperty.put("const", "error");
        Map<String, Object> reasonProperty = new LinkedHashMap<>();
        reasonProperty.put("type", "string");
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("type", typeProperty);
        properties.put("reason", reasonProperty);
        properties.put("errors", buildErrorsProperty());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "object");
        payload.put("properties", properties);
        // "reason" is deliberately NOT required: SocketDispatcherGenerator's own
        // buildErrorBlockFromException fills it from e.getMessage(), legitimately null for many
        // ordinary
        // exceptions, and KekropJson's NON_NULL inclusion then omits the key entirely rather than
        // serializing it as null — documenting "reason" as required would make a spec-compliant
        // client
        // reject a message the runtime genuinely sends.
        payload.put("required", List.of("type"));
        message.put("payload", payload);
        return message;
    }

    /**
     * The optional {@code errors} array of a message missing required members (WEB-HANDLER-SOCKET-14): items
     * with a {@code code} and a {@code field}, both required, and nothing else (no {@code in}, no {@code allowed}).
     * The property is not listed in the error payload's {@code required}: every other error frame omits it.
     *
     * @return the schema of the {@code errors} property, a new mutable map, never {@code null}
     */
    @NotNull
    private static Map<String, Object> buildErrorsProperty() {
        Map<String, Object> codeProperty = new LinkedHashMap<>();
        codeProperty.put("type", "string");
        Map<String, Object> fieldProperty = new LinkedHashMap<>();
        fieldProperty.put("type", "string");
        Map<String, Object> itemProperties = new LinkedHashMap<>();
        itemProperties.put("code", codeProperty);
        itemProperties.put("field", fieldProperty);
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "object");
        item.put("properties", itemProperties);
        item.put("required", List.of("code", "field"));
        Map<String, Object> errors = new LinkedHashMap<>();
        errors.put("type", "array");
        errors.put("items", item);
        return errors;
    }

    // === operations, message refs, misc
    // =================================================================

    /**
     * Channel id: the socket class's qualified name, verbatim. Derived from the class alone (never from
     * declaration order), and a qualified name is unique per class, so two distinct {@code @Socket}
     * classes can never yield the same id. Why uniqueness matters: the id is the key of the fragment's
     * {@code channels} object and the target of every {@code #/channels/<id>} {@code $ref}, and the
     * merger in {@code kekrop-web-core} refuses a duplicate id across fragments.
     *
     * @param socketClassQName the qualified name of the {@code @Socket} class, never {@code null}
     * @return the channel id, equal to {@code socketClassQName}, never {@code null}
     */
    @NotNull
    static String channelId(@NotNull String socketClassQName) {
        return socketClassQName;
    }

    /**
     * Operation id: the qualified name, a {@code :} and the action ({@code receive} / {@code send}).
     * {@code :} cannot occur in a Java qualified name, so no class name can ever produce another class's
     * operation id, and the two ids of one socket never collide. The id keys the fragment's
     * {@code operations} object, and the merger in {@code kekrop-web-core} refuses a duplicate operation
     * id across fragments.
     *
     * @param socketClassQName the qualified name of the {@code @Socket} class, never {@code null}
     * @param action           the operation's {@code action}, {@code receive} or {@code send}; not
     *                         validated here, never {@code null}
     * @return {@code socketClassQName + ":" + action}, never {@code null}
     */
    @NotNull
    static String operationId(@NotNull String socketClassQName, @NotNull String action) {
        return socketClassQName + ":" + action;
    }

    @NotNull
    private static Map<String, Object> buildOperation(
            @NotNull String action,
            @NotNull String description,
            @NotNull String channelId,
            @NotNull List<String> messageIds,
            @NotNull String tagName,
            @Nullable String tagDoc) {
        Map<String, Object> operation = new LinkedHashMap<>();
        operation.put("action", action);
        if (tagDoc != null) {
            // 3.x has no root-level tags: the socket's tag (its simple class name) rides on each
            // operation
            // and the merger gathers the definitions into info.tags (WEB-CORE-DOCUMENT-4).
            Map<String, Object> tag = new LinkedHashMap<>();
            tag.put("name", tagName);
            tag.put("description", tagDoc);
            operation.put("tags", List.of(tag));
        }
        operation.put("channel", ref("#/channels/" + jsonPointerEscape(channelId)));
        operation.put("description", description);
        List<Map<String, Object>> refs = new ArrayList<>();
        for (String messageId : messageIds) {
            refs.add(
                    ref(
                            "#/channels/"
                                    + jsonPointerEscape(channelId)
                                    + "/messages/"
                                    + jsonPointerEscape(messageId)));
        }
        operation.put("messages", refs);
        return operation;
    }

    @NotNull
    private static Map<String, Object> componentMessageRef(@NotNull String messageId) {
        // The map key under "components.messages" is a plain JSON object member name and needs no
        // escaping — only the $ref VALUE is a JSON Pointer (RFC 6901 §3), where an unescaped "/" in
        // a
        // free-form @OnMessage label (e.g. "chat/send") would otherwise be read as a path separator
        // by a
        // spec-compliant resolver, breaking the reference silently.
        return ref("#/components/messages/" + jsonPointerEscape(messageId));
    }

    @NotNull
    private static Map<String, Object> ref(@NotNull String pointer) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("$ref", pointer);
        return ref;
    }

    /** RFC 6901 §3 reference-token escaping — {@code ~} MUST be encoded first, then {@code /}, so a
     * literal {@code ~1}/{@code ~0} already present in the input is never double-escaped. */
    @NotNull
    private static String jsonPointerEscape(@NotNull String referenceToken) {
        return referenceToken.replace("~", "~0").replace("/", "~1");
    }

    @NotNull
    private static String readSocketPath(@NotNull KekropPlainClass socketClass) {
        KekropAnnotation socket = findAnnotation(socketClass.getAnnotationMap(), SOCKET_QNAME);
        // Defensive only: this generator's own Handler (SocketDispatcherHandler) is triggered BY
        // @Socket, so the annotation is always present on the class it is dispatched against —
        // mirrors
        // SocketDispatcherGenerator#readSocketPath's identical defensive note.
        return socket == null ? "" : readStringParam(socket);
    }

    @NotNull
    private static String fragmentPath(@NotNull String socketClassQName) {
        return RESOURCE_PREFIX + socketClassQName.replace('.', '/') + ".json";
    }

    @NotNull
    private static String jsonQuote(@NotNull String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    // === annotation-map helpers (small generic utilities — deliberately NOT reused from
    // RouteTableBuilder
    // or OpenApiFragmentGenerator, whose own copies are private; duplicating a five-line lookup
    // carries
    // none of the drift risk a business rule like schema derivation or group composition would, the
    // same
    // convention SocketDispatcherGenerator's own copies already follow)
    // =================================

    private static boolean hasAnnotationNamed(
            @NotNull ReadOnlyKekropAnnotationMap map, @NotNull String qName) {
        return findAnnotation(map, qName) != null;
    }

    @Nullable
    private static KekropAnnotation findAnnotation(
            @NotNull ReadOnlyKekropAnnotationMap map, @NotNull String qName) {
        for (KekropComplexType type : map.keySet()) {
            if (type.getName().equals(qName)) {
                return map.get(type);
            }
        }
        return null;
    }

    @NotNull
    private static String readStringParam(@NotNull KekropAnnotation annotation) {
        KekropAnnotationParameter param = annotation.getValues().get("value");
        if (param == null) {
            return "";
        }
        Object value = param.getValue();
        return value instanceof String s ? s : "";
    }
}
