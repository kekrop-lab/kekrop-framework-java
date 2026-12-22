package org.kekrop.web.handler.route;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.cast.CastExpressionBuilder;
import org.kekrop.model.ast.expression.conditional.ConditionalExpressionBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.class_.ClassLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.newarr.NewArrayExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReferenceBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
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
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.list.KekropTypeList;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Generates the implementation of ONE {@code @PathGroup}/{@code @QueryGroup}/{@code @HeaderGroup}/
 * {@code @CookieGroup} interface — the consumer declares the contract, this class writes the body
 * (WEB-HANDLER-GROUPS-1), the same shape
 * {@code kekrop-database-handler}'s {@code TableHandler} already uses for its own generated
 * {@code EntityAccess} shells.
 *
 * <p><b>A plain function over an already-created builder</b> ({@link #generate(KekropPlainClassBuilder,
 * KekropInterface, Map)}) — mirrors {@link RouteTableBuilder}'s own WEB-HANDLER-ROUTETABLE-1 precedent. Wiring it into a
 * live engine run is the addition (WEB-HANDLER-GROUPWIRING-1): {@link
 * #generate(Context)} creates the implementation class itself, via {@link Context#createClass(String)},
 * and is called by exactly one of four thin {@code Handler}s — one per {@code @PathGroup}/
 * {@code @QueryGroup}/{@code @HeaderGroup}/{@code @CookieGroup} — each triggered exactly once per group
 * interface, never by {@link DispatcherGenerator}: that generator keeps only computing {@link
 * #implementationQName(String)} and never creates the class itself, since a group interface shared by a
 * second verb or controller would then collide on {@link Context#createClass(String)}'s own
 * duplicate-registration refusal.
 *
 * <p><b>No runtime type switch, anywhere.</b> Every accepted member type
 * is dispatched to exactly one {@code ValueParsers} entry point, selected HERE, at generation time,
 * from the member's own declared type — never a {@code Class}/{@code instanceof} branch emitted into
 * the generated bytecode itself.
 *
 * <p><b>Composition reuses {@link RouteTableBuilder}'s own validated member set.</b> {@link
 * RouteTableBuilder#gatherGroupMembers} (extends-chain walk, same-source check, parent name-conflict
 * check) and {@link RouteTableBuilder#deriveKey} are called directly, not re-implemented — see their
 * own javadoc for why (WEB-HANDLER-GROUPS-1).
 *
 * <p><b>Every generated implementation is also a {@code ValidatableGroup}</b> (WEB-HANDLER-VALIDATION-1):
 * next to the accessors it emits {@code collectViolations(List)}, which the generated dispatcher calls to
 * validate the whole group eagerly. The consumer's group interface and the accessors' contract (a value
 * or a throw) are unchanged; a missing mandatory value is thrown as a dedicated
 * {@code KekropMissingValueException} so the seam tells "missing" from "unparsable" structurally.
 */
public final class GroupImplementationGenerator {

    private static final String MAP_QNAME = "java.util.Map";
    private static final String LIST_QNAME = "java.util.List";
    private static final String OBJECT_QNAME = "java.lang.Object";
    private static final String STRING_QNAME = "java.lang.String";
    private static final String CLASS_QNAME = "java.lang.Class";
    private static final String ENUM_QNAME = "java.lang.Enum";
    private static final String CHAR_SEQUENCE_QNAME = "java.lang.CharSequence";
    private static final String COLLECTIONS_QNAME = "java.util.Collections";
    private static final String VALUE_PARSERS_QNAME = "org.kekrop.web.core.parse.ValueParsers";
    private static final String KEKROP_BAD_REQUEST_EXCEPTION_QNAME =
            "org.kekrop.web.KekropBadRequestException";
    private static final String KEKROP_MISSING_VALUE_EXCEPTION_QNAME =
            "org.kekrop.web.core.parse.KekropMissingValueException";
    private static final String VALIDATABLE_GROUP_QNAME =
            "org.kekrop.web.core.parse.ValidatableGroup";
    private static final String PARAMETER_PROBLEM_QNAME =
            "org.kekrop.web.core.problem.ParameterProblem";
    private static final String KEKROP_VIOLATION_QNAME = "org.kekrop.web.KekropViolation";
    private static final String NULLABLE_QNAME = "org.jetbrains.annotations.Nullable";

    /** Mirrors {@code Query.NO_DEFAULT} — read out of the model, never a compile dependency on the
     * live annotation class (the same reasoning {@code RouteTableBuilder}'s own copy states). */
    private static final String NO_DEFAULT = "\u0000";

    private static final KekropComplexType MAP_TYPE =
            new KekropComplexTypeBuilder().withQName(MAP_QNAME).build();
    private static final KekropComplexType LIST_TYPE =
            new KekropComplexTypeBuilder().withQName(LIST_QNAME).build();
    private static final KekropComplexType OBJECT_TYPE =
            new KekropComplexTypeBuilder().withQName(OBJECT_QNAME).build();
    private static final KekropComplexType STRING_TYPE =
            new KekropComplexTypeBuilder().withQName(STRING_QNAME).build();
    private static final KekropType STRING_ARRAY_TYPE =
            new KekropArrayTypeBuilder()
                    .withType(new KekropComplexTypeBuilder().withQName("java.lang.String").build())
                    .build();
    private static final KekropComplexType CLASS_TYPE =
            new KekropComplexTypeBuilder().withQName(CLASS_QNAME).build();
    private static final KekropComplexType ENUM_TYPE =
            new KekropComplexTypeBuilder().withQName(ENUM_QNAME).build();
    private static final KekropComplexType CHAR_SEQUENCE_TYPE =
            new KekropComplexTypeBuilder().withQName(CHAR_SEQUENCE_QNAME).build();
    private static final KekropComplexType COLLECTIONS_TYPE =
            new KekropComplexTypeBuilder().withQName(COLLECTIONS_QNAME).build();
    private static final KekropComplexType VALUE_PARSERS_TYPE =
            new KekropComplexTypeBuilder().withQName(VALUE_PARSERS_QNAME).build();
    private static final KekropComplexType KEKROP_BAD_REQUEST_EXCEPTION_TYPE =
            new KekropComplexTypeBuilder().withQName(KEKROP_BAD_REQUEST_EXCEPTION_QNAME).build();
    private static final KekropComplexType KEKROP_MISSING_VALUE_EXCEPTION_TYPE =
            new KekropComplexTypeBuilder().withQName(KEKROP_MISSING_VALUE_EXCEPTION_QNAME).build();
    private static final KekropComplexType VALIDATABLE_GROUP_TYPE =
            new KekropComplexTypeBuilder().withQName(VALIDATABLE_GROUP_QNAME).build();
    private static final KekropComplexType PARAMETER_PROBLEM_TYPE =
            new KekropComplexTypeBuilder().withQName(PARAMETER_PROBLEM_QNAME).build();
    private static final KekropComplexType KEKROP_VIOLATION_TYPE =
            new KekropComplexTypeBuilder().withQName(KEKROP_VIOLATION_QNAME).build();

    private static final KekropType INT_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    private static final KekropType LONG_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.LONG).build();
    private static final KekropType VOID_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.VOID).build();
    private static final KekropType BOOLEAN_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.BOOLEAN).build();

    private static final KekropReturnType OBJECT_RETURN_TYPE =
            new KekropReturnTypeBuilder(OBJECT_TYPE).build();
    private static final KekropReturnType STRING_RETURN_TYPE =
            new KekropReturnTypeBuilder(STRING_TYPE).build();
    private static final KekropReturnType INT_RETURN_TYPE =
            new KekropReturnTypeBuilder(INT_PRIMITIVE_TYPE).build();
    private static final KekropReturnType LONG_RETURN_TYPE =
            new KekropReturnTypeBuilder(LONG_PRIMITIVE_TYPE).build();
    private static final KekropReturnType BOOLEAN_RETURN_TYPE =
            new KekropReturnTypeBuilder(BOOLEAN_PRIMITIVE_TYPE).build();
    private static final KekropReturnType ENUM_RETURN_TYPE =
            new KekropReturnTypeBuilder(ENUM_TYPE).build();
    private static final KekropReturnType LIST_RETURN_TYPE =
            new KekropReturnTypeBuilder(LIST_TYPE).build();
    private static final KekropReturnType KEKROP_VIOLATION_RETURN_TYPE =
            new KekropReturnTypeBuilder(KEKROP_VIOLATION_TYPE).build();

    private GroupImplementationGenerator() {}

    /**
     * The generated implementation's qualified name for a given group interface: same package, {@code
     * KekropImpl} suffix — the {@code <Entity>KekropAccess}/{@code <Entity>KekropRegistrar} naming
     * convention this feature already follows (WEB-HANDLER-CLASSPATH-6).
     *
     * @param groupInterfaceQName the group interface's own qualified name, never {@code null}
     * @return the implementation's qualified name, never {@code null}
     */
    @NotNull
    public static String implementationQName(@NotNull String groupInterfaceQName) {
        int lastDot = groupInterfaceQName.lastIndexOf('.');
        String pkg = lastDot < 0 ? "" : groupInterfaceQName.substring(0, lastDot + 1);
        String simpleName =
                lastDot < 0 ? groupInterfaceQName : groupInterfaceQName.substring(lastDot + 1);
        return pkg + simpleName + "KekropImpl";
    }

    /**
     * Whether {@code groupInterface} is resolved from this build's own compile CLASSPATH rather than
     * its {@code classesDir} — i.e. it ships in a dependency jar (the case in point: {@code PageQuery},
     * {@code org.kekrop.web}) and is not itself part of the build being processed (WEB-HANDLER-PAGEQUERY-1).
     *
     * <p>Detected via {@link Context#editNeighbor(String)}'s own read-only distinction (facts
     * {@code ENGINE-NEIGHBOR-12}, {@code ENGINE-NEIGHBOR-14}): a classpath-resolved neighbor's builder request fails
     * fast with a located {@link EngineException}, which is exactly, and only, the signal this method
     * needs — no new engine capability is required. Requesting the builder without ever mutating it
     * leaves the run's own change-tracking untouched either way, so this probe has no side
     * effect on the run, whichever answer it returns.
     */
    static boolean isLibraryInterface(
            @NotNull Context ctx, @NotNull KekropInterface groupInterface) {
        try {
            ctx.editNeighbor(groupInterface.getQName());
            return false;
        } catch (EngineException e) {
            return true;
        }
    }

    /**
     * The qualified name a LIBRARY group interface's implementation gets when it is used DIRECTLY as a
     * route parameter's own type: never generated into the library interface's own package
     * (that would split a package this build does not itself compile, {@code PageQuery}'s own class-level
     * javadoc) — generated into the CONSUMING route class's own package instead, one per package, under a
     * consumer-owned name (the same {@code KekropImpl} suffix convention {@link
     * #implementationQName(String)} already uses, just relocated).
     *
     * @param groupInterfaceQName the library group interface's own qualified name, never {@code null}
     * @param consumerPackage     the consuming route class's own package (the empty string for the
     *                            default package), never {@code null}
     */
    @NotNull
    static String consumerImplementationQName(
            @NotNull String groupInterfaceQName, @NotNull String consumerPackage) {
        String simpleName = simpleName(groupInterfaceQName);
        return consumerPackage.isEmpty()
                ? simpleName + "KekropImpl"
                : consumerPackage + "." + simpleName + "KekropImpl";
    }

    @NotNull
    private static String simpleName(@NotNull String qName) {
        int lastDot = qName.lastIndexOf('.');
        return lastDot < 0 ? qName : qName.substring(lastDot + 1);
    }

    /**
     * Resolves the implementation class {@code DispatcherGenerator} must reference for {@code
     * groupInterface} used DIRECTLY as a route parameter's own type — the one caller that
     * needs this distinction, since a group interface reached only through composition (a consumer's own
     * {@code extends PageQuery}) is already served correctly by the ordinary WEB-HANDLER-GROUPWIRING-1 flow (the
     * consumer's own interface is in-build, so its OWNING {@code QueryGroupImplementationHandler} dispatch already
     * creates its implementation, same-package, before this run ends).
     *
     * <p>An in-build interface is left to its own owning {@code Handler} exactly as before ({@link
     * #implementationQName(String)}, never created here — creating it here too would collide with that
     * Handler's own {@link Context#createClass(String)} the moment it runs). A LIBRARY interface is never
     * dispatched to any {@code Handler} at all (it is never entered into this build's own model), so this
     * method takes over creating it itself — idempotently: a second call this run for an
     * already-created qName (a further route, possibly in a different controller, sharing this same
     * {@code consumerPackage}) reuses it via {@link Context#neighbor(String)} rather than colliding on
     * {@link Context#createClass(String)}, honouring the "one per package" rule.
     */
    @NotNull
    static String resolveDirectUseImplementationQName(
            @NotNull Context ctx,
            @NotNull KekropInterface groupInterface,
            @NotNull String consumerPackage) {
        if (!isLibraryInterface(ctx, groupInterface)) {
            return implementationQName(groupInterface.getQName());
        }
        String implQName = consumerImplementationQName(groupInterface.getQName(), consumerPackage);
        if (OpenApiFragmentGenerator.resolveOrNull(ctx, implQName) == null) {
            KekropPlainClassBuilder implBuilder = ctx.createClass(implQName);
            generate(implBuilder, groupInterface, new NeighborCache(ctx));
        }
        return implQName;
    }

    /**
     * Populates {@code implBuilder} — already created and named by the caller — into a full
     * implementation of {@code groupInterface}: it implements the interface, carries one raw-data
     * field plus a public constructor for it, and one public override per group member (own and
     * inherited via {@code extends}), each fetching its own value out of that raw data and parsing it
     * through the W1.5 runtime ({@code ValueParsers}, {@code KekropBadRequestException}) — no runtime
     * type switch anywhere (class-level javadoc).
     *
     * @param implBuilder    the already-created builder for the new implementation class, never
     *                       {@code null}
     * @param groupInterface the group interface to implement, never {@code null}
     * @param byQName        every class this build has read, used to resolve extended parent
     *                       interfaces and enum member types, never {@code null}
     * @throws RouteTableException if {@code groupInterface} carries none (or more than one) of
     *                             {@code @PathGroup}/{@code @QueryGroup}/{@code @HeaderGroup}/{@code
     *                             @CookieGroup} — defensive: by the time a real run reaches this
     *                             method, {@link RouteTableBuilder} has already validated the
     *                             interface once
     */
    public static void generate(
            @NotNull KekropPlainClassBuilder implBuilder,
            @NotNull KekropInterface groupInterface,
            @NotNull Map<String, KekropClass<?>> byQName) {
        ParameterSource source = RouteTableBuilder.groupSource(groupInterface);
        if (source == null) {
            throw new RouteTableException(
                    groupInterface.getQName()
                            + " is not a resolvable @PathGroup/@QueryGroup/@HeaderGroup/@CookieGroup interface");
        }
        implBuilder.withAccessLevel(AccessLevel.PUBLIC);
        implBuilder.withInterface(
                new KekropComplexTypeBuilder().withQName(groupInterface.getQName()).build());
        // every generated group also implements kekrop-web-core's ValidatableGroup, the seam
        // the dispatcher validates the whole group through (eagerly, collecting every violation)
        // without
        // the consumer's own group interface — or its accessors' contract — changing at all.
        implBuilder.withInterface(VALIDATABLE_GROUP_TYPE);
        KekropPlainClass implSnapshot = implBuilder.build();

        KekropClassField rawField =
                new KekropClassFieldBuilder()
                        .withName(rawFieldName(source))
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withModifier(KekropModifier.FINAL)
                        .withType(MAP_TYPE)
                        .build();
        implBuilder.withField(rawField);

        KekropMethodParameter rawParam = new KekropMethodParameterBuilder("raw", MAP_TYPE).build();
        implBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(implSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(rawParam)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .withStatement(
                                new VariableAssignmentStatementBuilder()
                                        .withTarget(fieldOfThis(rawField))
                                        .withValue(
                                                new MethodParameterReferenceExpressionBuilder()
                                                        .withMethodParameter(rawParam)
                                                        .build())
                                        .build())
                        .build());

        Map<String, RouteTableBuilder.Owned> members = new LinkedHashMap<>();
        RouteTableBuilder.gatherGroupMembers(
                groupInterface, source, byQName::get, members, new HashSet<>());
        List<KekropPlainMethod> memberMethods = new ArrayList<>();
        for (RouteTableBuilder.Owned owned : members.values()) {
            MemberBinding binding = describeMember(owned.method(), source, byQName);
            KekropPlainMethod memberMethod =
                    buildMemberMethod(
                            implBuilder, implSnapshot, binding, source, rawField, byQName);
            implBuilder.withMethod(memberMethod);
            memberMethods.add(memberMethod);
        }
        implBuilder.withMethod(buildCollectViolationsMethod(implSnapshot, memberMethods, source));
    }

    /**
     * Builds {@code ValidatableGroup#collectViolations(List)}: for every member, in the
     * group's own composed order, {@code try { this.member(); } catch (KekropBadRequestException e) {
     * violations.add(ParameterProblem.fromBindingFailure(e, "<source>")); }} — one try per member, so a
     * failing member never hides the members after it (the "every violation at once" rule, point 2).
     *
     * <p>Catches the {@code KekropBadRequestException} base rather than the two concrete failures: the
     * accessor raises exactly {@code KekropMissingValueException} and {@code KekropValueParseException},
     * and {@code ParameterProblem#fromBindingFailure} — one runtime method, one place — converts those
     * two and rethrows anything else untouched. This keeps the emitted bytecode one catch shape however
     * many failure kinds the runtime learns to convert.
     *
     * <p>The source goes across as its wire name ({@code "query"}/{@code "header"}/{@code "cookie"}),
     * never as an enum reference, so no enum has to be resolved into the model here; a path group passes
     * {@code null} — its entries carry no {@code in}, and the dispatcher only tests the list for
     * emptiness (point 7).
     */
    @NotNull
    private static KekropPlainMethod buildCollectViolationsMethod(
            @NotNull KekropPlainClass implSnapshot,
            @NotNull List<KekropPlainMethod> memberMethods,
            @NotNull ParameterSource source) {
        KekropMethodParameter violationsParam =
                new KekropMethodParameterBuilder("violations", LIST_TYPE).build();
        KekropPlainMethodBuilder method =
                new KekropPlainMethodBuilder("collectViolations")
                        .withReturnType(VOID_TYPE)
                        .withOwnClass(implSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(violationsParam);
        int index = 0;
        for (KekropPlainMethod member : memberMethods) {
            // Distinct name per catch: this model keys locals by name with no block scoping.
            String caughtName = "kekropCaught" + index++;
            KekropLocalVariable caught =
                    new KekropLocalVariableBuilder(caughtName, KEKROP_BAD_REQUEST_EXCEPTION_TYPE)
                            .build();

            KekropExpression sourceArg =
                    source == ParameterSource.PATH
                            ? new NullExpressionBuilder().build()
                            : new StringLiteralExpressionBuilder()
                                    .withValue(wireName(source))
                                    .build();
            KekropExpression violation =
                    new ExternalMethodInvocationExpressionBuilder()
                            .withTarget(null)
                            .withOwnerType(PARAMETER_PROBLEM_TYPE)
                            .withMethodName("fromBindingFailure")
                            .withReturnType(KEKROP_VIOLATION_RETURN_TYPE)
                            .withParameterType(KEKROP_BAD_REQUEST_EXCEPTION_TYPE)
                            .withParameterType(STRING_TYPE)
                            .withArgument(localRef(caught))
                            .withArgument(sourceArg)
                            .build();
            KekropExpression add =
                    new ExternalMethodInvocationExpressionBuilder()
                            .withTarget(
                                    new MethodParameterReferenceExpressionBuilder()
                                            .withMethodParameter(violationsParam)
                                            .build())
                            .withOwnerType(LIST_TYPE)
                            .withMethodName("add")
                            .withReturnType(BOOLEAN_RETURN_TYPE)
                            .withParameterType(OBJECT_TYPE)
                            .withArgument(violation)
                            .build();

            // The accessor's own value is discarded — only whether it throws matters here.
            BlockStatementBuilder tryBlock =
                    new BlockStatementBuilder()
                            .withStatement(
                                    new MethodInvocationExpressionBuilder()
                                            .withTarget(new ThisExpressionBuilder().build())
                                            .withMethod(member)
                                            .build());
            BlockStatementBuilder catchBlock = new BlockStatementBuilder().withStatement(add);
            method.withStatement(
                    new TryStatementBuilder()
                            .withTryBlock(tryBlock.build())
                            .withCatchClause(
                                    KekropTypeList.of(KEKROP_BAD_REQUEST_EXCEPTION_TYPE),
                                    caughtName,
                                    catchBlock.build())
                            .build());
        }
        return method.build();
    }

    @NotNull
    private static String wireName(@NotNull ParameterSource source) {
        return switch (source) {
            case QUERY -> "query";
            case HEADER -> "header";
            case COOKIE -> "cookie";
            default -> throw new RouteTableException("no wire name for parameter source " + source);
        };
    }

    /**
     * Wires this generator into a live engine run: the {@code Handler} that owns whichever
     * of {@code @PathGroup}/{@code @QueryGroup}/{@code @HeaderGroup}/{@code @CookieGroup} triggered this
     * dispatch calls this method directly, passing its own {@link Context} straight through — no
     * discriminator of its own is needed here, since the group interface's own marker annotation already
     * tells {@link RouteTableBuilder#groupSource} which source this is. The engine invokes a {@code
     * Handler} once per class carrying its owned annotation, so this runs exactly once per group
     * interface, however many controllers or verbs go on to reference it — see this class's own
     * top-level javadoc for why the class is never created a second time from {@link
     * DispatcherGenerator} instead.
     *
     * <p><b>A genuine misuse path, not a defensively-guarded dead branch: this is a BUILD ERROR, never a
     * silent no-op.</b> {@code @Target(ElementType.TYPE)} does NOT restrict placement to an interface —
     * it permits any type declaration (class, enum, record, interface, annotation); only
     * {@code @PathGroup}'s own javadoc ("Marks an interface...") documents interface-only placement, which the
     * compiler never enforces. {@code @PathGroup class Foo {}} compiles cleanly. Silently skipping such
     * a class would be the one place this module's own philosophy (a misused binding is a build error,
     * never a silently-ignored gap — {@code PathGroup}'s own javadoc, WEB-HANDLER-DISPATCHER-1's colliding-overload
     * rejection) is dropped: unless the misannotated class also happens to be referenced as a route parameter type
     * (which trips a SEPARATE validation path), nothing else in the build would ever mention it again —
     * the consumer's group would silently not exist, discovered only at runtime.
     * @param ctx the mediator for the class currently being handled — the group interface itself in
     *            every legitimate dispatch, never {@code null}
     * @throws RouteTableException if the class currently being handled carries this annotation but is
     *                              not an interface, naming the offending class
     */
    public static void generate(@NotNull Context ctx) {
        KekropClass<?> current = ctx.currentClass();
        if (!(current instanceof KekropInterface groupInterface)) {
            throw new RouteTableException(
                    current.getQName()
                            + " carries a @PathGroup/@QueryGroup/"
                            + "@HeaderGroup/@CookieGroup annotation but is not an interface — these markers are "
                            + "documented as interface-only (PathGroup's own javadoc), a contract "
                            + "@Target(ElementType.TYPE) does not enforce; annotate an interface instead");
        }
        String implQName = implementationQName(groupInterface.getQName());
        KekropPlainClassBuilder implBuilder = ctx.createClass(implQName);
        generate(implBuilder, groupInterface, new NeighborCache(ctx));
    }

    /**
     * A read-through, memoizing {@code byQName} view over {@link Context#neighbor(String)} — the live
     * counterpart of the preloaded {@code Map} a test hands the pure {@link #generate(KekropPlainClassBuilder,
     * KekropInterface, Map)} form directly. An unresolvable qualified name resolves to {@code null}
     * (mirrors {@code OpenApiFragmentGenerator#resolveOrNull}, reused here rather than duplicated) and is
     * cached too, so a repeated miss costs one {@link Context#neighbor(String)} call, not one per lookup.
     */
    private static final class NeighborCache extends AbstractMap<String, KekropClass<?>> {

        @NotNull private final Context ctx;
        @NotNull private final Map<String, KekropClass<?>> cache = new HashMap<>();

        NeighborCache(@NotNull Context ctx) {
            this.ctx = ctx;
        }

        @Override
        @Nullable
        public KekropClass<?> get(Object key) {
            if (!(key instanceof String qName)) {
                return null;
            }
            if (cache.containsKey(qName)) {
                return cache.get(qName);
            }
            KekropClass<?> resolved = OpenApiFragmentGenerator.resolveOrNull(ctx, qName);
            cache.put(qName, resolved);
            return resolved;
        }

        @NotNull
        @Override
        public Set<Entry<String, KekropClass<?>>> entrySet() {
            // Never iterated: every GroupImplementationGenerator lookup against byQName is
            // get()-only
            // (extends-chain and enum-constant resolution) — the same shape
            // OpenApiFragmentGenerator's
            // own on-demand resolver already relies on for the identical lookups.
            return cache.entrySet();
        }
    }

    // === raw-data field naming (WEB-HANDLER-GROUPS-1)
    // =============================================================

    /** Suffix of the raw-map key under which a {@code List<T>} header member's items travel (WEB-HANDLER-GROUPS-14):
     * a header name is an HTTP token and never contains it, so the item entry can sit beside the whole-value
     * entry of a {@code String} member on the same header without either overwriting the other. */
    static final String HEADER_LIST_KEY_SUFFIX = "[]";

    /** The raw-map key a {@code List<T>} member reads: the header's item entry for a header member, else its own key. */
    @NotNull
    static String rawKeyOf(@NotNull ParameterSource source, @NotNull String key) {
        return source == ParameterSource.HEADER ? key + HEADER_LIST_KEY_SUFFIX : key;
    }

    @NotNull
    private static String rawFieldName(@NotNull ParameterSource source) {
        return switch (source) {
            case PATH -> "pathVariables";
            case QUERY -> "queryParameters";
            case HEADER -> "headers";
            case COOKIE -> "cookies";
            default ->
                    throw new RouteTableException(
                            "no raw-data field for parameter source " + source);
        };
    }

    // === member description (mirrors RouteTableBuilder#bindMember, minus route-specific messages)
    // ====

    /**
     * One group member's own binding: its declared key, the element type ValueParsers is called
     * against, whether it is optional, whether it is a repeated {@code List<T>} query or header member, and its
     * build-time-parsed default text, if any.
     */
    private record MemberBinding(
            @NotNull KekropPlainMethod method,
            @NotNull String key,
            @NotNull KekropType elementType,
            boolean nullable,
            boolean repeated,
            @Nullable String defaultRaw) {}

    @NotNull
    private static MemberBinding describeMember(
            @NotNull KekropPlainMethod member,
            @NotNull ParameterSource source,
            @NotNull Map<String, KekropClass<?>> byQName) {
        KekropReturnType returnType = member.getReturnType();
        // Nullability is a DECLARATION annotation on the member itself, never a type annotation on
        // its
        // return type (kekrop-bytecode never populates a type's annotation map — see
        // WEB-HANDLER-NULLABILITY-1).
        boolean nullableAnnotated = hasNullableAnnotation(member.getAnnotationMap());
        KekropType declaredType = returnType.getType();
        boolean repeated = false;
        KekropType elementType = declaredType;
        if (RouteTableBuilder.allowsList(source)
                && declaredType instanceof KekropComplexType complex
                && LIST_QNAME.equals(complex.getName())
                && complex.getArgumentList().size() == 1) {
            repeated = true;
            elementType = complex.getArgumentList().getFirst().getType();
        }
        KekropAnnotation binding = RouteTableBuilder.findMemberBinding(member, source);
        String key = RouteTableBuilder.resolveMemberKey(member, source, binding);

        // WEB-HANDLER-GROUPS-1: a default on a repeated (List<T>) member is not a design ever
        // describes
        // as meaningful (a single scalar default for a possibly-many-valued key), so it is
        // deliberately
        // ignored — absence still resolves to an empty list, exactly as an undefaulted repeated
        // member
        // already does. Never re-validated here: the build already proved the text parses.
        String defaultRaw = null;
        if (source == ParameterSource.QUERY && !repeated && binding != null) {
            String raw = readDefaultParam(binding);
            if (!NO_DEFAULT.equals(raw)) {
                // The route table build checks int/long/boolean/BigDecimal/LocalDate/Instant
                // defaults
                // by parsing the text against the target type
                // (RouteTableBuilder#validateParsableDefault),
                // but it is NOT guaranteed to run first: the engine visits classes in filesystem
                // order, so
                // this group can be generated before any route using it is validated. Run the same
                // check
                // here so an unparsable default always fails with the RouteTableException, never
                // with a bare
                // NumberFormatException from the literal built below. An enum default is the one
                // type that check
                // cannot cover: Enum.valueOf has no build-time analogue to lean on, so it must be
                // validated explicitly, here, against the SAME model the generated Enum.valueOf
                // call
                // will run against — never deferred to the generated class's own static
                // initializer,
                // where a typo would surface only as an
                // ExceptionInInitializerError/NoClassDefFoundError on first use, forever, at
                // runtime.
                RouteTableBuilder.validateParsableDefault(
                        "group member " + member.getName() + "()", raw, elementType.getName());
                if (elementType instanceof KekropComplexType complexEnum
                        && isEnumType(elementType, byQName)) {
                    requireLegalEnumConstant(member, complexEnum, raw, byQName);
                }
                defaultRaw = raw;
            }
        }
        boolean nullable = nullableAnnotated || defaultRaw != null;
        return new MemberBinding(member, key, elementType, nullable, repeated, defaultRaw);
    }

    // === per-member method generation
    // ==================================================================

    @NotNull
    private static KekropPlainMethod buildMemberMethod(
            @NotNull KekropPlainClassBuilder implBuilder,
            @NotNull KekropPlainClass implSnapshot,
            @NotNull MemberBinding binding,
            @NotNull ParameterSource source,
            @NotNull KekropClassField rawField,
            @NotNull Map<String, KekropClass<?>> byQName) {
        KekropPlainMethod member = binding.method();
        KekropPlainMethodBuilder methodBuilder =
                new KekropPlainMethodBuilder(member.getName(), member.getReturnType())
                        .withOwnClass(implSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC);

        if (binding.repeated()) {
            buildRepeatedBody(methodBuilder, binding, source, rawField, byQName);
        } else {
            buildScalarBody(
                    implBuilder, implSnapshot, methodBuilder, binding, source, rawField, byQName);
        }
        return methodBuilder.build();
    }

    /** Repeated {@code List<T>} query or header member: absent key resolves to an empty list, unconditionally
     * (WEB-HANDLER-GROUPS-1) — never a throw, never {@code null}, regardless of the member's own {@code @Nullable}.
     * */
    private static void buildRepeatedBody(
            @NotNull KekropPlainMethodBuilder methodBuilder,
            @NotNull MemberBinding binding,
            @NotNull ParameterSource source,
            @NotNull KekropClassField rawField,
            @NotNull Map<String, KekropClass<?>> byQName) {
        KekropLocalVariable rawVar = new KekropLocalVariableBuilder("raw", LIST_TYPE).build();
        methodBuilder.withStatement(
                declareRawLocal(rawField, rawKeyOf(source, binding.key()), rawVar, LIST_TYPE));

        KekropExpression isNull =
                new BinaryOperationExpressionBuilder()
                        .withLeft(localRef(rawVar))
                        .withOperator(BinaryOperator.EQUAL)
                        .withRight(new NullExpressionBuilder().build())
                        .build();
        // java.util.Collections.emptyList() rather than the more idiomatic List.of(): the latter is
        // a
        // STATIC method DECLARED ON AN INTERFACE, which ClasspathExternalCallResolver deliberately
        // rejects fail-fast (its own javadoc, JVMS's invokestatic-on-an-interface
        // constraint) — Collections is a plain class, so this resolves the same "empty list" value
        // through an ordinary invokestatic.
        KekropExpression emptyList =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(COLLECTIONS_TYPE)
                        .withMethodName("emptyList")
                        .withReturnType(LIST_RETURN_TYPE)
                        .build();
        KekropExpression ternary =
                new ConditionalExpressionBuilder()
                        .withCondition(isNull)
                        .withTrueExpression(emptyList)
                        .withFalseExpression(localRef(rawVar))
                        .build();

        // Materialized into its OWN local first, never passed as a call argument directly: the
        // write
        // side supports a conditional (a value merge) only at statement level, where nothing else
        // is on
        // the operand stack, and rejects one nested under a preceding call argument (the key
        // literal
        // ValueParsers.parseXxxList's own first parameter). A local-variable reference is a single
        // `aload`, never itself a branch, so the call stays outside that limitation.
        KekropLocalVariable valuesVar = new KekropLocalVariableBuilder("values", LIST_TYPE).build();
        methodBuilder.withStatement(
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(valuesVar)
                        .withInitializer(ternary)
                        .build());

        methodBuilder.withStatement(
                new ReturnStatementBuilder()
                        .withExpression(buildListParseCall(binding, localRef(valuesVar), byQName))
                        .build());
    }

    /** Scalar (non-repeated) member: absent key throws, returns {@code null}, or returns the
     * build-time default, by priority — default first (Query#def()'s own precedence over a stray
     * {@code @Nullable} on the same member is undocumented; a provided default is the more useful
     * behaviour, WEB-HANDLER-GROUPS-1), then {@code @Nullable}, else mandatory (400). */
    private static void buildScalarBody(
            @NotNull KekropPlainClassBuilder implBuilder,
            @NotNull KekropPlainClass implSnapshot,
            @NotNull KekropPlainMethodBuilder methodBuilder,
            @NotNull MemberBinding binding,
            @NotNull ParameterSource source,
            @NotNull KekropClassField rawField,
            @NotNull Map<String, KekropClass<?>> byQName) {
        KekropType rawCastType = source == ParameterSource.QUERY ? LIST_TYPE : STRING_TYPE;
        KekropLocalVariable rawVar = new KekropLocalVariableBuilder("raw", rawCastType).build();
        methodBuilder.withStatement(declareRawLocal(rawField, binding.key(), rawVar, rawCastType));

        KekropExpression isNull =
                new BinaryOperationExpressionBuilder()
                        .withLeft(localRef(rawVar))
                        .withOperator(BinaryOperator.EQUAL)
                        .withRight(new NullExpressionBuilder().build())
                        .build();

        KekropStatement thenStatement;
        if (binding.defaultRaw() != null) {
            thenStatement =
                    new ReturnStatementBuilder()
                            .withExpression(
                                    buildDefaultExpression(
                                            implBuilder, implSnapshot, binding, byQName))
                            .build();
        } else if (binding.nullable()) {
            thenStatement =
                    new ReturnStatementBuilder()
                            .withExpression(new NullExpressionBuilder().build())
                            .build();
        } else {
            thenStatement =
                    new ThrowStatementBuilder()
                            .withExpression(buildMissingValueException(source, binding.key()))
                            .build();
        }
        methodBuilder.withStatement(
                new IfStatementBuilder()
                        .withCondition(isNull)
                        .withThenStatement(thenStatement)
                        .build());

        KekropExpression value;
        if (source == ParameterSource.QUERY) {
            KekropExpression firstElement =
                    new ExternalMethodInvocationExpressionBuilder()
                            .withTarget(localRef(rawVar))
                            .withOwnerType(LIST_TYPE)
                            .withMethodName("get")
                            .withReturnType(OBJECT_RETURN_TYPE)
                            .withParameterType(INT_PRIMITIVE_TYPE)
                            .withArgument(new IntLiteralExpressionBuilder().withValue(0).build())
                            .build();
            value =
                    new CastExpressionBuilder()
                            .withType(STRING_TYPE)
                            .withExpression(firstElement)
                            .build();
        } else {
            value = localRef(rawVar);
        }
        methodBuilder.withStatement(
                new ReturnStatementBuilder()
                        .withExpression(buildScalarParseCall(binding, value, byQName))
                        .build());
    }

    @NotNull
    private static KekropStatement declareRawLocal(
            @NotNull KekropClassField rawField,
            @NotNull String key,
            @NotNull KekropLocalVariable rawVar,
            @NotNull KekropType castType) {
        KekropExpression mapGet =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(fieldOfThis(rawField))
                        .withOwnerType(MAP_TYPE)
                        .withMethodName("get")
                        .withReturnType(OBJECT_RETURN_TYPE)
                        .withParameterType(OBJECT_TYPE)
                        .withArgument(new StringLiteralExpressionBuilder().withValue(key).build())
                        .build();
        KekropExpression casted =
                new CastExpressionBuilder().withType(castType).withExpression(mapGet).build();
        return new VariableDefinitionStatementBuilder()
                .withLocalVariable(rawVar)
                .withInitializer(casted)
                .build();
    }

    @NotNull
    private static KekropExpression buildMissingValueException(
            @NotNull ParameterSource source, @NotNull String key) {
        String sourceDescription =
                switch (source) {
                    case PATH -> "path";
                    case QUERY -> "query";
                    case HEADER -> "header";
                    case COOKIE -> "cookie";
                    default -> "request";
                };
        // a dedicated subtype (still a plain KekropBadRequestException to every catch clause),
        // so the validation seam can tell "missing" from "unparsable" structurally, never by
        // message text.
        return new NewExpressionBuilder()
                .withType(KEKROP_MISSING_VALUE_EXCEPTION_TYPE)
                .withArgument(new StringLiteralExpressionBuilder().withValue(key).build())
                .withArgument(
                        new StringLiteralExpressionBuilder().withValue(sourceDescription).build())
                .build();
    }

    // === ValueParsers dispatch (no runtime type switch — the type is read once, here)
    // ================

    @NotNull
    private static KekropExpression buildScalarParseCall(
            @NotNull MemberBinding binding,
            @NotNull KekropExpression value,
            @NotNull Map<String, KekropClass<?>> byQName) {
        KekropType elementType = binding.elementType();
        String typeName = elementType.getName();
        KekropExpression keyArg =
                new StringLiteralExpressionBuilder().withValue(binding.key()).build();
        return switch (typeName) {
            case "java.lang.String" ->
                    callValueParsers("parseString", STRING_RETURN_TYPE, keyArg, value);
            case "int", "java.lang.Integer" ->
                    maybeBox(
                            callValueParsers("parseInt", INT_RETURN_TYPE, keyArg, value),
                            elementType,
                            "java.lang.Integer");
            case "long", "java.lang.Long" ->
                    maybeBox(
                            callValueParsers("parseLong", LONG_RETURN_TYPE, keyArg, value),
                            elementType,
                            "java.lang.Long");
            case "boolean", "java.lang.Boolean" ->
                    maybeBox(
                            callValueParsers("parseBoolean", BOOLEAN_RETURN_TYPE, keyArg, value),
                            elementType,
                            "java.lang.Boolean");
            case "java.math.BigDecimal" ->
                    callValueParsers(
                            "parseBigDecimal",
                            new KekropReturnTypeBuilder(elementType).build(),
                            keyArg,
                            value);
            case "java.time.LocalDate" ->
                    callValueParsers(
                            "parseLocalDate",
                            new KekropReturnTypeBuilder(elementType).build(),
                            keyArg,
                            value);
            case "java.time.Instant" ->
                    callValueParsers(
                            "parseInstant",
                            new KekropReturnTypeBuilder(elementType).build(),
                            keyArg,
                            value);
            default -> {
                if (elementType instanceof KekropComplexType complexEnum
                        && isEnumType(elementType, byQName)) {
                    KekropExpression call =
                            new ExternalMethodInvocationExpressionBuilder()
                                    .withTarget(null)
                                    .withOwnerType(VALUE_PARSERS_TYPE)
                                    .withMethodName("parseEnumByCode")
                                    .withReturnType(ENUM_RETURN_TYPE)
                                    .withParameterType(STRING_TYPE)
                                    .withParameterType(STRING_TYPE)
                                    .withParameterType(CLASS_TYPE)
                                    .withParameterType(STRING_ARRAY_TYPE)
                                    .withArgument(keyArg)
                                    .withArgument(value)
                                    .withArgument(
                                            new ClassLiteralExpressionBuilder()
                                                    .withType(complexEnum)
                                                    .build())
                                    .withArgument(codesArray(byQName, complexEnum))
                                    .build();
                    yield new CastExpressionBuilder()
                            .withType(complexEnum)
                            .withExpression(call)
                            .build();
                }
                throw new RouteTableException(
                        "no ValueParsers mapping for type '" + typeName + "'");
            }
        };
    }

    @NotNull
    private static KekropExpression buildListParseCall(
            @NotNull MemberBinding binding,
            @NotNull KekropExpression values,
            @NotNull Map<String, KekropClass<?>> byQName) {
        KekropType elementType = binding.elementType();
        String typeName = elementType.getName();
        KekropExpression keyArg =
                new StringLiteralExpressionBuilder().withValue(binding.key()).build();
        String methodName =
                switch (typeName) {
                    case "java.lang.String" -> "parseStringList";
                    case "int", "java.lang.Integer" -> "parseIntList";
                    case "long", "java.lang.Long" -> "parseLongList";
                    case "boolean", "java.lang.Boolean" -> "parseBooleanList";
                    case "java.math.BigDecimal" -> "parseBigDecimalList";
                    case "java.time.LocalDate" -> "parseLocalDateList";
                    case "java.time.Instant" -> "parseInstantList";
                    default -> null;
                };
        if (methodName == null) {
            if (elementType instanceof KekropComplexType complexEnum
                    && isEnumType(elementType, byQName)) {
                return new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(VALUE_PARSERS_TYPE)
                        .withMethodName("parseEnumListByCode")
                        .withReturnType(LIST_RETURN_TYPE)
                        .withParameterType(STRING_TYPE)
                        .withParameterType(LIST_TYPE)
                        .withParameterType(CLASS_TYPE)
                        .withParameterType(STRING_ARRAY_TYPE)
                        .withArgument(keyArg)
                        .withArgument(values)
                        .withArgument(
                                new ClassLiteralExpressionBuilder().withType(complexEnum).build())
                        .withArgument(codesArray(byQName, complexEnum))
                        .build();
            }
            throw new RouteTableException(
                    "no ValueParsers mapping for repeated type '" + typeName + "'");
        }
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(VALUE_PARSERS_TYPE)
                .withMethodName(methodName)
                .withReturnType(LIST_RETURN_TYPE)
                .withParameterType(STRING_TYPE)
                .withParameterType(LIST_TYPE)
                .withArgument(keyArg)
                .withArgument(values)
                .build();
    }

    /**
     * The codes of the enum in declaration order, as a {@code String[]} literal built into the generated
     * class (WEB-HANDLER-BINDING-12), so the by-code parsers need no reflection at request time. The
     * codes are validated here, at build time, so a broken enum never reaches the generated class
     * (WEB-HANDLER-ENUMCODE-2).
     *
     * @param byQName  every class of the build by qualified name, never {@code null}
     * @param enumType the enum-typed member's element type; must resolve to a {@link KekropEnum} in
     *                 {@code byQName} (the callers have already checked it), never {@code null}
     * @return the array-creation expression, never {@code null}; a zero-length array for an enum without
     *         constants
     * @throws RouteTableException if the enum has a blank or duplicate code
     */
    @NotNull
    private static KekropExpression codesArray(
            @NotNull Map<String, KekropClass<?>> byQName, @NotNull KekropComplexType enumType) {
        List<String> codes = EnumCodes.codesOf((KekropEnum) byQName.get(enumType.getName()));
        NewArrayExpressionBuilder array = new NewArrayExpressionBuilder().withType(STRING_TYPE);
        if (codes.isEmpty()) {
            return array.withDimension(new IntLiteralExpressionBuilder().withValue(0).build())
                    .build();
        }
        for (String code : codes) {
            array.withInitializer(new StringLiteralExpressionBuilder().withValue(code).build());
        }
        return array.build();
    }

    @NotNull
    private static KekropExpression callValueParsers(
            @NotNull String methodName,
            @NotNull KekropReturnType returnType,
            @NotNull KekropExpression keyArg,
            @NotNull KekropExpression valueArg) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(VALUE_PARSERS_TYPE)
                .withMethodName(methodName)
                .withReturnType(returnType)
                .withParameterType(STRING_TYPE)
                .withParameterType(STRING_TYPE)
                .withArgument(keyArg)
                .withArgument(valueArg)
                .build();
    }

    @NotNull
    private static KekropExpression maybeBox(
            @NotNull KekropExpression primitiveCall,
            @NotNull KekropType declaredType,
            @NotNull String wrapperQName) {
        if (declaredType instanceof KekropComplexType complex
                && wrapperQName.equals(complex.getName())) {
            return new CastExpressionBuilder()
                    .withType(complex)
                    .withExpression(primitiveCall)
                    .build();
        }
        return primitiveCall;
    }

    // === build-time-constant defaults ("the default is compiled in as a constant" —
    // nothing is parsed at runtime for it, WEB-HANDLER-GROUPS-1)
    // ===================================================

    /**
     * Builds the default value {@code binding} carries (only ever reached for a non-repeated QUERY
     * member with a non-null {@code defaultRaw}). {@code int}/{@code long}/{@code boolean}/{@code
     * String} embed as a real literal, computed here at generation time — nothing is parsed on any
     * request. {@code BigDecimal}/{@code LocalDate}/{@code Instant}/an enum have no literal form, so
     * each gets its OWN {@code private static final} field, computed exactly once in a static
     * initializer, from the SAME already-validated text (already proved it parses; this
     * method never re-validates it, only re-derives the value) — still zero parsing per request.
     */
    @NotNull
    private static KekropExpression buildDefaultExpression(
            @NotNull KekropPlainClassBuilder implBuilder,
            @NotNull KekropPlainClass implSnapshot,
            @NotNull MemberBinding binding,
            @NotNull Map<String, KekropClass<?>> byQName) {
        KekropType elementType = binding.elementType();
        String typeName = elementType.getName();
        String raw =
                Objects.requireNonNull(
                        binding.defaultRaw(),
                        "buildDefaultExpression is only ever reached for a non-repeated QUERY member with a non-null defaultRaw");
        switch (typeName) {
            case "java.lang.String":
                return new StringLiteralExpressionBuilder().withValue(raw).build();
            case "int":
                return new IntLiteralExpressionBuilder().withValue(Integer.parseInt(raw)).build();
            case "java.lang.Integer":
                return new CastExpressionBuilder()
                        .withType(elementType)
                        .withExpression(
                                new IntLiteralExpressionBuilder()
                                        .withValue(Integer.parseInt(raw))
                                        .build())
                        .build();
            case "long":
                return new LongLiteralExpressionBuilder().withValue(Long.parseLong(raw)).build();
            case "java.lang.Long":
                return new CastExpressionBuilder()
                        .withType(elementType)
                        .withExpression(
                                new LongLiteralExpressionBuilder()
                                        .withValue(Long.parseLong(raw))
                                        .build())
                        .build();
            case "boolean":
                return new BooleanLiteralExpressionBuilder()
                        .withValue(Boolean.parseBoolean(raw))
                        .build();
            case "java.lang.Boolean":
                return new CastExpressionBuilder()
                        .withType(elementType)
                        .withExpression(
                                new BooleanLiteralExpressionBuilder()
                                        .withValue(Boolean.parseBoolean(raw))
                                        .build())
                        .build();
            case "java.math.BigDecimal":
                {
                    KekropComplexType type = (KekropComplexType) elementType;
                    KekropExpression construction =
                            new NewExpressionBuilder()
                                    .withType(type)
                                    .withArgument(
                                            new StringLiteralExpressionBuilder()
                                                    .withValue(raw)
                                                    .build())
                                    .build();
                    return staticDefaultField(
                            implBuilder, implSnapshot, binding, type, construction);
                }
            case "java.time.LocalDate":
            case "java.time.Instant":
                {
                    KekropComplexType type = (KekropComplexType) elementType;
                    KekropExpression construction =
                            new ExternalMethodInvocationExpressionBuilder()
                                    .withTarget(null)
                                    .withOwnerType(type)
                                    .withMethodName("parse")
                                    .withReturnType(new KekropReturnTypeBuilder(type).build())
                                    .withParameterType(CHAR_SEQUENCE_TYPE)
                                    .withArgument(
                                            new StringLiteralExpressionBuilder()
                                                    .withValue(raw)
                                                    .build())
                                    .build();
                    return staticDefaultField(
                            implBuilder, implSnapshot, binding, type, construction);
                }
            default:
                {
                    if (elementType instanceof KekropComplexType complexEnum) {
                        // The default text is a code (WEB-HANDLER-GROUPS-8): resolved here, at
                        // build time, to the
                        // Java name of the constant carrying it, which Enum.valueOf then looks up.
                        String constantName =
                                EnumCodes.constantNameOfCode(
                                        (KekropEnum) byQName.get(typeName), raw);
                        if (constantName == null) {
                            throw new RouteTableException(
                                    "@Query(def = \""
                                            + raw
                                            + "\") names no code of enum "
                                            + typeName);
                        }
                        KekropExpression valueOfCall =
                                new ExternalMethodInvocationExpressionBuilder()
                                        .withTarget(null)
                                        .withOwnerType(ENUM_TYPE)
                                        .withMethodName("valueOf")
                                        .withReturnType(ENUM_RETURN_TYPE)
                                        .withParameterType(CLASS_TYPE)
                                        .withParameterType(STRING_TYPE)
                                        .withArgument(
                                                new ClassLiteralExpressionBuilder()
                                                        .withType(complexEnum)
                                                        .build())
                                        .withArgument(
                                                new StringLiteralExpressionBuilder()
                                                        .withValue(constantName)
                                                        .build())
                                        .build();
                        KekropExpression casted =
                                new CastExpressionBuilder()
                                        .withType(complexEnum)
                                        .withExpression(valueOfCall)
                                        .build();
                        return staticDefaultField(
                                implBuilder, implSnapshot, binding, complexEnum, casted);
                    }
                    throw new RouteTableException(
                            "no default-value construction for type '" + typeName + "'");
                }
        }
    }

    @NotNull
    private static KekropExpression staticDefaultField(
            @NotNull KekropPlainClassBuilder implBuilder,
            @NotNull KekropPlainClass implSnapshot,
            @NotNull MemberBinding binding,
            @NotNull KekropComplexType fieldType,
            @NotNull KekropExpression valueExpression) {
        KekropClassField field =
                new KekropClassFieldBuilder()
                        .withName("kekropDefault$" + binding.method().getName())
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withModifier(KekropModifier.STATIC)
                        .withModifier(KekropModifier.FINAL)
                        .withType(fieldType)
                        .build();
        implBuilder.withField(field);
        // A static field access must be qualified by an explicit class reference in this model
        // (Step
        // 8.4, BYTECODE-ACCESS-1) — unlike an external STATIC METHOD call (target null IS "static"
        // there), a bare null target on a field accessor is refused fail-fast at write time.
        KekropExpression staticOwner =
                new FieldAccessorExpressionBuilder()
                        .withTarget(
                                new StaticClassReferenceBuilder()
                                        .withType(
                                                new KekropComplexTypeBuilder()
                                                        .withQName(implSnapshot.getQName())
                                                        .build())
                                        .build())
                        .withField(field)
                        .build();
        implBuilder.withStaticInitializer(
                new KekropStaticInitializerBuilder()
                        .withOwnClass(implSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new VariableAssignmentStatementBuilder()
                                        .withTarget(staticOwner)
                                        .withValue(valueExpression)
                                        .build())
                        .build());
        return new FieldAccessorExpressionBuilder()
                .withTarget(
                        new StaticClassReferenceBuilder()
                                .withType(
                                        new KekropComplexTypeBuilder()
                                                .withQName(implSnapshot.getQName())
                                                .build())
                                .build())
                .withField(field)
                .build();
    }

    // === small generic helpers (deliberately NOT reused from RouteTableBuilder — annotation-map
    // lookups are generic utilities, not the single-source-of-truth business logic Owned/deriveKey
    // are)

    @NotNull
    private static KekropExpression fieldOfThis(@NotNull KekropClassField field) {
        return new FieldAccessorExpressionBuilder()
                .withTarget(new ThisExpressionBuilder().build())
                .withField(field)
                .build();
    }

    @NotNull
    private static KekropExpression localRef(@NotNull KekropLocalVariable variable) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(variable).build();
    }

    private static boolean isEnumType(
            @NotNull KekropType type, @NotNull Map<String, KekropClass<?>> byQName) {
        return byQName.get(type.getName()) instanceof KekropEnum;
    }

    /**
     * Build ERROR: {@code @Query(def = ...)} on an enum-typed member whose text is no code of that enum
     * (WEB-HANDLER-GROUPS-9) — the one type {@link RouteTableBuilder}'s own {@code validateParsableDefault}
     * could never cover. Matched by exact (case-sensitive) code, mirroring {@code ValueParsers#parseEnumByCode}'s
     * own runtime rule, so a default that build-validates here is guaranteed to also succeed at request
     * time. The Java name of a constant whose code differs is refused.
     *
     * <p>Despite its name, the method checks the constant's wire code (the {@code @Code} value when
     * present, else the Java name), not only the Java name; the name is kept as it is.
     *
     * @param member   the group member carrying the default, named in the message, never {@code null}
     * @param enumType the member's enum element type, never {@code null}
     * @param raw      the default text of {@code @Query(def)}, never {@code null}
     * @param byQName  every class of the build by qualified name, never {@code null}
     * @throws RouteTableException if {@code raw} is no code of the enum (the message lists the legal codes),
     *                             if {@code enumType} does not resolve to an enum, or if the enum itself has a
     *                             blank or duplicate code
     */
    private static void requireLegalEnumConstant(
            @NotNull KekropPlainMethod member,
            @NotNull KekropComplexType enumType,
            @NotNull String raw,
            @NotNull Map<String, KekropClass<?>> byQName) {
        KekropClass<?> resolved = byQName.get(enumType.getName());
        if (!(resolved instanceof KekropEnum kekropEnum)) {
            // Unreachable via the only call site (guarded by isEnumType immediately above it) —
            // kept as
            // a defensive fail-fast rather than an unchecked cast, should that guard ever be
            // bypassed.
            throw new RouteTableException(enumType.getName() + " could not be resolved as an enum");
        }
        List<String> legalCodes = EnumCodes.codesOf(kekropEnum);
        if (legalCodes.contains(raw)) {
            return;
        }
        throw new RouteTableException(
                "@Query(def = \""
                        + raw
                        + "\") on "
                        + member.getName()
                        + "(): '"
                        + raw
                        + "' is no code of enum "
                        + enumType.getName()
                        + " — legal codes: "
                        + legalCodes);
    }

    private static boolean hasNullableAnnotation(@NotNull ReadOnlyKekropAnnotationMap map) {
        for (KekropComplexType type : map.keySet()) {
            if (type.getName().equals(NULLABLE_QNAME)) {
                return true;
            }
        }
        return false;
    }

    @NotNull
    private static String readDefaultParam(@NotNull KekropAnnotation annotation) {
        KekropAnnotationParameter param = annotation.getValues().get("def");
        if (param == null) {
            return NO_DEFAULT;
        }
        Object value = param.getValue();
        return value instanceof String s ? s : NO_DEFAULT;
    }
}
