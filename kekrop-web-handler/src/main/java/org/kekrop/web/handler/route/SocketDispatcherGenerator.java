package org.kekrop.web.handler.route;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineLog;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.cast.CastExpressionBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.class_.ClassLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReferenceBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.if_.IfStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.try_.TryStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.statement.while_.WhileStatementBuilder;
import org.kekrop.model.ast.throwable.KekropThrowable;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.list.KekropTypeList;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Generates the socket dispatcher/registrar pair for one {@code @Socket} class (WEB-HANDLER-SOCKET-1):
 * the consumer's own class is never touched, its callback methods are {@code static} and it is never
 * instantiated. One handler, {@link SocketDispatcherHandler}, is invoked once per socket class because
 * {@code @Socket} is a single class-level trigger.
 *
 * <p>The dispatcher and the registrar implement the runtime interfaces directly, never through an
 * intermediate type, since the plugin's post-run scan reads only a class's own declared interfaces; the
 * aggregated services file is not written here (WEB-HANDLER-CLASSPATH-7).
 *
 * <p><b>Dispatch by the {@code type} discriminator</b> (WEB-HANDLER-SOCKET-3): the incoming message is
 * read once as a {@code java.util.Map}, its {@code "type"} entry is cast to {@code String} and compared
 * with every declared {@code @OnMessage} label via {@code java.util.Objects#equals}, never {@code
 * String#equals}. A {@code null} type matches no label; a non-string type's {@code ClassCastException}
 * is caught by the same wholesale {@code try}/{@code catch} as every other failure, so the sender sees
 * the ordinary error frame either way.
 *
 * <p><b>The runtime error contract is the opposite of the HTTP half's</b> (WEB-HANDLER-SOCKET-5,
 * WEB-HANDLER-SOCKET-6): every generated {@code onOpen}/{@code onMessage}/{@code onClose} body is wrapped
 * wholesale in one {@code try}/{@code catch (Exception)} that sends the error frame and returns normally,
 * since {@code KekropSocketHandler}'s methods declare no {@code throws} clause.
 *
 * <p><b>Ordering within one event is fixed: {@code @ToSender} first, then {@code @ToAddress}</b>
 * (WEB-HANDLER-SOCKET-7); a recipient-less method is emitted first, and {@link Recipient}'s declaration
 * order fixes the sequence.
 *
 * <p><b>Per-connection state</b> (the connect-time group and {@code @ClientIp} bindings that later
 * callbacks may declare) lives in {@code KekropSocketConnection}'s keyed attachment slot under {@code
 * FRAMEWORK_BINDINGS_KEY} ({@code WEB-CORE-SOCKET-7}), never in the never-instantiated socket class
 * (WEB-HANDLER-SOCKET-8). The key is referenced by NAME only (WEB-HANDLER-CLASSPATH-2), see {@link
 * #frameworkBindingsKey()}. Never the {@code FRAMEWORK_INTERCEPTOR_KEY}
 * sibling key: {@code SocketDispatchHandler} is the one writer of that slot, attaching a generated
 * {@code
 * onConnect}'s own produced values BEFORE {@code onOpen} ever runs — this generator only ever READS it
 * back, in {@code onOpen}/{@code onMessage}/{@code onClose} alike (see {@link
 * #frameworkInterceptorKey()}).
 *
 * <p><b>A callback's own connection</b> is the dispatcher method's parameter passed straight
 * through, never stored and never read from the message (WEB-HANDLER-SOCKET-15). <b>The
 * keep-alive</b> members of {@code @Socket} become an override of {@code keepAlive()}, emitted only
 * when the interval is above {@code 0} (WEB-HANDLER-SOCKET-20, WEB-HANDLER-SOCKET-21).
 */
final class SocketDispatcherGenerator {

    // === qualified names — referenced by NAME only, never a real Java import of the
    // annotation/runtime
    // types (this module depends on kekrop-web, never kekrop-web-core, WEB-HANDLER-CLASSPATH-2) =

    private static final String SOCKET_QNAME = "org.kekrop.web.Socket";
    private static final String ON_OPEN_QNAME = "org.kekrop.web.OnOpen";
    private static final String ON_MESSAGE_QNAME = "org.kekrop.web.OnMessage";
    private static final String ON_CLOSE_QNAME = "org.kekrop.web.OnClose";
    private static final String TO_SENDER_QNAME = "org.kekrop.web.ToSender";
    private static final String TO_ADDRESS_QNAME = "org.kekrop.web.ToAddress";
    private static final String CLIENT_IP_QNAME = "org.kekrop.web.ClientIp";

    private static final String KEKROP_SOCKET_HANDLER_QNAME =
            "org.kekrop.web.core.server.KekropSocketHandler";
    private static final String KEKROP_SOCKET_ROUTE_REGISTRAR_QNAME =
            "org.kekrop.web.core.server.KekropSocketRouteRegistrar";
    private static final String KEKROP_SOCKET_CONNECTION_QNAME =
            "org.kekrop.web.core.server.KekropSocketConnection";
    private static final String KEKROP_WEB_REQUEST_QNAME =
            "org.kekrop.web.core.server.KekropWebRequest";
    private static final String KEKROP_WEB_QNAME = "org.kekrop.web.core.server.KekropWeb";
    private static final String KEKROP_SOCKET_KEEP_ALIVE_QNAME =
            "org.kekrop.web.core.server.KekropSocketKeepAlive";
    private static final String KEKROP_SOCKET_ADDRESS_QNAME =
            "org.kekrop.web.core.server.KekropSocketAddress";
    private static final String SOCKET_ADDRESS_TABLE_BUILDER_QNAME =
            "org.kekrop.web.core.route.SocketAddressTable$Builder";
    private static final String KEKROP_JSON_QNAME = "org.kekrop.web.core.json.KekropJson";

    /** the connect-time outcome {@code KekropSocketHandler#onConnect} answers with, and its
     * two sealed cases — referenced by NAME only, exactly like every other {@code kekrop-web-core} type
     * this generator touches (WEB-HANDLER-CLASSPATH-2). */
    private static final String SOCKET_CONNECT_OUTCOME_QNAME =
            "org.kekrop.web.core.server.SocketConnectOutcome";

    private static final String SOCKET_CONNECT_OUTCOME_ACCEPTED_QNAME =
            SOCKET_CONNECT_OUTCOME_QNAME + "$Accepted";
    private static final String SOCKET_CONNECT_OUTCOME_REFUSED_QNAME =
            SOCKET_CONNECT_OUTCOME_QNAME + "$Refused";
    private static final String PROBLEM_DETAILS_QNAME =
            "org.kekrop.web.core.problem.ProblemDetails";

    /** The SAME automatic-400 exception {@code
     * DispatcherGenerator} already catches unconditionally whenever an interceptor binds a group
     * parameter (WEB-HANDLER-INTERCEPTORS-1) — the generated group implementation's own missing-mandatory-value check
     * throws this, unchecked, so a connect-time interceptor's own {@code before(...)} never declares it. */
    private static final String KEKROP_BAD_REQUEST_EXCEPTION_QNAME =
            "org.kekrop.web.KekropBadRequestException";

    /** : thrown by the SAME generated group-binding code {@link
     * #KEKROP_BAD_REQUEST_EXCEPTION_QNAME}'s own javadoc already describes — a value-parse failure
     * (never a missing-mandatory-value one, which stays {@code KekropBadRequestException} itself) — and
     * carries its own {@code @ErrorCode("MALFORMED_REQUEST")}, distinct from {@code
     * KekropBadRequestException}'s generic {@code @ErrorCode("BAD_REQUEST")}; needs its own dedicated
     * catch for the identical reason {@code DispatcherGenerator#buildHandlerClass} gives one to the HTTP
     * half's own automatic-400 catch. */
    private static final String KEKROP_VALUE_PARSE_EXCEPTION_QNAME =
            "org.kekrop.web.core.parse.KekropValueParseException";

    /** (WEB-HANDLER-VALIDATION-1 and WEB-HANDLER-CONNECT-9): the SAME bound-value
     * validation mechanism {@code DispatcherGenerator} calls on the HTTP half — referenced by NAME only
     * (WEB-HANDLER-CLASSPATH-2), never a second derivation of the rule. */
    private static final String PAGE_QUERY_VALIDATOR_QNAME =
            "org.kekrop.web.core.problem.PageQueryValidator";

    private static final String PARAMETER_PROBLEM_QNAME =
            "org.kekrop.web.core.problem.ParameterProblem";
    private static final String VALIDATABLE_GROUP_QNAME =
            "org.kekrop.web.core.parse.ValidatableGroup";
    private static final String PAGE_QUERY_QNAME = "org.kekrop.web.PageQuery";
    private static final String KEKROP_WEB_CONFIG_QNAME =
            "org.kekrop.web.core.config.KekropWebConfig";

    private static final String MAP_QNAME = "java.util.Map";
    private static final String ARRAY_LIST_QNAME = "java.util.ArrayList";
    private static final String HASH_MAP_QNAME = "java.util.HashMap";
    private static final String LIST_QNAME = "java.util.List";
    private static final String OBJECTS_QNAME = "java.util.Objects";
    private static final String STRING_QNAME = "java.lang.String";
    private static final String OBJECT_QNAME = "java.lang.Object";
    private static final String CLASS_QNAME = "java.lang.Class";
    private static final String EXCEPTION_QNAME = "java.lang.Exception";
    private static final String THROWABLE_QNAME = "java.lang.Throwable";

    /** {@code Interceptor}'s own structurally-discovered method name (the identical rule
     * {@code RouteTableBuilder#findBeforeMethod} already applies for the HTTP half — never re-derived,
     * only the constant name is duplicated, since {@code RouteTableBuilder}'s own copy is private). */
    private static final String BEFORE_METHOD_NAME = "before";

    /** The attachment map key {@code @ClientIp}'s bound value is stored under (the
     * escalation) — never a real group interface's own qualified name, so it cannot collide with one. */
    private static final String CLIENT_IP_ATTACHMENT_KEY = "$clientIp";

    /** {@code KekropSocketConnection.FRAMEWORK_BINDINGS_KEY}'s own field name ({@code WEB-CORE-SOCKET-7})
     * — the reserved attachment key, migrated onto
     * from the legacy single-argument {@code attach(Object)}/{@code attachment()} pair.
     * Never {@code FRAMEWORK_INTERCEPTOR_KEY}, the sibling key reserved for the interceptor writer — see
     * {@link #frameworkBindingsKey()}/{@link #frameworkInterceptorKey()}. */
    private static final String FRAMEWORK_BINDINGS_KEY_FIELD_NAME = "FRAMEWORK_BINDINGS_KEY";

    /** {@code KekropSocketConnection.FRAMEWORK_INTERCEPTOR_KEY}'s own field name — the
     * slot {@code SocketDispatchHandler} attaches {@code onConnect}'s own produced values under, BEFORE
     * {@code onOpen} ever runs (this generator is the first, and only, reader of this slot). */
    private static final String FRAMEWORK_INTERCEPTOR_KEY_FIELD_NAME = "FRAMEWORK_INTERCEPTOR_KEY";

    private static final KekropComplexType KEKROP_SOCKET_HANDLER_TYPE =
            complexType(KEKROP_SOCKET_HANDLER_QNAME);
    private static final KekropComplexType KEKROP_SOCKET_ROUTE_REGISTRAR_TYPE =
            complexType(KEKROP_SOCKET_ROUTE_REGISTRAR_QNAME);
    private static final KekropComplexType KEKROP_SOCKET_CONNECTION_TYPE =
            complexType(KEKROP_SOCKET_CONNECTION_QNAME);
    private static final KekropComplexType KEKROP_WEB_REQUEST_TYPE =
            complexType(KEKROP_WEB_REQUEST_QNAME);
    private static final KekropComplexType KEKROP_WEB_TYPE = complexType(KEKROP_WEB_QNAME);
    private static final KekropComplexType KEKROP_SOCKET_KEEP_ALIVE_TYPE =
            complexType(KEKROP_SOCKET_KEEP_ALIVE_QNAME);
    private static final KekropComplexType KEKROP_SOCKET_ADDRESS_TYPE =
            complexType(KEKROP_SOCKET_ADDRESS_QNAME);
    private static final KekropComplexType SOCKET_ADDRESS_TABLE_BUILDER_TYPE =
            complexType(SOCKET_ADDRESS_TABLE_BUILDER_QNAME);
    private static final KekropComplexType KEKROP_JSON_TYPE = complexType(KEKROP_JSON_QNAME);
    private static final KekropComplexType SOCKET_CONNECT_OUTCOME_TYPE =
            complexType(SOCKET_CONNECT_OUTCOME_QNAME);
    private static final KekropComplexType SOCKET_CONNECT_OUTCOME_ACCEPTED_TYPE =
            complexType(SOCKET_CONNECT_OUTCOME_ACCEPTED_QNAME);
    private static final KekropComplexType SOCKET_CONNECT_OUTCOME_REFUSED_TYPE =
            complexType(SOCKET_CONNECT_OUTCOME_REFUSED_QNAME);
    private static final KekropComplexType PROBLEM_DETAILS_TYPE =
            complexType(PROBLEM_DETAILS_QNAME);
    private static final KekropComplexType ITERATOR_TYPE = complexType("java.util.Iterator");
    private static final KekropComplexType KEKROP_VIOLATION_TYPE =
            complexType("org.kekrop.web.KekropViolation");
    private static final KekropComplexType KEKROP_BAD_REQUEST_EXCEPTION_TYPE =
            complexType(KEKROP_BAD_REQUEST_EXCEPTION_QNAME);
    private static final KekropComplexType KEKROP_VALUE_PARSE_EXCEPTION_TYPE =
            complexType(KEKROP_VALUE_PARSE_EXCEPTION_QNAME);

    private static final KekropComplexType PAGE_QUERY_VALIDATOR_TYPE =
            complexType(PAGE_QUERY_VALIDATOR_QNAME);
    private static final KekropComplexType PARAMETER_PROBLEM_TYPE =
            complexType(PARAMETER_PROBLEM_QNAME);
    private static final KekropComplexType VALIDATABLE_GROUP_TYPE =
            complexType(VALIDATABLE_GROUP_QNAME);
    private static final KekropComplexType PAGE_QUERY_TYPE = complexType(PAGE_QUERY_QNAME);
    private static final KekropComplexType KEKROP_WEB_CONFIG_TYPE =
            complexType(KEKROP_WEB_CONFIG_QNAME);

    private static final KekropComplexType MAP_TYPE = complexType(MAP_QNAME);
    private static final KekropComplexType ARRAY_LIST_TYPE = complexType(ARRAY_LIST_QNAME);
    private static final KekropComplexType HASH_MAP_TYPE = complexType(HASH_MAP_QNAME);
    private static final KekropComplexType LIST_TYPE = complexType(LIST_QNAME);
    private static final KekropComplexType OBJECTS_TYPE = complexType(OBJECTS_QNAME);
    private static final KekropComplexType STRING_TYPE = complexType(STRING_QNAME);
    private static final KekropComplexType OBJECT_TYPE = complexType(OBJECT_QNAME);
    private static final KekropComplexType CLASS_TYPE = complexType(CLASS_QNAME);
    private static final KekropComplexType EXCEPTION_TYPE = complexType(EXCEPTION_QNAME);
    private static final KekropComplexType THROWABLE_TYPE = complexType(THROWABLE_QNAME);

    private static final KekropType VOID_TYPE =
            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build();
    private static final KekropType BOOLEAN_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.BOOLEAN).build();
    private static final KekropType INT_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();

    private static final KekropReturnType VOID_RETURN = returnTypeOf(VOID_TYPE);
    private static final KekropReturnType OBJECT_RETURN = returnTypeOf(OBJECT_TYPE);
    private static final KekropReturnType MAP_RETURN = returnTypeOf(MAP_TYPE);
    private static final KekropReturnType LIST_RETURN = returnTypeOf(LIST_TYPE);
    private static final KekropReturnType STRING_RETURN = returnTypeOf(STRING_TYPE);
    private static final KekropReturnType BOOLEAN_RETURN = returnTypeOf(BOOLEAN_PRIMITIVE_TYPE);
    private static final KekropReturnType INT_RETURN = returnTypeOf(INT_PRIMITIVE_TYPE);
    private static final KekropReturnType KEKROP_WEB_CONFIG_RETURN =
            returnTypeOf(KEKROP_WEB_CONFIG_TYPE);

    private SocketDispatcherGenerator() {}

    /**
     * Generates the dispatcher/registrar pair for the {@code @Socket} class currently being handled.
     *
     * @param ctx the mediator for the class currently being handled, never {@code null}
     *
     * @return the qualified names of every group this socket binds, through a callback or through the
     *         {@code before(...)} of a connect-time interceptor, never {@code null}
     *
     * @throws RouteTableException if the class breaks a build rule of a socket, such as a
     *                             non-static callback or a parameter that cannot be bound
     */
    @NotNull
    static Set<String> generate(@NotNull Context ctx) {
        KekropClass<?> current = ctx.currentClass();
        if (!(current instanceof KekropPlainClass socketClass)) {
            return Set.of();
        }
        Function<String, KekropClass<?>> resolver =
                qName -> OpenApiFragmentGenerator.resolveOrNull(ctx, qName);

        checkStaticFields(socketClass);
        String socketPath = readSocketPath(socketClass);
        KeepAlive keepAlive = readKeepAlive(socketClass);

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
                // scope.
                continue;
            }
            checkCallbackIsStatic(socketClass, method);
            if (isOpen) {
                onOpenMethods.add(method);
            }
            if (isClose) {
                onCloseMethods.add(method);
            }
            if (onMessage != null) {
                String label = readStringParam(onMessage);
                onMessageMethodsByLabel
                        .computeIfAbsent(label, ignored -> new ArrayList<>())
                        .add(method);
            }
        }

        Map<Recipient, KekropPlainMethod> onOpenByRecipient =
                checkUniqueRecipient(socketClass, "OnOpen", onOpenMethods);
        Map<Recipient, KekropPlainMethod> onCloseByRecipient =
                checkUniqueRecipient(socketClass, "OnClose", onCloseMethods);
        Map<String, Map<Recipient, KekropPlainMethod>> onMessageByLabelAndRecipient =
                new LinkedHashMap<>();
        for (Map.Entry<String, List<KekropPlainMethod>> entry :
                onMessageMethodsByLabel.entrySet()) {
            onMessageByLabelAndRecipient.put(
                    entry.getKey(),
                    checkUniqueRecipient(
                            socketClass,
                            "OnMessage(\"" + entry.getKey() + "\")",
                            entry.getValue()));
        }

        Map<KekropPlainMethod, List<ParamBinding>> bindingsByMethod = new LinkedHashMap<>();
        for (KekropPlainMethod method : onOpenMethods) {
            bindingsByMethod.put(method, classifyParameters(socketClass, method, false, resolver));
        }
        for (KekropPlainMethod method : onCloseMethods) {
            bindingsByMethod.put(method, classifyParameters(socketClass, method, false, resolver));
        }
        for (List<KekropPlainMethod> methods : onMessageMethodsByLabel.values()) {
            for (KekropPlainMethod method : methods) {
                bindingsByMethod.put(
                        method, classifyParameters(socketClass, method, true, resolver));
            }
        }

        // resolve the connect-time interceptor set — merged across EVERY callback's own
        // class-, method- and parameter-level marker occurrences (never a per-callback subset),
        // then
        // ordered ONCE by @Intercepts#after() over that full merged set. RouteTableBuilder's own
        // resolveInterceptors/findInterceptorMarkerAnnotation/orderInterceptors are reused directly
        // (never re-derived) — see resolveConnectInterceptors's own javadoc for why a per-callback
        // call
        // to resolveInterceptors alone cannot answer the ordering question by itself.
        List<RouteTableBuilder.InterceptorApplication> connectInterceptors =
                resolveConnectInterceptors(
                        socketClass,
                        onOpenMethods,
                        onMessageMethodsByLabel,
                        onCloseMethods,
                        bindingsByMethod,
                        resolver);
        Map<String, List<BeforeParamBinding>> beforeBindingsByMarker = new LinkedHashMap<>();
        for (RouteTableBuilder.InterceptorApplication app : connectInterceptors) {
            beforeBindingsByMarker.put(
                    app.markerQName(), classifyBeforeMethodParameters(socketClass, app, resolver));
        }

        Set<String> distinctGroupQNames = new LinkedHashSet<>();
        boolean needsClientIp = false;
        for (List<ParamBinding> bindings : bindingsByMethod.values()) {
            for (ParamBinding binding : bindings) {
                if (binding.kind() == ParamKind.GROUP) {
                    distinctGroupQNames.add(binding.groupQName());
                } else if (binding.kind() == ParamKind.CLIENT_IP) {
                    needsClientIp = true;
                }
            }
        }
        // the socket's OWN connect-time groups (its callbacks' parameters), captured BEFORE the
        // interceptors' own are merged in below — they are the last validation stage
        // (WEB-HANDLER-CONNECT-9), after
        // every interceptor's own, so the two sets must stay distinguishable.
        Set<String> ownGroupQNames = new LinkedHashSet<>(distinctGroupQNames);
        // A group/@ClientIp needed ONLY by a connect-time interceptor's own before(...) still needs
        // path-template validation below and a description entry for buildOnConnectMethod to
        // construct
        // it from — merged into the SAME distinctGroupQNames set, never a second,
        // separately-validated one.
        for (List<BeforeParamBinding> beforeBindings : beforeBindingsByMarker.values()) {
            for (BeforeParamBinding beforeBinding : beforeBindings) {
                if (beforeBinding.groupQName() != null) {
                    distinctGroupQNames.add(beforeBinding.groupQName());
                }
            }
        }
        Map<String, GroupInfo> groupInfoByQName = new LinkedHashMap<>();
        String consumerPackage = packageOf(socketClass.getQName());
        for (String qName : distinctGroupQNames) {
            groupInfoByQName.put(qName, describeGroup(ctx, consumerPackage, qName, resolver));
        }

        checkPathTemplateMatch(socketClass, socketPath, groupInfoByQName);

        boolean onOpenNeedsInterceptor =
                anyBindingNeedsInterceptor(bindingsByMethod, List.of(onOpenMethods));
        boolean onMessageNeedsAttachment =
                anyBindingNeedsAttachment(bindingsByMethod, onMessageMethodsByLabel.values());
        boolean onMessageNeedsInterceptor =
                anyBindingNeedsInterceptor(bindingsByMethod, onMessageMethodsByLabel.values());
        boolean onCloseNeedsAttachment =
                anyBindingNeedsAttachment(bindingsByMethod, List.of(onCloseMethods));
        boolean onCloseNeedsInterceptor =
                anyBindingNeedsInterceptor(bindingsByMethod, List.of(onCloseMethods));

        String dispatcherQName = socketClass.getQName() + "$KekropSocketDispatcher";
        KekropPlainClassBuilder dispatcherBuilder = ctx.createClass(dispatcherQName);
        buildDispatcherClass(
                dispatcherBuilder,
                socketClass,
                keepAlive,
                onOpenByRecipient,
                onCloseByRecipient,
                onMessageByLabelAndRecipient,
                bindingsByMethod,
                groupInfoByQName,
                needsClientIp,
                connectInterceptors,
                beforeBindingsByMarker,
                ownGroupQNames,
                resolver,
                ctx.log(),
                onOpenNeedsInterceptor,
                onMessageNeedsInterceptor,
                onCloseNeedsInterceptor,
                onMessageNeedsAttachment,
                onCloseNeedsAttachment);

        String registrarQName = socketClass.getQName() + "$KekropSocketRegistrar";
        KekropPlainClassBuilder registrarBuilder = ctx.createClass(registrarQName);
        buildRegistrarClass(registrarBuilder, socketPath, dispatcherQName);
        return distinctGroupQNames;
    }

    // === recipient / event-uniqueness ("one method per (event x recipient)") =

    /** The recipient a socket callback method's own return value is sent to — {@link #NONE} sends
     * nothing whatever the method returns (declaration order fixes the emission order, the
     * escalation: a recipient-less method first, since it sends nothing and so has no ordering
     * consequence of its own; {@link #SENDER} before {@link #ADDRESS} is the
     * rule itself). */
    private enum Recipient {
        NONE,
        SENDER,
        ADDRESS
    }

    @NotNull
    private static Recipient recipientOf(
            @NotNull KekropPlainClass socketClass, @NotNull KekropPlainMethod method) {
        boolean sender = hasAnnotationNamed(method.getAnnotationMap(), TO_SENDER_QNAME);
        boolean address = hasAnnotationNamed(method.getAnnotationMap(), TO_ADDRESS_QNAME);
        if (sender && address) {
            throw new RouteTableException(
                    "socket "
                            + socketClass.getQName()
                            + "#"
                            + method.getName()
                            + "(): carries both @ToSender and @ToAddress — a callback sends to at most one recipient"
                            + " (use two separate methods when both are needed)");
        }
        return sender ? Recipient.SENDER : address ? Recipient.ADDRESS : Recipient.NONE;
    }

    /**
     * Build ERROR: "two methods with the same (event x recipient)" — e.g. two {@code @OnOpen @ToSender}
     * methods, or (the {@code @OnMessage} restatement of the identical rule) a duplicate label for the
     * same recipient, since two {@code @OnMessage} methods sharing a label are exactly two methods
     * declaring the same event (an {@code @OnMessage} event's own identity is its label, not merely
     * "OnMessage") for that recipient.
     *
     * @return the (at most one per {@link Recipient}) method map this event owns, reused directly for
     * codegen rather than re-derived
     */
    @NotNull
    private static Map<Recipient, KekropPlainMethod> checkUniqueRecipient(
            @NotNull KekropPlainClass socketClass,
            @NotNull String eventLabel,
            @NotNull List<KekropPlainMethod> methods) {
        Map<Recipient, KekropPlainMethod> byRecipient = new EnumMap<>(Recipient.class);
        for (KekropPlainMethod method : methods) {
            Recipient recipient = recipientOf(socketClass, method);
            KekropPlainMethod existing = byRecipient.put(recipient, method);
            if (existing != null) {
                throw new RouteTableException(
                        "socket "
                                + socketClass.getQName()
                                + ": two methods declare the same ("
                                + eventLabel
                                + ", "
                                + recipient
                                + ") pair — '"
                                + existing.getName()
                                + "()' and '"
                                + method.getName()
                                + "()' — at most one method per event and recipient");
            }
        }
        return byRecipient;
    }

    // === parameter classification — a callback's parameters are exactly: its own connection,
    // @ClientIp, a resolvable @PathGroup/@QueryGroup/@HeaderGroup/@CookieGroup interface,
    // (OnMessage only) the one message DTO, or a value an interceptor produced, bound by its marker
    // annotation (RouteTableBuilder#findInterceptorMarkerAnnotation is reused, not copied)
    // ==============

    private enum ParamKind {
        CONNECTION,
        CLIENT_IP,
        GROUP,
        MESSAGE_DTO,
        INTERCEPTOR
    }

    private record ParamBinding(
            @NotNull KekropMethodParameter parameter,
            @NotNull ParamKind kind,
            @Nullable ParameterSource groupSource,
            @Nullable String groupQName,
            @Nullable String interceptorMarkerQName) {}

    /**
     * Build ERROR: "a message method whose parameters cannot be bound" — every parameter must resolve
     * to exactly one of @ClientIp, an interceptor marker, the callback's own connection
     * (WEB-SOCKET-15), a group interface, or (on @OnMessage only, at most once) the message DTO;
     * anything else is unbindable.
     *
     * <p><b>Interceptor marker detection is checked BEFORE group resolution</b> — the
     * identical placement {@code RouteTableBuilder#buildParameters} already uses for the HTTP half: a
     * marker-annotated parameter carries no annotation a group interface would ever need to declare
     * itself with, so checking group-ness first would never misfire either way, but matching the
     * established order keeps the two halves reading the same.
     */
    @NotNull
    private static List<ParamBinding> classifyParameters(
            @NotNull KekropPlainClass socketClass,
            @NotNull KekropPlainMethod method,
            boolean isOnMessage,
            @NotNull Function<String, KekropClass<?>> resolver) {
        List<ParamBinding> result = new ArrayList<>();
        boolean sawMessageDto = false;
        for (KekropMethodParameter parameter : method.getParameterList()) {
            ReadOnlyKekropAnnotationMap annotations = parameter.getAnnotationMap();
            if (hasAnnotationNamed(annotations, CLIENT_IP_QNAME)) {
                String typeName = parameter.getType().getName();
                if (!STRING_QNAME.equals(typeName)) {
                    throw new RouteTableException(
                            "socket "
                                    + socketClass.getQName()
                                    + "#"
                                    + method.getName()
                                    + "(): @ClientIp parameter '"
                                    + parameter.getName()
                                    + "' has type '"
                                    + typeName
                                    + "', but @ClientIp only binds a java.lang.String");
                }
                result.add(new ParamBinding(parameter, ParamKind.CLIENT_IP, null, null, null));
                continue;
            }
            KekropAnnotation marker =
                    RouteTableBuilder.findInterceptorMarkerAnnotation(annotations, resolver);
            if (marker != null) {
                result.add(
                        new ParamBinding(
                                parameter,
                                ParamKind.INTERCEPTOR,
                                null,
                                null,
                                marker.getType().getName()));
                continue;
            }
            // Ahead of the message DTO fallback below, so the connection is never read from the
            // message (WEB-HANDLER-SOCKET-15).
            if (isConnection(parameter)) {
                result.add(new ParamBinding(parameter, ParamKind.CONNECTION, null, null, null));
                continue;
            }
            String typeQName = parameter.getType().getName();
            KekropClass<?> resolved = resolver.apply(typeQName);
            if (resolved instanceof KekropInterface iface
                    && RouteTableBuilder.groupSource(iface) != null) {
                result.add(
                        new ParamBinding(
                                parameter,
                                ParamKind.GROUP,
                                RouteTableBuilder.groupSource(iface),
                                iface.getQName(),
                                null));
                continue;
            }
            if (isOnMessage && !sawMessageDto) {
                sawMessageDto = true;
                result.add(new ParamBinding(parameter, ParamKind.MESSAGE_DTO, null, null, null));
                continue;
            }
            throw new RouteTableException(
                    "socket "
                            + socketClass.getQName()
                            + "#"
                            + method.getName()
                            + "(): parameter '"
                            + parameter.getName()
                            + "' (type '"
                            + typeQName
                            + "') cannot be bound — it"
                            + " carries no @ClientIp, its own annotations resolve to no interceptor marker, its type is"
                            + " neither KekropSocketConnection nor a resolvable @PathGroup/@QueryGroup/@HeaderGroup/"
                            + "@CookieGroup interface, and "
                            + (isOnMessage
                                    ? "this @OnMessage method already has its one message-DTO parameter"
                                    : "@OnOpen/@OnClose bind no message body"));
        }
        return result;
    }

    /** Whether {@code parameter} takes the callback's own connection (WEB-SOCKET-15). */
    static boolean isConnection(@NotNull KekropMethodParameter parameter) {
        return KEKROP_SOCKET_CONNECTION_QNAME.equals(parameter.getType().getName());
    }

    private static boolean anyBindingNeedsAttachment(
            @NotNull Map<KekropPlainMethod, List<ParamBinding>> bindingsByMethod,
            @NotNull Iterable<? extends Iterable<KekropPlainMethod>> methodGroups) {
        for (Iterable<KekropPlainMethod> methods : methodGroups) {
            for (KekropPlainMethod method : methods) {
                for (ParamBinding binding : bindingsByMethod.get(method)) {
                    if (binding.kind() == ParamKind.GROUP
                            || binding.kind() == ParamKind.CLIENT_IP) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** whether any of {@code methodGroups}' own bindings reads an interceptor-produced value
     * — a SEPARATE attachment slot ({@code FRAMEWORK_INTERCEPTOR_KEY}) from the one {@link
     * #anyBindingNeedsAttachment} guards ({@code FRAMEWORK_BINDINGS_KEY}), so the two are tracked
     * independently: a callback binding ONLY an interceptor value needs no bindings-map local at all,
     * and vice versa. */
    private static boolean anyBindingNeedsInterceptor(
            @NotNull Map<KekropPlainMethod, List<ParamBinding>> bindingsByMethod,
            @NotNull Iterable<? extends Iterable<KekropPlainMethod>> methodGroups) {
        for (Iterable<KekropPlainMethod> methods : methodGroups) {
            for (KekropPlainMethod method : methods) {
                for (ParamBinding binding : bindingsByMethod.get(method)) {
                    if (binding.kind() == ParamKind.INTERCEPTOR) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // === socket-class-level checks (the escalation — the D2/D3 "static, never instantiated"
    // discipline already imposes on an HTTP controller, restated for the socket half)
    // ==============

    private static void checkCallbackIsStatic(
            @NotNull KekropPlainClass socketClass, @NotNull KekropPlainMethod method) {
        if (!method.isStatic()) {
            throw new RouteTableException(
                    "socket "
                            + socketClass.getQName()
                            + "#"
                            + method.getName()
                            + "(): a socket callback method must be static — the socket class is never instantiated");
        }
    }

    private static void checkStaticFields(@NotNull KekropPlainClass socketClass) {
        for (KekropClassField field : socketClass.getFieldMap().values()) {
            if (field.isStatic() && !field.getModifierList().contains(KekropModifier.FINAL)) {
                throw new RouteTableException(
                        "socket "
                                + socketClass.getQName()
                                + " declares a mutable"
                                + " (non-final) static field '"
                                + field.getName()
                                + "' — a static field is shared across"
                                + " every connection and every thread, which is strictly worse than the instance state it"
                                + " replaces; make it 'static final' or drop it");
            }
        }
    }

    // === the keep-alive members of @Socket
    // ===================================================================

    /** The values a socket's generated {@code keepAlive()} answers with. */
    private record KeepAlive(int intervalSeconds, int pongTimeoutSeconds, int closeCode) {}

    /**
     * Reads and checks the three keep-alive members of {@code @Socket}. The members are checked even
     * when the interval is not written, so that a value that would set nothing is refused. The
     * defaults repeat those of the annotation: only written members are in the class file.
     *
     * @return the keep-alive, or {@code null} when the interval is 0, written or not
     *
     * @throws RouteTableException if a member has a value that is not allowed, or if a time or a
     *                             close code is written without an interval above 0
     */
    @Nullable
    private static KeepAlive readKeepAlive(@NotNull KekropPlainClass socketClass) {
        KekropAnnotation socket = findAnnotation(socketClass.getAnnotationMap(), SOCKET_QNAME);
        if (socket == null) {
            return null;
        }
        Integer interval = readIntParam(socket, "pingIntervalSeconds");
        Integer pongTimeout = readIntParam(socket, "pongTimeoutSeconds");
        Integer closeCode = readIntParam(socket, "pongTimeoutCloseCode");
        int intervalSeconds = interval == null ? 0 : interval;
        if (intervalSeconds < 0) {
            throw invalidMember(socketClass, "pingIntervalSeconds", intervalSeconds, "0 or above");
        }
        // Written values are checked first: a bad one names its allowed values also without an
        // interval.
        int pongTimeoutSeconds = pongTimeout == null ? 10 : pongTimeout;
        if (pongTimeoutSeconds < 1) {
            throw invalidMember(
                    socketClass, "pongTimeoutSeconds", pongTimeoutSeconds, "1 or above");
        }
        int code = closeCode == null ? 4408 : closeCode;
        // The rule of a server close at run time. Repeated here: that check is package-private, and
        // this module never depends on kekrop-web-core (WEB-HANDLER-CLASSPATH-2).
        if (code != 1000 && (code < 3000 || code > 4999)) {
            throw invalidMember(socketClass, "pongTimeoutCloseCode", code, "1000 or 3000 to 4999");
        }
        if (intervalSeconds == 0) {
            if (pongTimeout != null) {
                throw memberWithoutInterval(socketClass, "pongTimeoutSeconds");
            }
            if (closeCode != null) {
                throw memberWithoutInterval(socketClass, "pongTimeoutCloseCode");
            }
            return null;
        }
        return new KeepAlive(intervalSeconds, pongTimeoutSeconds, code);
    }

    @Nullable
    private static Integer readIntParam(
            @NotNull KekropAnnotation annotation, @NotNull String name) {
        KekropAnnotationParameter param = annotation.getValues().get(name);
        return param != null && param.getValue() instanceof Integer value ? value : null;
    }

    @NotNull
    private static RouteTableException invalidMember(
            @NotNull KekropPlainClass socketClass,
            @NotNull String member,
            int value,
            @NotNull String allowed) {
        return new RouteTableException(
                "socket "
                        + socketClass.getQName()
                        + ": @Socket("
                        + member
                        + " = "
                        + value
                        + ") is not allowed — "
                        + member
                        + " must be "
                        + allowed);
    }

    @NotNull
    private static RouteTableException memberWithoutInterval(
            @NotNull KekropPlainClass socketClass, @NotNull String member) {
        return new RouteTableException(
                "socket "
                        + socketClass.getQName()
                        + ": @Socket writes "
                        + member
                        + " without a keep-alive, so it would do nothing — set pingIntervalSeconds"
                        + " above 0 or remove "
                        + member);
    }

    @NotNull
    private static KekropPlainMethod buildKeepAliveMethod(
            @NotNull KekropPlainClass snapshot, @NotNull KeepAlive keepAlive) {
        KekropExpression newKeepAlive =
                new NewExpressionBuilder()
                        .withType(KEKROP_SOCKET_KEEP_ALIVE_TYPE)
                        .withArgument(intLiteral(keepAlive.intervalSeconds()))
                        .withArgument(intLiteral(keepAlive.pongTimeoutSeconds()))
                        .withArgument(intLiteral(keepAlive.closeCode()))
                        .build();
        return new KekropPlainMethodBuilder("keepAlive")
                .withReturnType(KEKROP_SOCKET_KEEP_ALIVE_TYPE)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withOwnClass(snapshot)
                .withStatement(new ReturnStatementBuilder().withExpression(newKeepAlive).build())
                .build();
    }

    @NotNull
    private static String readSocketPath(@NotNull KekropPlainClass socketClass) {
        KekropAnnotation socket = findAnnotation(socketClass.getAnnotationMap(), SOCKET_QNAME);
        // Defensive only: this generator is triggered BY @Socket (SocketDispatcherHandler#handles),
        // so
        // the annotation is always present on the class it is dispatched against.
        return socket == null ? "" : readStringParam(socket);
    }

    // === path-template <-> @PathGroup consistency, across the WHOLE class (the escalation —
    // the socket path is a CLASS-level trigger, so this check spans every callback method, unlike
    // RouteTableBuilder#checkPathTemplateMatch's per-route scope)
    // ==========================================

    /**
     * Build ERROR: "a @Socket path template with no matching path-group method, and the reverse" —
     * every {@code {template}} segment in the socket's own path must be bound by SOME @PathGroup member
     * declared on SOME callback method of this class, and every such member must name a template
     * segment that actually exists.
     */
    private static void checkPathTemplateMatch(
            @NotNull KekropPlainClass socketClass,
            @NotNull String socketPath,
            @NotNull Map<String, GroupInfo> groupInfoByQName) {
        // RouteTableBuilder#extractTemplateNames, reused rather than re-derived (the
        // escalation) — the identical segment-splitting rule must produce the identical result
        // whichever
        // caller runs it, exactly the "reused, not re-derived" precedent
        // WEB-HANDLER-BINDING-8/WEB-HANDLER-GROUPS-1/WEB-HANDLER-DISPATCHER-1 already follow for
        // group composition
        // and key derivation.
        Set<String> templateNames = RouteTableBuilder.extractTemplateNames(socketPath);
        Set<String> pathKeys = new TreeSet<>();
        for (GroupInfo info : groupInfoByQName.values()) {
            if (info.source() == ParameterSource.PATH) {
                pathKeys.addAll(info.keys());
            }
        }
        Set<String> onlyInTemplate = new TreeSet<>(templateNames);
        onlyInTemplate.removeAll(pathKeys);
        Set<String> onlyInGroup = new TreeSet<>(pathKeys);
        onlyInGroup.removeAll(templateNames);
        if (!onlyInTemplate.isEmpty() || !onlyInGroup.isEmpty()) {
            throw new RouteTableException(
                    "socket "
                            + socketClass.getQName()
                            + " path '"
                            + socketPath
                            + "': path"
                            + " templates and the @PathGroup member set (across every @OnOpen/@OnMessage/@OnClose method"
                            + " of this class) disagree — template segment(s) with no matching @PathGroup method: "
                            + onlyInTemplate
                            + "; @PathGroup method(s) with no matching template segment: "
                            + onlyInGroup);
        }
    }

    // === group description (reuses RouteTableBuilder's own composition/key-resolution rules
    // directly —
    // the "never re-derived" precedent — via RouteTableBuilder#resolveMemberKey) ========

    /** {@code implQName} is the implementation class every construction site must reference — the
     * ordinary same-package one for an in-build interface, the consuming class's own package for a LIBRARY
     * interface used directly ({@code PageQuery}, WEB-HANDLER-PAGEQUERY-1/WEB-HANDLER-CONNECT-9); {@code pageQuery}
     * is whether the interface IS or extends {@code PageQuery}, i.e. gets the range check in the socket's own
     * validation stage. */
    private record GroupInfo(
            @NotNull ParameterSource source,
            @NotNull List<String> keys,
            @NotNull Set<String> listKeys,
            @NotNull String implQName,
            boolean pageQuery) {}

    @NotNull
    private static GroupInfo describeGroup(
            @NotNull Context ctx,
            @NotNull String consumerPackage,
            @NotNull String ifaceQName,
            @NotNull Function<String, KekropClass<?>> resolver) {
        KekropInterface iface = (KekropInterface) resolver.apply(ifaceQName);
        ParameterSource source =
                Objects.requireNonNull(
                        RouteTableBuilder.groupSource(iface),
                        "RouteTableBuilder#buildParameters must already have refused a non-single-marker group interface");
        Map<String, RouteTableBuilder.Owned> members = new LinkedHashMap<>();
        RouteTableBuilder.gatherGroupMembers(iface, source, resolver, members, new HashSet<>());
        List<String> keys = new ArrayList<>();
        // keys of the List<T> header members: fed from headers(name), not header(name)
        Set<String> listKeys = new HashSet<>();
        for (RouteTableBuilder.Owned owned : members.values()) {
            KekropAnnotation binding = RouteTableBuilder.findMemberBinding(owned.method(), source);
            String memberKey = RouteTableBuilder.resolveMemberKey(owned.method(), source, binding);
            // a List<T> header member's items travel under their own raw-map entry
            // (WEB-HANDLER-GROUPS-14), so
            // a String member on the same header keeps its whole-value entry
            if (source == ParameterSource.HEADER
                    && RouteTableBuilder.isListMember(owned.method())) {
                listKeys.add(memberKey);
            } else {
                keys.add(memberKey);
            }
        }
        // (WEB-HANDLER-CONNECT-9, closing WEB-HANDLER-PAGEQUERY-1's socket gap): a group interface
        // used
        // DIRECTLY may be a LIBRARY one (PageQuery) that no Handler ever dispatches on — the
        // identical
        // resolveDirectUseImplementationQName call DispatcherGenerator makes creates its
        // implementation into the
        // consuming class's package.
        String implQName =
                GroupImplementationGenerator.resolveDirectUseImplementationQName(
                        ctx, iface, consumerPackage);
        return new GroupInfo(
                source,
                List.copyOf(keys),
                Set.copyOf(listKeys),
                implQName,
                RouteTableBuilder.isPageQueryGroup(iface, resolver));
    }

    /** The consuming class's own package — the destination of a LIBRARY group interface's implementation
     * (the empty string for the default package), the same rule {@code DispatcherGenerator#packageOf}
     * applies for the HTTP half. */
    @NotNull
    private static String packageOf(@NotNull String qName) {
        int lastDot = qName.lastIndexOf('.');
        return lastDot < 0 ? "" : qName.substring(0, lastDot);
    }

    // === the registrar class: implements KekropSocketRouteRegistrar DIRECTLY
    // ==============================

    private static void buildRegistrarClass(
            @NotNull KekropPlainClassBuilder builder,
            @NotNull String socketPath,
            @NotNull String dispatcherQName) {
        builder.withAccessLevel(AccessLevel.PUBLIC);
        builder.withModifier(KekropModifier.FINAL);
        builder.withInterface(KEKROP_SOCKET_ROUTE_REGISTRAR_TYPE);
        KekropPlainClass snapshot = builder.build();

        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());

        KekropMethodParameter socketsParam =
                new KekropMethodParameterBuilder("sockets", SOCKET_ADDRESS_TABLE_BUILDER_TYPE)
                        .build();
        KekropPlainMethodBuilder registerMethod =
                new KekropPlainMethodBuilder("register")
                        .withReturnType(VOID_TYPE)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot)
                        .withParameter(socketsParam);

        KekropExpression newDispatcher =
                new NewExpressionBuilder().withType(complexType(dispatcherQName)).build();
        KekropExpression addressCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(socketsParam))
                        .withOwnerType(SOCKET_ADDRESS_TABLE_BUILDER_TYPE)
                        .withMethodName("address")
                        .withReturnType(returnTypeOf(SOCKET_ADDRESS_TABLE_BUILDER_TYPE))
                        .withParameterType(STRING_TYPE)
                        .withParameterType(OBJECT_TYPE)
                        .withArgument(stringLiteral(socketPath))
                        .withArgument(newDispatcher)
                        .build();
        registerMethod.withStatement(addressCall);
        builder.withMethod(registerMethod.build());
    }

    // === the dispatcher class: implements KekropSocketHandler DIRECTLY
    // =====================================

    private static void buildDispatcherClass(
            @NotNull KekropPlainClassBuilder builder,
            @NotNull KekropPlainClass socketClass,
            @Nullable KeepAlive keepAlive,
            @NotNull Map<Recipient, KekropPlainMethod> onOpenByRecipient,
            @NotNull Map<Recipient, KekropPlainMethod> onCloseByRecipient,
            @NotNull Map<String, Map<Recipient, KekropPlainMethod>> onMessageByLabelAndRecipient,
            @NotNull Map<KekropPlainMethod, List<ParamBinding>> bindingsByMethod,
            @NotNull Map<String, GroupInfo> groupInfoByQName,
            boolean needsClientIp,
            @NotNull List<RouteTableBuilder.InterceptorApplication> connectInterceptors,
            @NotNull Map<String, List<BeforeParamBinding>> beforeBindingsByMarker,
            @NotNull Set<String> ownGroupQNames,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull EngineLog log,
            boolean onOpenNeedsInterceptor,
            boolean onMessageNeedsInterceptor,
            boolean onCloseNeedsInterceptor,
            boolean onMessageNeedsAttachment,
            boolean onCloseNeedsAttachment) {
        builder.withAccessLevel(AccessLevel.PUBLIC);
        builder.withModifier(KekropModifier.FINAL);
        builder.withInterface(KEKROP_SOCKET_HANDLER_TYPE);
        KekropPlainClass snapshot = builder.build();

        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());

        // Without a keep-alive nothing is emitted: the interface's own default answers, and the
        // class is the same as one built before the members existed.
        if (keepAlive != null) {
            builder.withMethod(buildKeepAliveMethod(snapshot, keepAlive));
        }

        // onConnect is generated when this socket class declares at least one applicable
        // interceptor — KekropSocketHandler's own default onConnect (accepting with no
        // interceptor-produced
        // values) covers a socket with none. (WEB-HANDLER-CONNECT-9) widens the condition: a socket
        // binding
        // any connect-time group of its own ALSO needs onConnect, because that is the only place a
        // bad
        // query/header/cookie/path value can still be refused BEFORE the upgrade — onOpen runs
        // after it.
        if (!connectInterceptors.isEmpty() || !ownGroupQNames.isEmpty()) {
            builder.withMethod(
                    buildOnConnectMethod(
                            snapshot,
                            connectInterceptors,
                            beforeBindingsByMarker,
                            groupInfoByQName,
                            ownGroupQNames,
                            resolver));
        }
        builder.withMethod(
                buildOnOpenMethod(
                        snapshot,
                        socketClass,
                        onOpenByRecipient,
                        bindingsByMethod,
                        groupInfoByQName,
                        needsClientIp,
                        onOpenNeedsInterceptor));
        // Hosts the required-member check methods of the message DTOs (WEB-HANDLER-SOCKET-13): the
        // HTTP body's own
        // generator, so there is one definition of "required".
        BodyCheckGenerator messageChecks =
                new BodyCheckGenerator(builder, snapshot, resolver, log, false);
        builder.withMethod(
                buildOnMessageMethod(
                        snapshot,
                        socketClass,
                        onMessageByLabelAndRecipient,
                        bindingsByMethod,
                        onMessageNeedsAttachment,
                        onMessageNeedsInterceptor,
                        messageChecks));
        builder.withMethod(
                buildOnCloseMethod(
                        snapshot,
                        socketClass,
                        onCloseByRecipient,
                        bindingsByMethod,
                        onCloseNeedsAttachment,
                        onCloseNeedsInterceptor));
    }

    // === onConnect: the connect-time interceptor set — resolved and ordered ONCE, merged
    // across every callback's own class-, method- and parameter-level marker occurrences (the
    // own design: "it runs once at connect time and its result is available to every message on
    // that
    // connection"). Reuses RouteTableBuilder's findInterceptorMarkerAnnotation/resolveInterceptors/
    // orderInterceptors directly, never a socket-side copy of the marker/ordering rules
    // ===============

    /**
     * Resolves this socket class's WHOLE connect-time interceptor set: the union, across every
     * {@code @OnOpen}/{@code @OnMessage}/{@code @OnClose} callback, of that callback's own class-,
     * method- and parameter-level marker occurrences ({@code RouteTableBuilder#resolveInterceptors},
     * called once per callback with a socket-shaped {@code site} so an unresolvable-marker error never
     * reads HTTP-shaped), merged by marker qName (a marker occurring on more than one callback resolves
     * to the SAME {@link RouteTableBuilder.InterceptorApplication}, never re-resolved), then ordered
     * exactly ONCE by {@code @Intercepts#after()} over that full merged set ({@code
     * RouteTableBuilder#orderInterceptors}, widened package-private for this reuse).
     *
     * <p><b>The ordering is computed once, over the union, never per callback</b>
     * ({@code WEB-HANDLER-CONNECT-3}): {@code resolveInterceptors} orders only the {@code apps} list it
     * is handed, and the connect-time set is the WHOLE class's own active set (it runs once, before any
     * callback).
     *
     * <p><b>The produced/declared type mismatch check is this generator's own</b> (the
     * "Where the HTTP half already has the identical check, the socket half must produce a message
     * naming the socket class and callback, not an HTTP-shaped one") — {@code RouteTableBuilder}'s own
     * HTTP-side check lives inside a {@code private} method this class cannot call; reusing the PUBLIC
     * surface named above and re-checking here, with a socket-shaped message, is the whole reason this
     * check is not "reused, not re-derived" the same way the marker/ordering rules are.
     */
    @NotNull
    private static List<RouteTableBuilder.InterceptorApplication> resolveConnectInterceptors(
            @NotNull KekropPlainClass socketClass,
            @NotNull List<KekropPlainMethod> onOpenMethods,
            @NotNull Map<String, List<KekropPlainMethod>> onMessageMethodsByLabel,
            @NotNull List<KekropPlainMethod> onCloseMethods,
            @NotNull Map<KekropPlainMethod, List<ParamBinding>> bindingsByMethod,
            @NotNull Function<String, KekropClass<?>> resolver) {
        List<KekropPlainMethod> allCallbacks = new ArrayList<>(onOpenMethods);
        for (List<KekropPlainMethod> methods : onMessageMethodsByLabel.values()) {
            allCallbacks.addAll(methods);
        }
        allCallbacks.addAll(onCloseMethods);

        Map<String, RouteTableBuilder.InterceptorApplication> merged = new LinkedHashMap<>();
        for (KekropPlainMethod method : allCallbacks) {
            String site = "socket " + socketClass.getQName() + "#" + method.getName() + "()";
            List<RouteParameter> interceptorParams = new ArrayList<>();
            for (ParamBinding binding : bindingsByMethod.get(method)) {
                if (binding.kind() == ParamKind.INTERCEPTOR) {
                    // interceptorMarkerQName is always set on an INTERCEPTOR-kind binding.
                    String markerQName =
                            Objects.requireNonNull(
                                    binding.interceptorMarkerQName(),
                                    "interceptorMarkerQName must be set on an INTERCEPTOR-kind binding");
                    interceptorParams.add(
                            new RouteParameter(
                                    ParameterSource.INTERCEPTOR,
                                    markerQName,
                                    binding.parameter().getType().getName(),
                                    false,
                                    false,
                                    null,
                                    null,
                                    null,
                                    null));
                }
            }
            List<RouteTableBuilder.InterceptorApplication> resolved =
                    RouteTableBuilder.resolveInterceptors(
                            site, socketClass, method, interceptorParams, resolver);
            for (RouteTableBuilder.InterceptorApplication app : resolved) {
                merged.putIfAbsent(app.markerQName(), app);
            }
        }

        // Build ERROR: "a produced/declared type mismatch" — checked against the FULL merged set,
        // over
        // EVERY callback's own INTERCEPTOR-bound parameter, naming the socket class and callback
        // (never
        // an HTTP-shaped "route ..." message).
        for (KekropPlainMethod method : allCallbacks) {
            for (ParamBinding binding : bindingsByMethod.get(method)) {
                if (binding.kind() != ParamKind.INTERCEPTOR) {
                    continue;
                }
                RouteTableBuilder.InterceptorApplication app =
                        merged.get(binding.interceptorMarkerQName());
                String paramTypeName = binding.parameter().getType().getName();
                String producedTypeName = app == null ? null : app.producedTypeName();
                if (producedTypeName == null || !producedTypeName.equals(paramTypeName)) {
                    throw new RouteTableException(
                            "socket "
                                    + socketClass.getQName()
                                    + "#"
                                    + method.getName()
                                    + "(): parameter '"
                                    + binding.parameter().getName()
                                    + "' has type '"
                                    + paramTypeName
                                    + "', but interceptor '"
                                    + (app == null
                                            ? "<unresolved>"
                                            : app.interceptorClass().getQName())
                                    + "' (serving @"
                                    + binding.interceptorMarkerQName()
                                    + ") produces '"
                                    + (producedTypeName == null
                                            ? "<unresolvable>"
                                            : producedTypeName)
                                    + "' — the parameter's own type must match the interceptor's produced type exactly");
                }
            }
        }

        String connectSite = "socket " + socketClass.getQName() + " (connect-time interceptors)";
        return RouteTableBuilder.orderInterceptors(connectSite, new ArrayList<>(merged.values()));
    }

    /** One connect-time interceptor's own {@code before(...)} parameter binding — {@code @ClientIp} or a
     * resolvable group interface ONLY: {@code onConnect} runs before the handshake completes,
     * off the connect-time {@code KekropWebRequest} alone, the identical surface {@code
     * KekropSocketHandler#onConnect}'s own javadoc already grants {@code onOpen} ({@code
     * KekropWebRequest#body()} is always empty at connect, so {@code @Body} is never available, and
     * {@code Interceptor}'s own javadoc forbids a nested interceptor marker on a {@code before(...)}
     * parameter either way). */
    private record BeforeParamBinding(
            @NotNull KekropMethodParameter parameter,
            boolean clientIp,
            @Nullable String groupQName) {}

    /**
     * Build ERROR: "an interceptor's own {@code before(...)} parameter cannot be bound at connect time" —
     * every parameter must resolve to {@code @ClientIp} or a resolvable group interface; {@code @Body},
     * a nested interceptor marker, or anything else unresolvable is rejected here, naming the socket
     * class, the interceptor and the offending parameter (never an HTTP-shaped message).
     */
    @NotNull
    private static List<BeforeParamBinding> classifyBeforeMethodParameters(
            @NotNull KekropPlainClass socketClass,
            @NotNull RouteTableBuilder.InterceptorApplication app,
            @NotNull Function<String, KekropClass<?>> resolver) {
        List<BeforeParamBinding> result = new ArrayList<>();
        for (KekropMethodParameter parameter : app.beforeMethod().getParameterList()) {
            ReadOnlyKekropAnnotationMap annotations = parameter.getAnnotationMap();
            if (hasAnnotationNamed(annotations, CLIENT_IP_QNAME)) {
                String typeName = parameter.getType().getName();
                if (!STRING_QNAME.equals(typeName)) {
                    throw new RouteTableException(
                            "socket "
                                    + socketClass.getQName()
                                    + ": interceptor '"
                                    + app.interceptorClass().getQName()
                                    + "#"
                                    + BEFORE_METHOD_NAME
                                    + "()' (serving @"
                                    + app.markerQName()
                                    + ") parameter '"
                                    + parameter.getName()
                                    + "' has type '"
                                    + typeName
                                    + "', but @ClientIp only binds a java.lang.String");
                }
                result.add(new BeforeParamBinding(parameter, true, null));
                continue;
            }
            String typeQName = parameter.getType().getName();
            KekropClass<?> resolved = resolver.apply(typeQName);
            if (resolved instanceof KekropInterface iface
                    && RouteTableBuilder.groupSource(iface) != null) {
                result.add(new BeforeParamBinding(parameter, false, iface.getQName()));
                continue;
            }
            throw new RouteTableException(
                    "socket "
                            + socketClass.getQName()
                            + ": interceptor '"
                            + app.interceptorClass().getQName()
                            + "#"
                            + BEFORE_METHOD_NAME
                            + "()' (serving @"
                            + app.markerQName()
                            + ") parameter '"
                            + parameter.getName()
                            + "' (type '"
                            + typeQName
                            + "') cannot be bound at connect time — only @ClientIp or a resolvable @PathGroup/"
                            + "@QueryGroup/@HeaderGroup/@CookieGroup interface is available before the handshake"
                            + " completes (no @Body, and no nested interceptor marker)");
        }
        return result;
    }

    /**
     * Generates {@code onConnect}: resolves every connect-time interceptor's own group/{@code @ClientIp}
     * arguments off the connect {@code KekropWebRequest}, calls each {@code before(...)} in the resolved
     * order, records every produced (non-{@code void}) value into a fresh map keyed by the marker's own
     * qualified name, and returns {@code SocketConnectOutcome.Accepted} carrying it. A declared refusal
     * whose own status resolves to a real (non-{@code 500}) code via {@code @StatusCode} is caught and
     * turned into {@code SocketConnectOutcome.Refused} instead — the identical mapping {@code
     * DispatcherGenerator#buildMappedErrorBlock} already performs for the HTTP half, reused here as the
     * SAME status-resolution walk ({@code RouteTableBuilder#resolveStatusCode}) and the SAME
     * subtype-before-supertype catch ordering ({@code DispatcherGenerator#orderThrowablesMostSpecificFirst},
     * widened package-private for this reuse). Anything else (no catch applies) propagates uncaught, to
     * be mapped to a generic {@code 500} by {@code SocketDispatchHandler#connect}'s own {@code
     * catch (Exception | LinkageError)} — the identical "no dedicated catch for a 500" reasoning {@link
     * DispatcherGenerator}'s own class javadoc already states for the HTTP half.
     *
     * <p><b>Bound-value validation, per stage
     * (WEB-HANDLER-VALIDATION-1/WEB-HANDLER-CONNECT-9).</b> The connect-time bindings follow the
     * same contract as an
     * HTTP route, and {@code onConnect} is the only place a failure can still be refused BEFORE the upgrade: (1) every
     * path group answers the standard {@code 404}; (2) each interceptor's own query/header/cookie groups are validated
     * right before its own {@code before(...)}; (3) the socket's own connect-time groups are validated last, the {@code
     * PageQuery} range check merged into the same list. A non-empty list is one {@code 422
     * INVALID_PARAMETER} {@code Refused} outcome, so an interceptor's refusal still beats a {@code 422}
     * and no {@code Accepted} outcome — hence no upgrade — is ever returned for a refused connect. This
     * method is therefore generated for any socket with a connect-time group, not only one with an
     * interceptor. The {@code KekropValueParseException}/{@code KekropBadRequestException} catches below
     * stay as a backstop for whatever an interceptor throws itself; a bound group cannot reach them once
     * validated.
     */
    @NotNull
    private static KekropPlainMethod buildOnConnectMethod(
            @NotNull KekropPlainClass snapshot,
            @NotNull List<RouteTableBuilder.InterceptorApplication> interceptors,
            @NotNull Map<String, List<BeforeParamBinding>> beforeBindingsByMarker,
            @NotNull Map<String, GroupInfo> groupInfoByQName,
            @NotNull Set<String> ownGroupQNames,
            @NotNull Function<String, KekropClass<?>> resolver) {
        KekropMethodParameter requestParam =
                new KekropMethodParameterBuilder("request", KEKROP_WEB_REQUEST_TYPE).build();
        KekropPlainMethodBuilder methodBuilder =
                new KekropPlainMethodBuilder("onConnect")
                        .withReturnType(SOCKET_CONNECT_OUTCOME_TYPE)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot)
                        .withParameter(requestParam);

        Counter seq = new Counter();
        BlockStatementBuilder tryBlock = new BlockStatementBuilder();

        Set<String> neededGroups = new LinkedHashSet<>();
        boolean neededClientIp = false;
        for (List<BeforeParamBinding> beforeBindings : beforeBindingsByMarker.values()) {
            for (BeforeParamBinding b : beforeBindings) {
                if (b.groupQName() != null) {
                    neededGroups.add(b.groupQName());
                }
                if (b.clientIp()) {
                    neededClientIp = true;
                }
            }
        }
        // (WEB-HANDLER-CONNECT-9): every group this connect touches — an interceptor's own AND the
        // socket's
        // own — is constructed here, once, because validation runs off these instances.
        // Constructing one has no
        // failure mode (the accessors are lazy pure functions of the raw values,
        // WEB-HANDLER-VALIDATION-1); the failures
        // only surface through ValidatableGroup#collectViolations below.
        Set<String> allGroups = new LinkedHashSet<>(neededGroups);
        allGroups.addAll(ownGroupQNames);
        Map<String, KekropLocalVariable> groupLocals = new LinkedHashMap<>();
        for (String qName : allGroups) {
            KekropExpression construction =
                    buildGroupConstructionExpr(
                            groupInfoByQName.get(qName), requestParam, seq, tryBlock);
            KekropLocalVariable groupVar =
                    new KekropLocalVariableBuilder(
                                    "kekropConnectGroup" + seq.next(), complexType(qName))
                            .build();
            tryBlock.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(groupVar)
                            .withInitializer(construction)
                            .build());
            groupLocals.put(qName, groupVar);
        }
        // Stage 1 (WEB-HANDLER-VALIDATION-1/WEB-HANDLER-CONNECT-9): the path — every path group,
        // interceptors' and the
        // socket's own, answers the standard 404 ahead of every interceptor, exactly as the HTTP
        // half does.
        emitPathStage(tryBlock, allGroups, groupLocals, groupInfoByQName, requestParam, seq);
        KekropLocalVariable clientIpLocal = null;
        if (neededClientIp) {
            clientIpLocal =
                    new KekropLocalVariableBuilder(
                                    "kekropConnectClientIp" + seq.next(), STRING_TYPE)
                            .build();
            tryBlock.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(clientIpLocal)
                            .withInitializer(
                                    callInstance(
                                            paramRef(requestParam),
                                            KEKROP_WEB_REQUEST_TYPE,
                                            "remoteAddress",
                                            STRING_RETURN))
                            .build());
        }

        // The produced-values map — declared MAP_TYPE, not HASH_MAP_TYPE (the identical lesson
        // buildGroupConstructionExpr's own javadoc restates: the write side synthesises an
        // invokespecial
        // descriptor from the LOCAL's own declared type, and SocketConnectOutcome.Accepted's own
        // canonical constructor parameter is declared java.util.Map).
        KekropLocalVariable producedMapVar =
                new KekropLocalVariableBuilder("kekropProduced" + seq.next(), MAP_TYPE).build();
        tryBlock.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(producedMapVar)
                        .withInitializer(new NewExpressionBuilder().withType(HASH_MAP_TYPE).build())
                        .build());

        for (RouteTableBuilder.InterceptorApplication app : interceptors) {
            KekropComplexType interceptorType = complexType(app.interceptorClass().getQName());
            // Stage 2 (WEB-HANDLER-VALIDATION-1/WEB-HANDLER-CONNECT-9): this interceptor's own
            // query/header/cookie
            // groups are validated right before ITS before(...), so an earlier interceptor's
            // refusal still beats a
            // later one's bad value, and every interceptor's refusal beats the socket's own 422. No
            // range check here —
            // a PageQuery range check is scoped to the socket's own parameters only
            // (WEB-HANDLER-PAGEQUERY-1).
            Set<String> interceptorGroups = new LinkedHashSet<>();
            for (BeforeParamBinding b : beforeBindingsByMarker.get(app.markerQName())) {
                if (b.groupQName() != null) {
                    interceptorGroups.add(b.groupQName());
                }
            }
            emitValidationStage(
                    tryBlock,
                    interceptorGroups,
                    false,
                    groupLocals,
                    groupInfoByQName,
                    requestParam,
                    seq);
            KekropLocalVariable instanceVar =
                    new KekropLocalVariableBuilder(
                                    "kekropConnectInterceptor" + seq.next(), interceptorType)
                            .build();
            tryBlock.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(instanceVar)
                            .withInitializer(
                                    new NewExpressionBuilder().withType(interceptorType).build())
                            .build());

            ExternalMethodInvocationExpressionBuilder callBuilder =
                    new ExternalMethodInvocationExpressionBuilder()
                            .withTarget(localRef(instanceVar))
                            .withOwnerType(interceptorType)
                            .withMethodName(BEFORE_METHOD_NAME)
                            .withReturnType(app.beforeMethod().getReturnType());
            for (BeforeParamBinding b : beforeBindingsByMarker.get(app.markerQName())) {
                // clientIpLocal is non-null by construction here: neededClientIp above was derived
                // from
                // the SAME beforeBindingsByMarker values this loop scans, so b.clientIp() true
                // implies
                // neededClientIp was true, which is exactly when clientIpLocal was set.
                KekropExpression arg =
                        b.clientIp()
                                ? localRef(
                                        Objects.requireNonNull(
                                                clientIpLocal,
                                                "neededClientIp must have set clientIpLocal"))
                                : localRef(groupLocals.get(b.groupQName()));
                callBuilder.withParameterType(b.parameter().getType()).withArgument(arg);
            }
            KekropExpression call = callBuilder.build();

            if (app.producedTypeName() != null) {
                KekropType producedType = app.beforeMethod().getReturnType().getType();
                KekropLocalVariable producedVar =
                        new KekropLocalVariableBuilder(
                                        "kekropConnectProduced" + seq.next(), producedType)
                                .build();
                tryBlock.withStatement(
                        new VariableDefinitionStatementBuilder()
                                .withLocalVariable(producedVar)
                                .withInitializer(call)
                                .build());
                tryBlock.withStatement(
                        callInstance(
                                localRef(producedMapVar),
                                MAP_TYPE,
                                "put",
                                OBJECT_RETURN,
                                withObjectArg(stringLiteral(app.markerQName())),
                                withObjectArg(localRef(producedVar))));
            } else {
                // A class/method-level-only usage, or a raw implementation: still called for its
                // own
                // possible refusal/side effect, its result simply discarded.
                tryBlock.withStatement(call);
            }
        }

        // Stage 3 (WEB-HANDLER-VALIDATION-1/WEB-HANDLER-CONNECT-9): the socket's own connect-time
        // groups, after every
        // interceptor — the PageQuery range check merges into this one list. Only a connect that
        // passed every stage is
        // Accepted, i.e. only then does the upgrade happen.
        emitValidationStage(
                tryBlock, ownGroupQNames, true, groupLocals, groupInfoByQName, requestParam, seq);

        KekropExpression accepted =
                new NewExpressionBuilder()
                        .withType(SOCKET_CONNECT_OUTCOME_ACCEPTED_TYPE)
                        .withArgument(localRef(producedMapVar))
                        .build();
        tryBlock.withStatement(new ReturnStatementBuilder().withExpression(accepted).build());

        // Merged, deduplicated, subtype-before-supertype declared throwables across every
        // connect-time
        // interceptor's own before(...) — the identical DispatcherGenerator#buildHandlerClass/
        // #orderThrowablesMostSpecificFirst discipline, reused rather than re-derived.
        Set<String> throwableQNames = new LinkedHashSet<>();
        for (RouteTableBuilder.InterceptorApplication app : interceptors) {
            for (KekropThrowable throwable : app.beforeMethod().getThrowableList()) {
                throwableQNames.add(throwable.getType().getName());
            }
        }
        TryStatementBuilder tryStatement = new TryStatementBuilder().withTryBlock(tryBlock.build());
        boolean anyCatch = false;
        boolean declaresBadRequest = throwableQNames.contains(KEKROP_BAD_REQUEST_EXCEPTION_QNAME);
        boolean declaresValueParse = throwableQNames.contains(KEKROP_VALUE_PARSE_EXCEPTION_QNAME);

        // : the identical KekropValueParseException/KekropBadRequestException
        // subtype relationship DispatcherGenerator#buildHandlerClass already gives its own
        // dedicated
        // catch — the SAME generated group-binding code (GroupImplementationGenerator, via
        // ValueParsers)
        // backs a connect-time interceptor's own group argument construction above, so a bound
        // PATH/QUERY/HEADER/COOKIE value that fails to PARSE throws KekropValueParseException here
        // too,
        // never merely the missing-mandatory-value KekropBadRequestException the automatic-400
        // catch
        // below already covers. Emitted BEFORE every other catch clause, for the identical ordering
        // reason: a subtype's catch must precede EVERY supertype clause that could otherwise shadow
        // it.
        // Since (WEB-HANDLER-CONNECT-9) the validation stages above answer a bad bound value as a
        // 422/404
        // first, so this catch is a backstop a validated group cannot reach; it is kept, not
        // removed, so a
        // future accessor call outside those stages still answers MALFORMED_REQUEST rather than a
        // 500.
        if (!neededGroups.isEmpty() && !declaresValueParse) {
            String caughtName = "kekropConnectCaught" + seq.next();
            KekropLocalVariable caught =
                    new KekropLocalVariableBuilder(caughtName, KEKROP_VALUE_PARSE_EXCEPTION_TYPE)
                            .build();
            tryStatement.withCatchClause(
                    KekropTypeList.of(KEKROP_VALUE_PARSE_EXCEPTION_TYPE),
                    caughtName,
                    buildRefusedCatchBlock(
                                    caught, 400, KEKROP_VALUE_PARSE_EXCEPTION_QNAME, resolver)
                            .build());
            anyCatch = true;
        }
        for (String qName :
                DispatcherGenerator.orderThrowablesMostSpecificFirst(throwableQNames, resolver)) {
            Integer status = RouteTableBuilder.resolveStatusCode(qName, resolver, new HashSet<>());
            if (status == null || status == 500) {
                // No dedicated catch for a 500-or-unresolved status —
                // SocketDispatchHandler#connect's own
                // catch (Exception | LinkageError) already maps whatever escapes to a generic 500.
                continue;
            }
            KekropComplexType exceptionType = complexType(qName);
            String caughtName = "kekropConnectCaught" + seq.next();
            KekropLocalVariable caught =
                    new KekropLocalVariableBuilder(caughtName, exceptionType).build();
            tryStatement.withCatchClause(
                    KekropTypeList.of(exceptionType),
                    caughtName,
                    buildRefusedCatchBlock(caught, status, qName, resolver).build());
            anyCatch = true;
        }
        // The identical WEB-HANDLER-INTERCEPTORS-1 rule DispatcherGenerator#buildHandlerClass
        // already applies for the HTTP
        // half: a connect-time interceptor's own before(...) that
        // binds a group parameter can throw KekropBadRequestException from the GENERATED group
        // implementation's own missing-mandatory-value check (GroupImplementationGenerator's own
        // buildMissingValueException) — an unchecked exception the interceptor never declares in
        // its
        // own throws clause, so throwableQNames above never names it. Without this catch that
        // exception would escape onConnect uncaught and SocketDispatchHandler#connect's own
        // catch (Exception | LinkageError) would map it to a generic 500 instead of the 400 a
        // missing
        // mandatory header/query/cookie value must produce. Since (WEB-HANDLER-CONNECT-9) a missing
        // value
        // is answered earlier, as a REQUIRED violation of the 422 stage, so this catch is likewise
        // a backstop.
        if (!neededGroups.isEmpty() && !declaresBadRequest) {
            String caughtName = "kekropConnectCaught" + seq.next();
            KekropLocalVariable caught =
                    new KekropLocalVariableBuilder(caughtName, KEKROP_BAD_REQUEST_EXCEPTION_TYPE)
                            .build();
            tryStatement.withCatchClause(
                    KekropTypeList.of(KEKROP_BAD_REQUEST_EXCEPTION_TYPE),
                    caughtName,
                    buildRefusedCatchBlock(
                                    caught, 400, KEKROP_BAD_REQUEST_EXCEPTION_QNAME, resolver)
                            .build());
            anyCatch = true;
        }

        if (anyCatch) {
            methodBuilder.withStatement(tryStatement.build());
        } else {
            // No recognized refusal at all — the try/catch would carry zero catch clauses, which
            // TryStatementBuilder itself refuses to build (the identical
            // DispatcherGenerator#buildHandlerClass
            // fallback): the try block's own statements run bare instead, exactly as if never
            // wrapped.
            methodBuilder.withStatement(tryBlock.build());
        }
        return methodBuilder.build();
    }

    /**
     * The path stage of {@code onConnect} (WEB-HANDLER-VALIDATION-1/WEB-HANDLER-CONNECT-9): every
     * path group in {@code groupQNames} is asked for its violations into one fresh list, and ANY entry answers {@code
     * Refused(ParameterProblem.unresolvablePath(request.path()))} — the router's own {@code 404} body,
     * with no hint of what was wrong (a path is not something the client can correct). Nothing is emitted
     * when there is no path group.
     */
    private static void emitPathStage(
            @NotNull BlockStatementBuilder sink,
            @NotNull Set<String> groupQNames,
            @NotNull Map<String, KekropLocalVariable> groupLocals,
            @NotNull Map<String, GroupInfo> groupInfoByQName,
            @NotNull KekropMethodParameter requestParam,
            @NotNull Counter seq) {
        List<KekropLocalVariable> pathLocals = new ArrayList<>();
        for (String qName : groupQNames) {
            if (groupInfoByQName.get(qName).source() == ParameterSource.PATH) {
                pathLocals.add(groupLocals.get(qName));
            }
        }
        if (pathLocals.isEmpty()) {
            return;
        }
        KekropLocalVariable violationsVar =
                new KekropLocalVariableBuilder("kekropPathViolations" + seq.next(), LIST_TYPE)
                        .build();
        sink.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(violationsVar)
                        .withInitializer(
                                new NewExpressionBuilder().withType(ARRAY_LIST_TYPE).build())
                        .build());
        for (KekropLocalVariable pathLocal : pathLocals) {
            sink.withStatement(collectViolationsCall(pathLocal, violationsVar));
        }
        KekropExpression problem =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(PARAMETER_PROBLEM_TYPE)
                        .withMethodName("unresolvablePath")
                        .withReturnType(returnTypeOf(PROBLEM_DETAILS_TYPE))
                        .withParameterType(STRING_TYPE)
                        .withArgument(
                                callInstance(
                                        paramRef(requestParam),
                                        KEKROP_WEB_REQUEST_TYPE,
                                        "path",
                                        STRING_RETURN))
                        .build();
        sink.withStatement(
                new IfStatementBuilder()
                        .withCondition(isNotEmpty(violationsVar))
                        .withThenStatement(refusedReturn(problem))
                        .build());
    }

    /**
     * ONE query/header/cookie validation stage of {@code onConnect}
     * (WEB-HANDLER-VALIDATION-1/WEB-HANDLER-CONNECT-9): a fresh shared violation list, {@code
     * ((ValidatableGroup) group).collectViolations(violations)} for every non-path group in {@code
     * groupQNames} (every member of it, every failure kept), and — {@code rangeCheck} only, i.e.
     * the socket's own stage — {@code PageQueryValidator.collectViolations(...)} for each {@code
     * PageQuery} group against the LIVE {@code request.config().pageSizeMax()}, so a bad enum and a
     * bad {@code size} land in the SAME list. A non-empty list answers {@code
     * Refused(ParameterProblem.invalidParameter(list))} — one {@code 422 INVALID_PARAMETER} before
     * the upgrade. Nothing is emitted when there is no non-path group.
     *
     * <p>The group local is declared with the group INTERFACE's type; the validation seam is reached
     * through a checked cast to {@code ValidatableGroup} — the identical shape {@code
     * DispatcherGenerator#buildValidationStage} emits, never a second derivation of the rule.
     */
    private static void emitValidationStage(
            @NotNull BlockStatementBuilder sink,
            @NotNull Set<String> groupQNames,
            boolean rangeCheck,
            @NotNull Map<String, KekropLocalVariable> groupLocals,
            @NotNull Map<String, GroupInfo> groupInfoByQName,
            @NotNull KekropMethodParameter requestParam,
            @NotNull Counter seq) {
        List<String> stageGroups = new ArrayList<>();
        for (String qName : groupQNames) {
            if (groupInfoByQName.get(qName).source() != ParameterSource.PATH) {
                stageGroups.add(qName);
            }
        }
        if (stageGroups.isEmpty()) {
            return;
        }
        KekropLocalVariable violationsVar =
                new KekropLocalVariableBuilder("kekropViolations" + seq.next(), LIST_TYPE).build();
        sink.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(violationsVar)
                        .withInitializer(
                                new NewExpressionBuilder().withType(ARRAY_LIST_TYPE).build())
                        .build());
        for (String qName : stageGroups) {
            sink.withStatement(collectViolationsCall(groupLocals.get(qName), violationsVar));
        }
        if (rangeCheck) {
            for (String qName : stageGroups) {
                if (!groupInfoByQName.get(qName).pageQuery()) {
                    continue;
                }
                KekropExpression configCall =
                        callInstance(
                                paramRef(requestParam),
                                KEKROP_WEB_REQUEST_TYPE,
                                "config",
                                KEKROP_WEB_CONFIG_RETURN);
                KekropExpression maxSizeCall =
                        callInstance(configCall, KEKROP_WEB_CONFIG_TYPE, "pageSizeMax", INT_RETURN);
                sink.withStatement(
                        new ExternalMethodInvocationExpressionBuilder()
                                .withTarget(null)
                                .withOwnerType(PAGE_QUERY_VALIDATOR_TYPE)
                                .withMethodName("collectViolations")
                                .withReturnType(VOID_RETURN)
                                .withParameterType(PAGE_QUERY_TYPE)
                                .withParameterType(INT_PRIMITIVE_TYPE)
                                .withParameterType(LIST_TYPE)
                                .withArgument(
                                        cast(PAGE_QUERY_TYPE, localRef(groupLocals.get(qName))))
                                .withArgument(maxSizeCall)
                                .withArgument(localRef(violationsVar))
                                .build());
            }
        }
        KekropExpression problem =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(PARAMETER_PROBLEM_TYPE)
                        .withMethodName("invalidParameter")
                        .withReturnType(returnTypeOf(PROBLEM_DETAILS_TYPE))
                        .withParameterType(LIST_TYPE)
                        .withArgument(localRef(violationsVar))
                        .build();
        sink.withStatement(
                new IfStatementBuilder()
                        .withCondition(isNotEmpty(violationsVar))
                        .withThenStatement(refusedReturn(problem))
                        .build());
    }

    /** {@code ((ValidatableGroup) group).collectViolations(violations)}. */
    @NotNull
    private static KekropExpression collectViolationsCall(
            @NotNull KekropLocalVariable group, @NotNull KekropLocalVariable violationsVar) {
        return callInstance(
                cast(VALIDATABLE_GROUP_TYPE, localRef(group)),
                VALIDATABLE_GROUP_TYPE,
                "collectViolations",
                VOID_RETURN,
                new ArgSpec(LIST_TYPE, localRef(violationsVar)));
    }

    /** {@code violations.isEmpty() == false} — a plain comparison against the boolean literal, never a
     * negation operator (the same shape the raw-map entry statements already use). */
    @NotNull
    private static KekropExpression isNotEmpty(@NotNull KekropLocalVariable violationsVar) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(
                        callInstance(localRef(violationsVar), LIST_TYPE, "isEmpty", BOOLEAN_RETURN))
                .withOperator(BinaryOperator.EQUAL)
                .withRight(new BooleanLiteralExpressionBuilder().withValue(false).build())
                .build();
    }

    /** {@code return new SocketConnectOutcome.Refused(problem);} */
    @NotNull
    private static KekropStatement refusedReturn(@NotNull KekropExpression problem) {
        KekropExpression refused =
                new NewExpressionBuilder()
                        .withType(SOCKET_CONNECT_OUTCOME_REFUSED_TYPE)
                        .withArgument(problem)
                        .build();
        return new ReturnStatementBuilder().withExpression(refused).build();
    }

    /** {@code return new SocketConnectOutcome.Refused(ProblemDetails.of(status, title, detail, code[,
     * errors]));} — the socket-half mirror of {@code DispatcherGenerator#buildMappedErrorBlock},
     * returning a {@code SocketConnectOutcome.Refused} instead of writing directly
     * onto a {@code KekropWebResponse} (the socket connect path has none of its own — {@code
     * SocketDispatchHandler} writes the handshake response itself, off this outcome). {@code code} is
     * resolved from {@code qName}'s own hierarchy via {@code RouteTableBuilder#resolveErrorCode},
     * falling back to {@code RouteTableBuilder#statusDerivedErrorCode} — the SAME resolution {@code
     * DispatcherGenerator#buildMappedErrorBlock} already runs, never a second, independently-derived
     * copy. A {@code 5xx} status uses {@code DispatcherGenerator#GENERIC_SERVER_ERROR_DETAIL} and the
     * four-argument {@code ProblemDetails.of(int, String, String, String)} form, never the caught
     * exception's own message or its {@code errors()}; every other status uses the caught exception's
     * own message and the five-argument form, passing {@code caught.errors()} through unchanged. */
    @NotNull
    private static BlockStatementBuilder buildRefusedCatchBlock(
            @NotNull KekropLocalVariable caught,
            int status,
            @NotNull String qName,
            @NotNull Function<String, KekropClass<?>> resolver) {
        String declaredCode = RouteTableBuilder.resolveErrorCode(qName, resolver, new HashSet<>());
        String code =
                declaredCode != null
                        ? declaredCode
                        : RouteTableBuilder.statusDerivedErrorCode(status);
        boolean serverError = status >= 500 && status <= 599;

        ExternalMethodInvocationExpressionBuilder problemBuilder =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(PROBLEM_DETAILS_TYPE)
                        .withMethodName("of")
                        .withReturnType(returnTypeOf(PROBLEM_DETAILS_TYPE))
                        .withParameterType(INT_PRIMITIVE_TYPE)
                        .withParameterType(STRING_TYPE)
                        .withParameterType(STRING_TYPE)
                        .withParameterType(STRING_TYPE)
                        .withArgument(intLiteral(status))
                        .withArgument(DispatcherGenerator.titleExpressionFor(status));
        if (serverError) {
            problemBuilder.withArgument(
                    stringLiteral(DispatcherGenerator.GENERIC_SERVER_ERROR_DETAIL));
            problemBuilder.withArgument(stringLiteral(code));
        } else {
            KekropExpression message =
                    callInstance(localRef(caught), THROWABLE_TYPE, "getMessage", STRING_RETURN);
            // caught.errors() only when qName is itself a KekropWebException — see
            // DispatcherGenerator#errorsExpressionFor's own javadoc for why a declared exception
            // need not
            // extend it at all.
            KekropExpression errors =
                    DispatcherGenerator.errorsExpressionFor(qName, caught, resolver);
            problemBuilder.withArgument(message);
            problemBuilder.withArgument(stringLiteral(code));
            problemBuilder.withParameterType(LIST_TYPE).withArgument(errors);
        }
        KekropExpression problem = problemBuilder.build();
        KekropExpression refused =
                new NewExpressionBuilder()
                        .withType(SOCKET_CONNECT_OUTCOME_REFUSED_TYPE)
                        .withArgument(problem)
                        .build();
        BlockStatementBuilder block = new BlockStatementBuilder();
        block.withStatement(new ReturnStatementBuilder().withExpression(refused).build());
        return block;
    }

    @NotNull
    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    // === onOpen: builds the connect-time attachment (once, for every later onMessage/onClose
    // call), then
    // runs the class's own @OnOpen callbacks directly off the fresh KekropWebRequest (never through
    // the
    // attachment map — that round trip exists only for the LATER methods, which have no request at
    // all) ===

    @NotNull
    private static KekropPlainMethod buildOnOpenMethod(
            @NotNull KekropPlainClass snapshot,
            @NotNull KekropPlainClass socketClass,
            @NotNull Map<Recipient, KekropPlainMethod> onOpenByRecipient,
            @NotNull Map<KekropPlainMethod, List<ParamBinding>> bindingsByMethod,
            @NotNull Map<String, GroupInfo> groupInfoByQName,
            boolean needsClientIp,
            boolean needsInterceptor) {
        KekropMethodParameter connParam =
                new KekropMethodParameterBuilder("connection", KEKROP_SOCKET_CONNECTION_TYPE)
                        .build();
        KekropMethodParameter requestParam =
                new KekropMethodParameterBuilder("request", KEKROP_WEB_REQUEST_TYPE).build();
        KekropPlainMethodBuilder methodBuilder =
                new KekropPlainMethodBuilder("onOpen")
                        .withReturnType(VOID_TYPE)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot)
                        .withParameter(connParam)
                        .withParameter(requestParam);

        Counter seq = new Counter();
        BlockStatementBuilder tryBlock = new BlockStatementBuilder();

        Map<String, KekropLocalVariable> groupLocals = new LinkedHashMap<>();
        for (Map.Entry<String, GroupInfo> entry : groupInfoByQName.entrySet()) {
            KekropExpression construction =
                    buildGroupConstructionExpr(entry.getValue(), requestParam, seq, tryBlock);
            KekropLocalVariable groupVar =
                    new KekropLocalVariableBuilder(
                                    "kekropGroup" + seq.next(), complexType(entry.getKey()))
                            .build();
            tryBlock.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(groupVar)
                            .withInitializer(construction)
                            .build());
            groupLocals.put(entry.getKey(), groupVar);
        }
        KekropLocalVariable clientIpLocal = null;
        if (needsClientIp) {
            clientIpLocal =
                    new KekropLocalVariableBuilder("kekropClientIp" + seq.next(), STRING_TYPE)
                            .build();
            tryBlock.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(clientIpLocal)
                            .withInitializer(
                                    callInstance(
                                            paramRef(requestParam),
                                            KEKROP_WEB_REQUEST_TYPE,
                                            "remoteAddress",
                                            STRING_RETURN))
                            .build());
        }
        if (!groupLocals.isEmpty() || clientIpLocal != null) {
            KekropLocalVariable attachmentVar =
                    new KekropLocalVariableBuilder("kekropAttachment" + seq.next(), HASH_MAP_TYPE)
                            .build();
            tryBlock.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(attachmentVar)
                            .withInitializer(
                                    new NewExpressionBuilder().withType(HASH_MAP_TYPE).build())
                            .build());
            for (Map.Entry<String, KekropLocalVariable> entry : groupLocals.entrySet()) {
                tryBlock.withStatement(
                        callInstance(
                                localRef(attachmentVar),
                                MAP_TYPE,
                                "put",
                                OBJECT_RETURN,
                                withObjectArg(stringLiteral(entry.getKey())),
                                withObjectArg(localRef(entry.getValue()))));
            }
            if (clientIpLocal != null) {
                tryBlock.withStatement(
                        callInstance(
                                localRef(attachmentVar),
                                MAP_TYPE,
                                "put",
                                OBJECT_RETURN,
                                withObjectArg(stringLiteral(CLIENT_IP_ATTACHMENT_KEY)),
                                withObjectArg(localRef(clientIpLocal))));
            }
            tryBlock.withStatement(
                    callInstance(
                            paramRef(connParam),
                            KEKROP_SOCKET_CONNECTION_TYPE,
                            "attach",
                            VOID_RETURN,
                            withObjectArg(frameworkBindingsKey()),
                            withObjectArg(localRef(attachmentVar))));
        }

        // the connect-time interceptor values are already attached under
        // FRAMEWORK_INTERCEPTOR_KEY (by SocketDispatchHandler, BEFORE this generated onOpen ever
        // runs) —
        // read them back, never re-invoked here.
        KekropLocalVariable interceptorMapVar = null;
        if (needsInterceptor) {
            interceptorMapVar =
                    new KekropLocalVariableBuilder("kekropInterceptorValues" + seq.next(), MAP_TYPE)
                            .build();
            tryBlock.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(interceptorMapVar)
                            .withInitializer(
                                    cast(
                                            MAP_TYPE,
                                            callInstance(
                                                    paramRef(connParam),
                                                    KEKROP_SOCKET_CONNECTION_TYPE,
                                                    "attachment",
                                                    OBJECT_RETURN,
                                                    withObjectArg(frameworkInterceptorKey()))))
                            .build());
        }

        for (Recipient recipient : Recipient.values()) {
            KekropPlainMethod method = onOpenByRecipient.get(recipient);
            if (method == null) {
                continue;
            }
            List<KekropExpression> args =
                    buildOnOpenArgs(
                            bindingsByMethod.get(method),
                            connParam,
                            groupLocals,
                            clientIpLocal,
                            interceptorMapVar);
            KekropExpression invocation = buildStaticCall(socketClass, method, args);
            emitInvocation(tryBlock, connParam, invocation, method, recipient, seq);
        }

        methodBuilder.withStatement(wrapInTryCatch(tryBlock, connParam, seq));
        return methodBuilder.build();
    }

    @NotNull
    private static List<KekropExpression> buildOnOpenArgs(
            @NotNull List<ParamBinding> bindings,
            @NotNull KekropMethodParameter connParam,
            @NotNull Map<String, KekropLocalVariable> groupLocals,
            @Nullable KekropLocalVariable clientIpLocal,
            @Nullable KekropLocalVariable interceptorMapVar) {
        List<KekropExpression> args = new ArrayList<>();
        for (ParamBinding binding : bindings) {
            switch (binding.kind()) {
                case CONNECTION -> args.add(paramRef(connParam));
                // clientIpLocal is non-null by construction here: the caller only reaches this
                // branch
                // when a CLIENT_IP-kind binding exists, and it always sets clientIpLocal in that
                // case.
                case CLIENT_IP ->
                        args.add(
                                localRef(
                                        Objects.requireNonNull(
                                                clientIpLocal,
                                                "clientIpLocal must be set whenever a CLIENT_IP-kind binding is present")));
                case GROUP -> args.add(localRef(groupLocals.get(binding.groupQName())));
                case INTERCEPTOR ->
                        args.add(interceptorValueExpression(binding, interceptorMapVar));
                case MESSAGE_DTO ->
                        throw new IllegalStateException(
                                "unreachable: classifyParameters never assigns MESSAGE_DTO on an @OnOpen/@OnClose method");
            }
        }
        return args;
    }

    /** {@code (<ParamType>) interceptorMapVar.get(binding.interceptorMarkerQName())} — reads
     * one interceptor-produced value back off the shared map every {@code @OnOpen}/{@code @OnMessage}/
     * {@code @OnClose} callback needing it reads from (populated once, at connect time). The cast is
     * safe: {@link #resolveConnectInterceptors} already rejected any parameter whose own declared type
     * disagrees with its interceptor's produced type, at generation time, before this expression is ever
     * built. */
    @NotNull
    private static KekropExpression interceptorValueExpression(
            @NotNull ParamBinding binding, @Nullable KekropLocalVariable interceptorMapVar) {
        KekropComplexType paramType = (KekropComplexType) binding.parameter().getType();
        // Both non-null by construction here: this is only ever reached for an INTERCEPTOR-kind
        // binding
        // (buildOnOpenArgs's own switch), whose interceptorMarkerQName is always set, and whose
        // caller
        // only reaches this branch when needsInterceptor made interceptorMapVar non-null too.
        KekropLocalVariable map =
                Objects.requireNonNull(
                        interceptorMapVar,
                        "interceptorMapVar must be set whenever an INTERCEPTOR-kind binding is present");
        String markerQName =
                Objects.requireNonNull(
                        binding.interceptorMarkerQName(),
                        "interceptorMarkerQName must be set on an INTERCEPTOR-kind binding");
        return cast(
                paramType,
                callInstance(
                        localRef(map),
                        MAP_TYPE,
                        "get",
                        OBJECT_RETURN,
                        withObjectArg(stringLiteral(markerQName))));
    }

    @NotNull
    private static KekropExpression buildGroupConstructionExpr(
            @NotNull GroupInfo info,
            @NotNull KekropMethodParameter requestParam,
            @NotNull Counter seq,
            @NotNull BlockStatementBuilder sink) {
        KekropComplexType implType = complexType(info.implQName());
        KekropExpression rawMapExpression;
        if (info.source() == ParameterSource.PATH) {
            rawMapExpression =
                    callInstance(
                            paramRef(requestParam),
                            KEKROP_WEB_REQUEST_TYPE,
                            "pathVariables",
                            MAP_RETURN);
        } else {
            // (ported from DispatcherGenerator#buildGroupArgument, same defect, same fix): the
            // local is declared MAP_TYPE, never HASH_MAP_TYPE — the write side synthesises the
            // invokespecial descriptor from this LOCAL's own declared type, never from the
            // constructor it
            // is actually calling, and GroupImplementationGenerator's own constructor parameter is
            // declared
            // java.util.Map (WEB-HANDLER-GROUPS-1). Widening the local (not narrowing the generated
            // constructor to
            // HashMap) keeps that Map contract intact; a HashMap instance assigned into a
            // Map-declared local is an
            // ordinary widening reference conversion.
            KekropLocalVariable mapVar =
                    new KekropLocalVariableBuilder("kekropSocketRaw" + seq.next(), MAP_TYPE)
                            .build();
            sink.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(mapVar)
                            .withInitializer(
                                    new NewExpressionBuilder().withType(HASH_MAP_TYPE).build())
                            .build());
            for (String key : info.keys()) {
                sink.withStatement(
                        buildRawMapEntryStatement(
                                mapVar, key, key, info.source(), false, requestParam, seq));
            }
            for (String key : new java.util.TreeSet<>(info.listKeys())) {
                sink.withStatement(
                        buildRawMapEntryStatement(
                                mapVar,
                                GroupImplementationGenerator.rawKeyOf(info.source(), key),
                                key,
                                info.source(),
                                true,
                                requestParam,
                                seq));
            }
            rawMapExpression = localRef(mapVar);
        }
        return new NewExpressionBuilder().withType(implType).withArgument(rawMapExpression).build();
    }

    /** Ported from {@link DispatcherGenerator}'s identical helper — the same raw-data shape
     * per source WEB-HANDLER-GROUPS-1 records (QUERY and a {@code List<T>} HEADER member store a
     * {@code List<String>}, a scalar HEADER member and COOKIE a {@code String}), reused here rather than
     * re-derived, since a group implementation's own constructor contract must be honoured identically
     * regardless of which half of the feature populates it. */
    @NotNull
    private static KekropStatement buildRawMapEntryStatement(
            @NotNull KekropLocalVariable mapVar,
            @NotNull String rawKey,
            @NotNull String key,
            @NotNull ParameterSource source,
            boolean listMember,
            @NotNull KekropMethodParameter requestParam,
            @NotNull Counter seq) {
        KekropExpression keyLiteral = stringLiteral(key);
        KekropExpression rawKeyLiteral = stringLiteral(rawKey);
        if (source == ParameterSource.QUERY || (source == ParameterSource.HEADER && listMember)) {
            KekropLocalVariable valuesVar =
                    new KekropLocalVariableBuilder(
                                    "kekropSocketQueryValues" + seq.next(), LIST_TYPE)
                            .build();
            BlockStatementBuilder block = new BlockStatementBuilder();
            block.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(valuesVar)
                            .withInitializer(
                                    callInstance(
                                            paramRef(requestParam),
                                            KEKROP_WEB_REQUEST_TYPE,
                                            source == ParameterSource.QUERY
                                                    ? "queryParams"
                                                    : "headers",
                                            LIST_RETURN,
                                            withStringArg(keyLiteral)))
                            .build());
            KekropExpression isEmpty =
                    callInstance(localRef(valuesVar), LIST_TYPE, "isEmpty", BOOLEAN_RETURN);
            KekropStatement put =
                    callInstance(
                            localRef(mapVar),
                            MAP_TYPE,
                            "put",
                            OBJECT_RETURN,
                            withObjectArg(rawKeyLiteral),
                            withObjectArg(localRef(valuesVar)));
            // Mirrors DispatcherGenerator#buildRawMapEntryStatement verbatim: "not empty" is a
            // plain == comparison against the boolean literal false, never a negation operator.
            KekropExpression notEmpty =
                    new BinaryOperationExpressionBuilder()
                            .withLeft(isEmpty)
                            .withOperator(BinaryOperator.EQUAL)
                            .withRight(
                                    new BooleanLiteralExpressionBuilder().withValue(false).build())
                            .build();
            block.withStatement(
                    new IfStatementBuilder()
                            .withCondition(notEmpty)
                            .withThenStatement(put)
                            .build());
            return block.build();
        }
        String methodName = source == ParameterSource.HEADER ? "header" : "cookie";
        KekropLocalVariable valueVar =
                new KekropLocalVariableBuilder("kekropSocketRawValue" + seq.next(), STRING_TYPE)
                        .build();
        BlockStatementBuilder block = new BlockStatementBuilder();
        block.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(valueVar)
                        .withInitializer(
                                callInstance(
                                        paramRef(requestParam),
                                        KEKROP_WEB_REQUEST_TYPE,
                                        methodName,
                                        STRING_RETURN,
                                        withStringArg(keyLiteral)))
                        .build());
        KekropStatement put =
                callInstance(
                        localRef(mapVar),
                        MAP_TYPE,
                        "put",
                        OBJECT_RETURN,
                        withObjectArg(rawKeyLiteral),
                        withObjectArg(localRef(valueVar)));
        KekropExpression notNull =
                new BinaryOperationExpressionBuilder()
                        .withLeft(localRef(valueVar))
                        .withOperator(BinaryOperator.NOT_EQUAL)
                        .withRight(new NullExpressionBuilder().build())
                        .build();
        block.withStatement(
                new IfStatementBuilder().withCondition(notNull).withThenStatement(put).build());
        return block.build();
    }

    // === onMessage: parses the message once, dispatches by its 'type' label
    // ================================

    /**
     * Builds the generated {@code onMessage}: it reads the {@code "type"} label, and for a label whose
     * callbacks bind a checked message DTO first runs the required-member check ({@link #appendMessageCheck}),
     * which answers an error frame and returns before any callback of the label runs.
     *
     * @param snapshot            the built-so-far dispatcher class, the owner of the method, never {@code null}
     * @param socketClass         the user's socket class, never {@code null}
     * @param byLabelAndRecipient the {@code @OnMessage} callbacks by label and recipient, never {@code null}
     * @param bindingsByMethod    the parameter bindings of every callback, never {@code null}
     * @param needsAttachment     whether the method reads the connection's bound-values attachment
     * @param needsInterceptor    whether the method reads the connection's interceptor-values attachment
     * @param messageChecks       the host of the message DTO check methods, never {@code null}
     * @return the {@code onMessage} method, never {@code null}
     */
    @NotNull
    private static KekropPlainMethod buildOnMessageMethod(
            @NotNull KekropPlainClass snapshot,
            @NotNull KekropPlainClass socketClass,
            @NotNull Map<String, Map<Recipient, KekropPlainMethod>> byLabelAndRecipient,
            @NotNull Map<KekropPlainMethod, List<ParamBinding>> bindingsByMethod,
            boolean needsAttachment,
            boolean needsInterceptor,
            @NotNull BodyCheckGenerator messageChecks) {
        KekropMethodParameter connParam =
                new KekropMethodParameterBuilder("connection", KEKROP_SOCKET_CONNECTION_TYPE)
                        .build();
        KekropMethodParameter messageParam =
                new KekropMethodParameterBuilder("message", STRING_TYPE).build();
        KekropPlainMethodBuilder methodBuilder =
                new KekropPlainMethodBuilder("onMessage")
                        .withReturnType(VOID_TYPE)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot)
                        .withParameter(connParam)
                        .withParameter(messageParam);

        Counter seq = new Counter();
        BlockStatementBuilder tryBlock = new BlockStatementBuilder();

        if (byLabelAndRecipient.isEmpty()) {
            tryBlock.withStatement(
                    buildSendErrorMessageStatement(
                            connParam, seq, "this socket class declares no @OnMessage method"));
        } else {
            KekropExpression parseCall =
                    new ExternalMethodInvocationExpressionBuilder()
                            .withTarget(null)
                            .withOwnerType(KEKROP_JSON_TYPE)
                            .withMethodName("readValue")
                            .withReturnType(OBJECT_RETURN)
                            .withParameterType(STRING_TYPE)
                            .withParameterType(CLASS_TYPE)
                            .withArgument(paramRef(messageParam))
                            .withArgument(
                                    new ClassLiteralExpressionBuilder().withType(MAP_TYPE).build())
                            .build();
            KekropLocalVariable rawMapVar =
                    new KekropLocalVariableBuilder("kekropRawMessage" + seq.next(), MAP_TYPE)
                            .build();
            tryBlock.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(rawMapVar)
                            .withInitializer(cast(MAP_TYPE, parseCall))
                            .build());

            KekropExpression typeRaw =
                    callInstance(
                            localRef(rawMapVar),
                            MAP_TYPE,
                            "get",
                            OBJECT_RETURN,
                            withObjectArg(stringLiteral("type")));
            KekropLocalVariable typeVar =
                    new KekropLocalVariableBuilder("kekropMessageType" + seq.next(), STRING_TYPE)
                            .build();
            tryBlock.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(typeVar)
                            .withInitializer(cast(STRING_TYPE, typeRaw))
                            .build());

            KekropLocalVariable attachmentVar = null;
            if (needsAttachment) {
                attachmentVar =
                        new KekropLocalVariableBuilder("kekropAttachment" + seq.next(), MAP_TYPE)
                                .build();
                tryBlock.withStatement(
                        new VariableDefinitionStatementBuilder()
                                .withLocalVariable(attachmentVar)
                                .withInitializer(
                                        cast(
                                                MAP_TYPE,
                                                callInstance(
                                                        paramRef(connParam),
                                                        KEKROP_SOCKET_CONNECTION_TYPE,
                                                        "attachment",
                                                        OBJECT_RETURN,
                                                        withObjectArg(frameworkBindingsKey()))))
                                .build());
            }
            KekropLocalVariable interceptorMapVar = null;
            if (needsInterceptor) {
                interceptorMapVar =
                        new KekropLocalVariableBuilder(
                                        "kekropInterceptorValues" + seq.next(), MAP_TYPE)
                                .build();
                tryBlock.withStatement(
                        new VariableDefinitionStatementBuilder()
                                .withLocalVariable(interceptorMapVar)
                                .withInitializer(
                                        cast(
                                                MAP_TYPE,
                                                callInstance(
                                                        paramRef(connParam),
                                                        KEKROP_SOCKET_CONNECTION_TYPE,
                                                        "attachment",
                                                        OBJECT_RETURN,
                                                        withObjectArg(frameworkInterceptorKey()))))
                                .build());
            }

            for (Map.Entry<String, Map<Recipient, KekropPlainMethod>> entry :
                    byLabelAndRecipient.entrySet()) {
                // java.util.Objects#equals, never String#equals — this is LOAD-BEARING, not a style
                // preference: ClasspathExternalCallResolver reads an external call's OWNER class IN
                // FULL
                // regardless of which method is sought, and `javap` against the actual running
                // JDK's own
                // java.lang.String confirms it carries BOTH the real resolveConstantDesc(Lookup)
                // AND a
                // compiler-generated bridge for it that differs only in return type (the identical
                // covariant-return-bridge shape the reversed()/LinkedHashSet/TreeSet retrofit
                // produces
                // elsewhere) — one root cause, two manifestations. KekropClassBuilder#withMethod's
                // duplicate check is keyed by name only, so reading java.lang.String's full class
                // model
                // throws the moment ANY external call names it as the owner;
                // Objects.equals(Object,Object)
                // never needs that class read at all, and gives the identical null-safe comparison
                // (a
                // null 'type' compares unequal to every literal label, falling through to the
                // generic
                // fallback below, exactly like an unrecognized one — never a distinct crash path
                // there).
                KekropExpression condition =
                        callInstance(
                                null,
                                OBJECTS_TYPE,
                                "equals",
                                BOOLEAN_RETURN,
                                withObjectArg(stringLiteral(entry.getKey())),
                                withObjectArg(localRef(typeVar)));
                BlockStatementBuilder labelBlock = new BlockStatementBuilder();
                appendMessageCheck(
                        labelBlock,
                        messageChecks,
                        entry.getValue().values(),
                        bindingsByMethod,
                        connParam,
                        messageParam,
                        seq);
                for (Recipient recipient : Recipient.values()) {
                    KekropPlainMethod method = entry.getValue().get(recipient);
                    if (method == null) {
                        continue;
                    }
                    List<KekropExpression> args =
                            buildAttachmentArgs(
                                    bindingsByMethod.get(method),
                                    connParam,
                                    messageParam,
                                    attachmentVar,
                                    interceptorMapVar);
                    KekropExpression invocation = buildStaticCall(socketClass, method, args);
                    emitInvocation(labelBlock, connParam, invocation, method, recipient, seq);
                }
                labelBlock.withStatement(new ReturnStatementBuilder().build());
                tryBlock.withStatement(
                        new IfStatementBuilder()
                                .withCondition(condition)
                                .withThenStatement(labelBlock.build())
                                .build());
            }

            tryBlock.withStatement(
                    buildSendErrorMessageStatement(
                            connParam,
                            seq,
                            "no @OnMessage method declares this message's 'type' label"));
        }

        methodBuilder.withStatement(wrapInTryCatch(tryBlock, connParam, seq));
        return methodBuilder.build();
    }

    /** The one fixed {@code reason} of the error frame answering a message missing required members. */
    private static final String MISSING_REQUIRED_REASON =
            "the message is missing one or more required members";

    /**
     * The required-member check of a label's message DTO (WEB-HANDLER-SOCKET-13, WEB-HANDLER-SOCKET-14): the
     * message is read once more, as a tree, the HTTP body's generated check collects every violation, and any
     * answers one error frame carrying them, skips the callbacks and leaves the connection open. The tree is the
     * whole message, so the {@code "type"} entry is never a member of the checked DTO. Nothing is added when no
     * callback of the label binds a DTO the check covers; a DTO type shared by the label's callbacks is checked once.
     *
     * @param sink             the block of the label's branch, to which the statements are appended, never {@code null}
     * @param messageChecks    the host of the check methods, shared with the other labels, never {@code null}
     * @param methods          the label's callbacks, one for each recipient, never {@code null}
     * @param bindingsByMethod the parameter bindings of every callback, never {@code null}
     * @param connParam        the generated {@code onMessage} connection parameter, never {@code null}
     * @param messageParam     the generated {@code onMessage} raw-message parameter, never {@code null}
     * @param seq              numbers the generated local variables, never {@code null}
     */
    private static void appendMessageCheck(
            @NotNull BlockStatementBuilder sink,
            @NotNull BodyCheckGenerator messageChecks,
            @NotNull Iterable<KekropPlainMethod> methods,
            @NotNull Map<KekropPlainMethod, List<ParamBinding>> bindingsByMethod,
            @NotNull KekropMethodParameter connParam,
            @NotNull KekropMethodParameter messageParam,
            @NotNull Counter seq) {
        List<KekropPlainMethod> checks = new ArrayList<>();
        for (KekropPlainMethod method : methods) {
            for (ParamBinding binding : bindingsByMethod.get(method)) {
                if (binding.kind() != ParamKind.MESSAGE_DTO) {
                    continue;
                }
                KekropPlainMethod check = messageChecks.rootCheck(binding.parameter().getType());
                if (check != null && !checks.contains(check)) {
                    checks.add(check);
                }
            }
        }
        if (checks.isEmpty()) {
            return;
        }
        KekropComplexType jsonNodeType = BodyCheckGenerator.JSON_NODE_TYPE;
        KekropComplexType collectorType = BodyCheckGenerator.COLLECTOR_TYPE;
        KekropExpression readTree =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(KEKROP_JSON_TYPE)
                        .withMethodName("readValue")
                        .withReturnType(OBJECT_RETURN)
                        .withParameterType(STRING_TYPE)
                        .withParameterType(CLASS_TYPE)
                        .withArgument(paramRef(messageParam))
                        .withArgument(
                                new ClassLiteralExpressionBuilder().withType(jsonNodeType).build())
                        .build();
        KekropLocalVariable treeVar =
                new KekropLocalVariableBuilder("kekropMessageTree" + seq.next(), jsonNodeType)
                        .build();
        sink.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(treeVar)
                        .withInitializer(cast(jsonNodeType, readTree))
                        .build());
        KekropLocalVariable collectorVar =
                new KekropLocalVariableBuilder(
                                "kekropMessageViolations" + seq.next(), collectorType)
                        .build();
        sink.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(collectorVar)
                        .withInitializer(new NewExpressionBuilder().withType(collectorType).build())
                        .build());
        for (KekropPlainMethod check : checks) {
            sink.withStatement(
                    BodyCheckGenerator.invoke(check, localRef(treeVar), localRef(collectorVar)));
        }
        KekropLocalVariable listVar =
                new KekropLocalVariableBuilder("kekropMessageViolationList" + seq.next(), LIST_TYPE)
                        .build();
        sink.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(listVar)
                        .withInitializer(
                                callInstance(
                                        localRef(collectorVar),
                                        collectorType,
                                        "violations",
                                        LIST_RETURN))
                        .build());
        KekropExpression notEmpty =
                new BinaryOperationExpressionBuilder()
                        .withLeft(
                                callInstance(
                                        localRef(listVar), LIST_TYPE, "isEmpty", BOOLEAN_RETURN))
                        .withOperator(BinaryOperator.EQUAL)
                        .withRight(new BooleanLiteralExpressionBuilder().withValue(false).build())
                        .build();

        // errors: one {code, field} map per violation, so a violation's absent in/allowed never
        // reaches the frame.
        BlockStatementBuilder reject = new BlockStatementBuilder();
        KekropLocalVariable errorsVar =
                new KekropLocalVariableBuilder("kekropErrorEntries" + seq.next(), LIST_TYPE)
                        .build();
        reject.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(errorsVar)
                        .withInitializer(
                                new NewExpressionBuilder().withType(ARRAY_LIST_TYPE).build())
                        .build());
        // An explicit Iterator loop: the bytecode writer lowers no enhanced-for statement.
        KekropLocalVariable iteratorVar =
                new KekropLocalVariableBuilder(
                                "kekropViolationIterator" + seq.next(), ITERATOR_TYPE)
                        .build();
        reject.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(iteratorVar)
                        .withInitializer(
                                callInstance(
                                        localRef(listVar),
                                        LIST_TYPE,
                                        "iterator",
                                        returnTypeOf(ITERATOR_TYPE)))
                        .build());
        KekropLocalVariable violationVar =
                new KekropLocalVariableBuilder(
                                "kekropViolation" + seq.next(), KEKROP_VIOLATION_TYPE)
                        .build();
        KekropLocalVariable entryVar =
                new KekropLocalVariableBuilder("kekropErrorEntry" + seq.next(), HASH_MAP_TYPE)
                        .build();
        BlockStatementBuilder loopBody = new BlockStatementBuilder();
        loopBody.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(violationVar)
                        .withInitializer(
                                cast(
                                        KEKROP_VIOLATION_TYPE,
                                        callInstance(
                                                localRef(iteratorVar),
                                                ITERATOR_TYPE,
                                                "next",
                                                OBJECT_RETURN)))
                        .build());
        loopBody.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(entryVar)
                        .withInitializer(new NewExpressionBuilder().withType(HASH_MAP_TYPE).build())
                        .build());
        loopBody.withStatement(
                callInstance(
                        localRef(entryVar),
                        MAP_TYPE,
                        "put",
                        OBJECT_RETURN,
                        withObjectArg(stringLiteral("code")),
                        withObjectArg(
                                callInstance(
                                        localRef(violationVar),
                                        KEKROP_VIOLATION_TYPE,
                                        "code",
                                        STRING_RETURN))));
        loopBody.withStatement(
                callInstance(
                        localRef(entryVar),
                        MAP_TYPE,
                        "put",
                        OBJECT_RETURN,
                        withObjectArg(stringLiteral("field")),
                        withObjectArg(
                                callInstance(
                                        localRef(violationVar),
                                        KEKROP_VIOLATION_TYPE,
                                        "field",
                                        STRING_RETURN))));
        loopBody.withStatement(
                callInstance(
                        localRef(errorsVar),
                        LIST_TYPE,
                        "add",
                        BOOLEAN_RETURN,
                        withObjectArg(localRef(entryVar))));
        reject.withStatement(
                new WhileStatementBuilder()
                        .withCondition(
                                callInstance(
                                        localRef(iteratorVar),
                                        ITERATOR_TYPE,
                                        "hasNext",
                                        BOOLEAN_RETURN))
                        .withBody(loopBody.build())
                        .build());
        reject.withStatement(
                buildErrorBlock(connParam, seq, stringLiteral(MISSING_REQUIRED_REASON), errorsVar)
                        .build());
        reject.withStatement(new ReturnStatementBuilder().build());
        sink.withStatement(
                new IfStatementBuilder()
                        .withCondition(notEmpty)
                        .withThenStatement(reject.build())
                        .build());
    }

    // === onClose: reads the same attachment map onOpen built, no message to parse
    // =========================

    @NotNull
    private static KekropPlainMethod buildOnCloseMethod(
            @NotNull KekropPlainClass snapshot,
            @NotNull KekropPlainClass socketClass,
            @NotNull Map<Recipient, KekropPlainMethod> onCloseByRecipient,
            @NotNull Map<KekropPlainMethod, List<ParamBinding>> bindingsByMethod,
            boolean needsAttachment,
            boolean needsInterceptor) {
        KekropMethodParameter connParam =
                new KekropMethodParameterBuilder("connection", KEKROP_SOCKET_CONNECTION_TYPE)
                        .build();
        KekropPlainMethodBuilder methodBuilder =
                new KekropPlainMethodBuilder("onClose")
                        .withReturnType(VOID_TYPE)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot)
                        .withParameter(connParam);

        Counter seq = new Counter();
        BlockStatementBuilder tryBlock = new BlockStatementBuilder();
        KekropLocalVariable attachmentVar = null;
        if (needsAttachment) {
            attachmentVar =
                    new KekropLocalVariableBuilder("kekropAttachment" + seq.next(), MAP_TYPE)
                            .build();
            tryBlock.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(attachmentVar)
                            .withInitializer(
                                    cast(
                                            MAP_TYPE,
                                            callInstance(
                                                    paramRef(connParam),
                                                    KEKROP_SOCKET_CONNECTION_TYPE,
                                                    "attachment",
                                                    OBJECT_RETURN,
                                                    withObjectArg(frameworkBindingsKey()))))
                            .build());
        }
        KekropLocalVariable interceptorMapVar = null;
        if (needsInterceptor) {
            interceptorMapVar =
                    new KekropLocalVariableBuilder("kekropInterceptorValues" + seq.next(), MAP_TYPE)
                            .build();
            tryBlock.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(interceptorMapVar)
                            .withInitializer(
                                    cast(
                                            MAP_TYPE,
                                            callInstance(
                                                    paramRef(connParam),
                                                    KEKROP_SOCKET_CONNECTION_TYPE,
                                                    "attachment",
                                                    OBJECT_RETURN,
                                                    withObjectArg(frameworkInterceptorKey()))))
                            .build());
        }
        for (Recipient recipient : Recipient.values()) {
            KekropPlainMethod method = onCloseByRecipient.get(recipient);
            if (method == null) {
                continue;
            }
            List<KekropExpression> args =
                    buildAttachmentArgs(
                            bindingsByMethod.get(method),
                            connParam,
                            null,
                            attachmentVar,
                            interceptorMapVar);
            KekropExpression invocation = buildStaticCall(socketClass, method, args);
            emitInvocation(tryBlock, connParam, invocation, method, recipient, seq);
        }
        methodBuilder.withStatement(wrapInTryCatch(tryBlock, connParam, seq));
        return methodBuilder.build();
    }

    @NotNull
    private static List<KekropExpression> buildAttachmentArgs(
            @NotNull List<ParamBinding> bindings,
            @NotNull KekropMethodParameter connParam,
            @Nullable KekropMethodParameter messageParam,
            @Nullable KekropLocalVariable attachmentVar,
            @Nullable KekropLocalVariable interceptorMapVar) {
        List<KekropExpression> args = new ArrayList<>();
        for (ParamBinding binding : bindings) {
            switch (binding.kind()) {
                case CONNECTION -> args.add(paramRef(connParam));
                // attachmentVar is non-null by construction here: the caller only reaches a
                // CLIENT_IP or
                // GROUP-kind binding when it already created the attachment map for it.
                case CLIENT_IP ->
                        args.add(
                                cast(
                                        STRING_TYPE,
                                        callInstance(
                                                localRef(
                                                        Objects.requireNonNull(
                                                                attachmentVar,
                                                                "attachmentVar must be set whenever a CLIENT_IP-kind binding is present")),
                                                MAP_TYPE,
                                                "get",
                                                OBJECT_RETURN,
                                                withObjectArg(
                                                        stringLiteral(CLIENT_IP_ATTACHMENT_KEY)))));
                case GROUP -> {
                    // groupQName is always set on a GROUP-kind binding.
                    String groupQName =
                            Objects.requireNonNull(
                                    binding.groupQName(),
                                    "groupQName must be set on a GROUP-kind binding");
                    KekropLocalVariable attachment =
                            Objects.requireNonNull(
                                    attachmentVar,
                                    "attachmentVar must be set whenever a GROUP-kind binding is present");
                    KekropComplexType ifaceType = complexType(groupQName);
                    args.add(
                            cast(
                                    ifaceType,
                                    callInstance(
                                            localRef(attachment),
                                            MAP_TYPE,
                                            "get",
                                            OBJECT_RETURN,
                                            withObjectArg(stringLiteral(groupQName)))));
                }
                case INTERCEPTOR ->
                        args.add(interceptorValueExpression(binding, interceptorMapVar));
                case MESSAGE_DTO -> {
                    // messageParam is always set on an @OnMessage callback, the only place a
                    // MESSAGE_DTO
                    // binding can occur.
                    KekropMethodParameter message =
                            Objects.requireNonNull(
                                    messageParam,
                                    "messageParam must be set whenever a MESSAGE_DTO-kind binding is present");
                    KekropComplexType dtoType = (KekropComplexType) binding.parameter().getType();
                    KekropExpression parseCall =
                            new ExternalMethodInvocationExpressionBuilder()
                                    .withTarget(null)
                                    .withOwnerType(KEKROP_JSON_TYPE)
                                    .withMethodName("readValue")
                                    .withReturnType(OBJECT_RETURN)
                                    .withParameterType(STRING_TYPE)
                                    .withParameterType(CLASS_TYPE)
                                    .withArgument(paramRef(message))
                                    .withArgument(
                                            new ClassLiteralExpressionBuilder()
                                                    .withType(dtoType)
                                                    .build())
                                    .build();
                    args.add(cast(dtoType, parseCall));
                }
            }
        }
        return args;
    }

    // === invocation + send (void, or no recipient, sends nothing) =============

    @NotNull
    private static KekropExpression buildStaticCall(
            @NotNull KekropPlainClass socketClass,
            @NotNull KekropPlainMethod method,
            @NotNull List<KekropExpression> args) {
        KekropComplexType ownerType = complexType(socketClass.getQName());
        ExternalMethodInvocationExpressionBuilder invocationBuilder =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(ownerType)
                        .withMethodName(method.getName())
                        .withReturnType(method.getReturnType());
        int i = 0;
        for (KekropMethodParameter parameter : method.getParameterList()) {
            invocationBuilder.withParameterType(parameter.getType());
            invocationBuilder.withArgument(args.get(i++));
        }
        return invocationBuilder.build();
    }

    private static void emitInvocation(
            @NotNull BlockStatementBuilder sink,
            @NotNull KekropMethodParameter connParam,
            @NotNull KekropExpression invocation,
            @NotNull KekropPlainMethod method,
            @NotNull Recipient recipient,
            @NotNull Counter seq) {
        if (recipient == Recipient.NONE || isVoid(method.getReturnType())) {
            sink.withStatement(invocation);
            return;
        }
        KekropType declared = method.getReturnType().getType();
        if (!(declared instanceof KekropComplexType declaredType)) {
            throw new RouteTableException(
                    "socket callback "
                            + method.getName()
                            + "(): a primitive return type ('"
                            + declared.getName()
                            + "') has no runtime send support yet — return a wrapper type or a DTO"
                            + " instead");
        }
        KekropLocalVariable resultVar =
                new KekropLocalVariableBuilder("kekropResult" + seq.next(), declaredType).build();
        sink.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(resultVar)
                        .withInitializer(invocation)
                        .build());
        if (recipient == Recipient.SENDER) {
            sink.withStatement(
                    callInstance(
                            paramRef(connParam),
                            KEKROP_SOCKET_CONNECTION_TYPE,
                            "send",
                            VOID_RETURN,
                            withObjectArg(localRef(resultVar))));
        } else {
            KekropExpression addressStr =
                    callInstance(
                            paramRef(connParam),
                            KEKROP_SOCKET_CONNECTION_TYPE,
                            "address",
                            STRING_RETURN);
            KekropExpression handle =
                    new ExternalMethodInvocationExpressionBuilder()
                            .withTarget(null)
                            .withOwnerType(KEKROP_WEB_TYPE)
                            .withMethodName("address")
                            .withReturnType(returnTypeOf(KEKROP_SOCKET_ADDRESS_TYPE))
                            .withParameterType(STRING_TYPE)
                            .withArgument(addressStr)
                            .build();
            sink.withStatement(
                    callInstance(
                            handle,
                            KEKROP_SOCKET_ADDRESS_TYPE,
                            "send",
                            VOID_RETURN,
                            withObjectArg(localRef(resultVar))));
        }
    }

    private static boolean isVoid(@NotNull KekropReturnType returnType) {
        KekropType type = returnType.getType();
        return type instanceof org.kekrop.model.ast.type.simple.KekropSimpleType simple
                && simple.is(SimpleTypeEnum.VOID);
    }

    // === the error contract: connection.send({"type":"error","reason":...}), connection stays open
    // =======

    @NotNull
    private static KekropStatement wrapInTryCatch(
            @NotNull BlockStatementBuilder tryBlock,
            @NotNull KekropMethodParameter connParam,
            @NotNull Counter seq) {
        String caughtName = "kekropCaught" + seq.next();
        KekropLocalVariable caughtVar =
                new KekropLocalVariableBuilder(caughtName, EXCEPTION_TYPE).build();
        return new TryStatementBuilder()
                .withTryBlock(tryBlock.build())
                .withCatchClause(
                        KekropTypeList.of(EXCEPTION_TYPE),
                        caughtName,
                        buildErrorBlockFromException(connParam, caughtVar, seq).build())
                .build();
    }

    @NotNull
    private static BlockStatementBuilder buildErrorBlockFromException(
            @NotNull KekropMethodParameter connParam,
            @NotNull KekropLocalVariable caughtVar,
            @NotNull Counter seq) {
        KekropExpression reason =
                callInstance(localRef(caughtVar), THROWABLE_TYPE, "getMessage", STRING_RETURN);
        return buildErrorBlock(connParam, seq, reason);
    }

    @NotNull
    private static KekropStatement buildSendErrorMessageStatement(
            @NotNull KekropMethodParameter connParam,
            @NotNull Counter seq,
            @NotNull String reason) {
        return buildErrorBlock(connParam, seq, stringLiteral(reason)).build();
    }

    @NotNull
    private static BlockStatementBuilder buildErrorBlock(
            @NotNull KekropMethodParameter connParam,
            @NotNull Counter seq,
            @NotNull KekropExpression reasonExpression) {
        return buildErrorBlock(connParam, seq, reasonExpression, null);
    }

    /**
     * Sends the error frame {@code {"type":"error","reason":...}} to the connection, with an {@code errors}
     * member added only for a message missing required members (WEB-HANDLER-SOCKET-14).
     *
     * @param connParam        the generated {@code onMessage} connection parameter, never {@code null}
     * @param seq              numbers the generated local variables, never {@code null}
     * @param reasonExpression the {@code reason} text, never {@code null}
     * @param errorsVar        the local list of {@code {code, field}} maps to send as {@code errors}; every
     *                         other frame passes {@code null} and carries none
     * @return the block that builds and sends the frame, never {@code null}
     */
    @NotNull
    private static BlockStatementBuilder buildErrorBlock(
            @NotNull KekropMethodParameter connParam,
            @NotNull Counter seq,
            @NotNull KekropExpression reasonExpression,
            @Nullable KekropLocalVariable errorsVar) {
        BlockStatementBuilder block = new BlockStatementBuilder();
        KekropLocalVariable errMapVar =
                new KekropLocalVariableBuilder("kekropError" + seq.next(), HASH_MAP_TYPE).build();
        block.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(errMapVar)
                        .withInitializer(new NewExpressionBuilder().withType(HASH_MAP_TYPE).build())
                        .build());
        block.withStatement(
                callInstance(
                        localRef(errMapVar),
                        MAP_TYPE,
                        "put",
                        OBJECT_RETURN,
                        withObjectArg(stringLiteral("type")),
                        withObjectArg(stringLiteral("error"))));
        block.withStatement(
                callInstance(
                        localRef(errMapVar),
                        MAP_TYPE,
                        "put",
                        OBJECT_RETURN,
                        withObjectArg(stringLiteral("reason")),
                        withObjectArg(reasonExpression)));
        if (errorsVar != null) {
            block.withStatement(
                    callInstance(
                            localRef(errMapVar),
                            MAP_TYPE,
                            "put",
                            OBJECT_RETURN,
                            withObjectArg(stringLiteral("errors")),
                            withObjectArg(localRef(errorsVar))));
        }
        block.withStatement(
                callInstance(
                        paramRef(connParam),
                        KEKROP_SOCKET_CONNECTION_TYPE,
                        "send",
                        VOID_RETURN,
                        withObjectArg(localRef(errMapVar))));
        return block;
    }

    // === annotation-map helpers (small generic utilities — deliberately NOT reused from
    // RouteTableBuilder,
    // whose own copies are private; duplicating a five-line lookup carries none of the drift risk a
    // business rule like group composition or key derivation would)
    // =======================================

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

    // === the framework's reserved attachment key (migrating this generator off the legacy
    // single-argument attach(Object)/attachment() pair)
    // ====================================================

    /**
     * {@code KekropSocketConnection.FRAMEWORK_BINDINGS_KEY} as a generated-code expression — referenced
     * by NAME only, like every other external type/member this generator touches (WEB-HANDLER-CLASSPATH-2):
     * a synthetic {@code public static final Object} field
     * description qualified by a {@link StaticClassReferenceBuilder} to {@link
     * #KEKROP_SOCKET_CONNECTION_TYPE}, never a real Java import or a resolved class model. The write
     * side ({@code kekrop-bytecode}'s {@code FieldAccess}) only ever reads the owner type, the field's own
     * name and its erased descriptor off a static field access — it never needs the real declaring
     * class read at all, exactly the same "referenced by name only" shape {@link
     * ExternalMethodInvocationExpressionBuilder} already gives this generator for a method call.
     *
     * @return {@code KekropSocketConnection.FRAMEWORK_BINDINGS_KEY} as a field-access expression
     */
    @NotNull
    private static KekropExpression frameworkBindingsKey() {
        KekropClassField key =
                new KekropClassFieldBuilder(FRAMEWORK_BINDINGS_KEY_FIELD_NAME, OBJECT_TYPE)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withModifier(KekropModifier.FINAL)
                        .build();
        return new FieldAccessorExpressionBuilder()
                .withTarget(
                        new StaticClassReferenceBuilder()
                                .withType(KEKROP_SOCKET_CONNECTION_TYPE)
                                .build())
                .withField(key)
                .build();
    }

    /** {@code KekropSocketConnection.FRAMEWORK_INTERCEPTOR_KEY} as a generated-code expression —
     * the sibling of {@link #frameworkBindingsKey()}, referenced by NAME only for the identical
     * reason; the connect-time interceptor values a generated {@code onConnect} produces are read
     * back under THIS key, never {@link #FRAMEWORK_BINDINGS_KEY_FIELD_NAME}.
     *
     * @return {@code KekropSocketConnection.FRAMEWORK_INTERCEPTOR_KEY} as a field-access expression
     */
    @NotNull
    private static KekropExpression frameworkInterceptorKey() {
        KekropClassField key =
                new KekropClassFieldBuilder(FRAMEWORK_INTERCEPTOR_KEY_FIELD_NAME, OBJECT_TYPE)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withModifier(KekropModifier.FINAL)
                        .build();
        return new FieldAccessorExpressionBuilder()
                .withTarget(
                        new StaticClassReferenceBuilder()
                                .withType(KEKROP_SOCKET_CONNECTION_TYPE)
                                .build())
                .withField(key)
                .build();
    }

    // === small AST-builder helpers (duplicated from DispatcherGenerator's own identically-shaped
    // private
    // helpers — pure node-factory glue, not a rule that could silently drift, so kept local rather
    // than
    // widening that class's own visibility for a one-module-internal reuse)
    // ================================

    @NotNull
    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @NotNull
    private static KekropReturnType returnTypeOf(@NotNull KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }

    @NotNull
    private static KekropExpression paramRef(@NotNull KekropMethodParameter parameter) {
        return new MethodParameterReferenceExpressionBuilder()
                .withMethodParameter(parameter)
                .build();
    }

    @NotNull
    private static KekropExpression localRef(@NotNull KekropLocalVariable variable) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(variable).build();
    }

    @NotNull
    private static KekropExpression cast(
            @NotNull KekropComplexType type, @NotNull KekropExpression expression) {
        return new CastExpressionBuilder().withType(type).withExpression(expression).build();
    }

    @NotNull
    private static KekropExpression stringLiteral(@NotNull String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
    }

    /** One (parameter type, argument expression) pair for {@link #callInstance}'s varargs form. */
    private record ArgSpec(@NotNull KekropType parameterType, @NotNull KekropExpression argument) {}

    @NotNull
    private static ArgSpec withObjectArg(@NotNull KekropExpression expression) {
        return new ArgSpec(OBJECT_TYPE, expression);
    }

    @NotNull
    private static ArgSpec withStringArg(@NotNull KekropExpression expression) {
        return new ArgSpec(STRING_TYPE, expression);
    }

    @NotNull
    private static KekropExpression callInstance(
            @Nullable KekropExpression target,
            @NotNull KekropComplexType ownerType,
            @NotNull String methodName,
            @NotNull KekropReturnType returnType,
            @NotNull ArgSpec... args) {
        ExternalMethodInvocationExpressionBuilder invocationBuilder =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(target)
                        .withOwnerType(ownerType)
                        .withMethodName(methodName)
                        .withReturnType(returnType);
        for (ArgSpec arg : args) {
            invocationBuilder.withParameterType(arg.parameterType()).withArgument(arg.argument());
        }
        return invocationBuilder.build();
    }

    /** A single mutable counter, threaded through this generator's helpers so every synthetic local
     * variable name is unique within one generated method, however many bindings/labels it carries. */
    private static final class Counter {
        private int value;

        int next() {
            return value++;
        }
    }
}
