package org.kekrop.web.handler.route;

import java.util.ArrayList;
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
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.cast.CastExpressionBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.class_.ClassLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReferenceBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializerBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.if_.IfStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder;
import org.kekrop.model.ast.statement.try_.TryStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.statement.while_.WhileStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.list.KekropTypeList;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType;
import org.kekrop.model.ast.typearg.KekropTypeArgument;

/**
 * Generates the dispatcher/registrar pair for one controller and ONE HTTP verb
 * (WEB-HANDLER-CLASSPATH-6): the consumer's own class is never touched — a controller
 * method body is opaque, and its methods are now {@code static} (WEB-HANDLER-ROUTETABLE-5),
 * so codegen never instantiates the controller at all, it only calls its
 * static methods directly.
 *
 * <p><b>One dispatcher class per (controller x verb x declaring method)</b>, gathered under one
 * registrar class per (controller x verb) that implements {@code KekropWebRouteRegistrar} DIRECTLY —
 * never through an intermediate type, since the plugin's post-run scan reads only a class's
 * own declared interfaces. Naming is derived from the controller's own
 * qualified name plus the verb (collision-free by construction, mirroring the per-entity registrar
 * precedent); a controller declaring TWO OR MORE methods under the same verb (e.g. two {@code @Get}
 * methods at different paths) is served by one registrar registering one dispatcher instance per
 * distinct method, never a single dispatcher branching internally on the request path — the engine
 * invokes the per-verb {@code Handler} once per class, so this generator sees every method
 * of the controller carrying its verb in one pass and can emit one dispatcher per method directly.
 *
 * <p><b>The aggregated {@code META-INF/services} file is written by {@code kekrop-maven-plugin}</b>
 * (WEB-HANDLER-CLASSPATH-7); this generator neither writes nor simulates it.
 *
 * <p><b>Response rules:</b> the success status and the {@code null} rule are
 * WEB-HANDLER-DISPATCHER-8, a returned {@code Response<T>} is unwrapped per WEB-HANDLER-DISPATCHER-6, and a
 * thrown exception recognized through its build-time-read {@code @StatusCode} is mapped with the same
 * superclass walk as {@link RouteTableBuilder#resolveStatusCode} (WEB-HANDLER-DISPATCHER-9). A declared
 * exception that is not a {@code KekropWebException} and resolves to 500 gets no catch clause
 * (WEB-HANDLER-DISPATCHER-10); a {@code KekropWebException} resolving to 500 does, to copy its headers
 * (WEB-HANDLER-ERRORHEADERS-3). {@code KekropBadRequestException} is always caught as the backstop of
 * WEB-HANDLER-DISPATCHER-11.
 *
 * <p><b>Bound values are validated eagerly, per stage</b> (WEB-HANDLER-VALIDATION-1,
 * WEB-HANDLER-VALIDATION-3, WEB-HANDLER-VALIDATION-4); the {@code PageQuery} range check joins the route
 * method's own stage only (WEB-HANDLER-PAGEQUERY-1).
 *
 * <p><b>A multipart {@code @Body} and a {@code DownloadFile} return are bound</b>
 * (WEB-HANDLER-MULTIPART-1, WEB-HANDLER-MULTIPART-2). The {@code KekropWebConfig} the multipart parse
 * enforces is {@code request.config()}, the live config of the accepting server; the 415/413/400 mapping
 * and the size checks live in {@code kekrop-web-core}. The generated {@code handle} never catches the 413
 * exception: it propagates to
 * {@code RequestDispatchHandler}, which answers 413 and counts the rejection.
 */
final class DispatcherGenerator {

    // === external qualified names — referenced by NAME only, never a real Java import of the
    // runtime
    // types (WEB-HANDLER-CLASSPATH-2: this module depends on kekrop-web, never kekrop-web-core)
    // ========================

    private static final String KEKROP_WEB_HANDLER_QNAME =
            "org.kekrop.web.core.server.KekropWebHandler";
    private static final String KEKROP_WEB_ROUTE_REGISTRAR_QNAME =
            "org.kekrop.web.core.server.KekropWebRouteRegistrar";
    private static final String KEKROP_WEB_REQUEST_QNAME =
            "org.kekrop.web.core.server.KekropWebRequest";
    private static final String KEKROP_WEB_RESPONSE_QNAME =
            "org.kekrop.web.core.server.KekropWebResponse";
    private static final String ROUTE_TABLE_BUILDER_QNAME =
            "org.kekrop.web.core.route.RouteTable$Builder";
    private static final String CORE_HTTP_VERB_QNAME = "org.kekrop.web.core.route.HttpVerb";
    private static final String PROBLEM_DETAILS_QNAME =
            "org.kekrop.web.core.problem.ProblemDetails";
    private static final String KEKROP_JSON_QNAME = "org.kekrop.web.core.json.KekropJson";
    static final String KEKROP_WEB_EXCEPTION_QNAME = "org.kekrop.web.KekropWebException";
    private static final String COLLECTIONS_QNAME = "java.util.Collections";
    private static final String KEKROP_BAD_REQUEST_EXCEPTION_QNAME =
            "org.kekrop.web.KekropBadRequestException";
    private static final String KEKROP_VALUE_PARSE_EXCEPTION_QNAME =
            "org.kekrop.web.core.parse.KekropValueParseException";
    private static final String KEKROP_JSON_PARSE_EXCEPTION_QNAME =
            "org.kekrop.web.core.json.KekropJsonParseException";
    private static final String KEKROP_MULTIPART_PARSE_EXCEPTION_QNAME =
            "org.kekrop.web.core.multipart.KekropMultipartParseException";
    private static final String RESPONSE_QNAME = "org.kekrop.web.Response";
    private static final String DOWNLOAD_FILE_QNAME = "org.kekrop.web.DownloadFile";
    private static final String BODY_QNAME = "org.kekrop.web.Body";
    private static final String CLIENT_IP_QNAME = "org.kekrop.web.ClientIp";
    private static final String BEFORE_METHOD_NAME = "before";
    private static final String UPLOADED_FILE_QNAME = "org.kekrop.web.UploadedFile";
    private static final String MULTIPART_PARSER_QNAME =
            "org.kekrop.web.core.multipart.MultipartParser";
    private static final String MULTIPART_FORM_DATA_QNAME =
            "org.kekrop.web.core.multipart.MultipartFormData";
    private static final String KEKROP_WEB_CONFIG_QNAME =
            "org.kekrop.web.core.config.KekropWebConfig";
    private static final String KEKROP_UNSUPPORTED_MEDIA_TYPE_EXCEPTION_QNAME =
            "org.kekrop.web.core.multipart.KekropUnsupportedMediaTypeException";
    private static final String KEKROP_PAYLOAD_TOO_LARGE_EXCEPTION_QNAME =
            "org.kekrop.web.core.multipart.KekropPayloadTooLargeException";
    // (D6): the runtime validity check a PageQuery-composing @QueryGroup's own
    // bound page/size must be checked against before the route method runs — never referenced as a
    // real
    // Java import (WEB-HANDLER-CLASSPATH-2: this module depends on kekrop-web, never
    // kekrop-web-core).
    private static final String PAGE_QUERY_VALIDATOR_QNAME =
            "org.kekrop.web.core.problem.PageQueryValidator";
    private static final String PARAMETER_PROBLEM_QNAME =
            "org.kekrop.web.core.problem.ParameterProblem";
    private static final String VALIDATABLE_GROUP_QNAME =
            "org.kekrop.web.core.parse.ValidatableGroup";
    private static final String PAGE_QUERY_QNAME = "org.kekrop.web.PageQuery";
    private static final String ARRAY_LIST_QNAME = "java.util.ArrayList";

    // @Idempotent (WEB-HANDLER-IDEMPOTENT-*): the store and the module accessor live in
    // kekrop-web-idempotency, the capture in kekrop-web-core — all referenced by NAME only.
    private static final String IDEMPOTENCY_STORE_QNAME =
            "org.kekrop.web.idempotency.KekropIdempotencyStore";
    private static final String IDEMPOTENCY_MODULE_QNAME =
            "org.kekrop.web.idempotency.KekropIdempotencyModule";
    private static final String IDEMPOTENT_RESPONSE_QNAME =
            "org.kekrop.web.idempotency.IdempotentResponse";
    private static final List<String> IDEMPOTENCY_EXCEPTION_QNAMES =
            List.of(
                    "org.kekrop.web.idempotency.KekropIdempotencyInProgressException",
                    "org.kekrop.web.idempotency.KekropIdempotencyKeyReusedException",
                    "org.kekrop.web.idempotency.KekropIdempotencyCookieException");
    private static final String RESPONSE_CAPTURE_QNAME =
            "org.kekrop.web.core.server.ResponseCapture";
    private static final String IDEMPOTENCY_SCOPE_QNAME = "org.kekrop.web.IdempotencyScope";
    private static final String SUPPLIER_QNAME = "java.util.function.Supplier";
    private static final String UUID_QNAME = "java.util.UUID";
    private static final String DURATION_QNAME = "java.time.Duration";
    private static final String LINKED_HASH_MAP_QNAME = "java.util.LinkedHashMap";
    private static final String PATTERN_QNAME = "java.util.regex.Pattern";
    private static final String MATCHER_QNAME = "java.util.regex.Matcher";

    /** The request header of the key, lower-cased as {@code KekropWebRequest#header} matches it. */
    private static final String IDEMPOTENCY_KEY_HEADER = "idempotency-key";

    /** A UUID of version 4 and the RFC 4122 variant in its 8-4-4-4-12 form, either letter case. */
    private static final String UUID_V4_REGEX =
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}";

    private static final KekropComplexType IDEMPOTENCY_STORE_TYPE =
            complexType(IDEMPOTENCY_STORE_QNAME);
    private static final KekropComplexType IDEMPOTENCY_MODULE_TYPE =
            complexType(IDEMPOTENCY_MODULE_QNAME);
    private static final KekropComplexType IDEMPOTENT_RESPONSE_TYPE =
            complexType(IDEMPOTENT_RESPONSE_QNAME);
    private static final KekropComplexType RESPONSE_CAPTURE_TYPE =
            complexType(RESPONSE_CAPTURE_QNAME);
    private static final KekropComplexType IDEMPOTENCY_SCOPE_TYPE =
            complexType(IDEMPOTENCY_SCOPE_QNAME);
    private static final KekropComplexType SUPPLIER_TYPE = complexType(SUPPLIER_QNAME);
    private static final KekropComplexType UUID_TYPE = complexType(UUID_QNAME);
    private static final KekropComplexType DURATION_TYPE = complexType(DURATION_QNAME);
    private static final KekropComplexType LINKED_HASH_MAP_TYPE =
            complexType(LINKED_HASH_MAP_QNAME);
    private static final KekropComplexType PATTERN_TYPE = complexType(PATTERN_QNAME);
    private static final KekropComplexType MATCHER_TYPE = complexType(MATCHER_QNAME);

    private static final String MAP_QNAME = "java.util.Map";
    private static final String HASH_MAP_QNAME = "java.util.HashMap";
    private static final String LIST_QNAME = "java.util.List";
    private static final String SET_QNAME = "java.util.Set";
    private static final String HASH_SET_QNAME = "java.util.HashSet";
    private static final String ITERATOR_QNAME = "java.util.Iterator";
    private static final String OBJECT_QNAME = "java.lang.Object";
    private static final String STRING_QNAME = "java.lang.String";
    private static final String LONG_WRAPPER_QNAME = "java.lang.Long";
    private static final String INPUT_STREAM_QNAME = "java.io.InputStream";
    private static final String CLASS_QNAME = "java.lang.Class";
    private static final String EXCEPTION_QNAME = "java.lang.Exception";
    private static final String THROWABLE_QNAME = "java.lang.Throwable";

    private static final KekropComplexType KEKROP_WEB_HANDLER_TYPE =
            complexType(KEKROP_WEB_HANDLER_QNAME);
    private static final KekropComplexType KEKROP_WEB_ROUTE_REGISTRAR_TYPE =
            complexType(KEKROP_WEB_ROUTE_REGISTRAR_QNAME);
    private static final KekropComplexType KEKROP_WEB_REQUEST_TYPE =
            complexType(KEKROP_WEB_REQUEST_QNAME);
    private static final KekropComplexType KEKROP_WEB_RESPONSE_TYPE =
            complexType(KEKROP_WEB_RESPONSE_QNAME);
    private static final KekropComplexType ROUTE_TABLE_BUILDER_TYPE =
            complexType(ROUTE_TABLE_BUILDER_QNAME);
    private static final KekropComplexType CORE_HTTP_VERB_TYPE = complexType(CORE_HTTP_VERB_QNAME);
    private static final KekropComplexType PROBLEM_DETAILS_TYPE =
            complexType(PROBLEM_DETAILS_QNAME);
    private static final KekropComplexType KEKROP_JSON_TYPE = complexType(KEKROP_JSON_QNAME);
    private static final KekropComplexType KEKROP_WEB_EXCEPTION_TYPE =
            complexType(KEKROP_WEB_EXCEPTION_QNAME);
    private static final KekropComplexType ILLEGAL_STATE_EXCEPTION_TYPE =
            complexType("java.lang.IllegalStateException");
    private static final KekropComplexType COLLECTIONS_TYPE = complexType(COLLECTIONS_QNAME);
    private static final KekropComplexType KEKROP_BAD_REQUEST_EXCEPTION_TYPE =
            complexType(KEKROP_BAD_REQUEST_EXCEPTION_QNAME);
    private static final KekropComplexType KEKROP_VALUE_PARSE_EXCEPTION_TYPE =
            complexType(KEKROP_VALUE_PARSE_EXCEPTION_QNAME);
    private static final KekropComplexType KEKROP_JSON_PARSE_EXCEPTION_TYPE =
            complexType(KEKROP_JSON_PARSE_EXCEPTION_QNAME);
    private static final KekropComplexType KEKROP_MULTIPART_PARSE_EXCEPTION_TYPE =
            complexType(KEKROP_MULTIPART_PARSE_EXCEPTION_QNAME);
    private static final KekropComplexType DOWNLOAD_FILE_TYPE = complexType(DOWNLOAD_FILE_QNAME);
    private static final KekropComplexType MULTIPART_PARSER_TYPE =
            complexType(MULTIPART_PARSER_QNAME);
    private static final KekropComplexType MULTIPART_FORM_DATA_TYPE =
            complexType(MULTIPART_FORM_DATA_QNAME);
    private static final KekropComplexType KEKROP_WEB_CONFIG_TYPE =
            complexType(KEKROP_WEB_CONFIG_QNAME);
    private static final KekropComplexType KEKROP_UNSUPPORTED_MEDIA_TYPE_EXCEPTION_TYPE =
            complexType(KEKROP_UNSUPPORTED_MEDIA_TYPE_EXCEPTION_QNAME);
    private static final KekropComplexType KEKROP_PAYLOAD_TOO_LARGE_EXCEPTION_TYPE =
            complexType(KEKROP_PAYLOAD_TOO_LARGE_EXCEPTION_QNAME);
    private static final KekropComplexType UPLOADED_FILE_TYPE = complexType(UPLOADED_FILE_QNAME);
    private static final KekropComplexType PAGE_QUERY_VALIDATOR_TYPE =
            complexType(PAGE_QUERY_VALIDATOR_QNAME);
    private static final KekropComplexType PARAMETER_PROBLEM_TYPE =
            complexType(PARAMETER_PROBLEM_QNAME);
    private static final KekropComplexType BODY_PROBLEM_TYPE =
            complexType("org.kekrop.web.core.problem.BodyProblem");
    private static final KekropComplexType VALIDATABLE_GROUP_TYPE =
            complexType(VALIDATABLE_GROUP_QNAME);
    private static final KekropComplexType PAGE_QUERY_TYPE = complexType(PAGE_QUERY_QNAME);
    private static final KekropComplexType ARRAY_LIST_TYPE = complexType(ARRAY_LIST_QNAME);

    private static final KekropComplexType MAP_TYPE = complexType(MAP_QNAME);
    private static final KekropComplexType HASH_MAP_TYPE = complexType(HASH_MAP_QNAME);
    private static final KekropComplexType LIST_TYPE = complexType(LIST_QNAME);
    private static final KekropComplexType SET_TYPE = complexType(SET_QNAME);
    private static final KekropComplexType HASH_SET_TYPE = complexType(HASH_SET_QNAME);
    private static final KekropComplexType ITERATOR_TYPE = complexType(ITERATOR_QNAME);
    private static final KekropComplexType OBJECT_TYPE = complexType(OBJECT_QNAME);
    private static final KekropComplexType STRING_TYPE = complexType(STRING_QNAME);
    private static final KekropComplexType LONG_WRAPPER_TYPE = complexType(LONG_WRAPPER_QNAME);
    private static final KekropComplexType INPUT_STREAM_TYPE = complexType(INPUT_STREAM_QNAME);
    private static final KekropComplexType CLASS_TYPE = complexType(CLASS_QNAME);
    private static final KekropComplexType EXCEPTION_TYPE = complexType(EXCEPTION_QNAME);
    private static final KekropComplexType THROWABLE_TYPE = complexType(THROWABLE_QNAME);

    private static final KekropType BYTE_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.BYTE).build();
    private static final KekropType BYTE_ARRAY_TYPE =
            new KekropArrayTypeBuilder().withType(BYTE_PRIMITIVE_TYPE).build();
    private static final KekropType VOID_TYPE =
            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build();
    private static final KekropType BOOLEAN_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.BOOLEAN).build();
    private static final KekropType INT_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    private static final KekropType LONG_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.LONG).build();

    private static final KekropReturnType STRING_RETURN = returnTypeOf(STRING_TYPE);
    private static final KekropReturnType LONG_WRAPPER_RETURN = returnTypeOf(LONG_WRAPPER_TYPE);
    private static final KekropReturnType OBJECT_RETURN = returnTypeOf(OBJECT_TYPE);
    private static final KekropReturnType MAP_RETURN = returnTypeOf(MAP_TYPE);
    private static final KekropReturnType LIST_RETURN = returnTypeOf(LIST_TYPE);
    private static final KekropReturnType SET_RETURN = returnTypeOf(SET_TYPE);
    private static final KekropReturnType ITERATOR_RETURN = returnTypeOf(ITERATOR_TYPE);
    private static final KekropReturnType BOOLEAN_RETURN = returnTypeOf(BOOLEAN_PRIMITIVE_TYPE);
    private static final KekropReturnType INPUT_STREAM_RETURN = returnTypeOf(INPUT_STREAM_TYPE);
    private static final KekropReturnType BYTE_ARRAY_RETURN = returnTypeOf(BYTE_ARRAY_TYPE);
    private static final KekropReturnType ROUTE_TABLE_BUILDER_RETURN =
            returnTypeOf(ROUTE_TABLE_BUILDER_TYPE);
    private static final KekropReturnType VOID_RETURN = returnTypeOf(VOID_TYPE);
    private static final KekropReturnType MULTIPART_FORM_DATA_RETURN =
            returnTypeOf(MULTIPART_FORM_DATA_TYPE);
    private static final KekropReturnType UPLOADED_FILE_RETURN = returnTypeOf(UPLOADED_FILE_TYPE);
    private static final KekropReturnType KEKROP_WEB_CONFIG_RETURN =
            returnTypeOf(KEKROP_WEB_CONFIG_TYPE);
    private static final KekropReturnType INT_RETURN = returnTypeOf(INT_PRIMITIVE_TYPE);

    private DispatcherGenerator() {}

    /**
     * Refuses a route whose request bodies (its own and its interceptors') or declared response bodies reach a
     * type the mapper can never bind (WEB-HANDLER-BODYTYPES-5, -6). A multipart body and a download have their
     * own rules. The success type and each refusal record are judged as responses.
     *
     * @param controller   the route's class, never {@code null}
     * @param method       the route method, never {@code null}
     * @param interceptors the interceptors that apply to the route, never {@code null}
     * @param returnInfo   the route's declared success type, never {@code null}
     * @param refusals     the refusal records of an {@code Outcome} route, never {@code null}; empty otherwise
     * @param resolver     resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @throws RouteTableException when a body reaches a type the mapper can never read or write
     */
    private static void checkBodyTypes(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull List<RouteTableBuilder.InterceptorApplication> interceptors,
            @NotNull RouteTableBuilder.ReturnInfo returnInfo,
            @NotNull List<OutcomeSupport.Refusal> refusals,
            @NotNull Function<String, KekropClass<?>> resolver) {
        String site = RouteTableBuilder.routeSite(controller, method);
        checkRequestBody(site, method, resolver);
        for (RouteTableBuilder.InterceptorApplication application : interceptors) {
            checkRequestBody(
                    site + " interceptor " + application.interceptorClass().getQName(),
                    application.beforeMethod(),
                    resolver);
        }
        KekropType success = returnInfo.type();
        if (success != null && !"org.kekrop.web.DownloadFile".equals(success.getName())) {
            BodyTypeRefusals.checkResponse(site, success, resolver);
        }
        for (OutcomeSupport.Refusal refusal : refusals) {
            BodyTypeRefusals.checkRefusal(site, refusal.qName(), resolver);
        }
    }

    /**
     * Judges the non-multipart {@code @Body} parameter of a route method or an interceptor's {@code before}.
     *
     * @param site     what binds the body, named in the failure, never {@code null}
     * @param method   the method whose parameters are looked at, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @throws RouteTableException when the body reaches a type the mapper can never read
     */
    private static void checkRequestBody(
            @NotNull String site,
            @NotNull KekropPlainMethod method,
            @NotNull Function<String, KekropClass<?>> resolver) {
        for (KekropMethodParameter parameter : method.getParameterList()) {
            if (JacksonNames.find(parameter.getAnnotationMap(), "org.kekrop.web.Body") != null
                    && !OpenApiFragmentGenerator.isMultipart(
                            parameter.getType().getName(), resolver)) {
                BodyTypeRefusals.checkRequest(site, parameter.getType(), resolver);
            }
        }
    }

    /**
     * Generates every dispatcher/registrar this controller needs for {@code verb}, if it declares at
     * least one method carrying that verb. A no-op when it declares none (the same defensive shape
     * {@link OpenApiFragmentGenerator#generate} uses).
     *
     * @param ctx  the mediator for the class currently being handled, never {@code null}
     * @param verb the HTTP verb this dispatch's own {@code Handler} owns, never {@code null}
     */
    static void generate(@NotNull Context ctx, @NotNull HttpVerb verb) {
        KekropClass<?> current = ctx.currentClass();
        if (!(current instanceof KekropPlainClass controller)) {
            return;
        }
        Function<String, KekropClass<?>> resolver =
                qName -> OpenApiFragmentGenerator.resolveOrNull(ctx, qName);
        String consumerPackage = packageOf(controller.getQName());
        String routePrefix = RouteTableBuilder.readRoutePrefix(controller);

        Map<String, MethodRoutes> byMethod = new LinkedHashMap<>();
        for (KekropPlainMethod method : controller.getDeclaredMethods()) {
            List<String> rawPaths = RouteTableBuilder.verbOccurrences(method, verb);
            if (rawPaths.isEmpty()) {
                continue;
            }
            RouteTableBuilder.checkHandlerMethodIsStatic(controller, method);
            RouteTableBuilder.checkConditionalGet(controller, method, verb);
            if (byMethod.containsKey(method.getName())) {
                // A silent Map#put overwrite here would be the identical "silent and
                // undiscoverable"
                // failure mode the D1 decision names for two handlers colliding on one
                // dispatcher class — just moved from discovery time to generation time: one of the
                // two
                // overloaded routes would simply never get a dispatcher, with no error and no
                // warning.
                // Rejected outright instead, for a reason stronger than "this generator happens to
                // name
                // dispatchers by bare method name": RouteEntry's own javadoc already states this
                // framework never overloads a route handler method by parameter shape at all ("the
                // parameter list is bound entirely by annotation, not by Java overload resolution")
                // — two
                // declared methods sharing a name under the same verb is therefore not a shape this
                // framework's own design ever intended to support, not merely an inconvenient
                // naming
                // collision this generator could work around by keying on the descriptor instead.
                throw new RouteTableException(
                        "route "
                                + controller.getQName()
                                + "#"
                                + method.getName()
                                + "(): two declared methods share this name under the "
                                + verb
                                + " verb — this"
                                + " framework never overloads a route handler method by parameter shape"
                                + " (RouteEntry's own javadoc: \"the parameter list is bound entirely by"
                                + " annotation, not by Java overload resolution\"); rename one of the two methods");
            }
            List<String> paths = new ArrayList<>();
            for (String rawPath : rawPaths) {
                paths.add(RouteTableBuilder.joinPath(routePrefix, rawPath));
            }
            byMethod.put(method.getName(), new MethodRoutes(method, paths));
        }
        if (byMethod.isEmpty()) {
            return;
        }
        if (verb == firstVerbWithAnyRoute(controller)) {
            // checkControllerFields's own instance-field WARNING is not an ERROR, so
            // nothing stops it firing once per verb this controller declares a route for — a real
            // five-verb controller would otherwise see the identical warning five times, which
            // teaches a
            // reader to ignore warnings (worse than the warning being silent). Computed
            // independently on
            // every call, from the fixed HttpVerb enum order alone — never a shared mutable static
            // flag
            // (D1's own "nothing may be shared between handlers through mutable static state" ban)
            // — so
            // exactly one of the controller's own verb dispatches performs the check, whichever
            // dispatch
            // that turns out to be is irrelevant since the result depends only on the controller's
            // own
            // declared routes, never on engine dispatch order.
            RouteTableBuilder.checkControllerFields(controller, ctx.log());
        }

        RouteTableBuilder.checkIdempotentHasAVerb(controller);
        // The methods whose dispatcher takes its route id through its constructor (@Idempotent
        // routes).
        Set<String> idempotentMethods = new java.util.HashSet<>();
        Map<String, String> dispatcherQNameByMethod = new LinkedHashMap<>();
        // Resolved once per distinct method here, reused by buildRegistrarClass below
        // — never re-derived a second time from the controller/method pair, the identical
        // "the generator that emits the call resolves the same value the whole-application build
        // already
        // validated" discipline RouteTableBuilder#resolveMaxBodySizeBytes's own javadoc states.
        Map<String, Long> maxBodySizeByMethod = new LinkedHashMap<>();
        // Sorted, not insertion-order: the derived key (already Kebab-Case,
        // RouteTableBuilder#deriveKey)
        // is collected once per distinct method across this registrar's own routes, deduplicated,
        // and
        // handed to the generated declaredHeaderNames() body in a deterministic order so two builds
        // of
        // the identical source never emit a byte-for-byte different class over a Map iteration
        // accident.
        Set<String> headerNames = new TreeSet<>();
        for (MethodRoutes mr : byMethod.values()) {
            KekropPlainMethod method = mr.method();
            List<RouteParameter> parameters =
                    RouteTableBuilder.buildParameters(controller, method, resolver);
            RouteTableBuilder.checkBodyOnBodylessVerb(controller, method, verb, parameters);
            for (String path : mr.paths()) {
                RouteTableBuilder.checkPathTemplateMatch(controller, method, path, parameters);
            }
            for (RouteParameter parameter : parameters) {
                if (parameter.source() == ParameterSource.HEADER) {
                    headerNames.add(parameter.key());
                }
            }
            RouteTableBuilder.ReturnInfo returnInfo =
                    RouteTableBuilder.resolveReturnInfo(controller, method);
            int successCode = RouteTableBuilder.resolveSuccessCode(method, returnInfo);

            // the SAME resolveInterceptors call RouteTableBuilder#build's own validation runs
            // per route — reused here, never re-derived, for the live, generation-ready ordering.
            List<RouteTableBuilder.InterceptorApplication> interceptors =
                    RouteTableBuilder.resolveInterceptors(
                            RouteTableBuilder.routeSite(controller, method),
                            controller,
                            method,
                            parameters,
                            resolver);

            Long maxBodySizeBytes =
                    RouteTableBuilder.resolveMaxBodySizeBytes(
                            controller, method, parameters, resolver);
            if (maxBodySizeBytes != null) {
                maxBodySizeByMethod.put(method.getName(), maxBodySizeBytes);
            }

            // Resolved for the first path of the method: every check of it is about the method, not
            // the path.
            RouteTableBuilder.IdempotentRoute idempotent =
                    RouteTableBuilder.resolveIdempotent(
                            controller,
                            method,
                            verb,
                            parameters,
                            interceptors,
                            returnInfo,
                            resolver);
            if (idempotent != null) {
                requireIdempotencyModule(controller, method, resolver);
                idempotentMethods.add(method.getName());
                // No group parameter binds the key header, so it is reported here
                // (WEB-HANDLER-HEADERS-4).
                headerNames.add("Idempotency-Key");
            }

            // The refusals of a route returning Outcome, validated here so that a malformed set
            // fails the build
            // before any dispatcher is written (WEB-HANDLER-OUTCOME-12); empty for any other route.
            List<OutcomeSupport.Refusal> refusals =
                    OutcomeSupport.refusalsOf(
                            controller,
                            method,
                            parameters,
                            interceptors,
                            idempotent,
                            RouteTableBuilder.resolveFailureCodes(
                                    method,
                                    interceptors,
                                    resolver,
                                    parameters,
                                    returnInfo.nullable(),
                                    idempotent),
                            resolver);
            checkBodyTypes(controller, method, interceptors, returnInfo, refusals, resolver);

            String dispatcherQName =
                    dispatcherHandlerQName(controller.getQName(), verb, method.getName());
            KekropPlainClassBuilder handlerBuilder = ctx.createClass(dispatcherQName);
            buildHandlerClass(
                    ctx,
                    consumerPackage,
                    handlerBuilder,
                    controller,
                    method,
                    returnInfo,
                    successCode,
                    refusals,
                    interceptors,
                    idempotent,
                    resolver);
            dispatcherQNameByMethod.put(method.getName(), dispatcherQName);
        }

        String registrarQName = dispatcherRegistrarQName(controller.getQName(), verb);
        KekropPlainClassBuilder registrarBuilder = ctx.createClass(registrarQName);
        buildRegistrarClass(
                registrarBuilder,
                verb,
                byMethod,
                dispatcherQNameByMethod,
                headerNames,
                maxBodySizeByMethod,
                idempotentMethods);
    }

    /**
     * Build ERROR when the store type cannot be resolved through the classpath resolver of the build
     * (WEB-HANDLER-IDEMPOTENT-3): the generated dispatcher would fail at class loading, so the build names
     * the missing module instead.
     */
    private static void requireIdempotencyModule(
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull Function<String, KekropClass<?>> resolver) {
        if (resolver.apply(IDEMPOTENCY_STORE_QNAME) == null) {
            throw new RouteTableException(
                    RouteTableBuilder.routeSite(controller, method)
                            + ": an @Idempotent route needs the module kekrop-web-idempotency on the classpath of the"
                            + " application ('"
                            + IDEMPOTENCY_STORE_QNAME
                            + "' was not found); add that dependency");
        }
    }

    private record MethodRoutes(@NotNull KekropPlainMethod method, @NotNull List<String> paths) {}

    /**
     * The first verb, in {@link HttpVerb}'s own fixed declaration order, that {@code controller}
     * declares AT LEAST ONE route for — a pure function of the controller's own declared methods, never
     * of dispatch order or of any state shared between handler instances. Used to fire {@link
     * RouteTableBuilder#checkControllerFields}'s own instance-field WARNING exactly once per controller
     * regardless of how many verbs it declares, without a mutable static flag (D1's own ban on sharing
     * state between handlers through mutable static state).
     */
    @NotNull
    private static HttpVerb firstVerbWithAnyRoute(@NotNull KekropPlainClass controller) {
        for (HttpVerb candidate : HttpVerb.values()) {
            for (KekropPlainMethod method : controller.getDeclaredMethods()) {
                if (!RouteTableBuilder.verbOccurrences(method, candidate).isEmpty()) {
                    return candidate;
                }
            }
        }
        throw new IllegalStateException(
                "unreachable: caller already established at least one route exists");
    }

    // === naming (the escalation: derived from the controller FQN plus the verb) ==========

    @NotNull
    private static String dispatcherRegistrarQName(
            @NotNull String controllerQName, @NotNull HttpVerb verb) {
        return controllerQName + "$" + titleCase(verb) + "KekropRegistrar";
    }

    @NotNull
    private static String dispatcherHandlerQName(
            @NotNull String controllerQName, @NotNull HttpVerb verb, @NotNull String methodName) {
        return controllerQName + "$" + titleCase(verb) + "KekropDispatcher$" + methodName;
    }

    @NotNull
    private static String titleCase(@NotNull HttpVerb verb) {
        String name = verb.name();
        return name.charAt(0) + name.substring(1).toLowerCase(java.util.Locale.ROOT);
    }

    /** the consuming route class's own package — the destination a LIBRARY group interface's
     * DIRECT-use implementation is generated into (never its own package, {@link
     * GroupImplementationGenerator#resolveDirectUseImplementationQName}). The empty string for the
     * default package, mirroring {@link GroupImplementationGenerator#implementationQName(String)}'s own
     * qName-splitting rule. */
    @NotNull
    private static String packageOf(@NotNull String qName) {
        int lastDot = qName.lastIndexOf('.');
        return lastDot < 0 ? "" : qName.substring(0, lastDot);
    }

    // === the registrar class: implements KekropWebRouteRegistrar DIRECTLY (the escalation) ==

    private static void buildRegistrarClass(
            @NotNull KekropPlainClassBuilder registrarBuilder,
            @NotNull HttpVerb verb,
            @NotNull Map<String, MethodRoutes> byMethod,
            @NotNull Map<String, String> dispatcherQNameByMethod,
            @NotNull Set<String> headerNames,
            @NotNull Map<String, Long> maxBodySizeByMethod,
            @NotNull Set<String> idempotentMethods) {
        registrarBuilder.withAccessLevel(AccessLevel.PUBLIC);
        registrarBuilder.withModifier(KekropModifier.FINAL);
        registrarBuilder.withInterface(KEKROP_WEB_ROUTE_REGISTRAR_TYPE);
        KekropPlainClass snapshot = registrarBuilder.build();

        registrarBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());

        KekropMethodParameter routesParam =
                new KekropMethodParameterBuilder("routes", ROUTE_TABLE_BUILDER_TYPE).build();
        KekropPlainMethodBuilder registerMethod =
                new KekropPlainMethodBuilder("register")
                        .withReturnType(VOID_TYPE)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot)
                        .withParameter(routesParam);

        KekropExpression verbConstant =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(CORE_HTTP_VERB_TYPE)
                        .withMethodName("valueOf")
                        .withReturnType(returnTypeOf(CORE_HTTP_VERB_TYPE))
                        .withParameterType(STRING_TYPE)
                        .withArgument(
                                new StringLiteralExpressionBuilder().withValue(verb.name()).build())
                        .build();

        for (MethodRoutes mr : byMethod.values()) {
            String dispatcherQName = dispatcherQNameByMethod.get(mr.method().getName());
            KekropComplexType dispatcherType = complexType(dispatcherQName);
            // null for a route declaring no @MaxBodySize — the 3-arg #route(...)
            // overload is called for it below, byte-identical to this generator's own pre-existing
            // output
            // (MaxBodySize's own javadoc: "a route with no @MaxBodySize is unaffected and keeps
            // using the
            // global value"); only a route that DOES declare one calls the 4-arg overload instead.
            Long maxBodySizeBytes = maxBodySizeByMethod.get(mr.method().getName());
            for (String path : mr.paths()) {
                NewExpressionBuilder newHandlerBuilder =
                        new NewExpressionBuilder().withType(dispatcherType);
                if (idempotentMethods.contains(mr.method().getName())) {
                    // One route id per occurrence (WEB-HANDLER-IDEMPOTENT-5): the verb, one space
                    // and the path
                    // template as declared, handed to the dispatcher of this path.
                    newHandlerBuilder.withArgument(
                            new StringLiteralExpressionBuilder()
                                    .withValue(verb.name() + " " + path)
                                    .build());
                }
                KekropExpression newHandler = newHandlerBuilder.build();
                ExternalMethodInvocationExpressionBuilder routeCallBuilder =
                        new ExternalMethodInvocationExpressionBuilder()
                                .withTarget(
                                        new MethodParameterReferenceExpressionBuilder()
                                                .withMethodParameter(routesParam)
                                                .build())
                                .withOwnerType(ROUTE_TABLE_BUILDER_TYPE)
                                .withMethodName("route")
                                .withReturnType(ROUTE_TABLE_BUILDER_RETURN)
                                .withParameterType(STRING_TYPE)
                                .withParameterType(CORE_HTTP_VERB_TYPE)
                                .withParameterType(OBJECT_TYPE)
                                .withArgument(
                                        new StringLiteralExpressionBuilder()
                                                .withValue(path)
                                                .build())
                                .withArgument(verbConstant)
                                .withArgument(newHandler);
                if (maxBodySizeBytes != null) {
                    routeCallBuilder
                            .withParameterType(LONG_WRAPPER_TYPE)
                            .withArgument(boxedLongExpression(maxBodySizeBytes));
                }
                registerMethod.withStatement(routeCallBuilder.build());
            }
        }
        registrarBuilder.withMethod(registerMethod.build());
        registrarBuilder.withMethod(buildDeclaredHeaderNamesMethod(snapshot, headerNames));
    }

    /**
     * Overrides {@code KekropWebRouteRegistrar#declaredHeaderNames()}: a controller declaring at
     * least one {@code @HeaderGroup} member across any of its routes
     * under {@code verb} reports exactly the (already Kebab-Case, {@link RouteTableBuilder#deriveKey})
     * header names those members bind — nothing else. A controller declaring none reports {@code
     * Set.of()} rather than {@code null}, matching the interface's own empty-set default and the SPI's
     * own "may be empty, never null" contract; overriding the method at all even in this empty case
     * keeps the generated shape uniform (every registrar this module emits declares both members),
     * rather than only overriding it conditionally.
     */
    @NotNull
    private static KekropPlainMethod buildDeclaredHeaderNamesMethod(
            @NotNull KekropPlainClass snapshot, @NotNull Set<String> headerNames) {
        KekropPlainMethodBuilder method =
                new KekropPlainMethodBuilder("declaredHeaderNames")
                        .withReturnType(SET_RETURN)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot);
        KekropLocalVariable headersVar =
                new KekropLocalVariableBuilder("kekropHeaderNames", HASH_SET_TYPE).build();
        method.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(headersVar)
                        .withInitializer(new NewExpressionBuilder().withType(HASH_SET_TYPE).build())
                        .build());
        for (String headerName : headerNames) {
            method.withStatement(
                    callInstance(
                            localRef(headersVar),
                            HASH_SET_TYPE,
                            "add",
                            BOOLEAN_RETURN,
                            withObjectArg(
                                    new StringLiteralExpressionBuilder()
                                            .withValue(headerName)
                                            .build())));
        }
        method.withStatement(
                new ReturnStatementBuilder().withExpression(localRef(headersVar)).build());
        return method.build();
    }

    // === one dispatcher class per distinct declaring method
    // =============================================

    /**
     * Fills {@code handlerBuilder} with the constructor and the {@code handle(request, response)} method
     * of one route's dispatcher. The interceptor calls, the controller invocation and the response write
     * share one try block; its catch clauses follow the route's declared throwable types — the method's
     * own and every applied interceptor's ({@link RouteTableBuilder#declaredThrowableQNames}) — so a
     * declared refusal from either is answered the same way.
     *
     * @param ctx             the mediator for the class currently being handled, never {@code null}
     * @param consumerPackage the package the generated classes live in, never {@code null}
     * @param handlerBuilder  the dispatcher class under construction, never {@code null}; mutated
     * @param controller      the declaring controller, never {@code null}
     * @param method          the route method, never {@code null}
     * @param returnInfo      the resolved return type of {@code method}, never {@code null}
     * @param successCode     the success status written on a normal return
     * @param interceptors    the route's applied interceptors in run order, never {@code null}
     * @param resolver        resolves a class by qualified name, returns {@code null} when unknown
     * @throws RouteTableException if the route's parameter, body or group binding is invalid; the
     *                             exception fails the build
     */
    private static void buildHandlerClass(
            @NotNull Context ctx,
            @NotNull String consumerPackage,
            @NotNull KekropPlainClassBuilder handlerBuilder,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull RouteTableBuilder.ReturnInfo returnInfo,
            int successCode,
            @NotNull List<OutcomeSupport.Refusal> refusals,
            @NotNull List<RouteTableBuilder.InterceptorApplication> interceptors,
            @Nullable RouteTableBuilder.IdempotentRoute idempotent,
            @NotNull Function<String, KekropClass<?>> resolver) {
        handlerBuilder.withAccessLevel(AccessLevel.PUBLIC);
        handlerBuilder.withModifier(KekropModifier.FINAL);
        handlerBuilder.withInterface(KEKROP_WEB_HANDLER_TYPE);
        KekropPlainClass snapshot = handlerBuilder.build();

        // An @Idempotent dispatcher is told its route id by the registrar, one per path occurrence
        // of the
        // method (WEB-HANDLER-IDEMPOTENT-5); every other dispatcher keeps its no-argument
        // constructor.
        KekropClassField routeIdField = null;
        KekropClassField keyPatternField = null;
        if (idempotent == null) {
            handlerBuilder.withConstructor(
                    new KekropConstructorBuilder()
                            .withOwnClass(snapshot)
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withStatement(new SuperConstructorInvocationBuilder().build())
                            .build());
        } else {
            routeIdField =
                    new KekropClassFieldBuilder()
                            .withName("kekropRouteId")
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .withModifier(KekropModifier.FINAL)
                            .withType(STRING_TYPE)
                            .build();
            handlerBuilder.withField(routeIdField);
            KekropMethodParameter routeIdParam =
                    new KekropMethodParameterBuilder("routeId", STRING_TYPE).build();
            // The key pattern is compiled once per dispatcher class, never per request.
            keyPatternField =
                    new KekropClassFieldBuilder()
                            .withName("kekropKeyPattern")
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .withModifier(KekropModifier.STATIC)
                            .withModifier(KekropModifier.FINAL)
                            .withType(PATTERN_TYPE)
                            .build();
            handlerBuilder.withField(keyPatternField);
            KekropExpression keyPatternStatic =
                    new FieldAccessorExpressionBuilder()
                            .withTarget(
                                    new StaticClassReferenceBuilder()
                                            .withType(complexType(snapshot.getQName()))
                                            .build())
                            .withField(keyPatternField)
                            .build();
            handlerBuilder.withStaticInitializer(
                    new KekropStaticInitializerBuilder()
                            .withOwnClass(snapshot)
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withStatement(
                                    new VariableAssignmentStatementBuilder()
                                            .withTarget(keyPatternStatic)
                                            .withValue(
                                                    new ExternalMethodInvocationExpressionBuilder()
                                                            .withTarget(null)
                                                            .withOwnerType(PATTERN_TYPE)
                                                            .withMethodName("compile")
                                                            .withReturnType(
                                                                    returnTypeOf(PATTERN_TYPE))
                                                            .withParameterType(STRING_TYPE)
                                                            .withArgument(
                                                                    new StringLiteralExpressionBuilder()
                                                                            .withValue(
                                                                                    UUID_V4_REGEX)
                                                                            .build())
                                                            .build())
                                            .build())
                            .build());
            handlerBuilder.withConstructor(
                    new KekropConstructorBuilder()
                            .withOwnClass(snapshot)
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withParameter(routeIdParam)
                            .withStatement(new SuperConstructorInvocationBuilder().build())
                            .withStatement(
                                    new VariableAssignmentStatementBuilder()
                                            .withTarget(fieldOfThis(routeIdField))
                                            .withValue(paramRef(routeIdParam))
                                            .build())
                            .build());
        }

        KekropMethodParameter requestParam =
                new KekropMethodParameterBuilder("request", KEKROP_WEB_REQUEST_TYPE).build();
        KekropMethodParameter responseParam =
                new KekropMethodParameterBuilder("response", KEKROP_WEB_RESPONSE_TYPE).build();
        KekropPlainMethodBuilder handleMethod =
                new KekropPlainMethodBuilder("handle")
                        .withReturnType(VOID_TYPE)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot)
                        .withParameter(requestParam)
                        .withParameter(responseParam)
                        .withThrowable(EXCEPTION_TYPE);

        Counter seq = new Counter();
        // Hosts the required-member check methods of the route's own JSON body
        // (WEB-HANDLER-BODYVALIDATION-1).
        BodyCheckGenerator bodyChecks =
                new BodyCheckGenerator(handlerBuilder, snapshot, resolver, ctx.log(), true);
        List<KekropStatement> preStatements = new ArrayList<>();
        List<KekropStatement> tryPrefixStatements = new ArrayList<>();
        List<KekropExpression> callArgs = new ArrayList<>();
        boolean[] flags = {
            false, false, false
        }; // [hasBindingParam, hasBodyParam, hasMultipartBody]
        // The local holding the raw bytes of the first JSON @Body bound (null when none), for the
        // fingerprint.
        KekropLocalVariable[] bodyBytes = new KekropLocalVariable[1];

        // every applicable interceptor's before(...) runs first, inside the SAME try block the
        // controller's own invocation runs in (below) — a group/body-parse failure or a declared
        // refusal
        // thrown from inside one is caught exactly like the controller method's own. A produced
        // value is
        // recorded under its own marker qName so the loop below can bind it directly, never
        // re-invoking the
        // interceptor a second time ("runs at MOST ONCE per request", Interceptor's own javadoc).
        // every bound group is validated EAGERLY and ALL violations are collected. A path
        // group's check is one 404 up front (pathBindings, appended to preStatements below); each
        // interceptor validates its own query/header/cookie groups right before its before(...)
        // call
        // (buildInterceptorCalls), and the route method's own groups (controllerBindings) right
        // after the
        // last interceptor — so an interceptor's refusal (a 401, say) still wins over a 422 about
        // the
        // route method's own parameters, exactly the order the lazy accessors produced.
        List<GroupBinding> pathBindings = new ArrayList<>();
        List<GroupBinding> controllerBindings = new ArrayList<>();
        Map<String, KekropExpression> producedByMarker =
                buildInterceptorCalls(
                        ctx,
                        consumerPackage,
                        interceptors,
                        requestParam,
                        responseParam,
                        controller,
                        method,
                        resolver,
                        seq,
                        preStatements,
                        tryPrefixStatements,
                        flags,
                        pathBindings,
                        bodyChecks,
                        bodyBytes);
        // The interceptors have run, so an interceptor's refusal answers before any key refusal and
        // the
        // scope is known (WEB-HANDLER-IDEMPOTENT-12).
        KekropLocalVariable idempotencyKey =
                idempotent == null
                        ? null
                        : appendIdempotencyKeyChecks(
                                idempotent,
                                new FieldAccessorExpressionBuilder()
                                        .withTarget(
                                                new StaticClassReferenceBuilder()
                                                        .withType(complexType(snapshot.getQName()))
                                                        .build())
                                        .withField(Objects.requireNonNull(keyPatternField))
                                        .build(),
                                requestParam,
                                responseParam,
                                seq,
                                tryPrefixStatements);
        int controllerStageMark = tryPrefixStatements.size();

        for (KekropMethodParameter parameter : method.getParameterList()) {
            ReadOnlyKekropAnnotationMap ann = parameter.getAnnotationMap();
            if (hasAnnotationNamed(ann, BODY_QNAME)) {
                flags[1] = true;
                if (OpenApiFragmentGenerator.isMultipart(parameter.getType().getName(), resolver)) {
                    flags[2] = true;
                }
                callArgs.add(
                        buildBodyArgument(
                                parameter,
                                requestParam,
                                responseParam,
                                controller,
                                method,
                                resolver,
                                seq,
                                preStatements,
                                tryPrefixStatements,
                                bodyChecks,
                                bodyBytes));
            } else if (hasAnnotationNamed(ann, CLIENT_IP_QNAME)) {
                callArgs.add(
                        callInstance(
                                paramRef(requestParam),
                                KEKROP_WEB_REQUEST_TYPE,
                                "remoteAddress",
                                STRING_RETURN));
            } else {
                KekropAnnotation marker =
                        RouteTableBuilder.findInterceptorMarkerAnnotation(ann, resolver);
                if (marker != null) {
                    // Already validated (RouteTableBuilder#buildParameters, reused above via
                    // RouteTableBuilder#resolveInterceptors): this marker's own interceptor already
                    // ran,
                    // and its produced value is on record under the marker's own qualified name.
                    callArgs.add(producedByMarker.get(marker.getType().getName()));
                } else {
                    flags[0] = true;
                    GroupBinding binding =
                            buildGroupArgument(
                                    ctx,
                                    consumerPackage,
                                    parameter,
                                    requestParam,
                                    resolver,
                                    seq,
                                    preStatements);
                    callArgs.add(binding.argumentExpression());
                    if (binding.source() == ParameterSource.PATH) {
                        pathBindings.add(binding);
                    } else {
                        controllerBindings.add(binding);
                    }
                }
            }
        }
        // Inserted at the mark, not appended: a @Body's own parse statements were added to the same
        // list
        // by the loop above, and the route's parameter violations are reported before a malformed
        // body is
        // even read (validation is about the request line and headers; the body is parsed last).
        tryPrefixStatements.addAll(
                controllerStageMark,
                buildValidationStage(controllerBindings, true, requestParam, responseParam, seq));
        // The path check is the very first thing the generated handler does, ahead of every
        // interceptor
        // (a path value that does not convert means no route resolves — a 404 owes nothing to an
        // interceptor). preStatements run before the try block, after every group local is
        // declared.
        preStatements.addAll(buildPathValidation(pathBindings, requestParam, responseParam, seq));

        BlockStatementBuilder tryBlock = new BlockStatementBuilder();
        for (KekropStatement s : tryPrefixStatements) {
            tryBlock.withStatement(s);
        }
        if (idempotent == null) {
            appendInvocationAndResponse(
                    tryBlock,
                    controller,
                    method,
                    returnInfo,
                    successCode,
                    refusals,
                    responseParam,
                    callArgs);
        } else {
            appendIdempotentInvocation(
                    ctx,
                    tryBlock,
                    idempotent,
                    Objects.requireNonNull(idempotencyKey),
                    Objects.requireNonNull(routeIdField),
                    producedByMarker,
                    bodyBytes[0],
                    controller,
                    method,
                    returnInfo,
                    successCode,
                    refusals,
                    requestParam,
                    responseParam,
                    callArgs,
                    snapshot.getQName(),
                    seq);
        }

        TryStatementBuilder tryStatement = new TryStatementBuilder().withTryBlock(tryBlock.build());
        boolean anyCatch = false;
        // The controller method's own and every applied interceptor's declared throwables run
        // inside the
        // identical try block above, so all of them are caught the same way; the list is already
        // deduplicated
        // by RouteTableBuilder#declaredThrowableQNames, so one type never produces two catch
        // clauses.
        Set<String> throwableQNames =
                new LinkedHashSet<>(
                        RouteTableBuilder.declaredThrowableQNames(method, interceptors));
        if (idempotent != null) {
            // The store's three refusals are answered as if declared in the throws clause
            // (WEB-HANDLER-IDEMPOTENT-10), each with the status and code it carries.
            throwableQNames.addAll(IDEMPOTENCY_EXCEPTION_QNAMES);
        }
        boolean declaresBadRequest = throwableQNames.contains(KEKROP_BAD_REQUEST_EXCEPTION_QNAME);
        boolean declaresUnsupportedMediaType =
                throwableQNames.contains(KEKROP_UNSUPPORTED_MEDIA_TYPE_EXCEPTION_QNAME);
        boolean declaresValueParse = throwableQNames.contains(KEKROP_VALUE_PARSE_EXCEPTION_QNAME);
        boolean declaresJsonParse = throwableQNames.contains(KEKROP_JSON_PARSE_EXCEPTION_QNAME);
        boolean declaresMultipartParse =
                throwableQNames.contains(KEKROP_MULTIPART_PARSE_EXCEPTION_QNAME);

        // (WEB-CORE-METRICS-5): KekropPayloadTooLargeException (413, body limit or multipart
        // limit) is never handled by generated code: RequestDispatchHandler's dedicated catch owns
        // the 413
        // body, the log line and the rejected-requests counter. A generated catch whose type is a
        // supertype of it (a declared KekropWebException, say) would otherwise swallow it and
        // answer the
        // declared type's status (500 when it has none) without counting; so such a catch is
        // preceded by
        // one that rethrows it unchanged (JVM catch-table dispatch: the first assignable clause
        // wins).
        // The exception's own attached headers() are not copied: the parser and the stream set
        // none, and
        // the core catch is unchanged.
        boolean needsPayloadTooLargeRethrow = false;
        for (String qName : throwableQNames) {
            if (!KEKROP_PAYLOAD_TOO_LARGE_EXCEPTION_QNAME.equals(qName)
                    && generatesCatchFor(qName, resolver)
                    && RouteTableBuilder.isSubtypeOf(
                            KEKROP_PAYLOAD_TOO_LARGE_EXCEPTION_QNAME, qName, resolver)) {
                needsPayloadTooLargeRethrow = true;
            }
        }
        if (needsPayloadTooLargeRethrow) {
            String caughtName = "kekropCaught" + seq.next();
            KekropLocalVariable caught =
                    new KekropLocalVariableBuilder(
                                    caughtName, KEKROP_PAYLOAD_TOO_LARGE_EXCEPTION_TYPE)
                            .build();
            tryStatement.withCatchClause(
                    KekropTypeList.of(KEKROP_PAYLOAD_TOO_LARGE_EXCEPTION_TYPE),
                    caughtName,
                    new BlockStatementBuilder()
                            .withStatement(
                                    new ThrowStatementBuilder()
                                            .withExpression(localRef(caught))
                                            .build())
                            .build());
            anyCatch = true;
        }

        // : KekropValueParseException/KekropJsonParseException/
        // KekropMultipartParseException are all subtypes of KekropBadRequestException, thrown by
        // the
        // framework's own parameter/JSON-body/multipart-framing binding — never declared in the
        // controller method's own throws clause, the identical "automatic 400" reasoning the 415
        // multipart catch below already uses. Each carries its own @ErrorCode("MALFORMED_REQUEST"),
        // distinct from KekropBadRequestException's own generic @ErrorCode("BAD_REQUEST") — so,
        // mirroring the multipart 415 precedent, they get their OWN catch clause, emitted BEFORE
        // every other catch clause below (never merely before the automatic 400 one): a subtype's
        // catch
        // must precede EVERY supertype clause that could otherwise shadow it, including one the
        // controller method's own throws clause might declare explicitly for
        // KekropBadRequestException
        // itself (JVM catch-table dispatch: the first assignable clause wins).
        if (flags[0] && !declaresValueParse) {
            String caughtName = "kekropCaught" + seq.next();
            KekropLocalVariable caught =
                    new KekropLocalVariableBuilder(caughtName, KEKROP_VALUE_PARSE_EXCEPTION_TYPE)
                            .build();
            tryStatement.withCatchClause(
                    KekropTypeList.of(KEKROP_VALUE_PARSE_EXCEPTION_TYPE),
                    caughtName,
                    buildMappedErrorBlock(
                                    responseParam,
                                    caught,
                                    400,
                                    KEKROP_VALUE_PARSE_EXCEPTION_QNAME,
                                    resolver,
                                    seq)
                            .build());
            anyCatch = true;
        }
        if (flags[1] && !flags[2] && !declaresJsonParse) {
            String caughtName = "kekropCaught" + seq.next();
            KekropLocalVariable caught =
                    new KekropLocalVariableBuilder(caughtName, KEKROP_JSON_PARSE_EXCEPTION_TYPE)
                            .build();
            tryStatement.withCatchClause(
                    KekropTypeList.of(KEKROP_JSON_PARSE_EXCEPTION_TYPE),
                    caughtName,
                    buildMappedErrorBlock(
                                    responseParam,
                                    caught,
                                    400,
                                    KEKROP_JSON_PARSE_EXCEPTION_QNAME,
                                    resolver,
                                    seq)
                            .build());
            anyCatch = true;
        }
        // KekropMultipartParseException (400, malformed multipart FRAMING) — distinct from the
        // KekropUnsupportedMediaTypeException (415) multipart catch below, which covers a different
        // failure kind entirely (content-type mismatch) and was never shadowing this one. Only this
        // exact type shadows it, via the generic
        // automatic-400 catch below — the same fix the dedicated JSON/value-parse catches above
        // already
        // apply to their own siblings.
        if (flags[2] && !declaresMultipartParse) {
            String caughtName = "kekropCaught" + seq.next();
            KekropLocalVariable caught =
                    new KekropLocalVariableBuilder(
                                    caughtName, KEKROP_MULTIPART_PARSE_EXCEPTION_TYPE)
                            .build();
            tryStatement.withCatchClause(
                    KekropTypeList.of(KEKROP_MULTIPART_PARSE_EXCEPTION_TYPE),
                    caughtName,
                    buildMappedErrorBlock(
                                    responseParam,
                                    caught,
                                    400,
                                    KEKROP_MULTIPART_PARSE_EXCEPTION_QNAME,
                                    resolver,
                                    seq)
                            .build());
            anyCatch = true;
        }
        // Major fix: emit catches most-specific-first, so a subtype declared by one source
        // (an interceptor) is never shadowed by a supertype declared by another (the controller
        // method,
        // or a different interceptor) — see #orderThrowablesMostSpecificFirst's own javadoc.
        for (String qName : orderThrowablesMostSpecificFirst(throwableQNames, resolver)) {
            // a declared KekropPayloadTooLargeException is never caught either; it propagates.
            if (KEKROP_PAYLOAD_TOO_LARGE_EXCEPTION_QNAME.equals(qName)) {
                continue;
            }
            Integer status =
                    RouteTableBuilder.resolveStatusCode(qName, resolver, new java.util.HashSet<>());
            // a declared exception resolving to 500 (explicitly @StatusCode(500), or no
            // @StatusCode anywhere in its own chain at all) is skipped here ONLY when it is NOT a
            // KekropWebException — the general header mechanism (user decision on "any thrown
            // KekropWebException ... can carry response headers") applies uniformly across every
            // status,
            // 500 included, so a genuine KekropWebException must still get its OWN catch clause
            // here, even
            // though its RESPONSE BODY ends up byte-for-byte the SAME generic, non-leaking 500
            // {@code
            // RequestDispatchHandler}'s own blanket fallback (kekrop-web-core) already
            // produces for anything that escapes uncaught — the only thing this catch clause adds
            // is
            // copying the caught exception's own attached headers() (buildMappedErrorBlock, below)
            // before
            // that identical body is written. A non-KekropWebException exception carries no
            // headers() at
            // all, so generating a catch clause for one here would add nothing over letting it
            // escape to
            // that same fallback, and is therefore still skipped exactly as before.
            boolean isKekropWebException =
                    RouteTableBuilder.isSubtypeOf(qName, KEKROP_WEB_EXCEPTION_QNAME, resolver);
            if ((status == null || status == 500) && !isKekropWebException) {
                continue;
            }
            int effectiveStatus = status != null ? status : 500;
            KekropComplexType exceptionType = complexType(qName);
            String caughtName = "kekropCaught" + seq.next();
            KekropLocalVariable caught =
                    new KekropLocalVariableBuilder(caughtName, exceptionType).build();
            tryStatement.withCatchClause(
                    KekropTypeList.of(exceptionType),
                    caughtName,
                    buildMappedErrorBlock(
                                    responseParam, caught, effectiveStatus, qName, resolver, seq)
                            .build());
            anyCatch = true;
        }
        if ((flags[0] || flags[1]) && !declaresBadRequest) {
            String caughtName = "kekropCaught" + seq.next();
            KekropLocalVariable caught =
                    new KekropLocalVariableBuilder(caughtName, KEKROP_BAD_REQUEST_EXCEPTION_TYPE)
                            .build();
            tryStatement.withCatchClause(
                    KekropTypeList.of(KEKROP_BAD_REQUEST_EXCEPTION_TYPE),
                    caughtName,
                    buildMappedErrorBlock(
                                    responseParam,
                                    caught,
                                    400,
                                    KEKROP_BAD_REQUEST_EXCEPTION_QNAME,
                                    resolver,
                                    seq)
                            .build());
            anyCatch = true;
        }
        // A multipart @Body's remaining build-independent failure (kekrop-web-core's own
        // MultipartParser,
        // never declared in the controller method's own throws clause — the identical "automatic
        // 400"
        // reasoning above, extended to the status only a multipart parse can produce): 415 for a
        // content-type mismatch. The 413 for a crossed size limit is deliberately NOT caught here
        // (WEB-CORE-METRICS-5): RequestDispatchHandler's dedicated KekropPayloadTooLargeException
        // catch owns the 413 body, the log line and the http.server.requests.rejected counter.
        // KekropMultipartParseException (400, malformed framing) already got its own dedicated
        // catch
        // above — never here.
        if (flags[2] && !declaresUnsupportedMediaType) {
            String caughtName = "kekropCaught" + seq.next();
            KekropLocalVariable caught =
                    new KekropLocalVariableBuilder(
                                    caughtName, KEKROP_UNSUPPORTED_MEDIA_TYPE_EXCEPTION_TYPE)
                            .build();
            tryStatement.withCatchClause(
                    KekropTypeList.of(KEKROP_UNSUPPORTED_MEDIA_TYPE_EXCEPTION_TYPE),
                    caughtName,
                    buildMappedErrorBlock(
                                    responseParam,
                                    caught,
                                    415,
                                    KEKROP_UNSUPPORTED_MEDIA_TYPE_EXCEPTION_QNAME,
                                    resolver,
                                    seq)
                            .build());
            anyCatch = true;
        }

        if (idempotent != null && !anyCatch) {
            // The bare form below runs the route unwrapped, which an idempotent route must never
            // do.
            throw new RouteTableException(
                    RouteTableBuilder.routeSite(controller, method)
                            + ": the refusals of the idempotency store could not be resolved on the classpath of the"
                            + " build, so the dispatcher could not answer them; add kekrop-web-idempotency");
        }
        if (anyCatch) {
            for (KekropStatement s : preStatements) {
                handleMethod.withStatement(s);
            }
            handleMethod.withStatement(tryStatement.build());
        } else {
            // No recognized exception at all (e.g. no binding/body parameter and an empty/all-500
            // throws
            // clause): the try/catch would carry zero catch clauses, which TryStatementBuilder
            // itself
            // refuses to build — the try block's own statements run bare instead, exactly as if it
            // had
            // never been wrapped (nothing inside it is caught either way; RequestDispatchHandler's
            // own
            // 500 fallback still applies to whatever escapes).
            for (KekropStatement s : preStatements) {
                handleMethod.withStatement(s);
            }
            for (KekropStatement s : tryPrefixStatements) {
                handleMethod.withStatement(s);
            }
            appendInvocationAndResponse(
                    handleMethod::withStatement,
                    controller,
                    method,
                    returnInfo,
                    successCode,
                    refusals,
                    responseParam,
                    callArgs);
        }

        handlerBuilder.withMethod(handleMethod.build());
    }

    /**
     * Whether the throwable loop of {@code handle(...)} emits a catch clause for {@code qName}: the same
     * test the loop applies (an exception resolving to 500 or to no status is skipped unless it is a
     * {@code KekropWebException}). Kept next to the loop so the rethrow guard never drifts.
     */
    private static boolean generatesCatchFor(
            @NotNull String qName, @NotNull Function<String, KekropClass<?>> resolver) {
        Integer status =
                RouteTableBuilder.resolveStatusCode(qName, resolver, new java.util.HashSet<>());
        return !((status == null || status == 500)
                && !RouteTableBuilder.isSubtypeOf(qName, KEKROP_WEB_EXCEPTION_QNAME, resolver));
    }

    // === interceptors =======================================================================

    /**
     * Emits, in {@code interceptors}' own already-resolved order ({@code RouteTableBuilder
     * #resolveInterceptors}), one fresh interceptor instance, its own {@code before(...)} call arguments
     * — bound exactly like a route handler method's own parameters: interface groups, {@code @Body},
     * {@code @ClientIp} ({@code Interceptor}'s own javadoc) — and the call itself. The instance is
     * created before the try block (a plain {@code new}, assumed never to throw, the same assumption this
     * generator already makes for a dispatcher/registrar's own instantiation); the call itself is placed
     * INSIDE the try block (as a {@code tryPrefixStatement}, ahead of whatever the caller appends next),
     * so a group/body-parse failure or a declared refusal thrown from inside an interceptor's own {@code
     * before(...)} is caught exactly like the controller method's own ("Refusal is a thrown
     * exception"). A produced, non-{@code void} value is stored into a fresh local variable and recorded
     * under its own marker qName, so the caller's own controller-parameter loop can bind it directly
     * without invoking the interceptor a second time ("runs at MOST ONCE per request").
     *
     * @param flags [hasBindingParam, hasBodyParam] — widened here so the automatic {@code
     *              KekropBadRequestException} catch (WEB-HANDLER-DISPATCHER-1) also covers a parse failure inside an
     *              interceptor's own {@code before(...)}, not only the controller method's own
     * @return the produced value expression, keyed by the marker annotation's own qualified name — an
     *         interceptor applied only at class/method level (no bound parameter) contributes no entry
     */
    @NotNull
    private static Map<String, KekropExpression> buildInterceptorCalls(
            @NotNull Context ctx,
            @NotNull String consumerPackage,
            @NotNull List<RouteTableBuilder.InterceptorApplication> interceptors,
            @NotNull KekropMethodParameter requestParam,
            @NotNull KekropMethodParameter responseParam,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod controllerMethod,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Counter seq,
            @NotNull List<KekropStatement> preStatements,
            @NotNull List<KekropStatement> tryPrefixStatements,
            boolean @NotNull [] flags,
            @NotNull List<GroupBinding> pathBindings,
            @NotNull BodyCheckGenerator bodyChecks,
            @Nullable KekropLocalVariable @NotNull [] bodyBytes) {
        Map<String, KekropExpression> producedByMarker = new LinkedHashMap<>();
        for (RouteTableBuilder.InterceptorApplication app : interceptors) {
            KekropPlainClass interceptorClass = app.interceptorClass();
            // Where this interceptor's own statements start in tryPrefixStatements — its validation
            // stage
            // is inserted here, ahead of any @Body parse its before(...) arguments add.
            int stageMark = tryPrefixStatements.size();
            List<GroupBinding> stageBindings = new ArrayList<>();
            KekropPlainMethod beforeMethod = app.beforeMethod();
            KekropComplexType interceptorType = complexType(interceptorClass.getQName());

            KekropLocalVariable instanceVar =
                    new KekropLocalVariableBuilder(
                                    "kekropInterceptor" + seq.next(), interceptorType)
                            .build();
            preStatements.add(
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
                            .withReturnType(beforeMethod.getReturnType());
            for (KekropMethodParameter parameter : beforeMethod.getParameterList()) {
                ReadOnlyKekropAnnotationMap ann = parameter.getAnnotationMap();
                KekropExpression argument;
                if (hasAnnotationNamed(ann, BODY_QNAME)) {
                    flags[1] = true;
                    // Checked at this interceptor's own stage: its validation stage is inserted
                    // ahead of the
                    // body read below, the check follows the read, and before(...) is called after
                    // both.
                    argument =
                            buildBodyArgument(
                                    parameter,
                                    requestParam,
                                    responseParam,
                                    controller,
                                    controllerMethod,
                                    resolver,
                                    seq,
                                    preStatements,
                                    tryPrefixStatements,
                                    bodyChecks,
                                    bodyBytes);
                } else if (hasAnnotationNamed(ann, CLIENT_IP_QNAME)) {
                    argument =
                            callInstance(
                                    paramRef(requestParam),
                                    KEKROP_WEB_REQUEST_TYPE,
                                    "remoteAddress",
                                    STRING_RETURN);
                } else if (RouteTableBuilder.findInterceptorMarkerAnnotation(ann, resolver)
                        != null) {
                    throw new RouteTableException(
                            "interceptor "
                                    + interceptorClass.getQName()
                                    + "#"
                                    + BEFORE_METHOD_NAME
                                    + "(): its own parameter '"
                                    + parameter.getName()
                                    + "' cannot"
                                    + " itself carry an interceptor marker annotation — "
                                    + BEFORE_METHOD_NAME
                                    + "(...) only binds interface groups, @Body or @ClientIp");
                } else {
                    flags[0] = true;
                    GroupBinding binding =
                            buildGroupArgument(
                                    ctx,
                                    consumerPackage,
                                    parameter,
                                    requestParam,
                                    resolver,
                                    seq,
                                    preStatements);
                    argument = binding.argumentExpression();
                    if (binding.source() == ParameterSource.PATH) {
                        pathBindings.add(binding);
                    } else {
                        stageBindings.add(binding);
                    }
                }
                callBuilder.withParameterType(parameter.getType()).withArgument(argument);
            }
            // the PageQuery range check stays scoped to the route method's own parameters
            // (WEB-HANDLER-PAGEQUERY-1: "never applied to an interceptor's own before(...)
            // parameters"), hence
            // rangeCheck = false.
            tryPrefixStatements.addAll(
                    stageMark,
                    buildValidationStage(stageBindings, false, requestParam, responseParam, seq));
            KekropExpression call = callBuilder.build();

            if (app.producedTypeName() != null) {
                KekropType producedType = beforeMethod.getReturnType().getType();
                KekropLocalVariable producedVar =
                        new KekropLocalVariableBuilder(
                                        "kekropIntercepted" + seq.next(), producedType)
                                .build();
                tryPrefixStatements.add(
                        new VariableDefinitionStatementBuilder()
                                .withLocalVariable(producedVar)
                                .withInitializer(call)
                                .build());
                producedByMarker.put(app.markerQName(), localRef(producedVar));
            } else {
                // A class/method-level-only usage, or one whose interceptor is genuinely raw: still
                // called
                // for its own possible refusal/side effect, its result simply discarded
                // (StatementEmitter's
                // own POP/POP2 handling for a value-producing expression used as a bare statement).
                tryPrefixStatements.add(call);
            }
        }
        return producedByMarker;
    }

    // === @Idempotent (WEB-HANDLER-IDEMPOTENT-6 to -12)
    // ================================================

    /**
     * Reads {@code Idempotency-Key} and checks it (WEB-HANDLER-IDEMPOTENT-6, -7): a present value, an empty
     * one included, that is no UUID of version 4 answers {@code 400 INVALID_IDEMPOTENCY_KEY}; a missing one
     * answers {@code 400 IDEMPOTENCY_KEY_REQUIRED} when {@code required}, and leaves the key local
     * {@code null} otherwise. The header is read whole, so one sent on several lines is not a UUID.
     *
     * @return the local holding the parsed key, {@code null} only when the header is absent and optional
     */
    @NotNull
    private static KekropLocalVariable appendIdempotencyKeyChecks(
            @NotNull RouteTableBuilder.IdempotentRoute idempotent,
            @NotNull KekropExpression keyPattern,
            @NotNull KekropMethodParameter requestParam,
            @NotNull KekropMethodParameter responseParam,
            @NotNull Counter seq,
            @NotNull List<KekropStatement> statements) {
        KekropLocalVariable textVar =
                new KekropLocalVariableBuilder("kekropIdemKeyText" + seq.next(), STRING_TYPE)
                        .build();
        statements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(textVar)
                        .withInitializer(
                                callInstance(
                                        paramRef(requestParam),
                                        KEKROP_WEB_REQUEST_TYPE,
                                        "header",
                                        STRING_RETURN,
                                        nameArgSpec(IDEMPOTENCY_KEY_HEADER)))
                        .build());
        KekropLocalVariable keyVar =
                new KekropLocalVariableBuilder("kekropIdemKey" + seq.next(), UUID_TYPE).build();

        KekropExpression notUuid =
                new BinaryOperationExpressionBuilder()
                        .withLeft(
                                callInstance(
                                        callInstance(
                                                keyPattern,
                                                PATTERN_TYPE,
                                                "matcher",
                                                returnTypeOf(MATCHER_TYPE),
                                                new ArgSpec(
                                                        complexType("java.lang.CharSequence"),
                                                        localRef(textVar))),
                                        MATCHER_TYPE,
                                        "matches",
                                        BOOLEAN_RETURN))
                        .withOperator(BinaryOperator.EQUAL)
                        .withRight(new BooleanLiteralExpressionBuilder().withValue(false).build())
                        .build();
        KekropStatement refuseMalformed =
                new IfStatementBuilder()
                        .withCondition(notUuid)
                        .withThenStatement(
                                problemAndReturn(
                                        responseParam,
                                        400,
                                        idempotencyProblem(
                                                "INVALID_IDEMPOTENCY_KEY",
                                                "The Idempotency-Key header must be a UUID of version 4.")))
                        .build();
        KekropExpression parsed =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(UUID_TYPE)
                        .withMethodName("fromString")
                        .withReturnType(returnTypeOf(UUID_TYPE))
                        .withParameterType(STRING_TYPE)
                        .withArgument(localRef(textVar))
                        .build();

        if (idempotent.required()) {
            KekropExpression missing =
                    new BinaryOperationExpressionBuilder()
                            .withLeft(localRef(textVar))
                            .withOperator(BinaryOperator.EQUAL)
                            .withRight(new NullExpressionBuilder().build())
                            .build();
            statements.add(
                    new IfStatementBuilder()
                            .withCondition(missing)
                            .withThenStatement(
                                    problemAndReturn(
                                            responseParam,
                                            400,
                                            idempotencyProblem(
                                                    "IDEMPOTENCY_KEY_REQUIRED",
                                                    "The Idempotency-Key header is required.")))
                            .build());
            statements.add(refuseMalformed);
            statements.add(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(keyVar)
                            .withInitializer(parsed)
                            .build());
            return keyVar;
        }
        statements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(keyVar)
                        .withInitializer(new NullExpressionBuilder().build())
                        .build());
        BlockStatementBuilder present = new BlockStatementBuilder();
        present.withStatement(refuseMalformed);
        present.withStatement(
                new VariableAssignmentStatementBuilder()
                        .withTarget(localRef(keyVar))
                        .withValue(parsed)
                        .build());
        KekropExpression given =
                new BinaryOperationExpressionBuilder()
                        .withLeft(localRef(textVar))
                        .withOperator(BinaryOperator.NOT_EQUAL)
                        .withRight(new NullExpressionBuilder().build())
                        .build();
        statements.add(
                new IfStatementBuilder()
                        .withCondition(given)
                        .withThenStatement(present.build())
                        .build());
        return keyVar;
    }

    /** {@code ProblemDetails.of(400, title, detail, code)} with the title of status 400. */
    @NotNull
    private static KekropExpression idempotencyProblem(
            @NotNull String code, @NotNull String detail) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(PROBLEM_DETAILS_TYPE)
                .withMethodName("of")
                .withReturnType(returnTypeOf(PROBLEM_DETAILS_TYPE))
                .withParameterType(INT_PRIMITIVE_TYPE)
                .withParameterType(STRING_TYPE)
                .withParameterType(STRING_TYPE)
                .withParameterType(STRING_TYPE)
                .withArgument(intLiteral(400))
                .withArgument(titleExpressionFor(400))
                .withArgument(new StringLiteralExpressionBuilder().withValue(detail).build())
                .withArgument(new StringLiteralExpressionBuilder().withValue(code).build())
                .build();
    }

    /**
     * Appends the run of an {@code @Idempotent} route to {@code tryBlock}, after every argument is bound
     * (WEB-HANDLER-IDEMPOTENT-8, -9). With the key absent (only possible under {@code required = false}) the
     * route runs and answers exactly as without {@code @Idempotent}. With a key, the route runs inside the
     * store's execute call against a {@code ResponseCapture}, and the real response is written with
     * {@code writeStored} from what the call returns, so the bytes stored are the bytes sent; a replay adds
     * {@code Idempotent-Replayed: true} after the stored headers.
     *
     * <p>The store call has two shapes, chosen by {@code idempotent.requestFingerprint()}: with the
     * fingerprint on, the target and the raw body bytes go along (the bytes the route's {@code @Body}
     * parsed, else the whole body read here); with it off, the store's form without them is called and no
     * raw body is read for it (WEB-HANDLER-IDEMPOTENT-17). The choice is made at build time so that a body
     * which must not be kept never reaches the store.
     *
     * @param ctx              the generation context of the dispatcher being built
     * @param tryBlock         the try block of the dispatcher, which receives the statements
     * @param idempotent       the resolved {@code @Idempotent} of the route
     * @param keyVar           the local holding the parsed key, {@code null} at run time only under {@code required = false}
     * @param routeIdField     the dispatcher field holding the route id
     * @param producedByMarker the interceptor-produced values by marker, to name the key's scope
     * @param bodyBytesVar     the local holding the bytes a {@code @Body} parsed, {@code null} when the route
     *                         binds none; not used with the fingerprint off
     * @param controller       the controller of the route
     * @param method           the route method
     * @param returnInfo       the resolved return type of {@code method}
     * @param successCode      the status of a successful response
     * @param requestParam     the request parameter of the generated handler
     * @param responseParam    the response parameter of the generated handler
     * @param callArgs         the bound arguments of the route call
     * @param dispatcherQName  the qualified name of the dispatcher, to name the generated {@code $Run} class
     * @param seq              the counter that keeps generated local names unique
     */
    private static void appendIdempotentInvocation(
            @NotNull Context ctx,
            @NotNull BlockStatementBuilder tryBlock,
            @NotNull RouteTableBuilder.IdempotentRoute idempotent,
            @NotNull KekropLocalVariable keyVar,
            @NotNull KekropClassField routeIdField,
            @NotNull Map<String, KekropExpression> producedByMarker,
            @Nullable KekropLocalVariable bodyBytesVar,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull RouteTableBuilder.ReturnInfo returnInfo,
            int successCode,
            @NotNull List<OutcomeSupport.Refusal> refusals,
            @NotNull KekropMethodParameter requestParam,
            @NotNull KekropMethodParameter responseParam,
            @NotNull List<KekropExpression> callArgs,
            @NotNull String dispatcherQName,
            @NotNull Counter seq) {
        if (!idempotent.required()) {
            BlockStatementBuilder unkeyed = new BlockStatementBuilder();
            appendInvocationAndResponse(
                    unkeyed,
                    controller,
                    method,
                    returnInfo,
                    successCode,
                    refusals,
                    responseParam,
                    callArgs);
            unkeyed.withStatement(new ReturnStatementBuilder().build());
            KekropExpression noKey =
                    new BinaryOperationExpressionBuilder()
                            .withLeft(localRef(keyVar))
                            .withOperator(BinaryOperator.EQUAL)
                            .withRight(new NullExpressionBuilder().build())
                            .build();
            tryBlock.withStatement(
                    new IfStatementBuilder()
                            .withCondition(noKey)
                            .withThenStatement(unkeyed.build())
                            .build());
        }

        // The raw body bytes of the fingerprint: the very bytes a @Body parsed, else the whole body
        // read here.
        // With the fingerprint off no raw body is read for it (WEB-HANDLER-IDEMPOTENT-17).
        KekropExpression bytes = null;
        if (idempotent.requestFingerprint() && bodyBytesVar != null) {
            bytes = localRef(bodyBytesVar);
        } else if (idempotent.requestFingerprint()) {
            KekropLocalVariable bytesVar =
                    new KekropLocalVariableBuilder("kekropIdemBytes" + seq.next(), BYTE_ARRAY_TYPE)
                            .build();
            tryBlock.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(bytesVar)
                            .withInitializer(
                                    callInstance(
                                            callInstance(
                                                    paramRef(requestParam),
                                                    KEKROP_WEB_REQUEST_TYPE,
                                                    "body",
                                                    INPUT_STREAM_RETURN),
                                            INPUT_STREAM_TYPE,
                                            "readAllBytes",
                                            BYTE_ARRAY_RETURN))
                            .build());
            bytes = localRef(bytesVar);
        }

        KekropExpression routeId =
                new FieldAccessorExpressionBuilder()
                        .withTarget(new ThisExpressionBuilder().build())
                        .withField(routeIdField)
                        .build();
        // The scope is the value of the one interceptor producing an IdempotencyScope, else the
        // route itself.
        KekropExpression scope =
                idempotent.scopeMarkerQName() == null
                        ? routeId
                        : callInstance(
                                Objects.requireNonNull(
                                        producedByMarker.get(idempotent.scopeMarkerQName()),
                                        "the scope interceptor's value is always recorded"),
                                IDEMPOTENCY_SCOPE_TYPE,
                                "idempotencyScope",
                                STRING_RETURN);
        KekropExpression keep =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(DURATION_TYPE)
                        .withMethodName("ofMillis")
                        .withReturnType(returnTypeOf(DURATION_TYPE))
                        .withParameterType(LONG_PRIMITIVE_TYPE)
                        .withArgument(
                                new LongLiteralExpressionBuilder()
                                        .withValue(idempotent.keep().toMillis())
                                        .build())
                        .build();

        KekropComplexType runType =
                buildIdempotentRunClass(
                        ctx,
                        dispatcherQName + "$Run",
                        controller,
                        method,
                        returnInfo,
                        successCode,
                        refusals);
        NewExpressionBuilder newRun = new NewExpressionBuilder().withType(runType);
        for (KekropExpression argument : callArgs) {
            newRun.withArgument(argument);
        }

        KekropLocalVariable storeVar =
                new KekropLocalVariableBuilder(
                                "kekropIdemStore" + seq.next(), IDEMPOTENCY_STORE_TYPE)
                        .build();
        tryBlock.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(storeVar)
                        .withInitializer(
                                new ExternalMethodInvocationExpressionBuilder()
                                        .withTarget(null)
                                        .withOwnerType(IDEMPOTENCY_MODULE_TYPE)
                                        .withMethodName("store")
                                        .withReturnType(returnTypeOf(IDEMPOTENCY_STORE_TYPE))
                                        .build())
                        .build());

        ExternalMethodInvocationExpressionBuilder executeBuilder =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(localRef(storeVar))
                        .withOwnerType(IDEMPOTENCY_STORE_TYPE)
                        .withMethodName("execute")
                        .withReturnType(returnTypeOf(IDEMPOTENT_RESPONSE_TYPE))
                        .withParameterType(STRING_TYPE)
                        .withParameterType(STRING_TYPE)
                        .withParameterType(UUID_TYPE)
                        .withParameterType(DURATION_TYPE);
        executeBuilder
                .withArgument(routeId)
                .withArgument(scope)
                .withArgument(localRef(keyVar))
                .withArgument(keep);
        if (bytes != null) {
            executeBuilder
                    .withParameterType(STRING_TYPE)
                    .withParameterType(BYTE_ARRAY_TYPE)
                    .withParameterType(SUPPLIER_TYPE)
                    .withArgument(
                            callInstance(
                                    paramRef(requestParam),
                                    KEKROP_WEB_REQUEST_TYPE,
                                    "target",
                                    STRING_RETURN))
                    .withArgument(bytes);
        } else {
            // The store's form without target and body (WEB-IDEMPOTENCY-FINGERPRINT-8).
            executeBuilder.withParameterType(SUPPLIER_TYPE);
        }
        KekropExpression execute = executeBuilder.withArgument(newRun.build()).build();
        KekropLocalVariable resultVar =
                new KekropLocalVariableBuilder(
                                "kekropIdemResult" + seq.next(), IDEMPOTENT_RESPONSE_TYPE)
                        .build();
        tryBlock.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(resultVar)
                        .withInitializer(execute)
                        .build());

        // The stored headers, then Idempotent-Replayed: true on a replay (the stored map is
        // read-only).
        KekropLocalVariable headersVar =
                new KekropLocalVariableBuilder("kekropIdemHeaders" + seq.next(), MAP_TYPE).build();
        tryBlock.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(headersVar)
                        .withInitializer(
                                new NewExpressionBuilder()
                                        .withType(LINKED_HASH_MAP_TYPE)
                                        .withArgument(
                                                callInstance(
                                                        localRef(resultVar),
                                                        IDEMPOTENT_RESPONSE_TYPE,
                                                        "headers",
                                                        MAP_RETURN))
                                        .build())
                        .build());
        KekropExpression replayed =
                new BinaryOperationExpressionBuilder()
                        .withLeft(
                                callInstance(
                                        localRef(resultVar),
                                        IDEMPOTENT_RESPONSE_TYPE,
                                        "replayed",
                                        BOOLEAN_RETURN))
                        .withOperator(BinaryOperator.EQUAL)
                        .withRight(new BooleanLiteralExpressionBuilder().withValue(true).build())
                        .build();
        KekropExpression singleton =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(COLLECTIONS_TYPE)
                        .withMethodName("singletonList")
                        .withReturnType(LIST_RETURN)
                        .withParameterType(OBJECT_TYPE)
                        .withArgument(
                                new StringLiteralExpressionBuilder().withValue("true").build())
                        .build();
        BlockStatementBuilder addReplayed = new BlockStatementBuilder();
        addReplayed.withStatement(
                callInstance(
                        localRef(headersVar),
                        MAP_TYPE,
                        "put",
                        OBJECT_RETURN,
                        withObjectArg(
                                new StringLiteralExpressionBuilder()
                                        .withValue("Idempotent-Replayed")
                                        .build()),
                        withObjectArg(singleton)));
        tryBlock.withStatement(
                new IfStatementBuilder()
                        .withCondition(replayed)
                        .withThenStatement(addReplayed.build())
                        .build());

        tryBlock.withStatement(
                callInstance(
                        paramRef(responseParam),
                        KEKROP_WEB_RESPONSE_TYPE,
                        "writeStored",
                        VOID_RETURN,
                        new ArgSpec(
                                INT_PRIMITIVE_TYPE,
                                callInstance(
                                        localRef(resultVar),
                                        IDEMPOTENT_RESPONSE_TYPE,
                                        "status",
                                        INT_RETURN)),
                        new ArgSpec(MAP_TYPE, localRef(headersVar)),
                        withStringArg(
                                callInstance(
                                        localRef(resultVar),
                                        IDEMPOTENT_RESPONSE_TYPE,
                                        "body",
                                        STRING_RETURN))));
    }

    /**
     * The route invocation the store runs inside its transaction: a generated {@code Supplier} holding the
     * bound arguments of one request. Its {@code get()} runs the route against a {@code ResponseCapture} and
     * returns the captured status, body and headers as a fresh {@code IdempotentResponse}; what the route
     * throws leaves {@code get()} unchanged, so the store rolls back (WEB-HANDLER-IDEMPOTENT-9).
     *
     * @return the type of the generated class, constructed with the route arguments in parameter order
     */
    @NotNull
    private static KekropComplexType buildIdempotentRunClass(
            @NotNull Context ctx,
            @NotNull String runQName,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull RouteTableBuilder.ReturnInfo returnInfo,
            int successCode,
            @NotNull List<OutcomeSupport.Refusal> refusals) {
        KekropPlainClassBuilder runBuilder = ctx.createClass(runQName);
        runBuilder.withAccessLevel(AccessLevel.PUBLIC);
        runBuilder.withModifier(KekropModifier.FINAL);
        runBuilder.withInterface(SUPPLIER_TYPE);
        KekropPlainClass snapshot = runBuilder.build();

        KekropConstructorBuilder constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build());
        List<KekropExpression> fieldArgs = new ArrayList<>();
        int index = 0;
        for (KekropMethodParameter parameter : method.getParameterList()) {
            KekropClassField field =
                    new KekropClassFieldBuilder()
                            .withName("kekropArg" + index)
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .withModifier(KekropModifier.FINAL)
                            .withType(parameter.getType())
                            .build();
            runBuilder.withField(field);
            KekropMethodParameter constructorParam =
                    new KekropMethodParameterBuilder("a" + index, parameter.getType()).build();
            constructor.withParameter(constructorParam);
            constructor.withStatement(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(fieldOfThis(field))
                            .withValue(paramRef(constructorParam))
                            .build());
            fieldArgs.add(fieldOfThis(field));
            index++;
        }
        runBuilder.withConstructor(constructor.build());

        KekropMethodParameter responseParam =
                new KekropMethodParameterBuilder("response", KEKROP_WEB_RESPONSE_TYPE).build();
        KekropPlainMethodBuilder invoke =
                new KekropPlainMethodBuilder("kekropInvoke")
                        .withReturnType(VOID_TYPE)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot)
                        .withParameter(responseParam)
                        .withThrowable(EXCEPTION_TYPE);
        appendInvocationAndResponse(
                invoke::withStatement,
                controller,
                method,
                returnInfo,
                successCode,
                refusals,
                responseParam,
                fieldArgs);
        KekropPlainMethod invokeMethod = invoke.build();
        runBuilder.withMethod(invokeMethod);

        KekropLocalVariable captureVar =
                new KekropLocalVariableBuilder("kekropCapture", RESPONSE_CAPTURE_TYPE).build();
        KekropPlainMethodBuilder get =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(OBJECT_RETURN)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot);
        get.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(captureVar)
                        .withInitializer(
                                new NewExpressionBuilder().withType(RESPONSE_CAPTURE_TYPE).build())
                        .build());
        get.withStatement(
                new MethodInvocationExpressionBuilder()
                        .withTarget(new ThisExpressionBuilder().build())
                        .withMethod(invokeMethod)
                        .withArgument(
                                callInstance(
                                        localRef(captureVar),
                                        RESPONSE_CAPTURE_TYPE,
                                        "response",
                                        returnTypeOf(KEKROP_WEB_RESPONSE_TYPE)))
                        .build());
        get.withStatement(
                new ReturnStatementBuilder()
                        .withExpression(
                                new NewExpressionBuilder()
                                        .withType(IDEMPOTENT_RESPONSE_TYPE)
                                        .withArgument(
                                                callInstance(
                                                        localRef(captureVar),
                                                        RESPONSE_CAPTURE_TYPE,
                                                        "status",
                                                        INT_RETURN))
                                        .withArgument(
                                                callInstance(
                                                        localRef(captureVar),
                                                        RESPONSE_CAPTURE_TYPE,
                                                        "body",
                                                        STRING_RETURN))
                                        .withArgument(
                                                callInstance(
                                                        localRef(captureVar),
                                                        RESPONSE_CAPTURE_TYPE,
                                                        "headers",
                                                        MAP_RETURN))
                                        .withArgument(
                                                new BooleanLiteralExpressionBuilder()
                                                        .withValue(false)
                                                        .build())
                                        .build())
                        .build());
        runBuilder.withMethod(get.build());
        return complexType(runQName);
    }

    @NotNull
    private static KekropExpression fieldOfThis(@NotNull KekropClassField field) {
        return new FieldAccessorExpressionBuilder()
                .withTarget(new ThisExpressionBuilder().build())
                .withField(field)
                .build();
    }

    /** Adapts {@link KekropPlainMethodBuilder#withStatement} and {@link BlockStatementBuilder#withStatement}
     * behind one shape, so {@link #appendInvocationAndResponse} is written once for both call sites. */
    @FunctionalInterface
    private interface StatementSink {
        void withStatement(@NotNull KekropStatement statement);
    }

    private static void appendInvocationAndResponse(
            @NotNull BlockStatementBuilder block,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull RouteTableBuilder.ReturnInfo returnInfo,
            int successCode,
            @NotNull List<OutcomeSupport.Refusal> refusals,
            @NotNull KekropMethodParameter responseParam,
            @NotNull List<KekropExpression> callArgs) {
        appendInvocationAndResponse(
                block::withStatement,
                controller,
                method,
                returnInfo,
                successCode,
                refusals,
                responseParam,
                callArgs);
    }

    /**
     * Emits the route call and the code that answers from its result: a {@code void} method answers 204, and so
     * does a success of an {@code Outcome<Void, R>}, with the headers and cookies of its {@code Response}
     * (WEB-HANDLER-OUTCOME-20); any other return is written as {@code successCode}, or 404 for a
     * {@code @Nullable} {@code null} (WEB-HANDLER-DISPATCHER-15 and -16 for the {@code Response} paths below). A
     * refused {@code Outcome} is answered first and goes no further. A {@code Response<T>}, returned or carried
     * by an {@code Outcome}, additionally has its headers and cookies copied to the response before its body is
     * written, and a {@code @ConditionalGet} route may instead answer 304 with only those headers and cookies.
     *
     * @param sink          receives the generated statements, never {@code null}
     * @param controller    the controller class, never {@code null}
     * @param method        the route method called, never {@code null}
     * @param returnInfo    the resolved return of {@code method}, never {@code null}
     * @param successCode   the status of a success, as {@link RouteTableBuilder#resolveSuccessCode} resolves it
     * @param refusals      the refusals of an {@code Outcome} return, empty for any other route, never
     *                      {@code null}
     * @param responseParam the generated handler's response parameter, never {@code null}
     * @param callArgs      one argument expression per parameter of {@code method}, in order, never {@code null}
     * @throws RouteTableException if the route returns a primitive, which has no runtime writer
     */
    private static void appendInvocationAndResponse(
            @NotNull StatementSink sink,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull RouteTableBuilder.ReturnInfo returnInfo,
            int successCode,
            @NotNull List<OutcomeSupport.Refusal> refusals,
            @NotNull KekropMethodParameter responseParam,
            @NotNull List<KekropExpression> callArgs) {
        KekropComplexType controllerType = complexType(controller.getQName());
        ExternalMethodInvocationExpressionBuilder invocationBuilder =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(controllerType)
                        .withMethodName(method.getName())
                        .withReturnType(method.getReturnType());
        int i = 0;
        for (KekropMethodParameter parameter : method.getParameterList()) {
            invocationBuilder.withParameterType(parameter.getType());
            invocationBuilder.withArgument(callArgs.get(i++));
        }
        KekropExpression invocation = invocationBuilder.build();

        if (returnInfo.isVoid()) {
            sink.withStatement(invocation);
            sink.withStatement(
                    callInstance(
                            paramRef(responseParam),
                            KEKROP_WEB_RESPONSE_TYPE,
                            "status",
                            VOID_RETURN,
                            withIntArg(204)));
            sink.withStatement(
                    callInstance(
                            paramRef(responseParam),
                            KEKROP_WEB_RESPONSE_TYPE,
                            "writeEmpty",
                            VOID_RETURN));
            return;
        }

        boolean outcome = OutcomeSupport.isOutcome(method);
        boolean wrapped = outcome || isResponseWrapped(method);
        KekropType declared = method.getReturnType().getType();
        if (!(declared instanceof KekropComplexType declaredType)) {
            // A primitive return type (e.g. bare "int") would need boxing before it can reach
            // KekropWebResponse#writeJson(Object) — real controllers overwhelmingly return a DTO or
            // a
            // wrapper type, and boxing every primitive kind is out of scope for this generator;
            // fail
            // fast here rather than a ClassCastException with no useful message.
            throw new RouteTableException(
                    "route "
                            + controller.getQName()
                            + "#"
                            + method.getName()
                            + "(): a primitive return type ('"
                            + declared.getName()
                            + "') has no runtime writer"
                            + " support yet — return a wrapper type or a DTO instead");
        }
        boolean isDownload = DOWNLOAD_FILE_QNAME.equals(returnInfo.typeName());
        if (!wrapped) {
            KekropLocalVariable resultVar =
                    new KekropLocalVariableBuilder("kekropResult", declaredType).build();
            sink.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(resultVar)
                            .withInitializer(invocation)
                            .build());
            KekropExpression resultRef = localRef(resultVar);
            appendSuccessOrNotFound(
                    sink, responseParam, returnInfo, successCode, resultRef, isDownload);
            return;
        }

        KekropLocalVariable respVar;
        if (outcome) {
            // A refusal is answered here and returns; the success path below then sees the carried
            // Response,
            // exactly as a route returning that Response (WEB-HANDLER-OUTCOME-3,
            // WEB-HANDLER-OUTCOME-4).
            KekropLocalVariable outcomeVar =
                    new KekropLocalVariableBuilder("kekropOutcome", declaredType).build();
            sink.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(outcomeVar)
                            .withInitializer(invocation)
                            .build());
            appendRefusalDispatch(
                    sink, controller, method, localRef(outcomeVar), refusals, responseParam);
            respVar = new KekropLocalVariableBuilder("kekropResponse", RESPONSE_TYPE).build();
            sink.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(respVar)
                            .withInitializer(
                                    callInstance(
                                            localRef(outcomeVar),
                                            OUTCOME_TYPE,
                                            "response",
                                            returnTypeOf(RESPONSE_TYPE)))
                            .build());
        } else {
            respVar = new KekropLocalVariableBuilder("kekropResponse", declaredType).build();
            sink.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(respVar)
                            .withInitializer(invocation)
                            .build());
        }
        KekropExpression respRef = localRef(respVar);

        boolean conditionalGet = RouteTableBuilder.isConditionalGet(method);
        if (!conditionalGet) {
            // A not-modified outcome from a route without @ConditionalGet is a defect of the route.
            // The
            // handler throws and writes nothing, so the existing internal-failure path answers 500:
            // it logs
            // the failure, and an @Idempotent claim is rolled back instead of storing the 500
            // (WEB-HANDLER-DISPATCHER-16). The check runs before the headers and cookies are
            // copied, so that
            // nothing of the refused outcome reaches the response.
            BlockStatementBuilder defectBlock = new BlockStatementBuilder();
            defectBlock.withStatement(
                    new ThrowStatementBuilder()
                            .withExpression(
                                    new NewExpressionBuilder()
                                            .withType(ILLEGAL_STATE_EXCEPTION_TYPE)
                                            .withArgument(
                                                    new StringLiteralExpressionBuilder()
                                                            .withValue(
                                                                    "route "
                                                                            + controller.getQName()
                                                                            + "#"
                                                                            + method.getName()
                                                                            + ": returned Response.notModified(...) without"
                                                                            + " @ConditionalGet; only a @ConditionalGet route may return the not-modified"
                                                                            + " outcome")
                                                            .build())
                                            .build())
                            .build());
            sink.withStatement(
                    new IfStatementBuilder()
                            .withCondition(
                                    callInstance(
                                            respRef, RESPONSE_TYPE, "notModified", BOOLEAN_RETURN))
                            .withThenStatement(defectBlock.build())
                            .build());
        }
        // headers: for (String key : resp.headers().keySet()) for (String value :
        // resp.headers().get(key))
        // response.header(key, value); — iterator-based (never EnhancedForStatement, which
        // kekrop-bytecode's
        // write side does not implement at all), and never an ArrayList-wrapping conversion either
        // (no
        // precedent anywhere in this codebase for an external-constructor call whose argument's
        // declared
        // type is a supertype of the parameter it targets).
        KekropExpression headersMap = callInstance(respRef, RESPONSE_TYPE, "headers", MAP_RETURN);
        KekropLocalVariable headersMapVar =
                new KekropLocalVariableBuilder("kekropHeaders", MAP_TYPE).build();
        sink.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(headersMapVar)
                        .withInitializer(headersMap)
                        .build());
        sink.withStatement(buildHeaderCopyLoop(headersMapVar, responseParam));

        // cookies: for (ResponseCookie cookie : resp.cookies()) response.cookie(cookie);
        KekropExpression cookiesList = callInstance(respRef, RESPONSE_TYPE, "cookies", LIST_RETURN);
        KekropLocalVariable cookiesVar =
                new KekropLocalVariableBuilder("kekropCookies", LIST_TYPE).build();
        sink.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(cookiesVar)
                        .withInitializer(cookiesList)
                        .build());
        sink.withStatement(buildCookieCopyLoop(cookiesVar, responseParam));

        if (returnInfo.bodilessSuccess()) {
            // Never the JSON path, and the null body is not a 404 (WEB-HANDLER-OUTCOME-20). The
            // defect check
            // above already refused a not-modified outcome, and @ConditionalGet cannot be on this
            // route.
            sink.withStatement(
                    callInstance(
                            paramRef(responseParam),
                            KEKROP_WEB_RESPONSE_TYPE,
                            "status",
                            VOID_RETURN,
                            withIntArg(successCode)));
            sink.withStatement(
                    callInstance(
                            paramRef(responseParam),
                            KEKROP_WEB_RESPONSE_TYPE,
                            "writeEmpty",
                            VOID_RETURN));
            return;
        }

        if (conditionalGet) {
            // The not-modified outcome answers 304 with the headers and cookies copied above and
            // nothing
            // else: no body, no Content-Type, and never the @Status value or the null -> 404 rule
            // (WEB-HANDLER-DISPATCHER-15). It returns before the body is read, so no body is
            // written for it; a @ConditionalGet route that returns an ordinary response falls
            // through to the
            // rules below like any other route.
            BlockStatementBuilder notModifiedBlock = new BlockStatementBuilder();
            notModifiedBlock.withStatement(
                    callInstance(
                            paramRef(responseParam),
                            KEKROP_WEB_RESPONSE_TYPE,
                            "status",
                            VOID_RETURN,
                            withIntArg(304)));
            notModifiedBlock.withStatement(
                    callInstance(
                            paramRef(responseParam),
                            KEKROP_WEB_RESPONSE_TYPE,
                            "writeEmpty",
                            VOID_RETURN));
            notModifiedBlock.withStatement(new ReturnStatementBuilder().build());
            sink.withStatement(
                    new IfStatementBuilder()
                            .withCondition(
                                    callInstance(
                                            respRef, RESPONSE_TYPE, "notModified", BOOLEAN_RETURN))
                            .withThenStatement(notModifiedBlock.build())
                            .build());
        }

        KekropExpression body = callInstance(respRef, RESPONSE_TYPE, "body", OBJECT_RETURN);
        KekropLocalVariable bodyVar =
                new KekropLocalVariableBuilder("kekropBody", OBJECT_TYPE).build();
        sink.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(bodyVar)
                        .withInitializer(body)
                        .build());
        // Response<T>'s own body() is declared Object (D-level erasure of its generic argument) — a
        // DownloadFile body must be cast back before it can reach writeDownload(DownloadFile), the
        // identical "unwrap, then narrow" step every other Response<T> consumer already needs for
        // its
        // own concrete T.
        KekropExpression bodyExpression =
                isDownload ? cast(DOWNLOAD_FILE_TYPE, localRef(bodyVar)) : localRef(bodyVar);
        appendSuccessOrNotFound(
                sink, responseParam, returnInfo, successCode, bodyExpression, isDownload);
    }

    /**
     * Emits the answer to a refused {@code Outcome}: {@code if (outcome.refused())}, then one type test per refusal
     * record, each calling {@code writeRefusal} with the refusal, the status and the code resolved at build time and
     * returning (WEB-HANDLER-OUTCOME-4). The type test is a {@code Class.isInstance} call on a class literal. No
     * header or cookie of the route is written for it (WEB-HANDLER-OUTCOME-5), and neither {@code @Status} nor the
     * {@code 404} rule applies. A refusal of no listed type cannot occur while {@code R} is sealed; if one does,
     * the emitted {@code IllegalStateException} is a defect of the route that the generic 500 answers.
     */
    private static void appendRefusalDispatch(
            @NotNull StatementSink sink,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull KekropExpression outcomeRef,
            @NotNull List<OutcomeSupport.Refusal> refusals,
            @NotNull KekropMethodParameter responseParam) {
        BlockStatementBuilder refused = new BlockStatementBuilder();
        KekropLocalVariable refusalVar =
                new KekropLocalVariableBuilder("kekropRefusal", KEKROP_REFUSAL_TYPE).build();
        refused.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(refusalVar)
                        .withInitializer(
                                callInstance(
                                        outcomeRef,
                                        OUTCOME_TYPE,
                                        "refusal",
                                        returnTypeOf(KEKROP_REFUSAL_TYPE)))
                        .build());
        for (OutcomeSupport.Refusal refusal : refusals) {
            BlockStatementBuilder answer = new BlockStatementBuilder();
            answer.withStatement(
                    callInstance(
                            paramRef(responseParam),
                            KEKROP_WEB_RESPONSE_TYPE,
                            "writeRefusal",
                            VOID_RETURN,
                            new ArgSpec(KEKROP_REFUSAL_TYPE, localRef(refusalVar)),
                            withIntArg(refusal.status()),
                            withStringArg(
                                    new StringLiteralExpressionBuilder()
                                            .withValue(refusal.code())
                                            .build())));
            answer.withStatement(new ReturnStatementBuilder().build());
            KekropExpression isThisRefusal =
                    callInstance(
                            new ClassLiteralExpressionBuilder()
                                    .withType(complexType(refusal.qName()))
                                    .build(),
                            CLASS_TYPE,
                            "isInstance",
                            BOOLEAN_RETURN,
                            withObjectArg(localRef(refusalVar)));
            refused.withStatement(
                    new IfStatementBuilder()
                            .withCondition(isThisRefusal)
                            .withThenStatement(answer.build())
                            .build());
        }
        refused.withStatement(
                new ThrowStatementBuilder()
                        .withExpression(
                                new NewExpressionBuilder()
                                        .withType(ILLEGAL_STATE_EXCEPTION_TYPE)
                                        .withArgument(
                                                new StringLiteralExpressionBuilder()
                                                        .withValue(
                                                                "route "
                                                                        + controller.getQName()
                                                                        + "#"
                                                                        + method.getName()
                                                                        + ": returned a refusal that is none of the refusal types of its"
                                                                        + " Outcome")
                                                        .build())
                                        .build())
                        .build());
        sink.withStatement(
                new IfStatementBuilder()
                        .withCondition(
                                callInstance(outcomeRef, OUTCOME_TYPE, "refused", BOOLEAN_RETURN))
                        .withThenStatement(refused.build())
                        .build());
    }

    private static void appendSuccessOrNotFound(
            @NotNull StatementSink sink,
            @NotNull KekropMethodParameter responseParam,
            @NotNull RouteTableBuilder.ReturnInfo returnInfo,
            int successCode,
            @NotNull KekropExpression bodyExpression,
            boolean isDownload) {
        if (returnInfo.nullable()) {
            KekropExpression isNull =
                    new BinaryOperationExpressionBuilder()
                            .withLeft(bodyExpression)
                            .withOperator(BinaryOperator.EQUAL)
                            .withRight(new NullExpressionBuilder().build())
                            .build();
            BlockStatementBuilder notFoundBlock = new BlockStatementBuilder();
            notFoundBlock.withStatement(
                    callInstance(
                            paramRef(responseParam),
                            KEKROP_WEB_RESPONSE_TYPE,
                            "status",
                            VOID_RETURN,
                            withIntArg(404)));
            notFoundBlock.withStatement(
                    callInstance(
                            paramRef(responseParam),
                            KEKROP_WEB_RESPONSE_TYPE,
                            "writeEmpty",
                            VOID_RETURN));
            notFoundBlock.withStatement(new ReturnStatementBuilder().build());
            sink.withStatement(
                    new IfStatementBuilder()
                            .withCondition(isNull)
                            .withThenStatement(notFoundBlock.build())
                            .build());
        }
        sink.withStatement(
                callInstance(
                        paramRef(responseParam),
                        KEKROP_WEB_RESPONSE_TYPE,
                        "status",
                        VOID_RETURN,
                        withIntArg(successCode)));
        if (isDownload) {
            sink.withStatement(
                    callInstance(
                            paramRef(responseParam),
                            KEKROP_WEB_RESPONSE_TYPE,
                            "writeDownload",
                            VOID_RETURN,
                            new ArgSpec(DOWNLOAD_FILE_TYPE, bodyExpression)));
        } else {
            sink.withStatement(
                    callInstance(
                            paramRef(responseParam),
                            KEKROP_WEB_RESPONSE_TYPE,
                            "writeJson",
                            VOID_RETURN,
                            withObjectArg(bodyExpression)));
        }
    }

    /**
     * {@code for (String key : headersMap.keySet()) for (String value : headersMap.get(key))
     * response.header(key, value);} — written as nested iterator-driven {@code while} loops, never an
     * {@code EnhancedForStatement} (which {@code kekrop-bytecode}'s write side does not implement at all, a
     * fact verified directly against {@code StatementEmitter}'s own statement-kind switch before this
     * generator was written) and never an {@code ArrayList}-wrapping conversion either (no precedent
     * anywhere in this codebase for an external-constructor call whose argument's declared type is a
     * supertype of the parameter it targets). Fixed local names — the single (success-path) call site
     * below is the only one that ever needed them.
     */
    @NotNull
    private static KekropStatement buildHeaderCopyLoop(
            @NotNull KekropLocalVariable headersMapVar,
            @NotNull KekropMethodParameter responseParam) {
        return buildHeaderCopyLoop(headersMapVar, responseParam, "");
    }

    /**
     * The same loop as the two-argument overload, with every local it declares named uniquely by {@code
     * suffix} (the {@code buildMappedErrorBlock} call site: this model's locals are
     * keyed by name with no block-level scoping, {@code LocalSlots}'s own header — a fixed name reused
     * across two different catch clauses of the SAME generated {@code handle(...)} body would silently
     * rebind rather than merely warn, since the model never shadows). Never called with an empty {@code
     * suffix} outside the two-argument overload above, which is the one call site that never repeats
     * within a single generated body.
     */
    @NotNull
    private static KekropStatement buildHeaderCopyLoop(
            @NotNull KekropLocalVariable headersMapVar,
            @NotNull KekropMethodParameter responseParam,
            @NotNull String suffix) {
        KekropExpression keySet =
                callInstance(localRef(headersMapVar), MAP_TYPE, "keySet", SET_RETURN);
        KekropExpression keyIterator = callInstance(keySet, SET_TYPE, "iterator", ITERATOR_RETURN);
        KekropLocalVariable keyIt =
                new KekropLocalVariableBuilder("kekropHeaderKeyIt" + suffix, ITERATOR_TYPE).build();

        BlockStatementBuilder outerBody = new BlockStatementBuilder();
        KekropLocalVariable keyVar =
                new KekropLocalVariableBuilder("kekropHeaderKey" + suffix, STRING_TYPE).build();
        KekropExpression nextKey =
                callInstance(localRef(keyIt), ITERATOR_TYPE, "next", OBJECT_RETURN);
        outerBody.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(keyVar)
                        .withInitializer(cast(STRING_TYPE, nextKey))
                        .build());

        KekropExpression valuesRaw =
                callInstance(
                        localRef(headersMapVar),
                        MAP_TYPE,
                        "get",
                        OBJECT_RETURN,
                        withObjectArg(localRef(keyVar)));
        KekropLocalVariable valuesVar =
                new KekropLocalVariableBuilder("kekropHeaderValues" + suffix, LIST_TYPE).build();
        outerBody.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(valuesVar)
                        .withInitializer(cast(LIST_TYPE, valuesRaw))
                        .build());

        KekropExpression valueIterator =
                callInstance(localRef(valuesVar), LIST_TYPE, "iterator", ITERATOR_RETURN);
        KekropLocalVariable valueIt =
                new KekropLocalVariableBuilder("kekropHeaderValueIt" + suffix, ITERATOR_TYPE)
                        .build();
        outerBody.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(valueIt)
                        .withInitializer(valueIterator)
                        .build());

        BlockStatementBuilder innerBody = new BlockStatementBuilder();
        KekropLocalVariable valueVar =
                new KekropLocalVariableBuilder("kekropHeaderValue" + suffix, STRING_TYPE).build();
        KekropExpression nextValue =
                callInstance(localRef(valueIt), ITERATOR_TYPE, "next", OBJECT_RETURN);
        innerBody.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(valueVar)
                        .withInitializer(cast(STRING_TYPE, nextValue))
                        .build());
        innerBody.withStatement(
                callInstance(
                        paramRef(responseParam),
                        KEKROP_WEB_RESPONSE_TYPE,
                        "header",
                        VOID_RETURN,
                        withStringArg(localRef(keyVar)),
                        withStringArg(localRef(valueVar))));

        KekropExpression innerHasNext =
                callInstance(localRef(valueIt), ITERATOR_TYPE, "hasNext", BOOLEAN_RETURN);
        outerBody.withStatement(
                new WhileStatementBuilder()
                        .withCondition(innerHasNext)
                        .withBody(innerBody.build())
                        .build());

        BlockStatementBuilder outer = new BlockStatementBuilder();
        outer.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(keyIt)
                        .withInitializer(keyIterator)
                        .build());
        KekropExpression outerHasNext =
                callInstance(localRef(keyIt), ITERATOR_TYPE, "hasNext", BOOLEAN_RETURN);
        outer.withStatement(
                new WhileStatementBuilder()
                        .withCondition(outerHasNext)
                        .withBody(outerBody.build())
                        .build());
        return outer.build();
    }

    @NotNull
    private static KekropStatement buildCookieCopyLoop(
            @NotNull KekropLocalVariable cookiesVar, @NotNull KekropMethodParameter responseParam) {
        KekropComplexType responseCookieType = complexType("org.kekrop.web.ResponseCookie");
        KekropExpression iterator =
                callInstance(localRef(cookiesVar), LIST_TYPE, "iterator", ITERATOR_RETURN);
        KekropLocalVariable it =
                new KekropLocalVariableBuilder("kekropCookieIt", ITERATOR_TYPE).build();

        BlockStatementBuilder body = new BlockStatementBuilder();
        KekropExpression next = callInstance(localRef(it), ITERATOR_TYPE, "next", OBJECT_RETURN);
        KekropLocalVariable cookieVar =
                new KekropLocalVariableBuilder("kekropCookie", responseCookieType).build();
        body.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(cookieVar)
                        .withInitializer(cast(responseCookieType, next))
                        .build());
        body.withStatement(
                callInstance(
                        paramRef(responseParam),
                        KEKROP_WEB_RESPONSE_TYPE,
                        "cookie",
                        VOID_RETURN,
                        new ArgSpec(responseCookieType, localRef(cookieVar))));

        BlockStatementBuilder whole = new BlockStatementBuilder();
        whole.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(it)
                        .withInitializer(iterator)
                        .build());
        KekropExpression hasNext =
                callInstance(localRef(it), ITERATOR_TYPE, "hasNext", BOOLEAN_RETURN);
        whole.withStatement(
                new WhileStatementBuilder().withCondition(hasNext).withBody(body.build()).build());
        return whole.build();
    }

    // === @Body binding: JSON or multipart, selected by the body type's own shape
    // (WEB-HANDLER-MULTIPART-2) ===========

    /**
     * Binds a {@code @Body} parameter, of a route method or of an interceptor's {@code before(...)}: a
     * multipart body through {@link #buildMultipartBodyArgument}, any other as JSON. A JSON body is refused
     * with 415 unless its {@code Content-Type} starts with {@code application/json} (checked in
     * {@code preStatements}, before the try block); then, inside the try block, the bytes
     * are read once, checked for required members when {@code bodyChecks} covers the type
     * ({@link #appendBodyCheck}), and bound to the type.
     *
     * @param parameter           the {@code @Body} parameter, never {@code null}
     * @param requestParam        the generated handler's request parameter, never {@code null}
     * @param responseParam       the generated handler's response parameter, never {@code null}
     * @param controller          the controller declaring the route, never {@code null}
     * @param method              the route method, never {@code null}
     * @param resolver            resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @param seq                 numbers the generated local variables, never {@code null}
     * @param preStatements       receives the statements that run before the try block, never {@code null}
     * @param tryPrefixStatements receives the statements at the start of the try block, never {@code null}
     * @param bodyChecks          the host of the required-member check methods; {@code null} binds the body
     *                            without a check
     * @return a reference to the local variable holding the bound body, never {@code null}
     */
    @NotNull
    private static KekropExpression buildBodyArgument(
            @NotNull KekropMethodParameter parameter,
            @NotNull KekropMethodParameter requestParam,
            @NotNull KekropMethodParameter responseParam,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Counter seq,
            @NotNull List<KekropStatement> preStatements,
            @NotNull List<KekropStatement> tryPrefixStatements,
            @Nullable BodyCheckGenerator bodyChecks,
            @Nullable KekropLocalVariable @NotNull [] bodyBytes) {
        String bodyTypeName = parameter.getType().getName();
        if (OpenApiFragmentGenerator.isMultipart(bodyTypeName, resolver)) {
            return buildMultipartBodyArgument(
                    bodyTypeName,
                    requestParam,
                    controller,
                    method,
                    resolver,
                    seq,
                    tryPrefixStatements);
        }
        KekropComplexType bodyType = (KekropComplexType) parameter.getType();

        KekropLocalVariable ctVar =
                new KekropLocalVariableBuilder("kekropContentType" + seq.next(), STRING_TYPE)
                        .build();
        preStatements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(ctVar)
                        .withInitializer(
                                callInstance(
                                        paramRef(requestParam),
                                        KEKROP_WEB_REQUEST_TYPE,
                                        "contentType",
                                        STRING_RETURN))
                        .build());
        KekropExpression ctIsNull =
                new BinaryOperationExpressionBuilder()
                        .withLeft(localRef(ctVar))
                        .withOperator(BinaryOperator.EQUAL)
                        .withRight(new NullExpressionBuilder().build())
                        .build();
        preStatements.add(
                new IfStatementBuilder()
                        .withCondition(ctIsNull)
                        .withThenStatement(unsupportedMediaTypeAndReturn(responseParam))
                        .build());

        KekropLocalVariable lowerCtVar =
                new KekropLocalVariableBuilder("kekropContentTypeLower" + seq.next(), STRING_TYPE)
                        .build();
        preStatements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(lowerCtVar)
                        .withInitializer(
                                callInstance(
                                        localRef(ctVar), STRING_TYPE, "toLowerCase", STRING_RETURN))
                        .build());
        KekropExpression startsWith =
                callInstance(
                        localRef(lowerCtVar),
                        STRING_TYPE,
                        "startsWith",
                        BOOLEAN_RETURN,
                        withStringArg(
                                new StringLiteralExpressionBuilder()
                                        .withValue("application/json")
                                        .build()));
        KekropExpression notJson =
                new BinaryOperationExpressionBuilder()
                        .withLeft(startsWith)
                        .withOperator(BinaryOperator.EQUAL)
                        .withRight(new BooleanLiteralExpressionBuilder().withValue(false).build())
                        .build();
        preStatements.add(
                new IfStatementBuilder()
                        .withCondition(notJson)
                        .withThenStatement(unsupportedMediaTypeAndReturn(responseParam))
                        .build());

        KekropExpression bodyStream =
                callInstance(
                        paramRef(requestParam),
                        KEKROP_WEB_REQUEST_TYPE,
                        "body",
                        INPUT_STREAM_RETURN);
        // The bytes are kept in a local: the required-member check parses them first, as a tree,
        // and the typed bind parses them again afterwards.
        KekropLocalVariable bytesVar =
                new KekropLocalVariableBuilder("kekropBodyBytes" + seq.next(), BYTE_ARRAY_TYPE)
                        .build();
        tryPrefixStatements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(bytesVar)
                        .withInitializer(
                                callInstance(
                                        bodyStream,
                                        INPUT_STREAM_TYPE,
                                        "readAllBytes",
                                        BYTE_ARRAY_RETURN))
                        .build());
        KekropExpression bytesExpr = localRef(bytesVar);
        // An @Idempotent dispatcher fingerprints these very bytes (WEB-HANDLER-IDEMPOTENT-8); the
        // first read
        // wins, as the stream can be read once.
        if (bodyBytes[0] == null) {
            bodyBytes[0] = bytesVar;
        }
        // The check runs on the tree before the bean is bound: a DTO without a usable creator would
        // otherwise
        // fail to bind (400) before its missing required members could be reported (422). A tree of
        // the wrong
        // JSON shape is skipped by the check itself and refused by the bind (400).
        if (bodyChecks != null) {
            appendBodyCheck(
                    bodyChecks,
                    bodyType,
                    RouteTableBuilder.routeSite(controller, method),
                    bytesVar,
                    responseParam,
                    seq,
                    tryPrefixStatements);
        }
        KekropLocalVariable bodyVar =
                new KekropLocalVariableBuilder("kekropBody" + seq.next(), bodyType).build();
        tryPrefixStatements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(bodyVar)
                        .withInitializer(
                                typedJsonRead(
                                        bytesExpr,
                                        BYTE_ARRAY_TYPE,
                                        bodyType,
                                        RouteTableBuilder.routeSite(controller, method)))
                        .build());
        return localRef(bodyVar);
    }

    /**
     * The typed read of a JSON document into {@code type} through {@code KekropJson.readValue}
     * (WEB-HANDLER-BINDING-1). The {@code Class} overload cannot serve every type: a class literal erases
     * generics, so a {@code List<E>} read with {@code List.class} would leave every element a map and fail the
     * first typed use of one. A {@code List<E>} is therefore read by its element, in one of three ways:
     * <ul>
     *   <li>a wildcard element is first replaced by its upper bound ({@code ? extends X} by {@code X}; {@code ?}
     *       and {@code ? super X} by {@code Object});</li>
     *   <li>a plain, non-generic class element (a record, a DTO, a {@code @Variants} union) is read as
     *       {@code E[]}, which carries the element class and the union mapping with it, and wrapped in a
     *       mutable {@link java.util.ArrayList};</li>
     *   <li>any other element (a parameterised class, an array) is read through
     *       {@code KekropJson.readValue(byte[], String)} with the full declared type as a build-time canonical
     *       string.</li>
     * </ul>
     * Only a raw {@code List}, and any type that is not a {@code List}, is read as its erased class.
     *
     * @param source     the expression holding the document, never {@code null}
     * @param sourceType the type of {@code source}; only a {@code byte[]} is supported, never {@code null}
     * @param type       the declared type to bind, never {@code null}
     * @param site       names the route or interceptor and its method, for a build error, never {@code null}
     * @return an expression of type {@code type}, never {@code null}
     * @throws IllegalArgumentException if {@code sourceType} is not {@code byte[]}: a silent erased read of
     *                                  another source would bring the map-element failure back
     * @throws RouteTableException      if the element type cannot be rendered as a canonical type string (a
     *                                  type variable, or an array of a parameterised type); a build error, never
     *                                  a silent erased read
     */
    @NotNull
    static KekropExpression typedJsonRead(
            @NotNull KekropExpression source,
            @NotNull KekropType sourceType,
            @NotNull KekropComplexType type,
            @NotNull String site) {
        if (!BYTE_ARRAY_TYPE.equals(sourceType)) {
            // The typed read exists only for the byte[] the generated bind holds; a silent erased
            // read of another
            // source would reintroduce the map-element failure, so it is refused instead.
            throw new IllegalArgumentException(
                    "A typed JSON read binds only a byte[] source, but the source type is '"
                            + sourceType.getName()
                            + "'.");
        }
        KekropType element = listElement(type);
        if (element == null) {
            return cast(type, readByClass(source, sourceType, type));
        }
        if (element instanceof KekropComplexType plain && plain.getArgumentList().isEmpty()) {
            KekropType readType =
                    new KekropArrayTypeBuilder().withType(complexType(plain.getName())).build();
            KekropExpression array =
                    new CastExpressionBuilder()
                            .withType(readType)
                            .withExpression(readByClass(source, sourceType, readType))
                            .build();
            KekropExpression asList =
                    new ExternalMethodInvocationExpressionBuilder()
                            .withTarget(null)
                            .withOwnerType(complexType("java.util.Arrays"))
                            .withMethodName("asList")
                            .withReturnType(LIST_RETURN)
                            .withParameterType(
                                    new KekropArrayTypeBuilder().withType(OBJECT_TYPE).build())
                            .withArgument(array)
                            .build();
            // ArrayList(Collection) is the constructor the descriptor is synthesised for from the
            // argument's static type.
            KekropExpression asCollection = cast(complexType("java.util.Collection"), asList);
            KekropExpression copy =
                    new NewExpressionBuilder()
                            .withType(ARRAY_LIST_TYPE)
                            .withArgument(asCollection)
                            .build();
            return cast(type, copy);
        }
        // The canonical string is a build-time constant: KekropJson resolves it to a full generic
        // type, so the
        // elements bind as their declared type instead of as maps (WEB-HANDLER-BINDING-1).
        String canonical = LIST_QNAME + "<" + canonicalName(element, site, type) + ">";
        KekropExpression typedCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(KEKROP_JSON_TYPE)
                        .withMethodName("readValue")
                        .withReturnType(OBJECT_RETURN)
                        .withParameterType(sourceType)
                        .withParameterType(STRING_TYPE)
                        .withArgument(source)
                        .withArgument(
                                new StringLiteralExpressionBuilder().withValue(canonical).build())
                        .build();
        return cast(type, typedCall);
    }

    /** {@code KekropJson.readValue(source, X.class)}. */
    @NotNull
    private static KekropExpression readByClass(
            @NotNull KekropExpression source,
            @NotNull KekropType sourceType,
            @NotNull KekropType readType) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(KEKROP_JSON_TYPE)
                .withMethodName("readValue")
                .withReturnType(OBJECT_RETURN)
                .withParameterType(sourceType)
                .withParameterType(CLASS_TYPE)
                .withArgument(source)
                .withArgument(new ClassLiteralExpressionBuilder().withType(readType).build())
                .build();
    }

    /**
     * The element of a {@code List<E>} type with a wildcard replaced by its upper bound ({@code ? extends X} by
     * {@code X}; {@code ?} and {@code ? super X} by {@code java.lang.Object}), or {@code null} when {@code type} is
     * not a list with one type argument (a raw {@code List} stays erased).
     */
    @Nullable
    private static KekropType listElement(@NotNull KekropComplexType type) {
        if (!LIST_QNAME.equals(type.getName()) || type.getArgumentList().size() != 1) {
            return null;
        }
        return upperBound(type.getArgumentList().getFirst().getType());
    }

    /** A wildcard's upper bound; any other type as itself. */
    @NotNull
    private static KekropType upperBound(@NotNull KekropType type) {
        if (type instanceof KekropWildcardType wildcard) {
            // getBound() throws for an unbounded wildcard, so it is read only for an extends bound.
            if (wildcard.getBoundType() == KekropWildcardType.BoundType.EXTENDS) {
                KekropTypeArgument bound = wildcard.getBound();
                return upperBound(bound.getType());
            }
            return complexType("java.lang.Object");
        }
        return type;
    }

    /**
     * Renders {@code type} in the canonical form Jackson's {@code constructFromCanonical} resolves: a class by its
     * binary name ({@code $} for a nested class) with its arguments in angle brackets, a wildcard by its upper
     * bound, an array by its JVM binary name ({@code [Lcom.example.Item;}, {@code [I}) which {@code Class.forName}
     * accepts. A form this cannot express (a type variable, an array of a parameterised component, whose arguments
     * the binary name would drop) is a build error rather than a silent erased read.
     */
    @NotNull
    private static String canonicalName(
            @NotNull KekropType type, @NotNull String site, @NotNull KekropComplexType declared) {
        KekropType bound = upperBound(type);
        return switch (bound) {
            case KekropComplexType complex when complex.getArgumentList().isEmpty() ->
                    complex.getName();
            case KekropComplexType complex -> {
                StringBuilder out = new StringBuilder(complex.getName()).append('<');
                for (int i = 0; i < complex.getArgumentList().size(); i++) {
                    out.append(i == 0 ? "" : ",")
                            .append(
                                    canonicalName(
                                            complex.getArgumentList().get(i).getType(),
                                            site,
                                            declared));
                }
                yield out.append('>').toString();
            }
            case KekropArrayType ignored -> arrayBinaryName(bound, site, declared);
            default -> throw unrenderable(site, declared, bound);
        };
    }

    /** The JVM binary name of an array type, such as {@code [Lcom.example.Item;} or {@code [[I}. */
    @NotNull
    private static String arrayBinaryName(
            @NotNull KekropType type, @NotNull String site, @NotNull KekropComplexType declared) {
        KekropType component = upperBound(((KekropArrayType) type).getType());
        return switch (component) {
            case KekropArrayType ignored -> "[" + arrayBinaryName(component, site, declared);
            case KekropComplexType complex when complex.getArgumentList().isEmpty() ->
                    "[L" + complex.getName() + ";";
            case KekropSimpleType simple -> {
                for (SimpleTypeEnum candidate : SimpleTypeEnum.values()) {
                    if (simple.is(candidate) && candidate != SimpleTypeEnum.VOID) {
                        yield "["
                                + switch (candidate) {
                                    case BOOLEAN -> "Z";
                                    case BYTE -> "B";
                                    case CHAR -> "C";
                                    case DOUBLE -> "D";
                                    case FLOAT -> "F";
                                    case INT -> "I";
                                    case LONG -> "J";
                                    case SHORT -> "S";
                                    case VOID ->
                                            throw new IllegalStateException(
                                                    "void is excluded above");
                                };
                    }
                }
                throw unrenderable(site, declared, component);
            }
            default -> throw unrenderable(site, declared, component);
        };
    }

    @NotNull
    private static RouteTableException unrenderable(
            @NotNull String site,
            @NotNull KekropComplexType declared,
            @NotNull KekropType offending) {
        return new RouteTableException(
                site
                        + ": the @Body type "
                        + describe(declared)
                        + " has a type '"
                        + describe(offending)
                        + "' that cannot be written as a canonical type for the JSON bind (a type"
                        + " variable, or an array of a parameterised type); use a concrete class element type");
    }

    @NotNull
    private static String describe(@NotNull KekropType type) {
        return switch (type) {
            case KekropComplexType complex when !complex.getArgumentList().isEmpty() -> {
                StringBuilder out = new StringBuilder(complex.getName()).append('<');
                for (int i = 0; i < complex.getArgumentList().size(); i++) {
                    out.append(i == 0 ? "" : ", ")
                            .append(describe(complex.getArgumentList().get(i).getType()));
                }
                yield out.append('>').toString();
            }
            case KekropArrayType array -> describe(array.getType()) + "[]";
            default -> type.getName();
        };
    }

    /**
     * The required-member check of a JSON body (WEB-HANDLER-BODYVALIDATION-1..-4): the body bytes are parsed
     * as a tree, the generated check collects every violation, and any answers one 422 {@code INVALID_BODY}
     * before the body is bound to its type and before the route method runs. It is appended right after the
     * bytes are read, which is after the parameter validation stage that was inserted ahead of the body read,
     * so {@code INVALID_BODY} never mixes with {@code INVALID_PARAMETER}. Parsing as a tree first is what lets
     * the 422 win over the 400 a DTO without a usable creator would otherwise answer at the bind. Nothing is
     * added for a body the check does not cover (a scalar, a raw {@code List}, a DTO the check cannot model).
     *
     * @param bodyChecks    the host of the check methods, never {@code null}
     * @param bodyType      the declared type of the body, never {@code null}
     * @param routeSite     the route the body belongs to, named in a strict-body build error, never {@code null}
     * @param bytesVar      the local variable holding the body bytes already read, never {@code null}
     * @param responseParam the generated handler's response parameter, to which the 422 is written, never {@code null}
     * @param seq           numbers the generated local variables, never {@code null}
     * @param statements    receives the generated statements, never {@code null}
     */
    private static void appendBodyCheck(
            @NotNull BodyCheckGenerator bodyChecks,
            @NotNull KekropType bodyType,
            @NotNull String routeSite,
            @NotNull KekropLocalVariable bytesVar,
            @NotNull KekropMethodParameter responseParam,
            @NotNull Counter seq,
            @NotNull List<KekropStatement> statements) {
        KekropPlainMethod check = bodyChecks.rootCheck(bodyType, routeSite);
        if (check == null) {
            return;
        }
        KekropComplexType jsonNodeType = BodyCheckGenerator.JSON_NODE_TYPE;
        KekropExpression readTree =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(KEKROP_JSON_TYPE)
                        .withMethodName("readValue")
                        .withReturnType(OBJECT_RETURN)
                        .withParameterType(BYTE_ARRAY_TYPE)
                        .withParameterType(CLASS_TYPE)
                        .withArgument(localRef(bytesVar))
                        .withArgument(
                                new ClassLiteralExpressionBuilder().withType(jsonNodeType).build())
                        .build();
        KekropLocalVariable treeVar =
                new KekropLocalVariableBuilder("kekropBodyTree" + seq.next(), jsonNodeType).build();
        statements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(treeVar)
                        .withInitializer(cast(jsonNodeType, readTree))
                        .build());
        KekropComplexType collectorType = BodyCheckGenerator.COLLECTOR_TYPE;
        KekropLocalVariable collectorVar =
                new KekropLocalVariableBuilder("kekropBodyViolations" + seq.next(), collectorType)
                        .build();
        statements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(collectorVar)
                        .withInitializer(new NewExpressionBuilder().withType(collectorType).build())
                        .build());
        statements.add(BodyCheckGenerator.invoke(check, localRef(treeVar), localRef(collectorVar)));
        KekropLocalVariable listVar =
                new KekropLocalVariableBuilder("kekropBodyViolationList" + seq.next(), LIST_TYPE)
                        .build();
        statements.add(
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
        KekropExpression problem =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(BODY_PROBLEM_TYPE)
                        .withMethodName("invalidBody")
                        .withReturnType(returnTypeOf(PROBLEM_DETAILS_TYPE))
                        .withParameterType(LIST_TYPE)
                        .withArgument(localRef(listVar))
                        .build();
        statements.add(
                new IfStatementBuilder()
                        .withCondition(notEmpty)
                        .withThenStatement(problemAndReturn(responseParam, 422, problem))
                        .build());
    }

    // === @Body binding: multipart/form-data (WEB-HANDLER-MULTIPART-2)
    // =====================================

    /**
     * Binds a multipart {@code @Body} through {@code kekrop-web-core}'s own {@code MultipartParser} —
     * the runtime layer this generator binds through rather than re-implements (its own 415/413/400 mapping
     * and its two hard size limits stay entirely inside {@code kekrop-web-core}). No {@code @Part}
     * annotation exists or is added: a multipart part's own name is matched directly against the body
     * type's own field name, the identical "the type is the contract" shape a JSON body already uses.
     *
     * <p><b>Construction differs by DTO kind (a {@code KekropRecord} is
     * bound too, not merely tolerated).</b> A plain-class DTO is constructed via {@code new <BodyType>()}
     * followed by one direct field assignment per declared instance field, requiring the body type to
     * declare a no-argument constructor and only mutable (non-{@code final}) fields — both checked here,
     * as build errors ({@link #buildMultipartPlainBodyArgument}). A record DTO's own components are
     * ALWAYS {@code final} and can never be assigned after construction, so that shape does not apply to
     * it at all: {@link #buildMultipartRecordBodyArgument} instead constructs it through its own
     * canonical constructor, one argument per component in declaration order — each part parsed and
     * (for a non-nullable component) null-checked into a local variable BEFORE the constructor call,
     * never a post-construction assignment. Both build errors, or an unhandled bytecode-verification/
     * class-initialization failure, rather than a less specific one.
     *
     * <p><b>The two allowed field/component shapes, and only these:</b> one of type {@code UploadedFile}
     * binds via {@code MultipartFormData#file(name)}; one of type {@code java.lang.String} binds via
     * {@code MultipartFormData#field(name)}. Any other type — a repeated {@code List<UploadedFile>}
     * / {@code List<String>}, a nested DTO, a scalar the database's own logical-type set would accept — is
     * a build error naming it and its unsupported type, never a silent {@code null}/empty binding; none of
     * these shapes is named in the "Agreed design", so failing fast here is the honest answer
     * rather than a guess at a contract nobody specified.
     *
     * <p><b>The {@code KekropWebConfig} passed to {@code MultipartParser.parse} is the LIVE config of the
     * server that accepted this request, read straight off the request itself.</b>
     * gave {@code org.kekrop.web.core.server.KekropWebRequest#config()} exactly this reach — every {@code
     * KekropWebRequest} carries the {@code KekropWebConfig} its own {@code KekropWeb}/{@code KekropWebModule}
     * server was actually started with — so this call site simply calls {@code request.config()} rather than
     * building a fixed instance. Neither a static accessor nor a new parameter on the handler entry point
     * was introduced here: both were considered and rejected by the design, precisely because
     * this framework supports two independent {@code KekropWeb} runtimes in one JVM, and a shared anchor
     * would mean one server enforcing the other's upload limits. The 415/413/400 mapping and the two size
     * checks themselves still live entirely in {@code kekrop-web-core}, never duplicated here.
     */
    @NotNull
    private static KekropExpression buildMultipartBodyArgument(
            @NotNull String bodyTypeName,
            @NotNull KekropMethodParameter requestParam,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Counter seq,
            @NotNull List<KekropStatement> tryPrefixStatements) {
        // OpenApiFragmentGenerator#isMultipart already established this resolves to a
        // KekropPlainClass or
        // a KekropRecord (isMultipart's own isDtoLike gate) carrying at least
        // one non-static UploadedFile field/component — the same resolver call, never re-derived.
        KekropClass<?> dto = resolver.apply(bodyTypeName);
        if (dto instanceof KekropRecord record) {
            return buildMultipartRecordBodyArgument(
                    bodyTypeName,
                    record,
                    requestParam,
                    controller,
                    method,
                    seq,
                    tryPrefixStatements);
        }
        // isMultipart's own isDtoLike gate already refused any OTHER KekropClass kind — a
        // KekropEnum, a
        // KekropInterface, an unresolvable reference — so this is always a KekropPlainClass here.
        KekropPlainClass plain = (KekropPlainClass) dto;
        return buildMultipartPlainBodyArgument(
                bodyTypeName, plain, requestParam, controller, method, seq, tryPrefixStatements);
    }

    /**
     * Constructs the multipart parser call and its own {@code MultipartFormData} local variable — shared,
     * unchanged, between {@link #buildMultipartPlainBodyArgument} and {@link
     * #buildMultipartRecordBodyArgument}, so the two DTO-kind-specific
     * constructors never re-derive this one parse call independently.
     */
    @NotNull
    private static KekropLocalVariable buildMultipartFormVariable(
            @NotNull KekropMethodParameter requestParam,
            @NotNull Counter seq,
            @NotNull List<KekropStatement> tryPrefixStatements) {
        KekropExpression parseCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(MULTIPART_PARSER_TYPE)
                        .withMethodName("parse")
                        .withReturnType(MULTIPART_FORM_DATA_RETURN)
                        .withParameterType(STRING_TYPE)
                        .withParameterType(INPUT_STREAM_TYPE)
                        .withParameterType(KEKROP_WEB_CONFIG_TYPE)
                        .withArgument(
                                callInstance(
                                        paramRef(requestParam),
                                        KEKROP_WEB_REQUEST_TYPE,
                                        "contentType",
                                        STRING_RETURN))
                        .withArgument(
                                callInstance(
                                        paramRef(requestParam),
                                        KEKROP_WEB_REQUEST_TYPE,
                                        "body",
                                        INPUT_STREAM_RETURN))
                        .withArgument(
                                callInstance(
                                        paramRef(requestParam),
                                        KEKROP_WEB_REQUEST_TYPE,
                                        "config",
                                        KEKROP_WEB_CONFIG_RETURN))
                        .build();
        KekropLocalVariable formVar =
                new KekropLocalVariableBuilder("kekropForm" + seq.next(), MULTIPART_FORM_DATA_TYPE)
                        .build();
        tryPrefixStatements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(formVar)
                        .withInitializer(parseCall)
                        .build());
        return formVar;
    }

    /**
     * The plain-class half of multipart {@code @Body} binding — {@code new <BodyType>()} followed by one
     * direct field assignment per declared instance field, requiring a no-argument constructor and only
     * mutable (non-{@code final}) fields (both checked here, as build errors). Extracted out of {@link #buildMultipartBodyArgument}; see that
     * method's own Javadoc for why a record DTO needs the sibling {@link #buildMultipartRecordBodyArgument}
     * instead.
     */
    @NotNull
    private static KekropExpression buildMultipartPlainBodyArgument(
            @NotNull String bodyTypeName,
            @NotNull KekropPlainClass dto,
            @NotNull KekropMethodParameter requestParam,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull Counter seq,
            @NotNull List<KekropStatement> tryPrefixStatements) {
        if (!hasNoArgConstructor(dto)) {
            throw new RouteTableException(
                    "route "
                            + controller.getQName()
                            + "#"
                            + method.getName()
                            + "(): a multipart @Body type ('"
                            + bodyTypeName
                            + "') has no no-argument constructor —"
                            + " multipart binding constructs the body type directly (new "
                            + bodyTypeName
                            + "())"
                            + " and assigns each declared field by name, since kekrop-web-core exposes no"
                            + " reflection-based multipart-to-object binder (see MultipartFormData's own Javadoc)");
        }
        KekropComplexType bodyType = complexType(bodyTypeName);
        KekropLocalVariable formVar =
                buildMultipartFormVariable(requestParam, seq, tryPrefixStatements);

        KekropExpression newBody = new NewExpressionBuilder().withType(bodyType).build();
        KekropLocalVariable bodyVar =
                new KekropLocalVariableBuilder("kekropBody" + seq.next(), bodyType).build();
        tryPrefixStatements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(bodyVar)
                        .withInitializer(newBody)
                        .build());

        for (KekropClassField field : dto.getFieldMap().values()) {
            if (field.isStatic()) {
                continue;
            }
            if (field.getModifierList().contains(KekropModifier.FINAL)) {
                throw new RouteTableException(
                        "route "
                                + controller.getQName()
                                + "#"
                                + method.getName()
                                + "(): multipart @Body type '"
                                + bodyTypeName
                                + "' field '"
                                + field.getName()
                                + "' is final — multipart binding assigns each field AFTER construction, so every"
                                + " bound field must be mutable");
            }
            String fieldTypeName = field.getType().getName();
            boolean isFile = UPLOADED_FILE_QNAME.equals(fieldTypeName);
            if (!isFile && !STRING_QNAME.equals(fieldTypeName)) {
                throw new RouteTableException(
                        "route "
                                + controller.getQName()
                                + "#"
                                + method.getName()
                                + "(): multipart @Body type '"
                                + bodyTypeName
                                + "' field '"
                                + field.getName()
                                + "' has an unsupported type ('"
                                + fieldTypeName
                                + "') for multipart binding — only"
                                + " String and UploadedFile fields are bound (a repeated field/file, or any other"
                                + " type, is not supported)");
            }
            KekropComplexType partType = isFile ? UPLOADED_FILE_TYPE : STRING_TYPE;
            KekropReturnType partReturn = isFile ? UPLOADED_FILE_RETURN : STRING_RETURN;
            KekropExpression accessorCall =
                    callInstance(
                            localRef(formVar),
                            MULTIPART_FORM_DATA_TYPE,
                            isFile ? "file" : "field",
                            partReturn,
                            nameArgSpec(field.getName()));
            KekropExpression target =
                    new org.kekrop.model.ast.expression.fieldaccessor
                                    .FieldAccessorExpressionBuilder()
                            .withTarget(localRef(bodyVar))
                            .withField(field)
                            .build();

            boolean partNullable = OpenApiFragmentGenerator.isNullableMember(dto, field);
            if (partNullable) {
                tryPrefixStatements.add(
                        new VariableAssignmentStatementBuilder()
                                .withTarget(target)
                                .withValue(accessorCall)
                                .build());
                continue;
            }
            // Whether the part arrived is a runtime fact about THIS request, never a build-time
            // question
            // — a @NotNull field the request does not supply is the SAME "the request is missing
            // something mandatory" 400 every other automatic 400 in this generator already uses
            // (WEB-HANDLER-FAILURECODES-1's own "automatic codes" derivation), never a silent null
            // written through a
            // declared not-null contract (AGENTS.md Part 2's own hard nullability invariant).
            KekropLocalVariable partVar =
                    new KekropLocalVariableBuilder("kekropPart" + seq.next(), partType).build();
            tryPrefixStatements.add(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(partVar)
                            .withInitializer(accessorCall)
                            .build());
            KekropExpression partIsNull =
                    new BinaryOperationExpressionBuilder()
                            .withLeft(localRef(partVar))
                            .withOperator(BinaryOperator.EQUAL)
                            .withRight(new NullExpressionBuilder().build())
                            .build();
            KekropExpression missingPartException =
                    new NewExpressionBuilder()
                            .withType(KEKROP_BAD_REQUEST_EXCEPTION_TYPE)
                            .withArgument(
                                    new StringLiteralExpressionBuilder()
                                            .withValue(
                                                    "The multipart request is missing the required part '"
                                                            + field.getName()
                                                            + "'.")
                                            .build())
                            .build();
            BlockStatementBuilder missingPartBlock = new BlockStatementBuilder();
            missingPartBlock.withStatement(
                    new ThrowStatementBuilder().withExpression(missingPartException).build());
            tryPrefixStatements.add(
                    new IfStatementBuilder()
                            .withCondition(partIsNull)
                            .withThenStatement(missingPartBlock.build())
                            .build());
            tryPrefixStatements.add(
                    new VariableAssignmentStatementBuilder()
                            .withTarget(target)
                            .withValue(localRef(partVar))
                            .build());
        }
        return localRef(bodyVar);
    }

    /**
     * The record half of multipart {@code @Body} binding: {@code isMultipart} recognises a {@code KekropRecord} but this generator still cast every
     * multipart DTO to {@code KekropPlainClass}, crashing with an unhandled {@code ClassCastException} the
     * instant a record @Body carried an {@code UploadedFile} component. A record's own components are
     * ALWAYS {@code final} (JLS 8.10.1) and can never be assigned after construction, so the plain-class
     * shape ({@code new <Type>()} + field assignment) is not merely inconvenient here, it is impossible —
     * {@code hasNoArgConstructor}/the {@code final}-field rejection do not apply to a record at all.
     * Instead, this constructs {@code dto} through its own CANONICAL constructor: one argument per {@link
     * KekropRecordComponent}, in {@link KekropRecord#getRecordComponents()}'s own DECLARATION order — the
     * exact order and exact per-component types (JLS 8.10.4) the canonical constructor's own descriptor
     * always carries, compiler-generated or explicit, so no search for "the right" constructor among
     * however many a record happens to declare is needed; supplying that one argument list is always
     * correct regardless. Each part is read into a local variable and (for a non-nullable component)
     * null-checked into the SAME "the request is missing something mandatory" 400 {@link
     * #buildMultipartPlainBodyArgument} already raises (WEB-HANDLER-FAILURECODES-1's own "automatic codes" derivation)
     * BEFORE the constructor call, since there is no later assignment to defer the check to; the write side
     * ({@code kekrop-bytecode}'s {@code ExpressionEmitter#emitNew}) synthesises the {@code invokespecial}
     * descriptor from each argument expression's own declared type, so every local variable here is
     * declared with the EXACT {@code partType} (String/UploadedFile) the matching component itself
     * declares, never a wider or narrower one.
     */
    @NotNull
    private static KekropExpression buildMultipartRecordBodyArgument(
            @NotNull String bodyTypeName,
            @NotNull KekropRecord dto,
            @NotNull KekropMethodParameter requestParam,
            @NotNull KekropPlainClass controller,
            @NotNull KekropPlainMethod method,
            @NotNull Counter seq,
            @NotNull List<KekropStatement> tryPrefixStatements) {
        KekropComplexType bodyType = complexType(bodyTypeName);
        KekropLocalVariable formVar =
                buildMultipartFormVariable(requestParam, seq, tryPrefixStatements);

        NewExpressionBuilder constructorCall = new NewExpressionBuilder().withType(bodyType);
        for (KekropRecordComponent component : dto.getRecordComponents()) {
            String componentTypeName = component.getType().getName();
            boolean isFile = UPLOADED_FILE_QNAME.equals(componentTypeName);
            if (!isFile && !STRING_QNAME.equals(componentTypeName)) {
                throw new RouteTableException(
                        "route "
                                + controller.getQName()
                                + "#"
                                + method.getName()
                                + "(): multipart @Body type '"
                                + bodyTypeName
                                + "' record component '"
                                + component.getName()
                                + "' has an unsupported type ('"
                                + componentTypeName
                                + "') for multipart binding — only"
                                + " String and UploadedFile components are bound (a repeated component, or any other"
                                + " type, is not supported)");
            }
            KekropComplexType partType = isFile ? UPLOADED_FILE_TYPE : STRING_TYPE;
            KekropReturnType partReturn = isFile ? UPLOADED_FILE_RETURN : STRING_RETURN;
            KekropExpression accessorCall =
                    callInstance(
                            localRef(formVar),
                            MULTIPART_FORM_DATA_TYPE,
                            isFile ? "file" : "field",
                            partReturn,
                            nameArgSpec(component.getName()));

            boolean partNullable =
                    OpenApiFragmentGenerator.isNullableMember(
                            dto, component.getName(), component.getAnnotationMap());
            if (partNullable) {
                // No post-construction assignment exists to defer to — the accessor call's own
                // result
                // (possibly null) becomes this component's constructor argument directly.
                constructorCall.withArgument(accessorCall);
                continue;
            }
            KekropLocalVariable partVar =
                    new KekropLocalVariableBuilder("kekropPart" + seq.next(), partType).build();
            tryPrefixStatements.add(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(partVar)
                            .withInitializer(accessorCall)
                            .build());
            KekropExpression partIsNull =
                    new BinaryOperationExpressionBuilder()
                            .withLeft(localRef(partVar))
                            .withOperator(BinaryOperator.EQUAL)
                            .withRight(new NullExpressionBuilder().build())
                            .build();
            KekropExpression missingPartException =
                    new NewExpressionBuilder()
                            .withType(KEKROP_BAD_REQUEST_EXCEPTION_TYPE)
                            .withArgument(
                                    new StringLiteralExpressionBuilder()
                                            .withValue(
                                                    "The multipart request is missing the required part '"
                                                            + component.getName()
                                                            + "'.")
                                            .build())
                            .build();
            BlockStatementBuilder missingPartBlock = new BlockStatementBuilder();
            missingPartBlock.withStatement(
                    new ThrowStatementBuilder().withExpression(missingPartException).build());
            tryPrefixStatements.add(
                    new IfStatementBuilder()
                            .withCondition(partIsNull)
                            .withThenStatement(missingPartBlock.build())
                            .build());
            // The now-non-null local variable becomes this component's constructor argument — there
            // is no
            // field to assign into afterward, unlike buildMultipartPlainBodyArgument's own final
            // step.
            constructorCall.withArgument(localRef(partVar));
        }

        KekropExpression newBody = constructorCall.build();
        KekropLocalVariable bodyVar =
                new KekropLocalVariableBuilder("kekropBody" + seq.next(), bodyType).build();
        tryPrefixStatements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(bodyVar)
                        .withInitializer(newBody)
                        .build());
        return localRef(bodyVar);
    }

    /**
     * Whether {@code dto} declares a constructor taking no arguments — required for {@link
     * #buildMultipartPlainBodyArgument}'s own plain-class binding, which constructs the body type
     * directly. Never called for a record: {@link
     * #buildMultipartRecordBodyArgument} constructs through the canonical constructor instead, which is
     * never a no-argument one for a record carrying at least one component (the very thing {@code
     * isMultipart} already required to reach this path at all).
     */
    private static boolean hasNoArgConstructor(@NotNull KekropPlainClass dto) {
        for (KekropConstructor constructor : dto.getConstructorList()) {
            if (constructor.getParameterList().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    @NotNull
    private static ArgSpec nameArgSpec(@NotNull String name) {
        return withStringArg(new StringLiteralExpressionBuilder().withValue(name).build());
    }

    @NotNull
    private static KekropStatement unsupportedMediaTypeAndReturn(
            @NotNull KekropMethodParameter responseParam) {
        BlockStatementBuilder block = new BlockStatementBuilder();
        KekropExpression problem =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(PROBLEM_DETAILS_TYPE)
                        .withMethodName("unsupportedMediaType")
                        .withReturnType(returnTypeOf(PROBLEM_DETAILS_TYPE))
                        .withParameterType(STRING_TYPE)
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue(
                                                "The request body's Content-Type must be application/json.")
                                        .build())
                        .build();
        block.withStatement(
                callInstance(
                        paramRef(responseParam),
                        KEKROP_WEB_RESPONSE_TYPE,
                        "status",
                        VOID_RETURN,
                        withIntArg(415)));
        block.withStatement(
                callInstance(
                        paramRef(responseParam),
                        KEKROP_WEB_RESPONSE_TYPE,
                        "writeProblem",
                        VOID_RETURN,
                        new ArgSpec(PROBLEM_DETAILS_TYPE, problem)));
        block.withStatement(new ReturnStatementBuilder().build());
        return block.build();
    }

    // === group (@PathGroup/@QueryGroup/@HeaderGroup/@CookieGroup) argument construction
    // ================

    /** One bound group parameter's own constructed argument: the expression/local variable
     * the caller passes on to the controller call, plus whether this binding is (or extends) {@code
     * PageQuery} — the one fact {@link #buildHandlerClass} needs, on top of the expression itself, to
     * decide whether to also emit the validity check. {@code argVar}'s own declared type is
     * always the group INTERFACE's type (never the implementation's), matching {@code
     * argumentExpression} — exposed separately only so the validation check can call {@code page()}/
     * {@code size()} on it without re-deriving the interface type from the expression. */
    private record GroupBinding(
            @NotNull KekropExpression argumentExpression,
            @NotNull KekropLocalVariable argVar,
            @NotNull KekropComplexType ifaceType,
            boolean pageQuery,
            @NotNull ParameterSource source) {}

    @NotNull
    private static GroupBinding buildGroupArgument(
            @NotNull Context ctx,
            @NotNull String consumerPackage,
            @NotNull KekropMethodParameter parameter,
            @NotNull KekropMethodParameter requestParam,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Counter seq,
            @NotNull List<KekropStatement> preStatements) {
        KekropComplexType ifaceType = (KekropComplexType) parameter.getType();
        KekropClass<?> resolved = resolver.apply(ifaceType.getName());
        // Defensive only: RouteTableBuilder#buildParameters (already run for this same method)
        // already
        // refused an unresolvable/non-group type before this point was ever reached.
        KekropInterface iface = (KekropInterface) resolved;
        ParameterSource source =
                Objects.requireNonNull(
                        RouteTableBuilder.groupSource(iface),
                        "RouteTableBuilder#buildParameters must already have refused a non-single-marker group interface");
        Map<String, RouteTableBuilder.Owned> members = new LinkedHashMap<>();
        RouteTableBuilder.gatherGroupMembers(
                iface, source, resolver, members, new java.util.HashSet<>());
        List<String> keys = new ArrayList<>();
        // keys of the List<T> header members: fed from headers(name), not header(name)
        java.util.Set<String> listKeys = new java.util.TreeSet<>();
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

        // a group interface used DIRECTLY as this parameter's own type may be a LIBRARY
        // interface (never entered into this build's own model, so no Handler ever creates its
        // implementation) — resolveDirectUseImplementationQName tells the two cases apart and
        // creates
        // the implementation itself, into the CONSUMING route class's own package, exactly when
        // needed;
        // an in-build interface is unaffected (same implementationQName(String) as for any in-build
        // interface).
        String implQName =
                GroupImplementationGenerator.resolveDirectUseImplementationQName(
                        ctx, iface, consumerPackage);
        KekropComplexType implType = complexType(implQName);

        KekropExpression rawMapExpression;
        if (source == ParameterSource.PATH) {
            rawMapExpression =
                    callInstance(
                            paramRef(requestParam),
                            KEKROP_WEB_REQUEST_TYPE,
                            "pathVariables",
                            MAP_RETURN);
        } else {
            // the local is declared MAP_TYPE, never HASH_MAP_TYPE — GroupImplementationGenerator
            // declares the implementation's own constructor parameter as java.util.Map (its own Map
            // contract, WEB-HANDLER-GROUPS-1), and the write side (ExpressionEmitter#emitNew)
            // synthesises the
            // invokespecial descriptor from this LOCAL's own declared type
            // (ExpressionTypes#descriptorOf), never from
            // the constructor it is actually calling. A HashMap-declared local therefore named a
            // constructor
            // descriptor ("(Ljava/util/HashMap;)V") that does not exist, and every non-PATH group
            // binding
            // died with NoSuchMethodError on its very first request (the rig). Widening the LOCAL's
            // declared type (not narrowing the generated constructor to HashMap, which would pin a
            // concrete
            // implementation class into the group implementation's published Map contract) keeps
            // that
            // contract intact and needs no runtime cast: a HashMap instance assigned into a
            // Map-declared
            // local is an ordinary widening reference conversion, verifiable by construction.
            KekropLocalVariable mapVar =
                    new KekropLocalVariableBuilder("kekropMap" + seq.next(), MAP_TYPE).build();
            preStatements.add(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(mapVar)
                            .withInitializer(
                                    new NewExpressionBuilder().withType(HASH_MAP_TYPE).build())
                            .build());
            for (String key : keys) {
                preStatements.add(
                        buildRawMapEntryStatement(
                                mapVar, key, key, source, false, requestParam, seq));
            }
            for (String key : listKeys) {
                preStatements.add(
                        buildRawMapEntryStatement(
                                mapVar,
                                GroupImplementationGenerator.rawKeyOf(source, key),
                                key,
                                source,
                                true,
                                requestParam,
                                seq));
            }
            rawMapExpression = localRef(mapVar);
        }

        KekropExpression construction =
                new NewExpressionBuilder()
                        .withType(implType)
                        .withArgument(rawMapExpression)
                        .build();
        KekropLocalVariable argVar =
                new KekropLocalVariableBuilder("kekropArg" + seq.next(), ifaceType).build();
        preStatements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(argVar)
                        .withInitializer(construction)
                        .build());
        boolean pageQuery = RouteTableBuilder.isPageQueryGroup(iface, resolver);
        return new GroupBinding(localRef(argVar), argVar, ifaceType, pageQuery, source);
    }

    /**
     * Emits ONE validation stage for the query/header/cookie
     * groups {@code bindings} bound at one point of the request — an interceptor's own {@code
     * before(...)} parameters, or the route method's own: a fresh shared violation list, {@code
     * ((ValidatableGroup) group).collectViolations(violations)} for every group (every member of it,
     * every failure kept), and — {@code rangeCheck} only, i.e. the route method's own stage (WEB-HANDLER-PAGEQUERY-1) —
     * {@code PageQueryValidator.collectViolations(...)} for each {@code PageQuery} group against the
     * LIVE, request-scoped {@code KekropWebConfig#pageSizeMax()} ({@code request.config()}, the
     * reach /WEB-HANDLER-MULTIPART-2 established), so a bad enum and a bad {@code size} land in the
     * SAME list. A
     * non-empty list answers one {@code 422 INVALID_PARAMETER} and returns before anything further runs.
     *
     * <p>The group locals are declared with the group INTERFACE's type; the validation seam is reached
     * through a checked cast to {@code ValidatableGroup} (the generated implementation implements it,
     * {@code GroupImplementationGenerator}), never by re-declaring the local as the implementation class
     * — that class is created by a different {@code Handler} and may not exist in the model yet.
     *
     * @return the statements to insert, empty when {@code bindings} is empty
     */
    @NotNull
    private static List<KekropStatement> buildValidationStage(
            @NotNull List<GroupBinding> bindings,
            boolean rangeCheck,
            @NotNull KekropMethodParameter requestParam,
            @NotNull KekropMethodParameter responseParam,
            @NotNull Counter seq) {
        List<KekropStatement> statements = new ArrayList<>();
        if (bindings.isEmpty()) {
            return statements;
        }
        KekropLocalVariable violationsVar =
                new KekropLocalVariableBuilder("kekropViolations" + seq.next(), LIST_TYPE).build();
        statements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(violationsVar)
                        .withInitializer(
                                new NewExpressionBuilder().withType(ARRAY_LIST_TYPE).build())
                        .build());
        for (GroupBinding binding : bindings) {
            statements.add(
                    callInstance(
                            cast(VALIDATABLE_GROUP_TYPE, localRef(binding.argVar())),
                            VALIDATABLE_GROUP_TYPE,
                            "collectViolations",
                            VOID_RETURN,
                            new ArgSpec(LIST_TYPE, localRef(violationsVar))));
        }
        if (rangeCheck) {
            for (GroupBinding binding : bindings) {
                if (!binding.pageQuery()) {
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
                statements.add(
                        new ExternalMethodInvocationExpressionBuilder()
                                .withTarget(null)
                                .withOwnerType(PAGE_QUERY_VALIDATOR_TYPE)
                                .withMethodName("collectViolations")
                                .withReturnType(VOID_RETURN)
                                .withParameterType(PAGE_QUERY_TYPE)
                                .withParameterType(INT_PRIMITIVE_TYPE)
                                .withParameterType(LIST_TYPE)
                                .withArgument(cast(PAGE_QUERY_TYPE, localRef(binding.argVar())))
                                .withArgument(maxSizeCall)
                                .withArgument(localRef(violationsVar))
                                .build());
            }
        }
        KekropExpression notEmpty =
                new BinaryOperationExpressionBuilder()
                        .withLeft(
                                callInstance(
                                        localRef(violationsVar),
                                        LIST_TYPE,
                                        "isEmpty",
                                        BOOLEAN_RETURN))
                        .withOperator(BinaryOperator.EQUAL)
                        .withRight(new BooleanLiteralExpressionBuilder().withValue(false).build())
                        .build();
        KekropExpression problem =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(PARAMETER_PROBLEM_TYPE)
                        .withMethodName("invalidParameter")
                        .withReturnType(returnTypeOf(PROBLEM_DETAILS_TYPE))
                        .withParameterType(LIST_TYPE)
                        .withArgument(localRef(violationsVar))
                        .build();
        statements.add(
                new IfStatementBuilder()
                        .withCondition(notEmpty)
                        .withThenStatement(problemAndReturn(responseParam, 422, problem))
                        .build());
        return statements;
    }

    /**
     * The path stage: every path group is asked for its violations into one fresh
     * list, and ANY entry answers the standard {@code 404} — the entries themselves are never reported
     * (a path is not something the client can correct, so no hint). The problem is {@code
     * ParameterProblem.unresolvablePath(request.path())}, the router's own not-found body.
     *
     * @return the statements to append, empty when there is no path group
     */
    @NotNull
    private static List<KekropStatement> buildPathValidation(
            @NotNull List<GroupBinding> pathBindings,
            @NotNull KekropMethodParameter requestParam,
            @NotNull KekropMethodParameter responseParam,
            @NotNull Counter seq) {
        List<KekropStatement> statements = new ArrayList<>();
        if (pathBindings.isEmpty()) {
            return statements;
        }
        KekropLocalVariable violationsVar =
                new KekropLocalVariableBuilder("kekropPathViolations" + seq.next(), LIST_TYPE)
                        .build();
        statements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(violationsVar)
                        .withInitializer(
                                new NewExpressionBuilder().withType(ARRAY_LIST_TYPE).build())
                        .build());
        for (GroupBinding binding : pathBindings) {
            statements.add(
                    callInstance(
                            cast(VALIDATABLE_GROUP_TYPE, localRef(binding.argVar())),
                            VALIDATABLE_GROUP_TYPE,
                            "collectViolations",
                            VOID_RETURN,
                            new ArgSpec(LIST_TYPE, localRef(violationsVar))));
        }
        KekropExpression notEmpty =
                new BinaryOperationExpressionBuilder()
                        .withLeft(
                                callInstance(
                                        localRef(violationsVar),
                                        LIST_TYPE,
                                        "isEmpty",
                                        BOOLEAN_RETURN))
                        .withOperator(BinaryOperator.EQUAL)
                        .withRight(new BooleanLiteralExpressionBuilder().withValue(false).build())
                        .build();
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
        statements.add(
                new IfStatementBuilder()
                        .withCondition(notEmpty)
                        .withThenStatement(problemAndReturn(responseParam, 404, problem))
                        .build());
        return statements;
    }

    /** {@code response.status(status); response.writeProblem(problem); return;} as one block. */
    @NotNull
    private static KekropStatement problemAndReturn(
            @NotNull KekropMethodParameter responseParam,
            int status,
            @NotNull KekropExpression problem) {
        BlockStatementBuilder block = new BlockStatementBuilder();
        block.withStatement(
                callInstance(
                        paramRef(responseParam),
                        KEKROP_WEB_RESPONSE_TYPE,
                        "status",
                        VOID_RETURN,
                        withIntArg(status)));
        block.withStatement(
                callInstance(
                        paramRef(responseParam),
                        KEKROP_WEB_RESPONSE_TYPE,
                        "writeProblem",
                        VOID_RETURN,
                        new ArgSpec(PROBLEM_DETAILS_TYPE, problem)));
        block.withStatement(new ReturnStatementBuilder().build());
        return block.build();
    }

    /**
     * One raw-map entry: {@code QUERY} and a {@code List<T>} {@code HEADER} member store the whole
     * {@code List<String>} ({@code request.queryParams(key)} / {@code request.headers(key)}, WEB-HANDLER-GROUPS-4);
     * an absent key contributes no entry at all — the list lookup returns an empty list only when the key
     * is genuinely absent, WEB-HANDLER-GROUPS-1's own distinction from {@code ?name=}. A scalar {@code HEADER}
     * member and {@code COOKIE} store a scalar {@code String} (only when present). {@code rawKey} is the map key
     * written ({@code key} plus {@code "[]"} for a {@code List<T>} header member, WEB-HANDLER-GROUPS-14); {@code key}
     * is the request-side name. Header lookup is already
     * case-insensitive inside {@code KekropWebRequest#header} itself, so the map this dispatcher builds is
     * populated under the SAME (Kebab-Case-derived, exact) key text the generated group implementation will later
     * {@code Map.get} with — no case-insensitive map structure is needed on this side at all.
     */
    @NotNull
    private static KekropStatement buildRawMapEntryStatement(
            @NotNull KekropLocalVariable mapVar,
            @NotNull String rawKey,
            @NotNull String key,
            @NotNull ParameterSource source,
            boolean listMember,
            @NotNull KekropMethodParameter requestParam,
            @NotNull Counter seq) {
        KekropExpression keyLiteral = new StringLiteralExpressionBuilder().withValue(key).build();
        KekropExpression rawKeyLiteral =
                new StringLiteralExpressionBuilder().withValue(rawKey).build();
        if (source == ParameterSource.QUERY || (source == ParameterSource.HEADER && listMember)) {
            KekropLocalVariable valuesVar =
                    new KekropLocalVariableBuilder("kekropQueryValues" + seq.next(), LIST_TYPE)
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
            KekropExpression notEmpty =
                    new BinaryOperationExpressionBuilder()
                            .withLeft(isEmpty)
                            .withOperator(BinaryOperator.EQUAL)
                            .withRight(
                                    new BooleanLiteralExpressionBuilder().withValue(false).build())
                            .build();
            KekropStatement put =
                    callInstance(
                            localRef(mapVar),
                            MAP_TYPE,
                            "put",
                            OBJECT_RETURN,
                            withObjectArg(rawKeyLiteral),
                            withObjectArg(localRef(valuesVar)));
            block.withStatement(
                    new IfStatementBuilder()
                            .withCondition(notEmpty)
                            .withThenStatement(put)
                            .build());
            return block.build();
        }
        String methodName = source == ParameterSource.HEADER ? "header" : "cookie";
        KekropLocalVariable valueVar =
                new KekropLocalVariableBuilder("kekropRawValue" + seq.next(), STRING_TYPE).build();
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
        KekropExpression notNull =
                new BinaryOperationExpressionBuilder()
                        .withLeft(localRef(valueVar))
                        .withOperator(BinaryOperator.NOT_EQUAL)
                        .withRight(new NullExpressionBuilder().build())
                        .build();
        KekropStatement put =
                callInstance(
                        localRef(mapVar),
                        MAP_TYPE,
                        "put",
                        OBJECT_RETURN,
                        withObjectArg(rawKeyLiteral),
                        withObjectArg(localRef(valueVar)));
        block.withStatement(
                new IfStatementBuilder().withCondition(notNull).withThenStatement(put).build());
        return block.build();
    }

    // === exception -> mapped-status response
    // ===========================================================

    /**
     * {@code ProblemDetails.titleFor(status)} - the title of a mapped-status problem, resolved at runtime
     * through {@code kekrop-web-core} (WEB-HANDLER-DISPATCHER-13, WEB-CORE-PROBLEM-18), so no title table or
     * title constant is baked here. Package-private: the socket half's {@code buildRefusedCatchBlock} emits
     * the identical call.
     */
    @NotNull
    static KekropExpression titleExpressionFor(int status) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(PROBLEM_DETAILS_TYPE)
                .withMethodName("titleFor")
                .withReturnType(returnTypeOf(STRING_TYPE))
                .withParameterType(INT_PRIMITIVE_TYPE)
                .withArgument(intLiteral(status))
                .build();
    }

    /**
     * The fixed, non-leaking detail text a {@code 5xx} catch clause uses in place of the caught
     * exception's own message ("A 5xx response never carries errors()
     * or the exception message"). Reachable for an explicit {@code @StatusCode(5xx)}, {@code 500}
     * included as of — a
     * non-{@code KekropWebException} declared exception resolving to a plain, unresolvable, or explicit
     * {@code 500} still gets no catch clause of its own at all (this class's own top-level javadoc:
     * {@code RequestDispatchHandler}'s generic fallback already covers it without re-catching, and it
     * has no {@code headers()} worth copying either way). Mirrors {@code
     * ProblemDetails#GENERIC_INTERNAL_SERVER_ERROR_DETAIL}'s own text —
     * {@code kekrop-web-handler} cannot reference that constant directly (it depends on {@code
     * kekrop-web}, never {@code kekrop-web-core}, WEB-HANDLER-CLASSPATH-2), so the literal is duplicated here rather
     * than adding a dependency for one string.
     *
     * <p>Package-private ({@code SocketDispatcherGenerator}) — the socket half's own {@code
     * buildRefusedCatchBlock} reuses this exact literal, never a second copy.
     */
    static final String GENERIC_SERVER_ERROR_DETAIL = "An unexpected error occurred.";

    /**
     * Builds the {@code response.status(status); response.writeProblem(ProblemDetails.of(...))} block a
     * catch clause runs. {@code code} is resolved from {@code qName}'s own
     * hierarchy via {@link RouteTableBuilder#resolveErrorCode} — the SAME closest-annotation-wins walk
     * {@code build()}'s own throwable pass already runs — falling back to {@link
     * RouteTableBuilder#statusDerivedErrorCode} when no {@code @ErrorCode} is found anywhere in the
     * chain. A {@code 5xx} status uses {@link #GENERIC_SERVER_ERROR_DETAIL} and the four-argument {@code
     * ProblemDetails.of(int, String, String, String)} form, never the caught exception's own message or
     * its {@code errors()} ("The existing safety rule stays"); every other status
     * uses the caught exception's own message and the five-argument {@code ProblemDetails.of(int, String,
     * String, String, List)} form. {@code caught.errors()} is passed through unchanged ONLY when {@code
     * qName} is itself a {@code KekropWebException} — the one type across this framework that
     * structurally declares it ({@link RouteTableBuilder#isSubtypeOf(String, String, Function)}); a
     * declared exception recognized
     * via {@code @StatusCode}/{@code @ErrorCode} alone need not extend it at all (a fixture proves exactly
     * this — a plain {@code RuntimeException} carrying only {@code @StatusCode}), in which case an empty
     * {@code List.of()} is passed instead of a call the JVM verifier would otherwise refuse to link.
     *
     * <p><b>An exception's own attached response headers are copied onto the response FIRST, before
     * {@code status}/{@code writeProblem}</b> — the same "headers/cookies attached
     * before the body write" ordering WEB-HANDLER-DISPATCHER-1 already uses for a returned {@code Response<T>}. Only a
     * genuine {@code KekropWebException} carries {@code org.kekrop.web.KekropWebException#headers()}
     * at all — the identical {@link RouteTableBuilder#isSubtypeOf(String, String, Function)} guard {@link
     * #errorsExpressionFor} already applies for {@code errors()} — so a plain exception recognized via
     * {@code @StatusCode}/{@code @ErrorCode} alone contributes no header copy, and an existing error
     * response with no attached header is byte-for-byte unchanged (no headers loop is even emitted).
     * {@code seq} names every local this copy declares, so two calls of this method within the SAME
     * generated {@code handle(...)} body (one per catch clause) never redeclare the same local name —
     * this model's own locals are keyed by name with no block-level scoping ({@code LocalSlots}'s own
     * header), so re-declaring one would silently rebind, not merely warn.
     */
    @NotNull
    private static BlockStatementBuilder buildMappedErrorBlock(
            @NotNull KekropMethodParameter responseParam,
            @NotNull KekropLocalVariable caught,
            int status,
            @NotNull String qName,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Counter seq) {
        String declaredCode =
                RouteTableBuilder.resolveErrorCode(qName, resolver, new java.util.HashSet<>());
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
                        .withArgument(titleExpressionFor(status));
        if (serverError) {
            problemBuilder.withArgument(
                    new StringLiteralExpressionBuilder()
                            .withValue(GENERIC_SERVER_ERROR_DETAIL)
                            .build());
            problemBuilder.withArgument(
                    new StringLiteralExpressionBuilder().withValue(code).build());
        } else {
            KekropExpression message =
                    callInstance(localRef(caught), THROWABLE_TYPE, "getMessage", STRING_RETURN);
            KekropExpression errors = errorsExpressionFor(qName, caught, resolver);
            problemBuilder.withArgument(message);
            problemBuilder.withArgument(
                    new StringLiteralExpressionBuilder().withValue(code).build());
            problemBuilder.withParameterType(LIST_TYPE).withArgument(errors);
        }
        KekropExpression problem = problemBuilder.build();

        BlockStatementBuilder block = new BlockStatementBuilder();
        if (RouteTableBuilder.isSubtypeOf(qName, KEKROP_WEB_EXCEPTION_QNAME, resolver)) {
            String suffix = "Exc" + seq.next();
            KekropExpression headersMap =
                    callInstance(
                            localRef(caught), KEKROP_WEB_EXCEPTION_TYPE, "headers", MAP_RETURN);
            KekropLocalVariable headersMapVar =
                    new KekropLocalVariableBuilder("kekropExcHeaders" + suffix, MAP_TYPE).build();
            block.withStatement(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(headersMapVar)
                            .withInitializer(headersMap)
                            .build());
            block.withStatement(buildHeaderCopyLoop(headersMapVar, responseParam, suffix));
        }
        block.withStatement(
                callInstance(
                        paramRef(responseParam),
                        KEKROP_WEB_RESPONSE_TYPE,
                        "status",
                        VOID_RETURN,
                        withIntArg(status)));
        block.withStatement(
                callInstance(
                        paramRef(responseParam),
                        KEKROP_WEB_RESPONSE_TYPE,
                        "writeProblem",
                        VOID_RETURN,
                        new ArgSpec(PROBLEM_DETAILS_TYPE, problem)));
        return block;
    }

    /**
     * {@code caught.errors()} when {@code qName} is a {@code KekropWebException} ({@link
     * RouteTableBuilder#isSubtypeOf(String, String, Function)}), a bare {@code Collections.emptyList()}
     * otherwise — see
     * {@link #buildMappedErrorBlock}'s own javadoc for why the check is needed at all. {@code
     * Collections.emptyList()}, never {@code List.of()}: {@code List} is an interface, and this
     * generator's own {@code ClasspathExternalCallResolver} cannot yet emit the interface-flagged
     * constant-pool reference an {@code invokestatic} on a static INTERFACE method needs (measured
     * directly — {@code List.of()} fails class emission with "out of scope"); {@code Collections} is
     * an ordinary final class, so the identical zero-argument static factory resolves cleanly.
     *
     * <p>Package-private ({@code SocketDispatcherGenerator}) — the socket half's own {@code
     * buildRefusedCatchBlock} reuses this exact check, never a second copy.
     */
    @NotNull
    static KekropExpression errorsExpressionFor(
            @NotNull String qName,
            @NotNull KekropLocalVariable caught,
            @NotNull Function<String, KekropClass<?>> resolver) {
        if (RouteTableBuilder.isSubtypeOf(qName, KEKROP_WEB_EXCEPTION_QNAME, resolver)) {
            return callInstance(localRef(caught), KEKROP_WEB_EXCEPTION_TYPE, "errors", LIST_RETURN);
        }
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(COLLECTIONS_TYPE)
                .withMethodName("emptyList")
                .withReturnType(LIST_RETURN)
                .build();
    }

    // === catch-clause ordering (subtype-before-supertype) =====================

    /**
     * Orders {@code qNames} so that, whenever two of them are in a subtype/supertype relationship, the
     * subtype's own catch clause is emitted BEFORE its supertype's — the JVM matches an exception against
     * the FIRST catch entry in the table whose type it is assignable to, so a supertype clause emitted
     * before its own subtype's would make the subtype's clause unreachable dead code, and every exception
     * of that subtype would be (mis)caught by the broader, earlier clause instead of its own. This
     * matters specifically because {@link #buildHandlerClass} merges the controller method's own declared
     * throwables with every applicable interceptor's own ({@code throwableQNames}, a {@code
     * LinkedHashSet}) — two independently-declared throwables (controller vs. interceptor, or interceptor
     * vs. interceptor) can legitimately be in a subtype relationship neither declaration alone would
     * reveal.
     *
     * <p>Ancestry is read the same way {@link RouteTableBuilder#resolveStatusCode} already walks a
     * superclass chain — {@code resolver}, never a second, independently-resolved copy — so a subtype
     * whose declaring superclass itself is NOT in {@code qNames} still orders correctly relative to a
     * further, indirect ancestor that IS (e.g. {@code A extends B extends C}, only {@code A} and {@code C}
     * declared: {@code A} still orders before {@code C}). Ties (no ancestry relationship at all) keep
     * {@code qNames}' own iteration order, so this never disturbs the controller-throws-before-interceptor
     * ordering when no subtype relationship is actually present.
     *
     * @return {@code qNames} reordered subtype-first; the identical input order when no two entries are
     *         ever in an ancestry relationship, and defensively the identical input order (never a
     *         partial/wrong reordering) on the structurally-impossible case where the resulting graph
     *         cannot be fully ordered (a single-inheritance {@code extends} chain never cycles)
     */
    // Package-private (SocketDispatcherGenerator) — the socket half's own onConnect catch
    // clauses, merged across every connect-time interceptor's own declared throwables, need the
    // SAME
    // subtype-before-supertype ordering this method already provides; reused directly, never
    // re-derived.
    @NotNull
    static List<String> orderThrowablesMostSpecificFirst(
            @NotNull Set<String> qNames, @NotNull Function<String, KekropClass<?>> resolver) {
        List<String> names = new ArrayList<>(qNames);
        if (names.size() <= 1) {
            return names;
        }
        Map<String, Set<String>> ancestorsInSet = new LinkedHashMap<>();
        for (String qName : names) {
            Set<String> ancestors = new LinkedHashSet<>();
            collectAncestorsInSet(qName, names, resolver, ancestors, new java.util.HashSet<>());
            ancestorsInSet.put(qName, ancestors);
        }
        // remaining[Y] counts how many not-yet-emitted subtypes X (in this set) still name Y as
        // their own
        // ancestor; X is safe to emit only once every entry it is itself an ancestor of has already
        // had
        // ITS OWN subtype-count satisfied is irrelevant here — the direction that matters is the
        // reverse:
        // Y (a supertype) must wait for every one of its own known subtypes X to be emitted first.
        Map<String, Integer> remaining = new LinkedHashMap<>();
        for (String name : names) {
            remaining.put(name, 0);
        }
        for (String x : names) {
            for (String y : ancestorsInSet.get(x)) {
                remaining.merge(y, 1, Integer::sum);
            }
        }
        List<String> ready = new ArrayList<>();
        for (String name : names) {
            if (remaining.get(name) == 0) {
                ready.add(name);
            }
        }
        List<String> ordered = new ArrayList<>();
        int cursor = 0;
        while (cursor < ready.size()) {
            String x = ready.get(cursor++);
            ordered.add(x);
            for (String y : ancestorsInSet.get(x)) {
                int left = remaining.merge(y, -1, Integer::sum);
                if (left == 0) {
                    ready.add(y);
                }
            }
        }
        // Defensive only: a real Java `extends` chain is single-inheritance and acyclic, so this
        // ordering
        // always fully resolves; falling back to the original
        // (unordered-but-never-wrong-by-omission)
        // list rather than a partial one is strictly safer if that invariant is ever violated.
        return ordered.size() == names.size() ? ordered : names;
    }

    /**
     * Every ancestor of {@code qName} (walking its own superclass chain via {@code resolver}, the same
     * walk {@link RouteTableBuilder#resolveStatusCode} already performs) that is ALSO present in {@code
     * universe} — transitively, so a skip-level ancestor (an intermediate superclass not itself in {@code
     * universe}) is still found. An unresolvable class, or one whose superclass chain cannot be read
     * (not a {@code KekropPlainClass}), simply stops contributing further ancestors — the identical "an
     * unresolvable reference contributes nothing further, never a guess" reading this module already
     * applies elsewhere (WEB-HANDLER-ROUTETABLE-3).
     */
    private static void collectAncestorsInSet(
            @NotNull String qName,
            @NotNull List<String> universe,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Set<String> into,
            @NotNull Set<String> visited) {
        if (!visited.add(qName)) {
            return;
        }
        KekropClass<?> clazz = resolver.apply(qName);
        if (!(clazz instanceof KekropPlainClass plain)) {
            return;
        }
        // plain is never java.lang.Object here: the initial qNames are declared throwables (never
        // Object, which is not a Throwable), and every recursive call already stopped one level
        // before Object via the OBJECT_QNAME check below. But plain's OWN superclass can still be
        // Object — java.lang.Throwable is exactly this case (KekropPlainClass's "implicit Object"
        // encoding, see RouteTableBuilder#resolveStatusCode's identical handling): a null
        // superType here means the walk has reached the JDK boundary one level early, the same as
        // the
        // explicit OBJECT_QNAME check just below, never a defect to dereference through.
        KekropComplexType superType = plain.getSuperClassType();
        if (superType == null) {
            return;
        }
        String superQName = superType.getName();
        if (OBJECT_QNAME.equals(superQName)) {
            return;
        }
        if (universe.contains(superQName)) {
            into.add(superQName);
        }
        collectAncestorsInSet(superQName, universe, resolver, into, visited);
    }

    // === small shared helpers
    // ===========================================================================

    private static boolean isResponseWrapped(@NotNull KekropPlainMethod method) {
        KekropType declared = method.getReturnType().getType();
        return declared instanceof KekropComplexType complex
                && RESPONSE_QNAME.equals(complex.getName());
    }

    private static final KekropComplexType RESPONSE_TYPE = complexType(RESPONSE_QNAME);
    private static final KekropComplexType OUTCOME_TYPE = complexType(OutcomeSupport.OUTCOME_QNAME);
    private static final KekropComplexType KEKROP_REFUSAL_TYPE =
            complexType("org.kekrop.web.KekropRefusal");

    private static boolean hasAnnotationNamed(
            @NotNull ReadOnlyKekropAnnotationMap map, @NotNull String qName) {
        for (KekropComplexType type : map.keySet()) {
            if (type.getName().equals(qName)) {
                return true;
            }
        }
        return false;
    }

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
    private static KekropExpression intLiteral(int value) {
        return new org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder()
                .withValue(value)
                .build();
    }

    /**
     * A boxed {@code Long.valueOf(value)} call — {@code RouteTable.Builder
     * #route(String, HttpVerb, H, Long)}'s own 4th parameter is declared {@code Long}, never the
     * primitive {@code long}, so a bare {@link LongLiteralExpressionBuilder} argument (which pushes a
     * primitive {@code long} onto the operand stack) would not match the descriptor {@link
     * #LONG_WRAPPER_TYPE} declares for that call site — this boxes it explicitly, the same shape
     * {@code GroupImplementationGenerator}'s own enum-default construction already uses for an external
     * static factory call.
     */
    @NotNull
    private static KekropExpression boxedLongExpression(long value) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(LONG_WRAPPER_TYPE)
                .withMethodName("valueOf")
                .withReturnType(LONG_WRAPPER_RETURN)
                .withParameterType(LONG_PRIMITIVE_TYPE)
                .withArgument(new LongLiteralExpressionBuilder().withValue(value).build())
                .build();
    }

    /** One (parameter type, argument expression) pair for {@link #callInstance}'s varargs form. */
    private record ArgSpec(@NotNull KekropType parameterType, @NotNull KekropExpression argument) {}

    @NotNull
    private static ArgSpec withIntArg(int value) {
        return new ArgSpec(INT_PRIMITIVE_TYPE, intLiteral(value));
    }

    @NotNull
    private static ArgSpec withStringArg(@NotNull KekropExpression expression) {
        return new ArgSpec(STRING_TYPE, expression);
    }

    @NotNull
    private static ArgSpec withObjectArg(@NotNull KekropExpression expression) {
        return new ArgSpec(OBJECT_TYPE, expression);
    }

    @NotNull
    private static KekropExpression callInstance(
            @Nullable KekropExpression target,
            @NotNull KekropComplexType ownerType,
            @NotNull String methodName,
            @NotNull KekropReturnType returnType,
            @NotNull ArgSpec... args) {
        ExternalMethodInvocationExpressionBuilder builder =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(target)
                        .withOwnerType(ownerType)
                        .withMethodName(methodName)
                        .withReturnType(returnType);
        for (ArgSpec arg : args) {
            builder.withParameterType(arg.parameterType()).withArgument(arg.argument());
        }
        return builder.build();
    }

    /** A single mutable counter, threaded through this generator's helpers so every synthetic local
     * variable name is unique within one generated {@code handle()} method, however many group/body
     * parameters it binds. */
    private static final class Counter {
        private int value;

        int next() {
            return value++;
        }
    }
}
