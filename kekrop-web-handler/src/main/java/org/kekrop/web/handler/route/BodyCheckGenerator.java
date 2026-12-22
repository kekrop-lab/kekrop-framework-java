package org.kekrop.web.handler.route;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.EngineLog;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.cast.CastExpressionBuilder;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.KekropMethod;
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
import org.kekrop.model.ast.statement.try_.TryStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.statement.while_.WhileStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.list.KekropTypeList;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;
import org.kekrop.model.ast.typearg.KekropTypeArgument;

/**
 * Generates the check of a JSON body (WEB-HANDLER-BODYVALIDATION-1..-4): required members, enum codes, and,
 * where switched on, the JSON type of each member and the members a {@code @StrictBody} type does not declare.
 * It is emitted as private static methods of a host class, one per distinct checked type ({@code DTO<args>},
 * {@code List<element>}, a union, an enum or a scalar kind), each of the shape
 * {@code void kekropCheckN(JsonNode node, BodyViolationCollector collector)}. Every violation is recorded
 * through the {@code BodyViolationCollector} methods, called by name (WEB-CORE-VIOLATION-2).
 *
 * <p>The check walks the <em>parsed JSON tree</em>, not the deserialised object: only the tree tells an
 * absent primitive member from an explicit {@code 0}, and it needs no typed read for {@code List<Item>}
 * or {@code Box<Address>} (the substituted member types are resolved here, at build time). A member is
 * looked up by the name Jackson reads (a {@code @JsonProperty} / {@code @JsonAlias}) and reported by its
 * Java name, the way the OpenAPI schema names it. Required-ness is read by the very helper the schema uses
 * ({@link OpenApiFragmentGenerator#isNullableMember}), so the schema and the check never disagree.
 *
 * <p>A method is registered under its type key <em>before</em> its body is generated, so a self-referencing
 * DTO calls its own method and the build terminates. A type whose type arguments grow with every level never
 * repeats, so it would need unboundedly many methods: a type nested deeper than {@link #MAX_TYPE_ARGUMENT_DEPTH}
 * is refused at build time (WEB-HANDLER-BODYVALIDATION-10).
 *
 * <p>A generated method only judges a node of the right JSON shape (an object for a DTO, an array for a
 * list); any other node, a JSON {@code null} included, is left to the typed bind, which refuses it
 * (WEB-HANDLER-BODYVALIDATION-5). A DTO whose Jackson binding cannot be modelled is not checked, nor is
 * anything below it, so a valid body is never refused (WEB-HANDLER-BODYVALIDATION-9).
 *
 * <p>{@link MemberBinding} decides which members the mapper binds and which further properties only a
 * constructor parameter declares. Members are matched by the names it derives over {@link JacksonNames}, the same
 * ones the OpenAPI/AsyncAPI schemas use, so the check and the documented schema cannot disagree on what a member is called
 * (WEB-HANDLER-BODYVALIDATION-8, WEB-HANDLER-RECORDS-12).
 *
 * <p>With {@code typeCheck} on (the HTTP request body, WEB-HANDLER-BODYVALIDATION-12) each present, non-null
 * member, list element and variant member is also judged against its declared type: a scalar by the strict
 * rules of the mapper, a DTO, union or list by its JSON shape. A mismatch is one {@code INVALID_VALUE} entry at
 * the member's path and the check does not descend into it. A top-level node of the wrong shape is still left
 * to the typed bind (a violation needs a member to name). The socket message check runs with it off and keeps
 * its behaviour (WEB-HANDLER-SOCKET-13).
 *
 * <p>Strictness is decided per node while the shapes are derived (see {@code Mode}): it is honoured only for a body
 * that {@link #rootCheck(KekropType, String)} receives with a route site, turns on at the first
 * {@code @StrictBody} type on the path and is passed on to every DTO, union and list element below
 * (WEB-HANDLER-STRICTBODY-1). A strict DTO node additionally records an {@code UNKNOWN_MEMBER} for each JSON
 * member it does not bind, after its own entries and before those of its children (WEB-HANDLER-STRICTBODY-3).
 * Strictness that cannot be honoured fails the build rather than being silently dropped
 * (WEB-HANDLER-STRICTBODY-4).
 *
 * <p>A {@code PatchField<T>} member is judged as a member of type {@code T}, except that it is never required
 * and an absent or JSON {@code null} member is not descended into (WEB-HANDLER-PATCHFIELD-4, -5).
 *
 * <p>One generator, many call sites: the HTTP dispatcher uses it for a request body and the socket
 * dispatcher for a message DTO ({@link #rootCheck} returns the method to invoke on a tree), so there is one
 * definition of "required" for both. One instance serves one host class; not thread-safe, confine it to the
 * thread that generates that class.
 */
final class BodyCheckGenerator {

    static final String JSON_NODE_QNAME = "com.fasterxml.jackson.databind.JsonNode";
    static final String COLLECTOR_QNAME = "org.kekrop.web.core.problem.BodyViolationCollector";
    private static final String LIST_QNAME = "java.util.List";
    private static final String STRICT_BODY_QNAME = "org.kekrop.web.StrictBody";
    private static final String UPLOADED_FILE_QNAME = "org.kekrop.web.UploadedFile";
    static final String JSON_DESERIALIZE_QNAME =
            "com.fasterxml.jackson.databind.annotation.JsonDeserialize";
    private static final String JSON_TYPE_INFO_QNAME =
            "com.fasterxml.jackson.annotation.JsonTypeInfo";
    private static final String JSON_UNWRAPPED_QNAME =
            "com.fasterxml.jackson.annotation.JsonUnwrapped";
    private static final String JSON_ANY_SETTER_QNAME =
            "com.fasterxml.jackson.annotation.JsonAnySetter";
    static final String JSON_CREATOR_QNAME = "com.fasterxml.jackson.annotation.JsonCreator";

    /**
     * Largest type-argument nesting depth of a checked type that is built; a deeper one is refused with a
     * {@link RouteTableException} (WEB-HANDLER-BODYVALIDATION-10). The bound is on depth, not on the count of
     * checked types, because finitely many generic declarations yield finitely many types up to any fixed depth:
     * only a type that grows with every level can exceed it, and a finite graph of any size is never refused.
     */
    static final int MAX_TYPE_ARGUMENT_DEPTH = 32;

    static final KekropComplexType JSON_NODE_TYPE =
            new KekropComplexTypeBuilder().withQName(JSON_NODE_QNAME).build();
    static final KekropComplexType COLLECTOR_TYPE =
            new KekropComplexTypeBuilder().withQName(COLLECTOR_QNAME).build();
    private static final KekropComplexType STRING_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.String").build();
    private static final KekropType VOID_TYPE =
            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build();
    private static final KekropType INT_TYPE =
            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    private static final KekropReturnType VOID_RETURN =
            new KekropReturnTypeBuilder(VOID_TYPE).build();
    private static final KekropReturnType BOOLEAN_RETURN =
            new KekropReturnTypeBuilder(
                            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.BOOLEAN).build())
                    .build();
    private static final KekropComplexType ARRAY_LIST_TYPE =
            new KekropComplexTypeBuilder().withQName("java.util.ArrayList").build();
    private static final KekropComplexType LIST_TYPE =
            new KekropComplexTypeBuilder().withQName("java.util.List").build();
    private static final KekropComplexType OBJECT_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.Object").build();
    private static final KekropComplexType OBJECTS_TYPE =
            new KekropComplexTypeBuilder().withQName("java.util.Objects").build();
    private static final KekropComplexType ITERATOR_TYPE =
            new KekropComplexTypeBuilder().withQName("java.util.Iterator").build();
    private static final KekropReturnType OBJECT_RETURN =
            new KekropReturnTypeBuilder(OBJECT_TYPE).build();
    private static final KekropReturnType STRING_RETURN =
            new KekropReturnTypeBuilder(STRING_TYPE).build();
    private static final KekropReturnType INT_RETURN =
            new KekropReturnTypeBuilder(INT_TYPE).build();
    private static final KekropReturnType JSON_NODE_RETURN =
            new KekropReturnTypeBuilder(JSON_NODE_TYPE).build();

    /** What a type is checked as: a DTO with grounded type arguments, a list of grounded elements, a union or an enum. */
    private sealed interface Shape
            permits DtoShape, ListShape, UnionShape, EnumShape, ScalarShape {}

    /** The scalar kinds the type check knows, a boxed form and its primitive sharing one kind. */
    enum ScalarKind {
        STRING,
        CHAR,
        INT,
        LONG,
        SHORT,
        BYTE,
        BIG_INTEGER,
        NUMBER,
        BOOLEAN,
        LOCAL_DATE,
        INSTANT
    }

    /** A scalar member (WEB-HANDLER-BODYVALIDATION-12); only produced when the type check is on. */
    private record ScalarShape(@NotNull ScalarKind kind) implements Shape {}

    /**
     * A DTO node. {@code strict}: it reports every member it does not bind (WEB-HANDLER-STRICTBODY-1);
     * {@code discriminator}: the property of the union that selected it, a declared member of this variant
     * (WEB-HANDLER-STRICTBODY-2), {@code null} outside a union.
     */
    private record DtoShape(
            @NotNull KekropClass<?> dto,
            @NotNull List<KekropType> arguments,
            boolean strict,
            @Nullable String discriminator)
            implements Shape {}

    /** A list node; {@code strict} is passed on to its elements (WEB-HANDLER-STRICTBODY-1). */
    private record ListShape(@NotNull KekropType element, boolean strict) implements Shape {}

    /** A {@code @Variants} union (WEB-HANDLER-VARIANTS-6, -7): the discriminator rule, then the selected variant. */
    private record UnionShape(@NotNull UnionSupport.Union union, boolean strict) implements Shape {}

    /**
     * How strictness is tracked while shapes are derived: {@code site} is the route a {@code @StrictBody} is
     * honoured for ({@code null} switches strictness off: a socket message, a pure query), {@code strict} whether
     * a marked type was passed on the way from the body root (WEB-HANDLER-STRICTBODY-1).
     */
    private record Mode(@Nullable String site, boolean strict) {
        static final Mode OFF = new Mode(null, false);
    }

    /**
     * An enum-typed member (WEB-HANDLER-BODYVALIDATION-11): {@code codes} are the accepted wire values in
     * declaration order (the {@code @Code} codes, else the constant names), also the reported {@code allowed}.
     */
    private record EnumShape(@NotNull String qName, @NotNull List<String> codes) implements Shape {}

    private final @NotNull KekropPlainClassBuilder host;
    private final @NotNull KekropPlainClass hostSnapshot;
    private final @NotNull Function<String, KekropClass<?>> resolver;
    private final @NotNull EngineLog log;

    /** Whether members are type-checked (HTTP body) or only required-checked (socket message). */
    private final boolean typeCheck;

    /** The types already reported as not modelled, so each is logged once. */
    private final @NotNull Set<String> loggedUnmodelled = new HashSet<>();

    /** Type key to the body-less reference of its method (name, signature and owner are all a call needs). */
    private final @NotNull Map<String, KekropPlainMethod> methodsByKey = new HashMap<>();

    /** The route a strict body is being generated for, {@code null} when strictness is off; set by {@link #rootCheck(KekropType, String)}. */
    private @Nullable String site;

    /**
     * Creates a generator whose check methods become members of {@code host}.
     *
     * @param host         the class builder the check methods are added to, never {@code null}
     * @param hostSnapshot the built-so-far snapshot of that class, the owner of every added method, never
     *                     {@code null}
     * @param resolver     resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @param log          the build log that gets one line for each DTO the check cannot model, never {@code null}
     * @param typeCheck    whether a present member of the wrong JSON type is reported as {@code INVALID_VALUE}
     *                     (WEB-HANDLER-BODYVALIDATION-12); {@code false} keeps the required/enum check alone
     */
    BodyCheckGenerator(
            @NotNull KekropPlainClassBuilder host,
            @NotNull KekropPlainClass hostSnapshot,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull EngineLog log,
            boolean typeCheck) {
        this.typeCheck = typeCheck;
        this.host = host;
        this.hostSnapshot = hostSnapshot;
        this.resolver = resolver;
        this.log = log;
    }

    /**
     * The check method for a body of {@code bodyType}, generating it (and every method it needs) on first use;
     * a later call for the same type returns the same method.
     *
     * @param bodyType the declared type of the body or message, never {@code null}
     * @return the method to call as {@code check(JsonNode tree, BodyViolationCollector collector)}, or
     *         {@code null} when the type is not checked: neither a DTO nor a {@code List}, or a DTO (or
     *         list element DTO) the check cannot model (WEB-HANDLER-BODYVALIDATION-9)
     * @throws RouteTableException if a type needed has a type-argument nesting depth above
     *                             {@value #MAX_TYPE_ARGUMENT_DEPTH} (WEB-HANDLER-BODYVALIDATION-10)
     */
    @Nullable
    KekropPlainMethod rootCheck(@NotNull KekropType bodyType) {
        return rootCheck(bodyType, null);
    }

    /**
     * Like {@link #rootCheck(KekropType)} for the JSON body of a route or an interceptor, where a
     * {@code @StrictBody} type on the path makes the check report every undeclared member
     * (WEB-HANDLER-STRICTBODY-1, -2).
     *
     * @param bodyType  the declared type of the body, never {@code null}
     * @param routeSite the route the body belongs to, named in a build error; {@code null} keeps every body tolerant
     *                  (a socket message, WEB-HANDLER-STRICTBODY-5)
     * @return the method to call, or {@code null} when the type is not checked
     * @throws RouteTableException when a type needed has a type-argument nesting depth above
     *                             {@value #MAX_TYPE_ARGUMENT_DEPTH} (WEB-HANDLER-BODYVALIDATION-10); when strictness
     *                             reaches a type the check cannot model, a {@code @StrictBody} type carries
     *                             {@code @JsonIgnoreProperties(ignoreUnknown = true)}, or the marker sits on a type
     *                             that is neither a DTO nor a union (WEB-HANDLER-STRICTBODY-4)
     */
    @Nullable
    KekropPlainMethod rootCheck(@NotNull KekropType bodyType, @Nullable String routeSite) {
        site = routeSite;
        try {
            // Not classify: a body that is itself an enum is no checked body (it stays with the
            // typed bind), the
            // enum member check only applies below a DTO or a list.
            Shape shape =
                    shapeOf(
                            bodyType,
                            Map.of(),
                            resolver,
                            this::logSkipped,
                            new Mode(routeSite, false));
            return shape == null ? null : ensure(shape);
        } finally {
            site = null;
        }
    }

    /**
     * {@code check(node, collector);} as a statement, a call to a method {@link #rootCheck} returned.
     *
     * @param check     a method returned by {@link #rootCheck}, never {@code null}
     * @param node      the expression yielding the {@code JsonNode} to judge, never {@code null}
     * @param collector the expression yielding the {@code BodyViolationCollector}, never {@code null}
     * @return the call statement, never {@code null}
     */
    @NotNull
    static KekropStatement invoke(
            @NotNull KekropPlainMethod check,
            @NotNull KekropExpression node,
            @NotNull KekropExpression collector) {
        return new MethodInvocationExpressionBuilder()
                .withMethod(check)
                .withArgument(node)
                .withArgument(collector)
                .build();
    }

    // === shapes
    // ===================================================================================

    /**
     * What a member or element type below the root is checked as: {@link #shapeOf} plus the enum case. An enum
     * is classified here and not in {@code shapeOf} on purpose: {@code shapeOf} also decides whether a whole body
     * is checked ({@link #rootCheck}, {@link #checks}), and a body that is itself an enum stays with the typed
     * bind (WEB-HANDLER-BODYVALIDATION-5), while an enum below a DTO or a list is judged
     * (WEB-HANDLER-BODYVALIDATION-11). A type variable is grounded through {@code substitution} first.
     *
     * @param type         the member or element type, never {@code null}
     * @param substitution type-variable name to the actual type of the enclosing DTO, never {@code null}
     * @param mode         the strictness of the enclosing node, never {@code null}
     * @return the shape, or {@code null} when the type is not checked
     * @throws RouteTableException when a union reached is malformed or a strictness rule fails the build
     */
    @Nullable
    private Shape classify(
            @NotNull KekropType type,
            @NotNull Map<String, KekropType> substitution,
            @NotNull Mode mode) {
        KekropType actual =
                type instanceof KekropTypeVariable variable
                        ? substitution.get(variable.getName())
                        : type;
        if (actual instanceof KekropComplexType complex
                && !LIST_QNAME.equals(complex.getName())
                && !OpenApiFragmentGenerator.isKnownScalar(complex.getName())
                && resolver.apply(complex.getName()) instanceof KekropEnum enumClass) {
            rejectMarkerOnNonDto(enumClass, mode);
            return new EnumShape(enumClass.getQName(), EnumCodes.codesOf(enumClass));
        }
        if (typeCheck && actual != null) {
            ScalarKind kind = scalarKindOf(actual.getName());
            if (kind != null) {
                return new ScalarShape(kind);
            }
        }
        return shapeOf(type, substitution, resolver, this::logSkipped, mode);
    }

    /** The scalar kind a type name is type-checked as, or {@code null} for a type outside the list. */
    @Nullable
    static ScalarKind scalarKindOf(@NotNull String name) {
        return switch (name) {
            case "java.lang.String" -> ScalarKind.STRING;
            case "char", "java.lang.Character" -> ScalarKind.CHAR;
            case "int", "java.lang.Integer" -> ScalarKind.INT;
            case "long", "java.lang.Long" -> ScalarKind.LONG;
            case "short", "java.lang.Short" -> ScalarKind.SHORT;
            case "byte", "java.lang.Byte" -> ScalarKind.BYTE;
            case "java.math.BigInteger" -> ScalarKind.BIG_INTEGER;
            case "float", "double", "java.lang.Float", "java.lang.Double", "java.math.BigDecimal" ->
                    ScalarKind.NUMBER;
            case "boolean", "java.lang.Boolean" -> ScalarKind.BOOLEAN;
            case "java.time.LocalDate" -> ScalarKind.LOCAL_DATE;
            case "java.time.Instant" -> ScalarKind.INSTANT;
            default -> null;
        };
    }

    private void logSkipped(@NotNull KekropClass<?> dto, @NotNull String reason) {
        if (loggedUnmodelled.add(dto.getQName())) {
            log.info(
                    "body check skipped for "
                            + dto.getQName()
                            + " and the types below it: "
                            + reason
                            + " (WEB-HANDLER-BODYVALIDATION-9)");
        }
    }

    /**
     * Whether a body of {@code bodyType} gets a generated check: the one decision the generator, the
     * failure-code set and the OpenAPI document all share, so a route is documented to answer
     * {@code INVALID_BODY} exactly when its dispatcher can (WEB-HANDLER-BODYVALIDATION-9). Static and
     * side-effect free: nothing is generated and nothing is logged.
     *
     * @param bodyType the declared type of the body, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return {@code true} when {@link #rootCheck} would return a method for {@code bodyType}
     */
    static boolean checks(
            @NotNull KekropType bodyType, @NotNull Function<String, KekropClass<?>> resolver) {
        return shapeOf(bodyType, Map.of(), resolver, (dto, reason) -> {}, Mode.OFF) != null;
    }

    /**
     * What {@code type} is checked as, or {@code null} when it is not checked: a scalar, an enum, a DTO the
     * check cannot model (reported to {@code onSkipped}) or a {@code List} of such a DTO. A
     * {@code @Variants} union is the exception to "cannot model": it is never skipped, because its check only
     * reads the discriminator and then hands over to the selected variant (WEB-HANDLER-VARIANTS-7).
     *
     * @param type         the type to classify, never {@code null}
     * @param substitution type-variable name to the actual type of the enclosing DTO, never {@code null}
     * @param resolver     resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @param onSkipped    told the DTO and the reason for each DTO that makes the type unchecked, never {@code null}
     * @param mode         the strictness of the enclosing node; {@link Mode#OFF} for no strictness, never {@code null}
     * @return the shape, or {@code null} when the type is not checked
     * @throws RouteTableException when a union reached is malformed or a strictness rule fails the build
     *                             (WEB-HANDLER-STRICTBODY-4)
     */
    @Nullable
    private static Shape shapeOf(
            @NotNull KekropType type,
            @NotNull Map<String, KekropType> substitution,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull BiConsumer<KekropClass<?>, String> onSkipped,
            @NotNull Mode mode) {
        if (type instanceof KekropTypeVariable variable) {
            KekropType actual = substitution.get(variable.getName());
            return actual == null ? null : shapeOf(actual, Map.of(), resolver, onSkipped, mode);
        }
        if (!(type instanceof KekropComplexType complex)) {
            return null;
        }
        String name = complex.getName();
        if (LIST_QNAME.equals(name) && complex.getArgumentList().size() == 1) {
            KekropType element =
                    OpenApiFragmentGenerator.substituteType(
                            complex.getArgumentList().getFirst().getType(), substitution);
            // A list of a skipped DTO is skipped with it: its subtree is not checked.
            boolean[] skipped = {false};
            shapeOf(
                    element,
                    Map.of(),
                    resolver,
                    (dto, reason) -> {
                        skipped[0] = true;
                        onSkipped.accept(dto, reason);
                    },
                    mode);
            return skipped[0] ? null : new ListShape(element, mode.strict());
        }
        if (OpenApiFragmentGenerator.isKnownScalar(name) || UPLOADED_FILE_QNAME.equals(name)) {
            return null;
        }
        KekropClass<?> resolved = resolver.apply(name);
        // A union is never skipped as unmodellable (WEB-HANDLER-VARIANTS-7); a malformed one fails
        // the build.
        if (UnionSupport.isAnnotated(resolved)) {
            return new UnionShape(
                    UnionSupport.resolve(resolved, resolver), enterType(resolved, mode).strict());
        }
        if (resolved instanceof KekropEnum || !OpenApiFragmentGenerator.isDtoLike(resolved)) {
            rejectMarkerOnNonDto(resolved, mode);
            return null;
        }
        Mode own = enterType(resolved, mode);
        // A DTO whose Jackson binding cannot be modelled is not checked, nor is anything below it:
        // a valid
        // body must never be refused (WEB-HANDLER-BODYVALIDATION-9).
        String reason = unmodelledReason(resolved);
        // Strictness also needs the DTO's full name set, which the check reads from its own fields
        // only.
        if (reason == null && own.strict()) {
            reason = strictLimit(resolved, resolver);
        }
        if (reason != null) {
            // Strictness cannot be honoured on a type the check cannot read: refuse instead of
            // silently
            // accepting what the marker promises to refuse.
            if (own.strict()) {
                throw strictError(
                        own,
                        resolved,
                        "strictness reaches a type the body check cannot model ("
                                + reason
                                + ", WEB-HANDLER-BODYVALIDATION-9)");
            }
            onSkipped.accept(resolved, reason);
            return null;
        }
        List<KekropType> arguments = new ArrayList<>();
        for (KekropTypeArgument argument : complex.getArgumentList()) {
            arguments.add(
                    OpenApiFragmentGenerator.substituteType(argument.getType(), substitution));
        }
        return new DtoShape(resolved, arguments, own.strict(), null);
    }

    /**
     * The mode below {@code type}: strict once a {@code @StrictBody} type was passed. A marked type that also
     * declares {@code @JsonIgnoreProperties(ignoreUnknown = true)} contradicts itself (WEB-HANDLER-STRICTBODY-4).
     *
     * @param type the DTO or union being entered, never {@code null}
     * @param mode the mode above it, never {@code null}; with no site the marker is ignored
     * @return {@code mode} itself when the marker is not honoured here, otherwise a strict mode of the same site
     * @throws RouteTableException when {@code type} is marked and also ignores unknown members
     */
    @NotNull
    private static Mode enterType(@NotNull KekropClass<?> type, @NotNull Mode mode) {
        if (mode.site() == null || !isMarked(type)) {
            return mode;
        }
        if (JacksonNames.ignoresUnknown(type)) {
            throw strictError(
                    mode,
                    type,
                    "the type is @StrictBody and also @JsonIgnoreProperties(ignoreUnknown = true),"
                            + " which contradict each other");
        }
        return new Mode(mode.site(), true);
    }

    /**
     * Refuses {@code @StrictBody} on a type that is neither a DTO nor a {@code @Variants} interface, reached as a body.
     *
     * @param type the type reached, {@code null} if unresolved
     * @param mode the mode above it, never {@code null}; with no site nothing is refused
     * @throws RouteTableException when {@code type} carries the marker
     */
    private static void rejectMarkerOnNonDto(@Nullable KekropClass<?> type, @NotNull Mode mode) {
        if (mode.site() != null && type != null && isMarked(type)) {
            throw strictError(
                    mode,
                    type,
                    "@StrictBody is on a type that is neither a DTO nor a @Variants interface");
        }
    }

    private static boolean isMarked(@NotNull KekropClass<?> type) {
        return JacksonNames.find(type.getAnnotationMap(), STRICT_BODY_QNAME) != null;
    }

    @NotNull
    private static RouteTableException strictError(
            @NotNull Mode mode, @NotNull KekropClass<?> type, @NotNull String what) {
        return new RouteTableException(
                mode.site()
                        + ": the type "
                        + type.getQName()
                        + ": "
                        + what
                        + " (WEB-HANDLER-STRICTBODY-4)");
    }

    @NotNull
    private static String keyOf(@NotNull Shape shape) {
        return switch (shape) {
            case DtoShape(var dto, var arguments, var strict, var discriminator) -> {
                StringBuilder key =
                        new StringBuilder(strict ? "strictdto:" : "dto:").append(dto.getQName());
                if (discriminator != null) {
                    key.append('@').append(discriminator);
                }
                key.append('<');
                for (int i = 0; i < arguments.size(); i++) {
                    key.append(i > 0 ? "," : "")
                            .append(OpenApiFragmentGenerator.canonicalTypeId(arguments.get(i)));
                }
                yield key.append('>').toString();
            }
            case ListShape(var element, var strict) ->
                    (strict ? "strictlist:" : "list:")
                            + OpenApiFragmentGenerator.canonicalTypeId(element);
            case UnionShape(var union, var strict) ->
                    (strict ? "strictunion:" : "union:") + union.type().getQName();
            case EnumShape(var qName, _) -> "enum:" + qName;
            case ScalarShape(var kind) -> "scalar:" + kind;
        };
    }

    /**
     * Type-argument nesting depth of a shape, the quantity {@link #MAX_TYPE_ARGUMENT_DEPTH} bounds: a DTO is as deep
     * as its parameterisation, a list is one level over its element, and a union, an enum and a scalar kind carry
     * no type arguments (0).
     *
     * @param shape the shape to measure, never {@code null}
     * @return the depth, {@code 0} or more
     */
    private static int shapeDepth(@NotNull Shape shape) {
        return switch (shape) {
            case DtoShape(_, var arguments, _, _) -> argumentsDepth(arguments);
            case ListShape(var element, _) -> 1 + typeDepth(element);
            case UnionShape _, EnumShape _, ScalarShape _ -> 0;
        };
    }

    /**
     * Depth of a DTO's parameterisation: one level over the deepest argument, {@code 0} when there are none.
     *
     * @param arguments the DTO's type arguments, never {@code null}; may be empty
     * @return the depth, {@code 0} or more
     */
    static int argumentsDepth(@NotNull List<KekropType> arguments) {
        int deepest = -1;
        for (KekropType argument : arguments) {
            deepest = Math.max(deepest, typeDepth(argument));
        }
        return deepest + 1;
    }

    /**
     * Depth of a type: {@code 0} for a type without type arguments (a type variable, a simple type), otherwise one
     * level over the deepest argument, so {@code Box<List<Box<X>>>} is 3.
     *
     * @param type the type to measure, never {@code null}
     * @return the depth, {@code 0} or more
     */
    private static int typeDepth(@NotNull KekropType type) {
        if (type instanceof KekropComplexType complex && !complex.getArgumentList().isEmpty()) {
            int deepest = 0;
            for (var argument : complex.getArgumentList()) {
                deepest = Math.max(deepest, typeDepth(argument.getType()));
            }
            return deepest + 1;
        }
        return 0;
    }

    /**
     * The check method for a shape: the one already generated for its type key, otherwise a new one, generated and
     * added to the host. The depth is judged only for a new key, so a type once built is never refused later.
     *
     * @param shape the shape to check, never {@code null}
     * @return the method for the shape, never {@code null}
     * @throws RouteTableException if the shape's type-argument nesting depth is above
     *                             {@value #MAX_TYPE_ARGUMENT_DEPTH}; the message names the host class, the type
     *                             and the depth (WEB-HANDLER-BODYVALIDATION-10)
     */
    @NotNull
    private KekropPlainMethod ensure(@NotNull Shape shape) {
        String key = keyOf(shape);
        KekropPlainMethod existing = methodsByKey.get(key);
        if (existing != null) {
            return existing;
        }
        int depth = shapeDepth(shape);
        if (depth > MAX_TYPE_ARGUMENT_DEPTH) {
            throw new RouteTableException(
                    "the JSON body check of '"
                            + hostSnapshot.getQName()
                            + "' needs the type '"
                            + key
                            + "' nested "
                            + depth
                            + " type-argument levels deep (limit "
                            + MAX_TYPE_ARGUMENT_DEPTH
                            + "): its type arguments grow with every level, so it cannot be checked"
                            + " — break the cycle (WEB-HANDLER-BODYVALIDATION-10)");
        }
        String name = "kekropCheck" + methodsByKey.size();
        KekropMethodParameter node =
                new KekropMethodParameterBuilder("node", JSON_NODE_TYPE).build();
        KekropMethodParameter collector =
                new KekropMethodParameterBuilder("collector", COLLECTOR_TYPE).build();
        // Registered before the body is generated: a DTO that refers to itself calls this
        // reference.
        methodsByKey.put(key, buildMethod(name, node, collector, List.of()));
        // A node of the wrong JSON shape (not an object for a DTO, not an array for a list) is not
        // judged here:
        // the typed bind refuses it with 400 MALFORMED_REQUEST (WEB-HANDLER-BODYVALIDATION-5). This
        // also covers a
        // JSON null root, which is no object.
        boolean dtoShape = !(shape instanceof ListShape);
        List<KekropStatement> inner =
                switch (shape) {
                    case EnumShape(_, var codes) -> enumBody(codes, node, collector);
                    case DtoShape dto -> dtoBody(dto, node, collector);
                    case ListShape(KekropType element, var strict) ->
                            listBody(element, strict, node, collector);
                    case UnionShape(var union, var strict) ->
                            unionBody(union, strict, node, collector);
                    case ScalarShape(var kind) -> scalarBody(kind, node, collector);
                };
        // An enum or scalar member is judged for whatever JSON it is (a non-string included), so it
        // has no
        // shape guard.
        if (shape instanceof EnumShape || shape instanceof ScalarShape) {
            host.withMethod(buildMethod(name, node, collector, inner));
            return methodsByKey.get(key);
        }
        BlockStatementBuilder guarded = new BlockStatementBuilder();
        for (KekropStatement statement : inner) {
            guarded.withStatement(statement);
        }
        List<KekropStatement> body =
                List.of(
                        new IfStatementBuilder()
                                .withCondition(nodeIs(node, dtoShape ? "isObject" : "isArray"))
                                .withThenStatement(guarded.build())
                                .build());
        host.withMethod(buildMethod(name, node, collector, body));
        return methodsByKey.get(key);
    }

    @NotNull
    private KekropPlainMethod buildMethod(
            @NotNull String name,
            @NotNull KekropMethodParameter node,
            @NotNull KekropMethodParameter collector,
            @NotNull List<KekropStatement> body) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name)
                        .withReturnType(VOID_TYPE)
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(hostSnapshot)
                        .withParameter(node)
                        .withParameter(collector);
        for (KekropStatement statement : body) {
            builder.withStatement(statement);
        }
        return builder.withStatement(new ReturnStatementBuilder().build()).build();
    }

    // === type check of a member
    // ===================================================================

    /**
     * The statement that judges a present, non-null member (or list element) of a child shape, the caller having
     * entered its path. With the type check on, a DTO, union or list member must first have the right JSON shape,
     * else it is one {@code INVALID_VALUE} at the path and is not descended into
     * (WEB-HANDLER-BODYVALIDATION-12); a scalar or enum method judges its own node.
     *
     * @param child     the shape the member is checked as, never {@code null}
     * @param node      the expression yielding the member's {@code JsonNode}, never {@code null}
     * @param collector the parameter holding the {@code BodyViolationCollector}, never {@code null}
     * @return the statement, never {@code null}
     */
    @NotNull
    private KekropStatement checkMember(
            @NotNull Shape child,
            @NotNull KekropExpression node,
            @NotNull KekropMethodParameter collector) {
        KekropStatement descend = invoke(ensure(child), node, param(collector));
        if (!typeCheck || child instanceof EnumShape || child instanceof ScalarShape) {
            return descend;
        }
        // The node is a pure local read, so the model's expression may be shared by the test and
        // the call.
        return new IfStatementBuilder()
                .withCondition(nodeIs(node, child instanceof ListShape ? "isArray" : "isObject"))
                .withThenStatement(descend)
                .withElseStatement(call(collector, "invalidValue"))
                .build();
    }

    // === Scalar
    // ===================================================================================

    /**
     * The body of the check of one scalar member that is present and not a JSON null
     * (WEB-HANDLER-BODYVALIDATION-12): {@code if (!accepts(node)) { collector.invalidValue(); }}, where the
     * accepted JSON is the strict rule of the mapper (WEB-CORE-JSON-1). A date is a string that
     * {@code LocalDate.parse} / {@code Instant.parse} accepts, the very calls the mapper makes
     * (WEB-CORE-JSON-6), so a string the mapper refuses is reported here, not as a 400 at the bind.
     *
     * @param kind      the scalar kind, never {@code null}
     * @param node      the parameter holding the {@code JsonNode} of the member, never {@code null}
     * @param collector the parameter holding the {@code BodyViolationCollector}, never {@code null}
     * @return the statements of the method body, never {@code null}
     */
    @NotNull
    private List<KekropStatement> scalarBody(
            @NotNull ScalarKind kind,
            @NotNull KekropMethodParameter node,
            @NotNull KekropMethodParameter collector) {
        KekropStatement invalid = call(collector, "invalidValue");
        KekropExpression textual = nodeIs(param(node), "isTextual");
        if (kind == ScalarKind.LOCAL_DATE || kind == ScalarKind.INSTANT) {
            KekropComplexType owner =
                    new KekropComplexTypeBuilder()
                            .withQName(
                                    kind == ScalarKind.LOCAL_DATE
                                            ? "java.time.LocalDate"
                                            : "java.time.Instant")
                            .build();
            KekropComplexType charSequence =
                    new KekropComplexTypeBuilder().withQName("java.lang.CharSequence").build();
            KekropExpression parse =
                    new ExternalMethodInvocationExpressionBuilder()
                            .withTarget(null)
                            .withOwnerType(owner)
                            .withMethodName("parse")
                            .withReturnType(new KekropReturnTypeBuilder(owner).build())
                            .withParameterType(charSequence)
                            .withArgument(textValue(param(node)))
                            .build();
            KekropComplexType parseFailure =
                    new KekropComplexTypeBuilder()
                            .withQName("java.time.format.DateTimeParseException")
                            .build();
            KekropStatement attempt =
                    new TryStatementBuilder()
                            .withTryBlock(new BlockStatementBuilder().withStatement(parse).build())
                            .withCatchClause(
                                    KekropTypeList.of(parseFailure),
                                    "kekropParseFailure",
                                    new BlockStatementBuilder().withStatement(invalid).build())
                            .build();
            return List.of(
                    new IfStatementBuilder()
                            .withCondition(textual)
                            .withThenStatement(
                                    new BlockStatementBuilder().withStatement(attempt).build())
                            .withElseStatement(call(collector, "invalidValue"))
                            .build());
        }
        KekropExpression accepted =
                switch (kind) {
                    case STRING -> textual;
                    case CHAR ->
                            and(
                                    textual,
                                    new BinaryOperationExpressionBuilder()
                                            .withLeft(
                                                    new ExternalMethodInvocationExpressionBuilder()
                                                            .withTarget(textValue(param(node)))
                                                            .withOwnerType(STRING_TYPE)
                                                            .withMethodName("length")
                                                            .withReturnType(INT_RETURN)
                                                            .build())
                                            .withOperator(BinaryOperator.EQUAL)
                                            .withRight(
                                                    new IntLiteralExpressionBuilder()
                                                            .withValue(1)
                                                            .build())
                                            .build());
                    case INT ->
                            and(
                                    nodeIs(param(node), "isIntegralNumber"),
                                    nodeIs(param(node), "canConvertToInt"));
                    case LONG ->
                            and(
                                    nodeIs(param(node), "isIntegralNumber"),
                                    nodeIs(param(node), "canConvertToLong"));
                    // JsonNode has no canConvertToShort / canConvertToByte: the int value must also
                    // sit in the type's range.
                    case SHORT ->
                            and(
                                    and(
                                            nodeIs(param(node), "isIntegralNumber"),
                                            nodeIs(param(node), "canConvertToInt")),
                                    intWithin(param(node), Short.MIN_VALUE, Short.MAX_VALUE));
                    case BYTE ->
                            and(
                                    and(
                                            nodeIs(param(node), "isIntegralNumber"),
                                            nodeIs(param(node), "canConvertToInt")),
                                    intWithin(param(node), Byte.MIN_VALUE, Byte.MAX_VALUE));
                    case BIG_INTEGER -> nodeIs(param(node), "isIntegralNumber");
                    case NUMBER -> nodeIs(param(node), "isNumber");
                    case BOOLEAN -> nodeIs(param(node), "isBoolean");
                    case LOCAL_DATE, INSTANT ->
                            throw new IllegalStateException("dates are built above");
                };
        return List.of(
                new IfStatementBuilder()
                        .withCondition(
                                new BinaryOperationExpressionBuilder()
                                        .withLeft(accepted)
                                        .withOperator(BinaryOperator.EQUAL)
                                        .withRight(
                                                new BooleanLiteralExpressionBuilder()
                                                        .withValue(false)
                                                        .build())
                                        .build())
                        .withThenStatement(invalid)
                        .build());
    }

    @NotNull
    private static KekropExpression textValue(@NotNull KekropExpression node) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(node)
                .withOwnerType(JSON_NODE_TYPE)
                .withMethodName("textValue")
                .withReturnType(STRING_RETURN)
                .build();
    }

    @NotNull
    private static KekropExpression and(
            @NotNull KekropExpression left, @NotNull KekropExpression right) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(left)
                .withOperator(BinaryOperator.AND)
                .withRight(right)
                .build();
    }

    /** {@code node.intValue() >= min && node.intValue() <= max}. */
    @NotNull
    private static KekropExpression intWithin(@NotNull KekropExpression node, int min, int max) {
        KekropExpression low =
                new BinaryOperationExpressionBuilder()
                        .withLeft(intValue(node))
                        .withOperator(BinaryOperator.GREATER_EQUAL)
                        .withRight(new IntLiteralExpressionBuilder().withValue(min).build())
                        .build();
        KekropExpression high =
                new BinaryOperationExpressionBuilder()
                        .withLeft(intValue(node))
                        .withOperator(BinaryOperator.LESS_EQUAL)
                        .withRight(new IntLiteralExpressionBuilder().withValue(max).build())
                        .build();
        return and(low, high);
    }

    @NotNull
    private static KekropExpression intValue(@NotNull KekropExpression node) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(node)
                .withOwnerType(JSON_NODE_TYPE)
                .withMethodName("intValue")
                .withReturnType(INT_RETURN)
                .build();
    }

    // === DTO
    // ======================================================================================

    /**
     * The body of the check of one DTO node: for each bound member, in field order, a lookup of the JSON member
     * by its Jackson name (and aliases), a {@code REQUIRED} entry when it is required and absent or JSON
     * {@code null}, and, for a present member, the check of its child shape. A member that is {@code PatchField<T>}
     * is looked up and checked as {@code T}, never required (WEB-HANDLER-PATCHFIELD-4, -5); a member with its own
     * {@code @JsonDeserialize} is not type-checked.
     *
     * <p>A strict node (WEB-HANDLER-STRICTBODY-3) emits its own entries first (required, enum and type entries,
     * the {@code INVALID_VALUE} of a child of the wrong JSON shape), then the {@code UNKNOWN_MEMBER} loop, then
     * the descent into its DTO, union and list children. Member names that count as bound are the Jackson names
     * of every non-ignored member, the discriminator of the union that selected this node, and the names a
     * class-level {@code @JsonIgnoreProperties} lists.
     *
     * @param shape     the node, never {@code null}
     * @param node      the parameter holding the {@code JsonNode} of the DTO, never {@code null}
     * @param collector the parameter holding the {@code BodyViolationCollector}, never {@code null}
     * @return the statements of the method body, never {@code null}
     */
    @NotNull
    private List<KekropStatement> dtoBody(
            @NotNull DtoShape shape,
            @NotNull KekropMethodParameter node,
            @NotNull KekropMethodParameter collector) {
        KekropClass<?> dto = shape.dto();
        Map<String, KekropType> substitution = new LinkedHashMap<>();
        var declared = OpenApiFragmentGenerator.typeParametersOf(dto);
        for (int i = 0; i < Math.min(declared.size(), shape.arguments().size()); i++) {
            substitution.put(declared.get(i).getName(), shape.arguments().get(i));
        }
        List<KekropStatement> statements = new ArrayList<>();
        // A strict node judges its children only after its own required and unknown members, so the
        // entries of
        // the node come first and its subtree's follow (WEB-HANDLER-STRICTBODY-3).
        List<KekropStatement> deferredChildren = new ArrayList<>();
        // Every name Jackson binds for this node; only collected for a strict node.
        Set<String> boundNames = new LinkedHashSet<>();
        String naming = JacksonNames.namingStrategyOf(dto);
        int index = 0;
        for (BoundProperty property : boundProperties(dto, naming)) {
            // A present PatchField value is checked exactly as a member of type T at the same path
            // (WEB-HANDLER-PATCHFIELD-5).
            boolean required = property.required();
            Shape child =
                    property.type() == null
                            ? null
                            : classify(
                                    PatchFieldRules.valueTypeOf(property.type()),
                                    substitution,
                                    new Mode(site, shape.strict()));
            List<String> jsonNames = property.jsonNames();
            boundNames.addAll(jsonNames);
            if (!required && child == null) {
                continue;
            }
            KekropLocalVariable member =
                    new KekropLocalVariableBuilder("kekropMember" + index++, JSON_NODE_TYPE)
                            .build();
            statements.add(
                    new VariableDefinitionStatementBuilder()
                            .withLocalVariable(member)
                            .withInitializer(getByName(param(node), jsonNames.getFirst()))
                            .build());
            for (String alias : jsonNames.subList(1, jsonNames.size())) {
                statements.add(
                        new IfStatementBuilder()
                                .withCondition(isNull(local(member)))
                                .withThenStatement(
                                        new VariableAssignmentStatementBuilder()
                                                .withTarget(local(member))
                                                .withValue(getByName(param(node), alias))
                                                .build())
                                .build());
            }
            if (required) {
                BlockStatementBuilder then = new BlockStatementBuilder();
                then.withStatement(enter(collector, property.path()));
                then.withStatement(call(collector, "required"));
                then.withStatement(call(collector, "leave"));
                statements.add(
                        new IfStatementBuilder()
                                .withCondition(absentOrNull(member))
                                .withThenStatement(then.build())
                                .build());
            }
            if (child != null) {
                // A scalar or enum member's entry (a type or UNKNOWN_VALUE entry) is the node's
                // own, and so is the
                // INVALID_VALUE of a DTO, union or list member of the wrong JSON shape; only the
                // entries found
                // inside such a child follow the UNKNOWN_MEMBER entries (WEB-HANDLER-STRICTBODY-3).
                boolean ownEntry = child instanceof ScalarShape || child instanceof EnumShape;
                if (shape.strict() && !ownEntry) {
                    if (typeCheck) {
                        BlockStatementBuilder shapeThen = new BlockStatementBuilder();
                        shapeThen.withStatement(enter(collector, property.path()));
                        shapeThen.withStatement(
                                new IfStatementBuilder()
                                        .withCondition(
                                                nodeIs(
                                                        local(member),
                                                        child instanceof ListShape
                                                                ? "isArray"
                                                                : "isObject"))
                                        .withThenStatement(new BlockStatementBuilder().build())
                                        .withElseStatement(call(collector, "invalidValue"))
                                        .build());
                        shapeThen.withStatement(call(collector, "leave"));
                        statements.add(
                                new IfStatementBuilder()
                                        .withCondition(present(member))
                                        .withThenStatement(shapeThen.build())
                                        .build());
                    }
                    // The check method of the child guards its own JSON shape, so descending into a
                    // wrong-shaped
                    // member (already reported above) judges nothing.
                    BlockStatementBuilder then = new BlockStatementBuilder();
                    then.withStatement(enter(collector, property.path()));
                    then.withStatement(invoke(ensure(child), local(member), param(collector)));
                    then.withStatement(call(collector, "leave"));
                    deferredChildren.add(
                            new IfStatementBuilder()
                                    .withCondition(present(member))
                                    .withThenStatement(then.build())
                                    .build());
                } else {
                    BlockStatementBuilder then = new BlockStatementBuilder();
                    then.withStatement(enter(collector, property.path()));
                    then.withStatement(checkMember(child, local(member), collector));
                    then.withStatement(call(collector, "leave"));
                    statements.add(
                            new IfStatementBuilder()
                                    .withCondition(present(member))
                                    .withThenStatement(then.build())
                                    .build());
                }
            }
        }
        if (shape.strict()) {
            if (shape.discriminator() != null) {
                boundNames.add(shape.discriminator());
            }
            boundNames.addAll(JacksonNames.ignoredPropertyNames(dto));
            statements.addAll(unknownMemberLoop(boundNames, node, collector));
            statements.addAll(deferredChildren);
        }
        return statements;
    }

    /**
     * One property of a DTO node: the name violations are reported under, the JSON names it is looked up by,
     * whether it is required, and the type it is checked by, {@code null} for none.
     */
    private record BoundProperty(
            @NotNull String path,
            @NotNull List<String> jsonNames,
            boolean required,
            @Nullable KekropType type) {}

    /**
     * The bound members in field order, then the properties only a constructor parameter declares
     * (WEB-HANDLER-CONSTRUCTORS-2).
     *
     * <p>A member the mapper does not bind is neither required nor checked, and its name is unknown to a strict
     * body (WEB-HANDLER-BODYVALIDATION-2, -8). Required follows the schema's {@code required} list
     * (WEB-HANDLER-RECORDS-11); a PatchField member is never required (WEB-HANDLER-PATCHFIELD-4). A member with its
     * own {@code @JsonDeserialize} binds however that deserializer reads, so it is not type-checked
     * (WEB-HANDLER-BODYVALIDATION-12).
     */
    @NotNull
    private List<BoundProperty> boundProperties(
            @NotNull KekropClass<?> dto, @Nullable String naming) {
        List<BoundProperty> properties = new ArrayList<>();
        for (KekropField field : dto.getFieldMap().values()) {
            if (field.isStatic()
                    || MemberBinding.isIgnored(dto, field)
                    || !MemberBinding.isBound(dto, field, resolver, MemberBinding.Doubt.HANDLED)) {
                continue;
            }
            boolean required = OpenApiFragmentGenerator.isRequiredMember(dto, field);
            boolean unchecked =
                    hasMemberDeserializer(dto, field)
                            || MemberBinding.hasParameterDeserializer(dto, field)
                            || MemberBinding.isReadAsAnotherType(dto, field, resolver);
            properties.add(
                    new BoundProperty(
                            field.getName(),
                            MemberBinding.jsonNames(dto, field, naming),
                            required,
                            unchecked ? null : field.getType()));
        }
        for (MemberBinding.ParameterProperty parameter :
                MemberBinding.parameterProperties(dto, resolver)) {
            KekropType type = parameter.type();
            String name = parameter.names().getFirst();
            boolean patchField = PatchFieldRules.isPatchField(type);
            // A PatchField the model carries erased (BYTECODE-GENERICS-12) names no value type.
            boolean unchecked =
                    JacksonNames.find(parameter.annotations(), JSON_DESERIALIZE_QNAME) != null
                            || patchField && PatchFieldRules.valueTypeOf(type) == type;
            properties.add(
                    new BoundProperty(
                            name,
                            parameter.names(),
                            parameter.required(),
                            unchecked ? null : type));
        }
        return properties;
    }

    /**
     * Reports every member of the JSON object that is not in {@code boundNames} (WEB-HANDLER-STRICTBODY-2):
     * <pre>
     * Iterator names = node.fieldNames();
     * while (names.hasNext() == true) {
     *     String name = (String) names.next();
     *     if (Objects.equals("a", name)) { } else if ... else { collector.unknownMember(name); }
     * }
     * </pre>
     * The name is reported as sent, at the node's own path, once for each member name the parsed tree holds.
     *
     * @param boundNames the names that are not unknown, never {@code null}; compared in iteration order
     * @param node       the parameter holding the {@code JsonNode} of the object, never {@code null}
     * @param collector  the parameter holding the {@code BodyViolationCollector}, never {@code null}
     * @return the statements, never {@code null}
     */
    @NotNull
    private static List<KekropStatement> unknownMemberLoop(
            @NotNull Set<String> boundNames,
            @NotNull KekropMethodParameter node,
            @NotNull KekropMethodParameter collector) {
        KekropLocalVariable names =
                new KekropLocalVariableBuilder("kekropNames", ITERATOR_TYPE).build();
        KekropLocalVariable name =
                new KekropLocalVariableBuilder("kekropName", STRING_TYPE).build();
        List<KekropStatement> statements = new ArrayList<>();
        statements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(names)
                        .withInitializer(
                                new ExternalMethodInvocationExpressionBuilder()
                                        .withTarget(param(node))
                                        .withOwnerType(JSON_NODE_TYPE)
                                        .withMethodName("fieldNames")
                                        .withReturnType(
                                                new KekropReturnTypeBuilder(ITERATOR_TYPE).build())
                                        .build())
                        .build());

        BlockStatementBuilder unknown = new BlockStatementBuilder();
        unknown.withStatement(
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(param(collector))
                        .withOwnerType(COLLECTOR_TYPE)
                        .withMethodName("unknownMember")
                        .withReturnType(VOID_RETURN)
                        .withParameterType(STRING_TYPE)
                        .withArgument(local(name))
                        .build());
        KekropStatement chain = unknown.build();
        List<String> ordered = new ArrayList<>(boundNames);
        for (int i = ordered.size() - 1; i >= 0; i--) {
            KekropExpression matches =
                    new ExternalMethodInvocationExpressionBuilder()
                            .withTarget(null)
                            .withOwnerType(OBJECTS_TYPE)
                            .withMethodName("equals")
                            .withReturnType(BOOLEAN_RETURN)
                            .withParameterType(OBJECT_TYPE)
                            .withParameterType(OBJECT_TYPE)
                            .withArgument(
                                    new StringLiteralExpressionBuilder()
                                            .withValue(ordered.get(i))
                                            .build())
                            .withArgument(local(name))
                            .build();
            chain =
                    new IfStatementBuilder()
                            .withCondition(matches)
                            .withThenStatement(new BlockStatementBuilder().build())
                            .withElseStatement(chain)
                            .build();
        }

        BlockStatementBuilder loop = new BlockStatementBuilder();
        loop.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(name)
                        .withInitializer(
                                new CastExpressionBuilder()
                                        .withType(STRING_TYPE)
                                        .withExpression(
                                                new ExternalMethodInvocationExpressionBuilder()
                                                        .withTarget(local(names))
                                                        .withOwnerType(ITERATOR_TYPE)
                                                        .withMethodName("next")
                                                        .withReturnType(OBJECT_RETURN)
                                                        .build())
                                        .build())
                        .build());
        loop.withStatement(chain);
        KekropExpression hasNext =
                new BinaryOperationExpressionBuilder()
                        .withLeft(
                                new ExternalMethodInvocationExpressionBuilder()
                                        .withTarget(local(names))
                                        .withOwnerType(ITERATOR_TYPE)
                                        .withMethodName("hasNext")
                                        .withReturnType(BOOLEAN_RETURN)
                                        .build())
                        .withOperator(BinaryOperator.EQUAL)
                        .withRight(new BooleanLiteralExpressionBuilder().withValue(true).build())
                        .build();
        statements.add(
                new WhileStatementBuilder().withCondition(hasNext).withBody(loop.build()).build());
        return statements;
    }

    /** Whether the member's field, setter or getter carries its own {@code @JsonDeserialize}. */
    private static boolean hasMemberDeserializer(
            @NotNull KekropClass<?> dto, @NotNull KekropField field) {
        for (ReadOnlyKekropAnnotationMap map : JacksonNames.annotationMapsOf(dto, field)) {
            if (JacksonNames.find(map, JSON_DESERIALIZE_QNAME) != null) {
                return true;
            }
        }
        return false;
    }

    // === Union
    // ====================================================================================

    /**
     * The body of the check of a union value that is a JSON object (WEB-HANDLER-VARIANTS-6, -7):
     * <pre>
     * JsonNode tag = node.get("by");
     * if (tag == null || tag.isNull()) { enter("by"); required(); leave(); }
     * else if (Objects.equals("t1", tag.textValue())) { check(variant1, node, collector); }
     * else if ... else { List allowed = new ArrayList(); allowed.add("t1"); ...; enter("by"); unknownValue(allowed); leave(); }
     * </pre>
     * {@code textValue()} is {@code null} for a node that is not a JSON string, so a number or an object never
     * matches a tag, and {@code Objects.equals} is the null-safe comparison the socket dispatcher also uses.
     *
     * <p>The tag is a member of the object, not a level of the path, so a selected variant is checked at the
     * same path as the union and its violations are named as if the variant were declared there; only the
     * discriminator itself is entered ({@code by}) to report {@code REQUIRED} or {@code UNKNOWN_VALUE}. A variant
     * the check cannot model is logged once and selected without further checks, so its payload is never
     * refused by this check (WEB-HANDLER-BODYVALIDATION-9). {@code ensure} wraps the returned statements in an object
     * test, so a union value that is no JSON object is left to the typed bind, which answers 400
     * (WEB-HANDLER-BODYVALIDATION-5).
     *
     * @param union     the validated union, never {@code null}
     * @param strict    whether the union node is strict; passed on to the selected variant, which then also counts
     *                  the discriminator as a bound member (WEB-HANDLER-STRICTBODY-2)
     * @param node     the parameter holding the {@code JsonNode} of the union value, never {@code null}
     * @param collector the parameter holding the {@code BodyViolationCollector}, never {@code null}
     * @return the statements of the method body, never {@code null}
     */
    @NotNull
    private List<KekropStatement> unionBody(
            @NotNull UnionSupport.Union union,
            boolean strict,
            @NotNull KekropMethodParameter node,
            @NotNull KekropMethodParameter collector) {
        KekropLocalVariable tag =
                new KekropLocalVariableBuilder("kekropTag", JSON_NODE_TYPE).build();
        List<KekropStatement> statements = new ArrayList<>();
        statements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(tag)
                        .withInitializer(getByName(param(node), union.by()))
                        .build());

        // The last else: no tag matched, so the discriminator is unknown, whatever JSON it is.
        BlockStatementBuilder unknown = new BlockStatementBuilder();
        unknownValueStatements(union.tags(), union.by(), collector).forEach(unknown::withStatement);
        KekropStatement chain = unknown.build();

        for (int i = union.variants().size() - 1; i >= 0; i--) {
            UnionSupport.Variant variant = union.variants().get(i);
            BlockStatementBuilder selected = new BlockStatementBuilder();
            // The variant is checked like any DTO at the same path: the tag is a member of the
            // object, not a level.
            String reason = unmodelledReason(variant.type());
            Mode variantMode = enterType(variant.type(), new Mode(site, strict));
            if (reason == null) {
                // The discriminator is a declared member of the variant it selects
                // (WEB-HANDLER-STRICTBODY-2).
                selected.withStatement(
                        invoke(
                                ensure(
                                        new DtoShape(
                                                variant.type(),
                                                List.of(),
                                                variantMode.strict(),
                                                union.by())),
                                param(node),
                                param(collector)));
            } else if (variantMode.strict()) {
                throw strictError(
                        variantMode,
                        variant.type(),
                        "strictness reaches a type the body check cannot model ("
                                + reason
                                + ", WEB-HANDLER-BODYVALIDATION-9)");
            } else {
                logSkipped(variant.type(), reason);
            }
            KekropExpression matches = textEquals(local(tag), variant.tag());
            chain =
                    new IfStatementBuilder()
                            .withCondition(matches)
                            .withThenStatement(selected.build())
                            .withElseStatement(chain)
                            .build();
        }

        BlockStatementBuilder missing = new BlockStatementBuilder();
        missing.withStatement(enter(collector, union.by()));
        missing.withStatement(call(collector, "required"));
        missing.withStatement(call(collector, "leave"));
        statements.add(
                new IfStatementBuilder()
                        .withCondition(absentOrNull(tag))
                        .withThenStatement(missing.build())
                        .withElseStatement(chain)
                        .build());
        return statements;
    }

    // === Enum
    // =====================================================================================

    /**
     * The body of the check of one enum member that is present and not a JSON null (WEB-HANDLER-BODYVALIDATION-11):
     * <pre>
     * if (Objects.equals("c1", node.textValue())) { } else if ... else { List allowed = ...; unknownValue(allowed); }
     * </pre>
     * The caller has entered the member's path; the violation lands there. {@code textValue()} is {@code null}
     * for a node that is not a JSON string, so a number, boolean, object or array never matches a code (a number
     * never binds as an ordinal), and the Java name of a coded constant is not a code either. The method has no
     * JSON-shape guard, unlike a DTO or list check, because every shape other than a string is itself the
     * violation; a DTO member is passed to it only when present and not a JSON {@code null} (an absent or null
     * member is the {@code REQUIRED} rule's). An enum without {@code @Code} is matched by its constant names.
     *
     * @param codes     the accepted wire values in declaration order, never {@code null}; also the reported
     *                  {@code allowed}
     * @param node      the parameter holding the {@code JsonNode} of the member, never {@code null}
     * @param collector the parameter holding the {@code BodyViolationCollector}, never {@code null}
     * @return the statements of the method body, never {@code null}
     */
    @NotNull
    private List<KekropStatement> enumBody(
            @NotNull List<String> codes,
            @NotNull KekropMethodParameter node,
            @NotNull KekropMethodParameter collector) {
        BlockStatementBuilder unknown = new BlockStatementBuilder();
        unknownValueStatements(codes, null, collector).forEach(unknown::withStatement);
        KekropStatement chain = unknown.build();
        for (int i = codes.size() - 1; i >= 0; i--) {
            chain =
                    new IfStatementBuilder()
                            .withCondition(textEquals(param(node), codes.get(i)))
                            .withThenStatement(new BlockStatementBuilder().build())
                            .withElseStatement(chain)
                            .build();
        }
        return List.of(chain);
    }

    /** {@code Objects.equals("text", node.textValue())}, the null-safe tag/code comparison. */
    @NotNull
    private static KekropExpression textEquals(
            @NotNull KekropExpression node, @NotNull String text) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(OBJECTS_TYPE)
                .withMethodName("equals")
                .withReturnType(BOOLEAN_RETURN)
                .withParameterType(OBJECT_TYPE)
                .withParameterType(OBJECT_TYPE)
                .withArgument(new StringLiteralExpressionBuilder().withValue(text).build())
                .withArgument(
                        new ExternalMethodInvocationExpressionBuilder()
                                .withTarget(node)
                                .withOwnerType(JSON_NODE_TYPE)
                                .withMethodName("textValue")
                                .withReturnType(STRING_RETURN)
                                .build())
                .build();
    }

    /**
     * Builds {@code List allowed = new ArrayList(); allowed.add(..)...; enter(member); unknownValue(allowed); leave();}:
     * the build-time constant list of accepted values and the violation. A {@code member} name enters and leaves
     * that path around the call; {@code null} reports at the path the caller already entered.
     *
     * @param allowedValues the accepted values in the order they are reported, never {@code null}
     * @param member        the member name to enter around the call, or {@code null} to report at the current path
     * @param collector     the parameter holding the {@code BodyViolationCollector}, never {@code null}
     * @return the statements, never {@code null}
     */
    @NotNull
    private static List<KekropStatement> unknownValueStatements(
            @NotNull List<String> allowedValues,
            @Nullable String member,
            @NotNull KekropMethodParameter collector) {
        KekropLocalVariable allowed =
                new KekropLocalVariableBuilder("kekropAllowed", ARRAY_LIST_TYPE).build();
        List<KekropStatement> statements = new ArrayList<>();
        statements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(allowed)
                        .withInitializer(
                                new NewExpressionBuilder().withType(ARRAY_LIST_TYPE).build())
                        .build());
        for (String value : allowedValues) {
            statements.add(
                    new ExternalMethodInvocationExpressionBuilder()
                            .withTarget(local(allowed))
                            .withOwnerType(ARRAY_LIST_TYPE)
                            .withMethodName("add")
                            .withReturnType(BOOLEAN_RETURN)
                            .withParameterType(OBJECT_TYPE)
                            .withArgument(
                                    new StringLiteralExpressionBuilder().withValue(value).build())
                            .build());
        }
        if (member != null) {
            statements.add(enter(collector, member));
        }
        statements.add(
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(param(collector))
                        .withOwnerType(COLLECTOR_TYPE)
                        .withMethodName("unknownValue")
                        .withReturnType(VOID_RETURN)
                        .withParameterType(LIST_TYPE)
                        .withArgument(local(allowed))
                        .build());
        if (member != null) {
            statements.add(call(collector, "leave"));
        }
        return statements;
    }

    // === List
    // =====================================================================================

    /**
     * The body of the check of a JSON array: for each element, in order, enters its index, records
     * {@code REQUIRED} for an absent or JSON {@code null} element (element nullability is not expressible), else
     * checks the element as its type, and leaves. An element type that is not checked is only tested for
     * {@code null}.
     *
     * @param elementType the element type, never {@code null}
     * @param strict      whether the elements are checked strictly (WEB-HANDLER-STRICTBODY-1)
     * @param node        the parameter holding the {@code JsonNode} of the array, never {@code null}
     * @param collector   the parameter holding the {@code BodyViolationCollector}, never {@code null}
     * @return the statements of the method body, never {@code null}
     */
    @NotNull
    private List<KekropStatement> listBody(
            @NotNull KekropType elementType,
            boolean strict,
            @NotNull KekropMethodParameter node,
            @NotNull KekropMethodParameter collector) {
        KekropLocalVariable index = new KekropLocalVariableBuilder("kekropIndex", INT_TYPE).build();
        KekropLocalVariable element =
                new KekropLocalVariableBuilder("kekropElement", JSON_NODE_TYPE).build();
        List<KekropStatement> statements = new ArrayList<>();
        statements.add(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(index)
                        .withInitializer(new IntLiteralExpressionBuilder().withValue(0).build())
                        .build());

        BlockStatementBuilder loop = new BlockStatementBuilder();
        loop.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(element)
                        .withInitializer(
                                new ExternalMethodInvocationExpressionBuilder()
                                        .withTarget(param(node))
                                        .withOwnerType(JSON_NODE_TYPE)
                                        .withMethodName("get")
                                        .withReturnType(JSON_NODE_RETURN)
                                        .withParameterType(INT_TYPE)
                                        .withArgument(local(index))
                                        .build())
                        .build());
        loop.withStatement(
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(param(collector))
                        .withOwnerType(COLLECTOR_TYPE)
                        .withMethodName("enterIndex")
                        .withReturnType(VOID_RETURN)
                        .withParameterType(INT_TYPE)
                        .withArgument(local(index))
                        .build());
        // A null element is a violation (element nullability is not expressible,
        // WEB-HANDLER-NULLABILITY-3).
        IfStatementBuilder perElement =
                new IfStatementBuilder()
                        .withCondition(absentOrNull(element))
                        .withThenStatement(call(collector, "required"));
        Shape child = classify(elementType, Map.of(), new Mode(site, strict));
        if (child != null) {
            perElement.withElseStatement(checkMember(child, local(element), collector));
        }
        loop.withStatement(perElement.build());
        loop.withStatement(call(collector, "leave"));
        loop.withStatement(
                new VariableAssignmentStatementBuilder()
                        .withTarget(local(index))
                        .withValue(
                                new BinaryOperationExpressionBuilder()
                                        .withLeft(local(index))
                                        .withOperator(BinaryOperator.PLUS)
                                        .withRight(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(1)
                                                        .build())
                                        .build())
                        .build());

        KekropExpression size =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(param(node))
                        .withOwnerType(JSON_NODE_TYPE)
                        .withMethodName("size")
                        .withReturnType(INT_RETURN)
                        .build();
        statements.add(
                new WhileStatementBuilder()
                        .withCondition(
                                new BinaryOperationExpressionBuilder()
                                        .withLeft(local(index))
                                        .withOperator(BinaryOperator.LESS)
                                        .withRight(size)
                                        .build())
                        .withBody(loop.build())
                        .build());
        return statements;
    }

    // === DTOs the check cannot model =============================================================

    /**
     * Why the check cannot judge this DTO's members by name, or {@code null} when it can: a custom naming
     * strategy class, {@code @JsonUnwrapped}, {@code @JsonAnySetter}, a custom {@code @JsonDeserialize}, a
     * {@code @JsonCreator} (its parameters bind by their own names or by delegation) or polymorphic
     * {@code @JsonTypeInfo}.
     *
     * @param dto the DTO to inspect, never {@code null}
     * @return a short reason for the build log, or {@code null} when the DTO can be checked
     */
    @Nullable
    static String unmodelledReason(@NotNull KekropClass<?> dto) {
        ReadOnlyKekropAnnotationMap own = dto.getAnnotationMap();
        if (JacksonNames.find(own, JSON_DESERIALIZE_QNAME) != null) {
            return "it uses a custom @JsonDeserialize";
        }
        if (JacksonNames.find(own, JSON_TYPE_INFO_QNAME) != null) {
            return "it uses @JsonTypeInfo";
        }
        KekropAnnotation naming = JacksonNames.find(own, JacksonNames.JSON_NAMING_QNAME);
        if (naming != null && JacksonNames.standardStrategy(naming) == null) {
            return "it uses a custom naming strategy class";
        }
        for (KekropField field : dto.getFieldMap().values()) {
            for (ReadOnlyKekropAnnotationMap map : JacksonNames.annotationMapsOf(dto, field)) {
                String reason = memberReason(map);
                if (reason != null) {
                    return reason;
                }
            }
        }
        for (Object candidate : dto.getDeclaredMethods()) {
            if (candidate instanceof KekropMethod method) {
                String reason = memberReason(method.getAnnotationMap());
                if (reason != null) {
                    return reason;
                }
            }
        }
        // A @JsonCreator constructor (plain class or record) binds its parameters by their own
        // names or by
        // delegation, exactly like a @JsonCreator factory method.
        Iterable<? extends KekropMethod> constructors =
                dto instanceof KekropPlainClass plain
                        ? plain.getConstructorList()
                        : dto instanceof KekropRecord record
                                ? record.getConstructorList()
                                : List.of();
        for (KekropMethod constructor : constructors) {
            if (JacksonNames.find(constructor.getAnnotationMap(), JSON_CREATOR_QNAME) != null) {
                return "it declares a @JsonCreator constructor";
            }
        }
        return null;
    }

    /**
     * Why a plain-class DTO's bound names cannot be listed completely from its own fields, so strictness cannot
     * be honoured (WEB-HANDLER-STRICTBODY-4): a superclass other than {@code Object} (its members bind too) or a
     * property bound only through a setter or an explicitly named accessor, with no field of its own. A record
     * is not affected.
     *
     * @param dto      the DTO to inspect, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @return the reason, or {@code null} when the DTO's names are exactly its fields' names
     */
    @Nullable
    private static String strictLimit(
            @NotNull KekropClass<?> dto, @NotNull Function<String, KekropClass<?>> resolver) {
        if (!(dto instanceof KekropPlainClass plain)) {
            return null;
        }
        KekropComplexType superType = plain.getSuperClassType();
        if (superType != null && !"java.lang.Object".equals(superType.getName())) {
            return "it extends " + superType.getName() + ", whose members Jackson binds too";
        }
        Set<String> fieldNames = new HashSet<>();
        for (KekropField field : dto.getFieldMap().values()) {
            fieldNames.add(field.getName());
        }
        for (Object candidate : dto.getDeclaredMethods()) {
            if (!(candidate instanceof KekropPlainMethod method)
                    || method.getModifierList().contains(KekropModifier.STATIC)) {
                continue;
            }
            String name = method.getName();
            int parameters = method.getParameterList().size();
            String property = null;
            if (parameters == 1 && name.length() > 3 && name.startsWith("set")) {
                property = name.substring(3);
            } else if (parameters == 0
                    && name.length() > 3
                    && name.startsWith("get")
                    && returnsCollection(method, resolver)) {
                // Jackson fills a collection or map through its getter when there is no setter.
                property = name.substring(3);
            } else if (JacksonNames.find(
                                    method.getAnnotationMap(), JacksonNames.JSON_PROPERTY_QNAME)
                            != null
                    || JacksonNames.find(method.getAnnotationMap(), JacksonNames.JSON_SETTER_QNAME)
                            != null
                    || JacksonNames.find(method.getAnnotationMap(), JacksonNames.JSON_GETTER_QNAME)
                            != null) {
                property =
                        name.startsWith("get") && name.length() > 3
                                ? name.substring(3)
                                : name.startsWith("is") && name.length() > 2
                                        ? name.substring(2)
                                        : name;
            }
            if (property == null) {
                continue;
            }
            String decapitalised = MemberBinding.beanPropertyName(property);
            // A @JsonIgnore accessor binds nothing, so a strict body has no name of it to accept,
            // unless another accessor renames the property and so keeps it.
            if (!fieldNames.contains(decapitalised)
                    && !(MemberBinding.isIgnoredAccessor(List.of(dto), decapitalised)
                            && !MemberBinding.isRenamedAccessor(dto, decapitalised))) {
                return "its property '"
                        + decapitalised
                        + "' is bound only through "
                        + name
                        + "(), with no field of its own";
            }
        }
        return null;
    }

    /** The JDK collection and map types a model may not hold, so they are known by name. */
    private static final Set<String> JDK_COLLECTION_OR_MAP =
            Set.of(
                    "java.util.Collection",
                    "java.util.List",
                    "java.util.Set",
                    "java.util.SortedSet",
                    "java.util.NavigableSet",
                    "java.util.Queue",
                    "java.util.Deque",
                    "java.util.SequencedCollection",
                    "java.util.SequencedSet",
                    "java.util.ArrayList",
                    "java.util.LinkedList",
                    "java.util.Vector",
                    "java.util.Stack",
                    "java.util.HashSet",
                    "java.util.LinkedHashSet",
                    "java.util.TreeSet",
                    "java.util.EnumSet",
                    "java.util.ArrayDeque",
                    "java.util.PriorityQueue",
                    "java.util.Map",
                    "java.util.SortedMap",
                    "java.util.NavigableMap",
                    "java.util.SequencedMap",
                    "java.util.HashMap",
                    "java.util.LinkedHashMap",
                    "java.util.TreeMap",
                    "java.util.EnumMap",
                    "java.util.Hashtable",
                    "java.util.IdentityHashMap",
                    "java.util.WeakHashMap",
                    "java.util.concurrent.ConcurrentMap",
                    "java.util.concurrent.ConcurrentHashMap");

    /** Whether the getter returns a type assignable to {@code Collection} or {@code Map} (Jackson fills it in place). */
    private static boolean returnsCollection(
            @NotNull KekropPlainMethod method, @NotNull Function<String, KekropClass<?>> resolver) {
        return isCollectionOrMap(
                method.getReturnType().getType().getName(), resolver, new HashSet<>());
    }

    /**
     * Whether the named type is a JDK collection or map type, or extends or implements one.
     *
     * @param typeName the qualified type name, never {@code null}
     * @param resolver resolves a qualified type name to its model, {@code null} if unknown; never {@code null} itself
     * @param visited  the names already looked at, updated by this call; never {@code null}
     * @return {@code true} for a collection or map type; {@code false} otherwise, an unknown or already visited
     *         name included
     */
    static boolean isCollectionOrMap(
            @NotNull String typeName,
            @NotNull Function<String, KekropClass<?>> resolver,
            @NotNull Set<String> visited) {
        if (JDK_COLLECTION_OR_MAP.contains(typeName)) {
            return true;
        }
        if (!visited.add(typeName)) {
            return false;
        }
        KekropClass<?> type = resolver.apply(typeName);
        if (type == null) {
            return false;
        }
        if (type instanceof KekropPlainClass plain
                && plain.getSuperClassType() != null
                && isCollectionOrMap(plain.getSuperClassType().getName(), resolver, visited)) {
            return true;
        }
        Iterable<KekropComplexType> interfaces =
                type instanceof KekropPlainClass plain
                        ? plain.getInterfaceList()
                        : type instanceof KekropInterface iface
                                ? iface.getInterfaceList()
                                : List.of();
        for (KekropComplexType parent : interfaces) {
            if (isCollectionOrMap(parent.getName(), resolver, visited)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Why the annotations of one member place (field, accessor, method) make the DTO unmodellable, or {@code null}.
     *
     * @param map the annotations of that place, never {@code null}
     * @return a short reason for the build log, or {@code null} when it carries none of the refused annotations
     */
    @Nullable
    private static String memberReason(@NotNull ReadOnlyKekropAnnotationMap map) {
        if (JacksonNames.find(map, JSON_UNWRAPPED_QNAME) != null) {
            return "it uses @JsonUnwrapped";
        }
        if (JacksonNames.find(map, JSON_ANY_SETTER_QNAME) != null) {
            return "it uses @JsonAnySetter";
        }
        if (JacksonNames.find(map, JSON_CREATOR_QNAME) != null) {
            return "it declares a @JsonCreator factory";
        }
        return null;
    }

    // === expression helpers
    // ===========================================================================

    @NotNull
    private static KekropExpression param(@NotNull KekropMethodParameter parameter) {
        return new MethodParameterReferenceExpressionBuilder()
                .withMethodParameter(parameter)
                .build();
    }

    @NotNull
    private static KekropExpression local(@NotNull KekropLocalVariable variable) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(variable).build();
    }

    @NotNull
    private static KekropExpression getByName(
            @NotNull KekropExpression node, @NotNull String name) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(node)
                .withOwnerType(JSON_NODE_TYPE)
                .withMethodName("get")
                .withReturnType(JSON_NODE_RETURN)
                .withParameterType(STRING_TYPE)
                .withArgument(new StringLiteralExpressionBuilder().withValue(name).build())
                .build();
    }

    @NotNull
    private static KekropStatement enter(
            @NotNull KekropMethodParameter collector, @NotNull String memberName) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(param(collector))
                .withOwnerType(COLLECTOR_TYPE)
                .withMethodName("enter")
                .withReturnType(VOID_RETURN)
                .withParameterType(STRING_TYPE)
                .withArgument(new StringLiteralExpressionBuilder().withValue(memberName).build())
                .build();
    }

    @NotNull
    private static KekropStatement call(
            @NotNull KekropMethodParameter collector, @NotNull String method) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(param(collector))
                .withOwnerType(COLLECTOR_TYPE)
                .withMethodName(method)
                .withReturnType(VOID_RETURN)
                .build();
    }

    @NotNull
    private static KekropExpression isNull(@NotNull KekropExpression node) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(node)
                .withOperator(BinaryOperator.EQUAL)
                .withRight(new NullExpressionBuilder().build())
                .build();
    }

    @NotNull
    private static KekropExpression isJsonNull(@NotNull KekropExpression node, boolean expected) {
        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(node)
                        .withOwnerType(JSON_NODE_TYPE)
                        .withMethodName("isNull")
                        .withReturnType(BOOLEAN_RETURN)
                        .build();
        return new BinaryOperationExpressionBuilder()
                .withLeft(call)
                .withOperator(BinaryOperator.EQUAL)
                .withRight(new BooleanLiteralExpressionBuilder().withValue(expected).build())
                .build();
    }

    /** A JsonNode shape test such as {@code node.isObject() == true}. */
    @NotNull
    private static KekropExpression nodeIs(
            @NotNull KekropMethodParameter node, @NotNull String method) {
        return nodeIs(param(node), method);
    }

    @NotNull
    private static KekropExpression nodeIs(@NotNull KekropExpression node, @NotNull String method) {
        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(node)
                        .withOwnerType(JSON_NODE_TYPE)
                        .withMethodName(method)
                        .withReturnType(BOOLEAN_RETURN)
                        .build();
        return new BinaryOperationExpressionBuilder()
                .withLeft(call)
                .withOperator(BinaryOperator.EQUAL)
                .withRight(new BooleanLiteralExpressionBuilder().withValue(true).build())
                .build();
    }

    /** {@code node == null || node.isNull()}: the member is absent or an explicit JSON null. */
    @NotNull
    private static KekropExpression absentOrNull(@NotNull KekropLocalVariable node) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(isNull(local(node)))
                .withOperator(BinaryOperator.OR)
                .withRight(isJsonNull(local(node), true))
                .build();
    }

    /** {@code node != null && !node.isNull()}: the member is present with a value. */
    @NotNull
    private static KekropExpression present(@NotNull KekropLocalVariable node) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(
                        new BinaryOperationExpressionBuilder()
                                .withLeft(local(node))
                                .withOperator(BinaryOperator.NOT_EQUAL)
                                .withRight(new NullExpressionBuilder().build())
                                .build())
                .withOperator(BinaryOperator.AND)
                .withRight(isJsonNull(local(node), false))
                .build();
    }
}
