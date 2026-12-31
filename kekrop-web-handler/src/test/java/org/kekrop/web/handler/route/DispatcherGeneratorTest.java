package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.StringWriter;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.StringEntry;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewObjectInstruction;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.WriteOptions;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.ClasspathExternalCallResolver;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.EngineLog;
import org.kekrop.engine.Handler;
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
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.class_.record.KekropRecordBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponentBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;

/**
 * The end-to-end oracle for {@link DispatcherGenerator}: every behaviour the
 * generator promises is proven by actually generating the registrar/dispatcher pair to real bytecode,
 * verifying it with {@code BytecodeAssertions} ({@code qa/project_patterns.md}), loading it via a
 * fresh classloader, and invoking it through the SAME {@code org.kekrop.web.core.server} runtime
 * classes a live server actually uses — never merely inspecting the model, the same style {@link
 * GroupImplementationGeneratorTest} already established for this module. Since {@code
 * KekropWebRequest}/{@code KekropWebResponse} are package-private-constructed by design (only {@code
 * RequestDispatchHandler} builds them in production), this test constructs them through reflection —
 * the honest cost of testing a generated dispatcher against the real runtime contract rather than a
 * hand-rolled substitute.
 */
class DispatcherGeneratorTest {

    private static final String STRING_TYPE_QNAME = "java.lang.String";

    // Pins WEB-HANDLER-DISPATCHER-2.
    @Test
    @DisplayName(
            "a @PathGroup-bound GET route calls the static controller method directly and writes "
                    + "the returned DTO as a 200 JSON body")
    void pathGroupBindingAndJsonBody(@TempDir Path dir) throws Exception {
        KekropInterface idPath =
                groupInterface(
                        "com.example.IdPath",
                        "org.kekrop.web.PathGroup",
                        plainMethod("id", longType()));
        KekropPlainClass item = itemDto();
        KekropMethodParameter idParam =
                new KekropMethodParameterBuilder("id", complexType(idPath.getQName())).build();
        KekropExpression idCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(idParam))
                        .withOwnerType(complexType(idPath.getQName()))
                        .withMethodName("id")
                        .withReturnType(returnTypeOf(longType()))
                        .build();
        KekropExpression newItem =
                new NewExpressionBuilder()
                        .withType(complexType(item.getQName()))
                        .withArgument(idCall)
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/{id}"))
                        .withParameter(idParam)
                        .withStatement(new ReturnStatementBuilder().withExpression(newItem).build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.ItemController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(idPath);
        h.writeAndVerify(item);
        h.writeAndVerify(controller);
        h.generateGroupImplViaHandler(idPath);
        h.generate(controller, HttpVerb.GET, idPath);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request =
                h.newRequest("GET", "/42", Map.of("id", "42"), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.ItemController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(200);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("{\"id\":42}");
    }

    // Pins WEB-HANDLER-DISPATCHER-6.
    @Test
    @DisplayName(
            "Response<T> is unwrapped: a header repeated under one name and two distinct cookies "
                    + "both survive the copy — the one property that justifies not using a plain header map")
    void responseWrapperUnwrapsHeadersCookiesAndBody(@TempDir Path dir) throws Exception {
        KekropInterface idPath =
                groupInterface(
                        "com.example.IdPath2",
                        "org.kekrop.web.PathGroup",
                        plainMethod("id", longType()));
        KekropPlainClass item = itemDto2();
        KekropMethodParameter idParam =
                new KekropMethodParameterBuilder("id", complexType(idPath.getQName())).build();
        KekropExpression idCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(idParam))
                        .withOwnerType(complexType(idPath.getQName()))
                        .withMethodName("id")
                        .withReturnType(returnTypeOf(longType()))
                        .build();
        KekropExpression newItem =
                new NewExpressionBuilder()
                        .withType(complexType(item.getQName()))
                        .withArgument(idCall)
                        .build();

        KekropComplexType responseType = complexType("org.kekrop.web.Response");
        KekropExpression ofCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(responseType)
                        .withMethodName("of")
                        .withReturnType(returnTypeOf(responseType))
                        .withParameterType(complexType("java.lang.Object"))
                        .withArgument(newItem)
                        .build();
        // Two .header(...) calls under the SAME name — the repeated-header case the design's own
        // "never
        // a plain map" reasoning names explicitly (Response#header's own javadoc: "adds to that
        // header's
        // own value list ... rather than replacing the first").
        KekropExpression header1Call = headerCall(ofCall, responseType, "X-Total", "7");
        KekropExpression header2Call = headerCall(header1Call, responseType, "X-Total", "8");
        KekropComplexType cookieType = complexType("org.kekrop.web.ResponseCookie");
        KekropComplexType cookieBuilderType = complexType("org.kekrop.web.ResponseCookie$Builder");
        KekropExpression cookie1Call =
                cookieCall(
                        header2Call, responseType, cookieType, cookieBuilderType, "session", "abc");
        KekropExpression cookie2Call =
                cookieCall(
                        cookie1Call, responseType, cookieType, cookieBuilderType, "theme", "dark");

        KekropType responseOfItem =
                parameterizedType("org.kekrop.web.Response", complexType(item.getQName()));
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(responseOfItem)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/{id}"))
                        .withParameter(idParam)
                        .withStatement(
                                new ReturnStatementBuilder().withExpression(cookie2Call).build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.WrappedItemController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(idPath);
        h.writeAndVerify(item);
        h.writeAndVerify(controller);
        h.generateGroupImplViaHandler(idPath);
        h.generate(controller, HttpVerb.GET, idPath);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/9", Map.of("id", "9"), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.WrappedItemController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(200);
        assertThat(captured.headers.get("X-Total")).containsExactly("7", "8");
        assertThat(captured.cookies).hasSize(2);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("{\"id\":9}");
    }

    // Pins WEB-HANDLER-GROUPWIRING-6.
    @Test
    @DisplayName(
            "a group interface shared by two verbs of one controller, and by a second controller, "
                    + "is generated exactly once — never a createClass collision")
    void sharedGroupInterfaceProducesExactlyOneImplementation(@TempDir Path dir) throws Exception {
        KekropInterface idPath =
                groupInterface(
                        "com.example.SharedIdPath",
                        "org.kekrop.web.PathGroup",
                        plainMethod("id", longType()));
        KekropPlainClass item = itemDto();

        KekropMethodParameter idParamA1 =
                new KekropMethodParameterBuilder("id", complexType(idPath.getQName())).build();
        KekropPlainMethod getA =
                new KekropPlainMethodBuilder("getA")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/shared/{id}"))
                        .withParameter(idParamA1)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(newItemFromId(item, idPath, idParamA1))
                                        .build())
                        .build();

        KekropMethodParameter idParamA2 =
                new KekropMethodParameterBuilder("id", complexType(idPath.getQName())).build();
        KekropPlainMethod postA =
                new KekropPlainMethodBuilder("postA")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/shared/{id}"))
                        .withParameter(idParamA2)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(newItemFromId(item, idPath, idParamA2))
                                        .build())
                        .build();
        KekropPlainClass controllerA =
                new KekropPlainClassBuilder("com.example.SharedControllerA")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getA)
                        .withMethod(postA)
                        .build();

        KekropMethodParameter idParamB =
                new KekropMethodParameterBuilder("id", complexType(idPath.getQName())).build();
        KekropPlainMethod getB =
                new KekropPlainMethodBuilder("getB")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/other/{id}"))
                        .withParameter(idParamB)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(newItemFromId(item, idPath, idParamB))
                                        .build())
                        .build();
        KekropPlainClass controllerB =
                new KekropPlainClassBuilder("com.example.SharedControllerB")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getB)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(idPath);
        h.writeAndVerify(item);
        h.writeAndVerify(controllerA);
        h.writeAndVerify(controllerB);
        // Exactly ONE call — mirrors the engine invoking the owning Handler once per group
        // interface,
        // however many controllers/verbs go on to reference it (the oracle).
        h.generateGroupImplViaHandler(idPath);
        h.generate(controllerA, HttpVerb.GET, idPath);
        h.generate(controllerA, HttpVerb.POST, idPath);
        h.generate(controllerB, HttpVerb.GET, idPath);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object requestA1 =
                h.newRequest("GET", "/shared/1", Map.of("id", "1"), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse capturedA1 =
                h.invokeRegistrar("com.example.SharedControllerA$GetKekropRegistrar", requestA1);
        assertThat(capturedA1.status).isEqualTo(200);
        assertThat(new String(capturedA1.body, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("{\"id\":1}");

        Object requestA2 =
                h.newRequest("POST", "/shared/2", Map.of("id", "2"), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse capturedA2 =
                h.invokeRegistrar("com.example.SharedControllerA$PostKekropRegistrar", requestA2);
        assertThat(capturedA2.status).isEqualTo(200);
        assertThat(new String(capturedA2.body, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("{\"id\":2}");

        Object requestB =
                h.newRequest("GET", "/other/3", Map.of("id", "3"), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse capturedB =
                h.invokeRegistrar("com.example.SharedControllerB$GetKekropRegistrar", requestB);
        assertThat(capturedB.status).isEqualTo(200);
        assertThat(new String(capturedB.body, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("{\"id\":3}");

        // A second dispatch of the owning Handler against the SAME interface — the shape a design
        // that
        // (wrongly) created the implementation per verb/controller, instead of per interface, would
        // hit —
        // collides, proving why the design invokes the handler exactly once per interface.
        assertThatThrownBy(() -> h.generateGroupImplViaHandler(idPath))
                .isInstanceOf(EngineException.class);
    }

    @NotNull
    private static KekropExpression newItemFromId(
            @NotNull KekropPlainClass item,
            @NotNull KekropInterface groupInterface,
            @NotNull KekropMethodParameter idParam) {
        KekropExpression idCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(idParam))
                        .withOwnerType(complexType(groupInterface.getQName()))
                        .withMethodName("id")
                        .withReturnType(returnTypeOf(longType()))
                        .build();
        return new NewExpressionBuilder()
                .withType(complexType(item.getQName()))
                .withArgument(idCall)
                .build();
    }

    @NotNull
    private static KekropExpression headerCall(
            @NotNull KekropExpression target,
            @NotNull KekropComplexType responseType,
            @NotNull String name,
            @NotNull String value) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(target)
                .withOwnerType(responseType)
                .withMethodName("header")
                .withReturnType(returnTypeOf(responseType))
                .withParameterType(complexType(STRING_TYPE_QNAME))
                .withParameterType(complexType(STRING_TYPE_QNAME))
                .withArgument(
                        new org.kekrop.model.ast.expression.literal.string_
                                        .StringLiteralExpressionBuilder()
                                .withValue(name)
                                .build())
                .withArgument(
                        new org.kekrop.model.ast.expression.literal.string_
                                        .StringLiteralExpressionBuilder()
                                .withValue(value)
                                .build())
                .build();
    }

    @NotNull
    private static KekropExpression cookieCall(
            @NotNull KekropExpression target,
            @NotNull KekropComplexType responseType,
            @NotNull KekropComplexType cookieType,
            @NotNull KekropComplexType cookieBuilderType,
            @NotNull String name,
            @NotNull String value) {
        KekropExpression cookieBuilderCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(cookieType)
                        .withMethodName("builder")
                        .withReturnType(returnTypeOf(cookieBuilderType))
                        .withParameterType(complexType(STRING_TYPE_QNAME))
                        .withParameterType(complexType(STRING_TYPE_QNAME))
                        .withArgument(
                                new org.kekrop.model.ast.expression.literal.string_
                                                .StringLiteralExpressionBuilder()
                                        .withValue(name)
                                        .build())
                        .withArgument(
                                new org.kekrop.model.ast.expression.literal.string_
                                                .StringLiteralExpressionBuilder()
                                        .withValue(value)
                                        .build())
                        .build();
        KekropExpression cookieBuildCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(cookieBuilderCall)
                        .withOwnerType(cookieBuilderType)
                        .withMethodName("build")
                        .withReturnType(returnTypeOf(cookieType))
                        .build();
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(target)
                .withOwnerType(responseType)
                .withMethodName("cookie")
                .withReturnType(returnTypeOf(responseType))
                .withParameterType(cookieType)
                .withArgument(cookieBuildCall)
                .build();
    }

    // Pins WEB-HANDLER-DISPATCHER-8.
    @Test
    @DisplayName(
            "a controller method whose return type is genuinely marked @Nullable, and "
                    + "which actually returns null, resolves to 404 — never an unconditional writeJson(null); "
                    + "resolveReturnInfo's own nullableAnnotated used to always read false (same bug, same fix "
                    + "as GroupImplementationGenerator#describeMember/RouteTableBuilder#bindMember)")
    void nullableControllerReturnActuallyNullResolvesTo404(@TempDir Path dir) throws Exception {
        KekropPlainClass item = itemDto();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/maybe"))
                        .withAnnotation(annotation("org.jetbrains.annotations.Nullable"))
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(new NullExpressionBuilder().build())
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.MaybeItemController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/maybe", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.MaybeItemController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(404);
        assertThat(captured.body)
                .as("a null @Nullable result answers an empty body, no problem object")
                .isEmpty();
    }

    // Pins WEB-HANDLER-DISPATCHER-9.
    @Test
    @DisplayName(
            "a declared exception recognized via its own @StatusCode is mapped to that status, "
                    + "never the generic 500 RequestDispatchHandler applies to an unrecognized escape")
    void recognizedExceptionMapsToItsOwnStatusCode(@TempDir Path dir) throws Exception {
        KekropPlainClass item = itemDto();
        KekropComplexType notFoundType = complexType("org.kekrop.web.KekropNotFoundException");
        KekropExpression throwable =
                new NewExpressionBuilder()
                        .withType(notFoundType)
                        .withArgument(
                                new org.kekrop.model.ast.expression.literal.string_
                                                .StringLiteralExpressionBuilder()
                                        .withValue("no such item")
                                        .build())
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/missing"))
                        .withThrowable(notFoundType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(throwable)
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.NotFoundController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.KekropNotFoundException.class);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/missing", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.NotFoundController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(404);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"status\":404")
                .contains("\"code\":\"NOT_FOUND\"")
                .contains("no such item");
    }

    // Pins WEB-HANDLER-ERRORCODES-1.
    @Test
    @DisplayName(
            "the closest @ErrorCode in the superclass chain wins — a subclass's own "
                    + "declaration overrides its superclass's, mirroring @StatusCode's identical resolution rule")
    void closestErrorCodeInChainWins(@TempDir Path dir) throws Exception {
        KekropComplexType forbiddenType = complexType("org.kekrop.web.KekropForbiddenException");
        KekropMethodParameter messageParam =
                new KekropMethodParameterBuilder("message", complexType(STRING_TYPE_QNAME)).build();
        KekropPlainClassBuilder subBuilder =
                new KekropPlainClassBuilder("com.example.RateLimitedException")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(forbiddenType)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.ErrorCode"))
                                        .withParameter(
                                                "value",
                                                complexType(STRING_TYPE_QNAME),
                                                "RATE_LIMITED")
                                        .build());
        KekropPlainClass subSnapshot = subBuilder.build();
        subBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(subSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(messageParam)
                        .withStatement(
                                new SuperConstructorInvocationBuilder()
                                        .withArgument(paramRef(messageParam))
                                        .build())
                        .build());
        KekropPlainClass subForbidden = subBuilder.build();
        KekropComplexType subForbiddenType = complexType(subForbidden.getQName());

        KekropExpression throwable =
                new NewExpressionBuilder()
                        .withType(subForbiddenType)
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue("too many attempts")
                                        .build())
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/limited"))
                        .withThrowable(subForbiddenType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(throwable)
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.RateLimitedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(subForbidden);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.KekropForbiddenException.class);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/limited", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.RateLimitedController$GetKekropRegistrar", request);

        assertThat(captured.status)
                .as("status still comes from the inherited @StatusCode(403)")
                .isEqualTo(403);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"code\":\"RATE_LIMITED\"")
                .doesNotContain("\"code\":\"FORBIDDEN\"");
    }

    // Pins WEB-HANDLER-ERRORCODES-3, WEB-HANDLER-ERRORCODES-5, WEB-HANDLER-ERRORHEADERS-2.
    @Test
    @DisplayName(
            "an exception with no @ErrorCode anywhere in its chain falls back to the RFC "
                    + "9110 reason phrase for its resolved status (409 -> CONFLICT)")
    void noErrorCodeFallsBackToStatusDerivedReasonPhrase(@TempDir Path dir) throws Exception {
        KekropPlainClass conflictException =
                customStatusException("com.example.SlugTakenException", 409, null);
        KekropComplexType exceptionType = complexType(conflictException.getQName());
        KekropExpression throwable =
                new NewExpressionBuilder()
                        .withType(exceptionType)
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue("slug already taken")
                                        .build())
                        .build();
        KekropPlainMethod createMethod =
                new KekropPlainMethodBuilder("create")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/slugs"))
                        .withThrowable(exceptionType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(throwable)
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.SlugController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(createMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(conflictException);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.POST);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("POST", "/slugs", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.SlugController$PostKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(409);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"code\":\"CONFLICT\"")
                .contains("slug already taken")
                .doesNotContain("\"errors\"");
        assertThat(captured.headers)
                .as("an exception that is not a KekropWebException copies no header")
                .containsOnlyKeys("Content-Type");
    }

    // Pins WEB-HANDLER-ANCESTRY-1, WEB-HANDLER-INTERCEPTORS-11.
    @Test
    @DisplayName(
            "ordering 2+ declared throwables whose REAL ancestor chain reaches "
                    + "java.lang.Throwable (never a hand-built stand-in that stops short of it) produces the "
                    + "correct most-specific-first order, instead of throwing an NPE once the walk reaches "
                    + "Throwable's own implicit-Object superclass")
    void orderingThrowablesWalksRealAncestryToThrowableWithoutCrashing() throws Exception {
        KekropPlainClass specific =
                new KekropPlainClassBuilder("com.example.SpecificNotFoundException")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType("org.kekrop.web.KekropNotFoundException"))
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .build();

        Map<String, KekropClass<?>> universe = new HashMap<>();
        universe.put(specific.getQName(), specific);
        for (Class<?> real :
                List.of(
                        org.kekrop.web.KekropNotFoundException.class,
                        org.kekrop.web.KekropWebException.class,
                        RuntimeException.class,
                        Exception.class,
                        Throwable.class)) {
            KekropClass<?> model = realClass(real);
            universe.put(model.getQName(), model);
        }
        Set<String> qNames = Set.of(specific.getQName(), "org.kekrop.web.KekropNotFoundException");

        List<String> ordered =
                DispatcherGenerator.orderThrowablesMostSpecificFirst(qNames, universe::get);

        assertThat(ordered)
                .as("the subclass must be caught before its own real ancestor")
                .containsExactly(specific.getQName(), "org.kekrop.web.KekropNotFoundException");
    }

    // Pins WEB-HANDLER-DISPATCHER-13.
    @Test
    @DisplayName(
            "a @StatusCode(422) exception answers the title \"Unprocessable Entity\", "
                    + "not the former \"Error\" fallback")
    void unlistedStandardStatus422CarriesItsReasonPhrase(@TempDir Path dir) throws Exception {
        assertThat(mappedStatusBody(dir, 422, "Unprocessable422"))
                .contains("\"status\":422")
                .contains("\"title\":\"Unprocessable Entity\"");
    }

    // Pins WEB-HANDLER-DISPATCHER-13.
    @Test
    @DisplayName("a @StatusCode(429) exception answers the title \"Too Many Requests\"")
    void unlistedStandardStatus429CarriesItsReasonPhrase(@TempDir Path dir) throws Exception {
        assertThat(mappedStatusBody(dir, 429, "Throttled429"))
                .contains("\"status\":429")
                .contains("\"title\":\"Too Many Requests\"");
    }

    // Pins WEB-HANDLER-DISPATCHER-13.
    @Test
    @DisplayName("a @StatusCode with a non-standard status (499) answers the title \"Error\"")
    void nonStandardStatusCarriesTheErrorTitle(@TempDir Path dir) throws Exception {
        assertThat(mappedStatusBody(dir, 499, "ClientClosed499"))
                .contains("\"status\":499")
                .contains("\"title\":\"Error\"");
    }

    // Pins WEB-HANDLER-DISPATCHER-13.
    @Test
    @DisplayName("the titles sent before the lookup (409, 413) are unchanged")
    void previouslyTabulatedTitlesAreUnchanged(@TempDir Path dir) throws Exception {
        assertThat(mappedStatusBody(dir.resolve("a"), 409, "Taken409"))
                .contains("\"title\":\"Conflict\"");
        assertThat(mappedStatusBody(dir.resolve("b"), 413, "TooLarge413"))
                .contains("\"title\":\"Payload Too Large\"");
    }

    /** Generates a controller whose only route throws a {@code @StatusCode(status)} exception, runs the
     * generated registrar and returns the problem body it wrote. {@code name} keeps the generated class
     * names unique. */
    @NotNull
    private static String mappedStatusBody(@NotNull Path dir, int status, @NotNull String name)
            throws Exception {
        java.nio.file.Files.createDirectories(dir);
        KekropPlainClass exception =
                customStatusException("com.example." + name + "Exception", status, null);
        KekropComplexType exceptionType = complexType(exception.getQName());
        KekropExpression throwable =
                new NewExpressionBuilder()
                        .withType(exceptionType)
                        .withArgument(
                                new StringLiteralExpressionBuilder().withValue("mapped").build())
                        .build();
        KekropPlainMethod method =
                new KekropPlainMethodBuilder("create")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/mapped"))
                        .withThrowable(exceptionType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(throwable)
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example." + name + "Controller")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(method)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(exception);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.POST);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("POST", "/mapped", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar(
                        "com.example." + name + "Controller$PostKekropRegistrar", request);
        assertThat(captured.status).isEqualTo(status);
        return new String(captured.body, java.nio.charset.StandardCharsets.UTF_8);
    }

    // Pins WEB-HANDLER-ERRORCODES-3, WEB-HANDLER-ERRORCODES-4.
    @Test
    @DisplayName(
            "an explicit @StatusCode(5xx) with no @ErrorCode "
                    + "falls back to INTERNAL_ERROR, and the response never carries the caught exception's own "
                    + "message — the identical safety rule an unmapped 500 already applies")
    void explicit5xxWithNoErrorCodeFallsBackToInternalErrorAndNeverLeaksMessage(@TempDir Path dir)
            throws Exception {
        KekropPlainClass outageException =
                customStatusException("com.example.OutageException", 503, null);
        KekropComplexType exceptionType = complexType(outageException.getQName());
        KekropExpression throwable =
                new NewExpressionBuilder()
                        .withType(exceptionType)
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue("db pool exhausted")
                                        .build())
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/outage"))
                        .withThrowable(exceptionType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(throwable)
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.OutageController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(outageException);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/outage", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.OutageController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(503);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"code\":\"INTERNAL_ERROR\"")
                .contains("An unexpected error occurred.")
                .doesNotContain("db pool exhausted")
                .doesNotContain("\"errors\"");
    }

    // Pins WEB-HANDLER-ERRORCODES-3, WEB-HANDLER-ERRORCODES-4.
    @Test
    @DisplayName(
            "an explicit @ErrorCode on a user exception mapped "
                    + "to a 5xx is honoured, never overridden by the status-derived INTERNAL_ERROR fallback")
    void explicit5xxWithErrorCodeIsHonoured(@TempDir Path dir) throws Exception {
        KekropPlainClass maintenanceException =
                customStatusException("com.example.MaintenanceException", 503, "MAINTENANCE");
        KekropComplexType exceptionType = complexType(maintenanceException.getQName());
        KekropExpression throwable =
                new NewExpressionBuilder()
                        .withType(exceptionType)
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue("scheduled downtime")
                                        .build())
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/maintenance"))
                        .withThrowable(exceptionType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(throwable)
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.MaintenanceController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(maintenanceException);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request =
                h.newRequest("GET", "/maintenance", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.MaintenanceController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(503);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"code\":\"MAINTENANCE\"")
                .contains("An unexpected error occurred.")
                .doesNotContain("scheduled downtime");
    }

    // Pins WEB-HANDLER-ERRORCODES-5.
    @Test
    @DisplayName(
            "a non-5xx KekropWebException's own errors() flows "
                    + "through into the response body's \"errors\" array, unchanged")
    void nonServerErrorViolationsFlowIntoResponseErrors(@TempDir Path dir) throws Exception {
        KekropPlainClass rejectedException =
                violationCarryingException(
                        "com.example.PasswordRejectedException",
                        422,
                        "PASSWORD_REJECTED",
                        "TOO_SHORT");
        KekropComplexType exceptionType = complexType(rejectedException.getQName());
        KekropExpression throwable =
                new NewExpressionBuilder()
                        .withType(exceptionType)
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue("password does not meet the rules")
                                        .build())
                        .build();
        KekropPlainMethod postMethod =
                new KekropPlainMethodBuilder("register")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/register"))
                        .withThrowable(exceptionType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(throwable)
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.RegisterController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(postMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(rejectedException);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.POST);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("POST", "/register", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.RegisterController$PostKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(422);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"code\":\"PASSWORD_REJECTED\"")
                .contains("\"errors\":[{\"code\":\"TOO_SHORT\"}]");
    }

    // Pins WEB-HANDLER-ERRORCODES-4.
    @Test
    @DisplayName(
            "a 5xx KekropWebException's own non-empty errors() is "
                    + "suppressed entirely — no \"errors\" member at all, mirroring the message-leak suppression")
    void serverErrorViolationsAreSuppressed(@TempDir Path dir) throws Exception {
        KekropPlainClass outageException =
                violationCarryingException(
                        "com.example.OutageWithViolationsException", 503, null, "TOO_SHORT");
        KekropComplexType exceptionType = complexType(outageException.getQName());
        KekropExpression throwable =
                new NewExpressionBuilder()
                        .withType(exceptionType)
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue("db pool exhausted, rule TOO_SHORT violated")
                                        .build())
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/outage2"))
                        .withThrowable(exceptionType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(throwable)
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.Outage2Controller")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(outageException);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/outage2", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.Outage2Controller$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(503);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"code\":\"INTERNAL_ERROR\"")
                .contains("An unexpected error occurred.")
                .doesNotContain("\"errors\"")
                .doesNotContain("TOO_SHORT")
                .doesNotContain("db pool exhausted");
    }

    // Pins WEB-HANDLER-VALIDATION-2.
    @Test
    @DisplayName(
            "a bound path parameter that "
                    + "fails to PARSE answers the standard 404 not-found problem — no violation detail, and the "
                    + "route method is never reached")
    void unparseablePathParameterAnswersTheStandardNotFound(@TempDir Path dir) throws Exception {
        KekropInterface idPath =
                groupInterface(
                        "com.example.IdPath3",
                        "org.kekrop.web.PathGroup",
                        plainMethod("id", longType()));
        KekropPlainClass item = itemDto();
        KekropMethodParameter idParam =
                new KekropMethodParameterBuilder("id", complexType(idPath.getQName())).build();
        KekropExpression idCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(idParam))
                        .withOwnerType(complexType(idPath.getQName()))
                        .withMethodName("id")
                        .withReturnType(returnTypeOf(longType()))
                        .build();
        KekropExpression newItem =
                new NewExpressionBuilder()
                        .withType(complexType(item.getQName()))
                        .withArgument(idCall)
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/{id}"))
                        .withParameter(idParam)
                        .withStatement(new ReturnStatementBuilder().withExpression(newItem).build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.ParseFailController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(idPath);
        h.writeAndVerify(item);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.core.parse.KekropValueParseException.class);
        h.generateGroupImplViaHandler(idPath);
        h.generate(controller, HttpVerb.GET, idPath);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request =
                h.newRequest("GET", "/abc", Map.of("id", "abc"), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.ParseFailController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(404);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"code\":\"NOT_FOUND\"")
                .contains("No route matches '/abc'.")
                .doesNotContain("\"errors\"")
                .doesNotContain("MALFORMED_REQUEST");
    }

    // Pins WEB-HANDLER-HEADERS-1.
    @Test
    @DisplayName(
            "declaredHeaderNames() reports exactly the @HeaderGroup member names this controller's "
                    + "routes bind, Kebab-Case-derived — never invented, never omitted")
    void declaredHeaderNamesReportsBoundHeaderGroupMembers(@TempDir Path dir) throws Exception {
        KekropInterface headers =
                groupInterface(
                        "com.example.AuthHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerMethod("xRequestId"),
                        headerMethod("apiVersion"));
        KekropMethodParameter headersParam =
                new KekropMethodParameterBuilder("headers", complexType(headers.getQName()))
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/headers"))
                        .withParameter(headersParam)
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.HeaderController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(headers);
        h.writeAndVerify(controller);
        h.generateGroupImplViaHandler(headers);
        h.generate(controller, HttpVerb.GET, headers);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Set<String> reported =
                h.declaredHeaderNames("com.example.HeaderController$GetKekropRegistrar");

        assertThat(reported).containsExactlyInAnyOrder("X-Request-Id", "Api-Version");
    }

    // Pins WEB-HANDLER-HEADERS-2.
    @Test
    @DisplayName("a controller declaring no @HeaderGroup member reports an empty set, never null")
    void declaredHeaderNamesIsEmptyWhenControllerDeclaresNoHeaderGroup(@TempDir Path dir)
            throws Exception {
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/plain"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.PlainController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Set<String> reported =
                h.declaredHeaderNames("com.example.PlainController$GetKekropRegistrar");

        assertThat(reported).isEmpty();
    }

    // === @MaxBodySize resolved and handed to the core route registration =======

    // Pins WEB-HANDLER-MAXBODYSIZE-5.
    @Test
    @DisplayName(
            "a route's own @MaxBodySize reaches the generated RouteTable.Builder#route(...) "
                    + "registration")
    void maxBodySizeReachesGeneratedRegistration(@TempDir Path dir) throws Exception {
        KekropAnnotation maxBodySize =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.MaxBodySize"))
                        .withParameter(
                                "value",
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.LONG).build(),
                                2_000_000L)
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/capped"))
                        .withAnnotation(maxBodySize)
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.CappedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Long maxBodySizeBytes =
                h.matchMaxBodySizeBytes(
                        "com.example.CappedController$GetKekropRegistrar", "/capped", "GET");

        assertThat(maxBodySizeBytes).isEqualTo(2_000_000L);
    }

    // Pins WEB-HANDLER-MAXBODYSIZE-5.
    @Test
    @DisplayName(
            "a route with no @MaxBodySize registers with no per-route cap — byte-identical "
                    + "to this generator's own pre-existing output (the 3-arg #route(...) overload is still called)")
    void noMaxBodySizeRegistersWithNoPerRouteCap(@TempDir Path dir) throws Exception {
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/plain"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.UncappedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Long maxBodySizeBytes =
                h.matchMaxBodySizeBytes(
                        "com.example.UncappedController$GetKekropRegistrar", "/plain", "GET");

        assertThat(maxBodySizeBytes).isNull();
    }

    // Pins WEB-HANDLER-GROUPS-13.
    @Test
    @DisplayName(
            "a @QueryGroup-bound GET route constructs its group implementation with an argument "
                    + "type-assignable to the constructor's own Map parameter — never a NoSuchMethodError from a generated local declared HashMap "
                    + "against a Map-declared constructor parameter")
    void queryGroupBindingInvokesGeneratedConstructor(@TempDir Path dir) throws Exception {
        KekropInterface search =
                groupInterface(
                        "com.example.SearchQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("term"));
        KekropMethodParameter queryParam =
                new KekropMethodParameterBuilder("query", complexType(search.getQName())).build();
        KekropExpression termCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(queryParam))
                        .withOwnerType(complexType(search.getQName()))
                        .withMethodName("term")
                        .withReturnType(returnTypeOf(complexType(STRING_TYPE_QNAME)))
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(complexType(STRING_TYPE_QNAME))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/search"))
                        .withParameter(queryParam)
                        .withStatement(
                                new ReturnStatementBuilder().withExpression(termCall).build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.SearchController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(search);
        h.writeAndVerify(controller);
        h.generateGroupImplViaHandler(search);
        h.generate(controller, HttpVerb.GET, search);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request =
                h.newRequest(
                        "GET",
                        "/search",
                        Map.of(),
                        Map.of("term", List.of("widgets")),
                        Map.of(),
                        Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.SearchController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(200);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("\"widgets\"");
    }

    // Pins WEB-HANDLER-PAGEQUERY-1, WEB-HANDLER-PAGEQUERY-3, WEB-HANDLER-PAGEQUERY-6,
    // WEB-HANDLER-PAGEQUERY-7.
    @Test
    @DisplayName(
            "a route binding PageQuery DIRECTLY validates page/size before the route method runs, "
                    + "generates PageQuery's own implementation into the CONSUMING route class's own package "
                    + "(never into org.kekrop.web, D29) and shares that ONE implementation across a second "
                    + "controller in the same package")
    void pageQueryDirectUseValidatesBeforeRouteMethodAndGeneratesIntoConsumerPackage(
            @TempDir Path dir) throws Exception {
        KekropMethodParameter pageParam1 =
                new KekropMethodParameterBuilder("page", complexType("org.kekrop.web.PageQuery"))
                        .build();
        KekropPlainMethod getMethod1 =
                new KekropPlainMethodBuilder("list")
                        .withReturnType(complexType(STRING_TYPE_QNAME))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/items"))
                        .withParameter(pageParam1)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new StringLiteralExpressionBuilder()
                                                        .withValue("ok")
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass controller1 =
                new KekropPlainClassBuilder("com.example.pagequery.ItemController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod1)
                        .build();

        // A SECOND controller, in the SAME package, also binding PageQuery directly — proves the
        // "one per package" rule (WEB-HANDLER-PAGEQUERY-1): both routes must share the
        // ONE generated implementation rather than colliding on Context#createClass.
        KekropMethodParameter pageParam2 =
                new KekropMethodParameterBuilder("page", complexType("org.kekrop.web.PageQuery"))
                        .build();
        KekropPlainMethod getMethod2 =
                new KekropPlainMethodBuilder("listOthers")
                        .withReturnType(complexType(STRING_TYPE_QNAME))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/others"))
                        .withParameter(pageParam2)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new StringLiteralExpressionBuilder()
                                                        .withValue("ok2")
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass controller2 =
                new KekropPlainClassBuilder("com.example.pagequery.OtherController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod2)
                        .build();

        Harness h = new Harness(dir);
        // PageQuery is never generated for this build (it ships in the kekrop-web jar) — read its
        // REAL
        // compiled bytes off this test's own classpath, and mark it as a simulated
        // compile-classpath
        // (library, read-only) neighbor, mirroring a real dependency-jar interface
        // (FakeContext#editNeighbor).
        h.addRealClassToUniverse(org.kekrop.web.PageQuery.class);
        h.markAsLibrary("org.kekrop.web.PageQuery");
        h.writeAndVerify(controller1);
        h.writeAndVerify(controller2);
        // Deliberately NO generateGroupImplViaHandler(...) call for PageQuery: no owning Handler is
        // ever
        // dispatched on it in a real build (it is not part of the build being processed) —
        // DispatcherGenerator
        // itself must create the implementation, which is exactly what the generator adds.
        h.generate(controller1, HttpVerb.GET);
        h.generate(controller2, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        assertThat(dir.resolve("com/example/pagequery/PageQueryKekropImpl.class")).exists();
        assertThat(dir.resolve("org/kekrop/web/PageQueryKekropImpl.class")).doesNotExist();

        Object badRequest =
                h.newRequest(
                        "GET",
                        "/items",
                        Map.of(),
                        Map.of("size", List.of("0")),
                        Map.of(),
                        Map.of());
        Harness.CapturedResponse badResponse =
                h.invokeRegistrar(
                        "com.example.pagequery.ItemController$GetKekropRegistrar", badRequest);
        assertThat(badResponse.status).isEqualTo(422);
        String badBody = new String(badResponse.body, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(badBody)
                .contains("\"code\":\"INVALID_PARAMETER\"")
                .contains("\"field\":\"size\"")
                .contains("\"in\":\"query\"")
                .doesNotContain("INVALID_QUERY");

        Object goodRequest1 = h.newRequest("GET", "/items", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse goodResponse1 =
                h.invokeRegistrar(
                        "com.example.pagequery.ItemController$GetKekropRegistrar", goodRequest1);
        assertThat(goodResponse1.status).isEqualTo(200);
        assertThat(new String(goodResponse1.body, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("\"ok\"");

        Object goodRequest2 =
                h.newRequest("GET", "/others", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse goodResponse2 =
                h.invokeRegistrar(
                        "com.example.pagequery.OtherController$GetKekropRegistrar", goodRequest2);
        assertThat(goodResponse2.status).isEqualTo(200);
        assertThat(new String(goodResponse2.body, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("\"ok2\"");
    }

    // Pins WEB-HANDLER-PAGEQUERY-1, WEB-HANDLER-PAGEQUERY-3, WEB-HANDLER-PAGEQUERY-6.
    @Test
    @DisplayName(
            "a consumer @QueryGroup that EXTENDS PageQuery also validates page/size before the "
                    + "route method runs — the decision covers composition, not only direct use, and the "
                    + "extending interface's own (in-build) implementation is unaffected by the library-interface "
                    + "rule (it is generated exactly as before, same package, by its own owning Handler)")
    void pageQueryExtensionAlsoValidatesBeforeRouteMethod(@TempDir Path dir) throws Exception {
        KekropInterface userListQuery =
                new KekropInterfaceBuilder("com.example.extend.UserListQuery")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("org.kekrop.web.QueryGroup"))
                        .withInterface(complexType("org.kekrop.web.PageQuery"))
                        .build();
        KekropMethodParameter queryParam =
                new KekropMethodParameterBuilder("query", complexType(userListQuery.getQName()))
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("list")
                        .withReturnType(complexType(STRING_TYPE_QNAME))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/users"))
                        .withParameter(queryParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new StringLiteralExpressionBuilder()
                                                        .withValue("ok")
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.extend.UserController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.addRealClassToUniverse(org.kekrop.web.PageQuery.class);
        h.markAsLibrary("org.kekrop.web.PageQuery");
        h.writeAndVerify(userListQuery);
        h.writeAndVerify(controller);
        h.generateGroupImplViaHandler(userListQuery);
        h.generate(controller, HttpVerb.GET, userListQuery);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        assertThat(dir.resolve("com/example/extend/UserListQueryKekropImpl.class")).exists();

        Object badRequest =
                h.newRequest(
                        "GET",
                        "/users",
                        Map.of(),
                        Map.of("page", List.of("-1")),
                        Map.of(),
                        Map.of());
        Harness.CapturedResponse badResponse =
                h.invokeRegistrar(
                        "com.example.extend.UserController$GetKekropRegistrar", badRequest);
        assertThat(badResponse.status).isEqualTo(422);

        Object goodRequest = h.newRequest("GET", "/users", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse goodResponse =
                h.invokeRegistrar(
                        "com.example.extend.UserController$GetKekropRegistrar", goodRequest);
        assertThat(goodResponse.status).isEqualTo(200);
        assertThat(new String(goodResponse.body, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("\"ok\"");
    }

    // Pins WEB-HANDLER-BINDING-9.
    @Test
    @DisplayName(
            "a @HeaderGroup member whose explicit @Header(value) key differs from its derived "
                    + "(Kebab-Case method name) key is looked up under the SAME explicit key the dispatcher "
                    + "wrote it under — buildGroupArgument honours the explicit @Header name instead of "
                    + "always deriving the key, so the accessor's own lookup hits and the member does not answer "
                    + "null while the header is genuinely sent")
    void headerGroupMemberWithMismatchedExplicitKeyIsBoundCorrectly(@TempDir Path dir)
            throws Exception {
        KekropInterface echoHeaders =
                groupInterface(
                        "com.example.EchoHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerMethodWithExplicitKey("echo", "X-Echo"));
        KekropMethodParameter headersParam =
                new KekropMethodParameterBuilder("headers", complexType(echoHeaders.getQName()))
                        .build();
        KekropExpression echoCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(headersParam))
                        .withOwnerType(complexType(echoHeaders.getQName()))
                        .withMethodName("echo")
                        .withReturnType(returnTypeOf(complexType(STRING_TYPE_QNAME)))
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(complexType(STRING_TYPE_QNAME))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/echo"))
                        .withParameter(headersParam)
                        .withStatement(
                                new ReturnStatementBuilder().withExpression(echoCall).build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.EchoController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(echoHeaders);
        h.writeAndVerify(controller);
        h.generateGroupImplViaHandler(echoHeaders);
        h.generate(controller, HttpVerb.GET, echoHeaders);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        // KekropWebRequest's own headers map is keyed pre-lowercased by its production caller
        // (RequestDispatchHandler) — header() itself lower-cases only the LOOKUP key, never the
        // stored
        // one, so this fixture must supply the same already-lowercased shape a real request
        // carries.
        Object request =
                h.newRequest(
                        "GET",
                        "/echo",
                        Map.of(),
                        Map.of(),
                        Map.of("x-echo", List.of("echoed-header")),
                        Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.EchoController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(200);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("\"echoed-header\"");
    }

    // === a List<T> header member reads the comma-separated items of the header
    // =====================

    private static final String LIST_QNAME = "java.util.List";

    /** A {@code @HeaderGroup} member {@code List<elementType>} bound to {@code key}. */
    @NotNull
    private static KekropPlainMethod headerListMember(
            @NotNull String name,
            @NotNull String key,
            @NotNull KekropType elementType,
            boolean nullable) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name)
                        .withReturnType(parameterizedType(LIST_QNAME, elementType))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.ABSTRACT)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Header"))
                                        .withParameter("value", complexType(STRING_TYPE_QNAME), key)
                                        .build());
        if (nullable) {
            builder.withAnnotation(annotation("org.jetbrains.annotations.Nullable"));
        }
        return builder.build();
    }

    /** A static {@code GET path} route taking {@code group} and answering {@code group.<member>()}, a
     * {@code List<elementType>} — so the response body is the list the generated group produced. */
    @NotNull
    private static KekropPlainClass listEchoController(
            @NotNull String qName,
            @NotNull String path,
            @NotNull KekropInterface group,
            @NotNull String member,
            @NotNull KekropType elementType) {
        KekropMethodParameter groupParam =
                new KekropMethodParameterBuilder("headers", complexType(group.getQName())).build();
        KekropType listType = parameterizedType(LIST_QNAME, elementType);
        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(groupParam))
                        .withOwnerType(complexType(group.getQName()))
                        .withMethodName(member)
                        .withReturnType(returnTypeOf(listType))
                        .build();
        KekropPlainMethod get =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(listType)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", path))
                        .withParameter(groupParam)
                        .withStatement(new ReturnStatementBuilder().withExpression(call).build())
                        .build();
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withMethod(get)
                .build();
    }

    /** Builds, verifies and loads {@code controller} (one {@code GET} route over {@code group}) with the
     * group's implementation generated the way a real build does (through the owning Handler). */
    @NotNull
    private static Harness generateListEchoController(
            @NotNull Path dir, @NotNull KekropPlainClass controller, @NotNull KekropInterface group)
            throws Exception {
        Harness h = new Harness(dir);
        h.writeAndVerify(group);
        h.writeAndVerify(controller);
        h.generateGroupImplViaHandler(group);
        h.generate(controller, HttpVerb.GET, group);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        return h;
    }

    // Pins WEB-HANDLER-BINDING-4, WEB-HANDLER-GROUPS-4.
    @Test
    @DisplayName(
            "a @Header(\"Accept-Language\") List<String> member builds, passes the bytecode verifier and "
                    + "answers every comma-separated item of the header in arrival order; an absent header is an empty list")
    void listHeaderMemberAnswersEveryItemInOrderAndAbsentIsEmpty(@TempDir Path dir)
            throws Exception {
        KekropInterface headers =
                groupInterface(
                        "com.example.LangHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerListMember(
                                "languages",
                                "Accept-Language",
                                complexType(STRING_TYPE_QNAME),
                                false));
        Harness h =
                generateListEchoController(
                        dir,
                        listEchoController(
                                "com.example.LangController",
                                "/lang",
                                headers,
                                "languages",
                                complexType(STRING_TYPE_QNAME)),
                        headers);
        String registrar = "com.example.LangController$GetKekropRegistrar";

        // KekropWebRequest#headers(name) itemises "de, ru;q=0.9, en;q=0.8" at the commas; the
        // harness
        // supplies the already-itemised values, the shape a real request carries.
        Harness.CapturedResponse present =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "GET",
                                "/lang",
                                Map.of(),
                                Map.of(),
                                Map.of("accept-language", List.of("de", "ru;q=0.9", "en;q=0.8")),
                                Map.of()));
        Harness.CapturedResponse absent =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest("GET", "/lang", Map.of(), Map.of(), Map.of(), Map.of()));

        assertThat(present.status).isEqualTo(200);
        assertThat(new String(present.body, StandardCharsets.UTF_8))
                .isEqualTo("[\"de\",\"ru;q=0.9\",\"en;q=0.8\"]");
        assertThat(absent.status)
                .as("an absent List header is an empty list, never a 400")
                .isEqualTo(200);
        assertThat(new String(absent.body, StandardCharsets.UTF_8)).isEqualTo("[]");
    }

    // Pins WEB-HANDLER-GROUPS-7.
    @Test
    @DisplayName(
            "an absent header of a mandatory List<String> member and of a stray-@Nullable one both resolve to "
                    + "an empty list: the route is reached, no REQUIRED violation")
    void absentListHeaderIsEmptyWhateverTheMemberNullability(@TempDir Path dir) throws Exception {
        KekropInterface headers =
                groupInterface(
                        "com.example.TagHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerListMember("tags", "X-Tags", complexType(STRING_TYPE_QNAME), false),
                        headerListMember("hints", "X-Hints", complexType(STRING_TYPE_QNAME), true));
        Harness h =
                generateListEchoController(
                        dir,
                        listEchoController(
                                "com.example.HintController",
                                "/hints",
                                headers,
                                "hints",
                                complexType(STRING_TYPE_QNAME)),
                        headers);

        Harness.CapturedResponse response =
                h.invokeRegistrar(
                        "com.example.HintController$GetKekropRegistrar",
                        h.newRequest("GET", "/hints", Map.of(), Map.of(), Map.of(), Map.of()));

        assertThat(response.status).isEqualTo(200);
        assertThat(new String(response.body, StandardCharsets.UTF_8)).isEqualTo("[]");
    }

    // Pins WEB-HANDLER-BINDING-4, WEB-HANDLER-VALIDATION-1.
    @Test
    @DisplayName(
            "a List<Integer> header member parses every item; a non-numeric item answers 422 "
                    + "INVALID_PARAMETER with ONE INVALID_VALUE violation for the member (however many items fail), "
                    + "together with the other violations of the request")
    void listHeaderMemberWithANonNumericItemAnswers422OnceForTheMember(@TempDir Path dir)
            throws Exception {
        KekropInterface headers =
                groupInterface(
                        "com.example.IdHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerListMember("ids", "X-Ids", complexType("java.lang.Integer"), false),
                        member(
                                "xTraceId",
                                complexType(STRING_TYPE_QNAME),
                                "org.kekrop.web.Header",
                                false));
        Harness h =
                generateListEchoController(
                        dir,
                        listEchoController(
                                "com.example.IdController",
                                "/ids",
                                headers,
                                "ids",
                                complexType("java.lang.Integer")),
                        headers);
        String registrar = "com.example.IdController$GetKekropRegistrar";

        Harness.CapturedResponse good =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "GET",
                                "/ids",
                                Map.of(),
                                Map.of(),
                                Map.of("x-ids", List.of("1", "2", "3"), "x-trace-id", List.of("t")),
                                Map.of()));
        Harness.CapturedResponse bad =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "GET",
                                "/ids",
                                Map.of(),
                                Map.of(),
                                Map.of("x-ids", List.of("1", "x", "y")),
                                Map.of()));

        assertThat(good.status).isEqualTo(200);
        assertThat(new String(good.body, StandardCharsets.UTF_8)).isEqualTo("[1,2,3]");
        assertThat(bad.status).isEqualTo(422);
        Map<String, Object> body = bodyOf(bad);
        assertThat(body.get("code")).isEqualTo("INVALID_PARAMETER");
        assertThat(errorsOf(body))
                .containsExactly(
                        Map.of("code", "INVALID_VALUE", "field", "X-Ids", "in", "header"),
                        Map.of("code", "REQUIRED", "field", "X-Trace-Id", "in", "header"));
    }

    // === members of one group reading the same key with different shapes (WEB-HANDLER-GROUPS-14)
    // ===

    /** A group member bound by {@code bindingQName} to {@code key}: a {@code String} ({@code @Nullable} when
     * {@code nullable}) or, when {@code list}, a {@code List<String>}. */
    @NotNull
    private static KekropPlainMethod sharedKeyMember(
            @NotNull String name,
            @NotNull String bindingQName,
            @NotNull String key,
            boolean list,
            boolean nullable) {
        KekropType returnType =
                list
                        ? parameterizedType(LIST_QNAME, complexType(STRING_TYPE_QNAME))
                        : complexType(STRING_TYPE_QNAME);
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name)
                        .withReturnType(returnType)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.ABSTRACT)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType(bindingQName))
                                        .withParameter("value", complexType(STRING_TYPE_QNAME), key)
                                        .build());
        if (nullable) {
            builder.withAnnotation(annotation("org.jetbrains.annotations.Nullable"));
        }
        return builder.build();
    }

    /** {@code String.valueOf(group.<member>())}, the member returning {@code memberType}. */
    @NotNull
    private static KekropExpression sharedKeyValueOf(
            @NotNull KekropMethodParameter groupParam,
            @NotNull String groupQName,
            @NotNull String member,
            @NotNull KekropType memberType) {
        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(groupParam))
                        .withOwnerType(complexType(groupQName))
                        .withMethodName(member)
                        .withReturnType(returnTypeOf(memberType))
                        .build();
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(complexType(STRING_TYPE_QNAME))
                .withMethodName("valueOf")
                .withReturnType(returnTypeOf(complexType(STRING_TYPE_QNAME)))
                .withParameterType(complexType("java.lang.Object"))
                .withArgument(call)
                .build();
    }

    /** A static {@code GET path} route taking {@code group} and answering
     * {@code String.valueOf(group.scalar()) + "|" + String.valueOf(group.items())}: both members' values in one
     * string, so a test sees each member's own answer. */
    @NotNull
    private static KekropPlainClass sharedKeyController(
            @NotNull String qName, @NotNull String path, @NotNull KekropInterface group) {
        org.kekrop.model.ast.type.complex.KekropComplexType string = complexType(STRING_TYPE_QNAME);
        KekropMethodParameter groupParam =
                new KekropMethodParameterBuilder("group", complexType(group.getQName())).build();
        KekropExpression scalar = sharedKeyValueOf(groupParam, group.getQName(), "scalar", string);
        KekropExpression items =
                sharedKeyValueOf(
                        groupParam,
                        group.getQName(),
                        "items",
                        parameterizedType(LIST_QNAME, string));
        KekropExpression withSeparator =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(scalar)
                        .withOwnerType(string)
                        .withMethodName("concat")
                        .withReturnType(returnTypeOf(string))
                        .withParameterType(string)
                        .withArgument(new StringLiteralExpressionBuilder().withValue("|").build())
                        .build();
        KekropExpression rendering =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(withSeparator)
                        .withOwnerType(string)
                        .withMethodName("concat")
                        .withReturnType(returnTypeOf(string))
                        .withParameterType(string)
                        .withArgument(items)
                        .build();
        KekropPlainMethod get =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(string)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", path))
                        .withParameter(groupParam)
                        .withStatement(
                                new ReturnStatementBuilder().withExpression(rendering).build())
                        .build();
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withMethod(get)
                .build();
    }

    // Pins WEB-HANDLER-GROUPS-14, WEB-CORE-REQUEST-12, WEB-CORE-REQUEST-13.
    @Test
    @DisplayName(
            "a @HeaderGroup reading Accept-Language through a @Nullable String member and a List<String> "
                    + "member: the String member gets the whole value, the List member the items; an absent header is "
                    + "null and an empty list")
    void stringAndListMembersOnOneHeaderEachGetTheirOwnShape(@TempDir Path dir) throws Exception {
        KekropInterface headers =
                groupInterface(
                        "com.example.SharedLangHeaders",
                        "org.kekrop.web.HeaderGroup",
                        sharedKeyMember(
                                "scalar", "org.kekrop.web.Header", "Accept-Language", false, true),
                        sharedKeyMember(
                                "items", "org.kekrop.web.Header", "Accept-Language", true, false));
        Harness h =
                generateListEchoController(
                        dir,
                        sharedKeyController(
                                "com.example.SharedLangController", "/shared-lang", headers),
                        headers);
        String registrar = "com.example.SharedLangController$GetKekropRegistrar";

        Harness.CapturedResponse present =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "GET",
                                "/shared-lang",
                                Map.of(),
                                Map.of(),
                                Map.of("accept-language", List.of("de, ru;q=0.9")),
                                Map.of()));
        Harness.CapturedResponse absent =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "GET", "/shared-lang", Map.of(), Map.of(), Map.of(), Map.of()));

        assertThat(present.status)
                .as("the String and List members must not share one raw entry")
                .isEqualTo(200);
        assertThat(new String(present.body, StandardCharsets.UTF_8))
                .isEqualTo("\"de, ru;q=0.9|[de, ru;q=0.9]\"");
        assertThat(absent.status).isEqualTo(200);
        assertThat(new String(absent.body, StandardCharsets.UTF_8)).isEqualTo("\"null|[]\"");
    }

    // Pins WEB-HANDLER-GROUPS-14, WEB-GROUP-9.
    @Test
    @DisplayName(
            "a @QueryGroup reading one key through a @Nullable String member and a List<String> member: each "
                    + "gets its own shape; an absent key is null and an empty list")
    void stringAndListMembersOnOneQueryKeyEachGetTheirOwnShape(@TempDir Path dir) throws Exception {
        KekropInterface query =
                groupInterface(
                        "com.example.SharedTagQuery",
                        "org.kekrop.web.QueryGroup",
                        sharedKeyMember("scalar", "org.kekrop.web.Query", "tag", false, true),
                        sharedKeyMember("items", "org.kekrop.web.Query", "tag", true, false));
        Harness h =
                generateListEchoController(
                        dir,
                        sharedKeyController(
                                "com.example.SharedTagController", "/shared-tag", query),
                        query);
        String registrar = "com.example.SharedTagController$GetKekropRegistrar";

        Harness.CapturedResponse present =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "GET",
                                "/shared-tag",
                                Map.of(),
                                Map.of("tag", List.of("a")),
                                Map.of(),
                                Map.of()));
        Harness.CapturedResponse absent =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest("GET", "/shared-tag", Map.of(), Map.of(), Map.of(), Map.of()));

        assertThat(present.status).isEqualTo(200);
        assertThat(new String(present.body, StandardCharsets.UTF_8)).isEqualTo("\"a|[a]\"");
        assertThat(absent.status).isEqualTo(200);
        assertThat(new String(absent.body, StandardCharsets.UTF_8)).isEqualTo("\"null|[]\"");
    }

    // === the bound-value validation contract, through real generated bytecode ==============

    private static final String COLOR_QNAME = "org.kekrop.web.handler.route.fixture.Color";

    /** An abstract group member of {@code type}, bound by {@code bindingAnnotationQName} ({@code Query},
     * {@code Header}, {@code Cookie}) — mandatory unless {@code nullable}. */
    @NotNull
    private static KekropPlainMethod member(
            @NotNull String name,
            @NotNull KekropType type,
            @NotNull String bindingAnnotationQName,
            boolean nullable) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name)
                        .withReturnType(type)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.ABSTRACT)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation(bindingAnnotationQName));
        if (nullable) {
            builder.withAnnotation(annotation("org.jetbrains.annotations.Nullable"));
        }
        return builder.build();
    }

    /** A static {@code GET path} route taking one parameter per group, answering the string {@code "ok"}
     * — so a 200 proves the route method was reached, and any other status proves it was not. */
    @NotNull
    private static KekropPlainClass okController(
            @NotNull String qName, @NotNull String path, @NotNull KekropInterface... groups) {
        KekropPlainMethodBuilder method =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(complexType(STRING_TYPE_QNAME))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", path))
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new StringLiteralExpressionBuilder()
                                                        .withValue("ok")
                                                        .build())
                                        .build());
        int i = 0;
        for (KekropInterface group : groups) {
            method.withParameter(
                    new KekropMethodParameterBuilder("g" + i++, complexType(group.getQName()))
                            .build());
        }
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withMethod(method.build())
                .build();
    }

    /** Builds and loads {@code controller} with every group's implementation generated the way a real
     * build does (through the owning Handlers), plus the {@code Color} enum fixture on disk and in the
     * model universe. */
    @NotNull
    private static Harness generateOkController(
            @NotNull Path dir,
            @NotNull KekropPlainClass controller,
            @NotNull KekropInterface... groups)
            throws Exception {
        Harness h = new Harness(dir);
        h.addRealClassToUniverseAndDisk(org.kekrop.web.handler.route.fixture.Color.class);
        for (KekropInterface group : groups) {
            h.writeAndVerify(group);
        }
        h.writeAndVerify(controller);
        for (KekropInterface group : groups) {
            h.generateGroupImplViaHandler(group);
        }
        h.generate(controller, HttpVerb.GET, groups);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        return h;
    }

    @NotNull
    @SuppressWarnings("unchecked")
    static Map<String, Object> bodyOf(@NotNull Harness.CapturedResponse response) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper()
                .readValue(response.body, Map.class);
    }

    @NotNull
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> errorsOf(@NotNull Map<String, Object> body) {
        return (List<Map<String, Object>>) body.get("errors");
    }

    // Pins WEB-HANDLER-VALIDATION-1, WEB-HANDLER-VALIDATION-8.
    @Test
    @DisplayName(
            "an unknown enum constant in a query value answers 422 "
                    + "INVALID_PARAMETER with an UNKNOWN_VALUE entry naming the field, in: query and the allowed "
                    + "constants in declaration order — the route method is never reached; a valid value passes")
    void unknownEnumQueryValueAnswers422WithAllowedValues(@TempDir Path dir) throws Exception {
        KekropInterface query =
                groupInterface(
                        "com.example.ColorQuery",
                        "org.kekrop.web.QueryGroup",
                        member("color", complexType(COLOR_QNAME), "org.kekrop.web.Query", false));
        Harness h =
                generateOkController(
                        dir, okController("com.example.ColorController", "/paint", query), query);
        String registrar = "com.example.ColorController$GetKekropRegistrar";

        Harness.CapturedResponse bad =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "GET",
                                "/paint",
                                Map.of(),
                                Map.of("color", List.of("PURPLE")),
                                Map.of(),
                                Map.of()));

        assertThat(bad.status).isEqualTo(422);
        Map<String, Object> body = bodyOf(bad);
        assertThat(body.get("code")).isEqualTo("INVALID_PARAMETER");
        assertThat(errorsOf(body))
                .containsExactly(
                        Map.of(
                                "code",
                                "UNKNOWN_VALUE",
                                "field",
                                "color",
                                "in",
                                "query",
                                "allowed",
                                List.of("RED", "GREEN", "BLUE")));

        Harness.CapturedResponse good =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "GET",
                                "/paint",
                                Map.of(),
                                Map.of("color", List.of("GREEN")),
                                Map.of(),
                                Map.of()));
        assertThat(good.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-VALIDATION-1, WEB-HANDLER-VALIDATION-8.
    @Test
    @DisplayName(
            "EVERY violation of the request lands in ONE 422 — a non-numeric "
                    + "int (INVALID_VALUE), an unknown enum (UNKNOWN_VALUE), a missing mandatory query value and a "
                    + "missing mandatory header (REQUIRED), an unparsable cookie — in group and member order, each "
                    + "with its own in; an @Nullable member left out contributes nothing")
    void everyViolationOfTheRequestIsReportedAtOnce(@TempDir Path dir) throws Exception {
        KekropInterface query =
                groupInterface(
                        "com.example.MixedQuery",
                        "org.kekrop.web.QueryGroup",
                        member("count", intType(), "org.kekrop.web.Query", false),
                        member("color", complexType(COLOR_QNAME), "org.kekrop.web.Query", false),
                        member(
                                "term",
                                complexType(STRING_TYPE_QNAME),
                                "org.kekrop.web.Query",
                                false),
                        member(
                                "filter",
                                complexType(STRING_TYPE_QNAME),
                                "org.kekrop.web.Query",
                                true));
        KekropInterface headers =
                groupInterface(
                        "com.example.TraceHeaders",
                        "org.kekrop.web.HeaderGroup",
                        member(
                                "xTraceId",
                                complexType(STRING_TYPE_QNAME),
                                "org.kekrop.web.Header",
                                false));
        KekropInterface cookies =
                groupInterface(
                        "com.example.VisitCookies",
                        "org.kekrop.web.CookieGroup",
                        member("visits", intType(), "org.kekrop.web.Cookie", false));
        Harness h =
                generateOkController(
                        dir,
                        okController(
                                "com.example.MixedController", "/mixed", query, headers, cookies),
                        query,
                        headers,
                        cookies);

        Harness.CapturedResponse response =
                h.invokeRegistrar(
                        "com.example.MixedController$GetKekropRegistrar",
                        h.newRequest(
                                "GET",
                                "/mixed",
                                Map.of(),
                                Map.of("count", List.of("x"), "color", List.of("PURPLE")),
                                Map.of(),
                                Map.of("visits", "z")));

        assertThat(response.status).isEqualTo(422);
        Map<String, Object> body = bodyOf(response);
        assertThat(body.get("code")).isEqualTo("INVALID_PARAMETER");
        assertThat(errorsOf(body))
                .containsExactly(
                        Map.of("code", "INVALID_VALUE", "field", "count", "in", "query"),
                        Map.of(
                                "code",
                                "UNKNOWN_VALUE",
                                "field",
                                "color",
                                "in",
                                "query",
                                "allowed",
                                List.of("RED", "GREEN", "BLUE")),
                        Map.of("code", "REQUIRED", "field", "term", "in", "query"),
                        Map.of("code", "REQUIRED", "field", "X-Trace-Id", "in", "header"),
                        Map.of("code", "INVALID_VALUE", "field", "visits", "in", "cookie"));
    }

    // Pins WEB-HANDLER-VALIDATION-11.
    @Test
    @DisplayName(
            "a request satisfying every mandatory value, with the @Nullable ones "
                    + "left out, reaches the route method — the eager validation changes nothing for a valid request")
    void aValidRequestStillReachesTheRouteMethod(@TempDir Path dir) throws Exception {
        KekropInterface query =
                groupInterface(
                        "com.example.OkQuery",
                        "org.kekrop.web.QueryGroup",
                        member("count", intType(), "org.kekrop.web.Query", false),
                        member(
                                "filter",
                                complexType(STRING_TYPE_QNAME),
                                "org.kekrop.web.Query",
                                true));
        KekropInterface headers =
                groupInterface(
                        "com.example.OkHeaders",
                        "org.kekrop.web.HeaderGroup",
                        member(
                                "xTraceId",
                                complexType(STRING_TYPE_QNAME),
                                "org.kekrop.web.Header",
                                false));
        Harness h =
                generateOkController(
                        dir,
                        okController("com.example.OkController", "/ok", query, headers),
                        query,
                        headers);

        Harness.CapturedResponse response =
                h.invokeRegistrar(
                        "com.example.OkController$GetKekropRegistrar",
                        h.newRequest(
                                "GET",
                                "/ok",
                                Map.of(),
                                Map.of("count", List.of("3")),
                                Map.of("x-trace-id", List.of("abc")),
                                Map.of()));

        assertThat(response.status).isEqualTo(200);
        assertThat(new String(response.body, StandardCharsets.UTF_8)).isEqualTo("\"ok\"");
    }

    // Pins WEB-HANDLER-PAGEQUERY-7, WEB-HANDLER-VALIDATION-3.
    @Test
    @DisplayName(
            "the PageQuery range check merges into the SAME collected "
                    + "422 — a bad enum plus page and size out of range are ONE response listing all three; a "
                    + "size that is not even a number is INVALID_VALUE alone, never also OUT_OF_RANGE")
    void pageQueryRangeMergesWithMemberViolationsInOneResponse(@TempDir Path dir) throws Exception {
        KekropInterface userListQuery =
                new KekropInterfaceBuilder("com.example.merge.UserListQuery")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("org.kekrop.web.QueryGroup"))
                        .withInterface(complexType("org.kekrop.web.PageQuery"))
                        .withMethod(
                                member(
                                        "color",
                                        complexType(COLOR_QNAME),
                                        "org.kekrop.web.Query",
                                        false))
                        .build();
        KekropPlainClass controller =
                okController("com.example.merge.UserController", "/users", userListQuery);
        Harness h = new Harness(dir);
        h.addRealClassToUniverseAndDisk(org.kekrop.web.handler.route.fixture.Color.class);
        h.addRealClassToUniverse(org.kekrop.web.PageQuery.class);
        h.markAsLibrary("org.kekrop.web.PageQuery");
        h.writeAndVerify(userListQuery);
        h.writeAndVerify(controller);
        h.generateGroupImplViaHandler(userListQuery);
        h.generate(controller, HttpVerb.GET, userListQuery);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        String registrar = "com.example.merge.UserController$GetKekropRegistrar";

        Harness.CapturedResponse response =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "GET",
                                "/users",
                                Map.of(),
                                Map.of(
                                        "color",
                                        List.of("PURPLE"),
                                        "page",
                                        List.of("-1"),
                                        "size",
                                        List.of("0")),
                                Map.of(),
                                Map.of()));

        assertThat(response.status).isEqualTo(422);
        Map<String, Object> body = bodyOf(response);
        assertThat(body.get("code")).isEqualTo("INVALID_PARAMETER");
        assertThat(errorsOf(body))
                .containsExactlyInAnyOrder(
                        Map.of(
                                "code",
                                "UNKNOWN_VALUE",
                                "field",
                                "color",
                                "in",
                                "query",
                                "allowed",
                                List.of("RED", "GREEN", "BLUE")),
                        Map.of("code", "OUT_OF_RANGE", "field", "page", "in", "query"),
                        Map.of("code", "OUT_OF_RANGE", "field", "size", "in", "query"));

        Harness.CapturedResponse notANumber =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "GET",
                                "/users",
                                Map.of(),
                                Map.of("color", List.of("RED"), "size", List.of("abc")),
                                Map.of(),
                                Map.of()));
        assertThat(notANumber.status).isEqualTo(422);
        assertThat(errorsOf(bodyOf(notANumber)))
                .containsExactly(Map.of("code", "INVALID_VALUE", "field", "size", "in", "query"));
    }

    // Pins WEB-HANDLER-VALIDATION-2, WEB-HANDLER-VALIDATION-3.
    @Test
    @DisplayName(
            "a path value that cannot be converted — an unknown enum constant "
                    + "here — answers the standard 404 with no violation detail, and a bad query value on the same "
                    + "route does not turn it into a 422: the path is checked first")
    void unconvertiblePathValueAnswers404BeforeAnyQueryViolation(@TempDir Path dir)
            throws Exception {
        KekropInterface path =
                groupInterface(
                        "com.example.ColorPath",
                        "org.kekrop.web.PathGroup",
                        plainMethod("color", complexType(COLOR_QNAME)));
        KekropInterface query =
                groupInterface(
                        "com.example.CountQuery",
                        "org.kekrop.web.QueryGroup",
                        member("count", intType(), "org.kekrop.web.Query", false));
        Harness h =
                generateOkController(
                        dir,
                        okController("com.example.PathController", "/paint/{color}", path, query),
                        path,
                        query);

        Harness.CapturedResponse response =
                h.invokeRegistrar(
                        "com.example.PathController$GetKekropRegistrar",
                        h.newRequest(
                                "GET",
                                "/paint/PURPLE",
                                Map.of("color", "PURPLE"),
                                Map.of("count", List.of("x")),
                                Map.of(),
                                Map.of()));

        assertThat(response.status).isEqualTo(404);
        Map<String, Object> body = bodyOf(response);
        assertThat(body.get("code")).isEqualTo("NOT_FOUND");
        assertThat(body).doesNotContainKey("errors");

        Harness.CapturedResponse good =
                h.invokeRegistrar(
                        "com.example.PathController$GetKekropRegistrar",
                        h.newRequest(
                                "GET",
                                "/paint/RED",
                                Map.of("color", "RED"),
                                Map.of("count", List.of("1")),
                                Map.of(),
                                Map.of()));
        assertThat(good.status).isEqualTo(200);
    }

    /** A class-level {@code @Guarded} interceptor whose {@code before(AuthHeaders)} always refuses with a
     * real {@code KekropUnauthorizedException} — its own header group carries one mandatory member. */
    @NotNull
    private static Harness generateGuardedRoute(@NotNull Path dir) throws Exception {
        return generateGuardedRoute(dir, false);
    }

    @NotNull
    private static Harness generateGuardedRoute(@NotNull Path dir, boolean withPathGroup)
            throws Exception {
        KekropInterface pathGroup =
                groupInterface(
                        "com.example.GuardPath",
                        "org.kekrop.web.PathGroup",
                        plainMethod("id", longType()));
        KekropInterface authHeaders =
                groupInterface(
                        "com.example.GuardHeaders",
                        "org.kekrop.web.HeaderGroup",
                        member(
                                "xApiKey",
                                complexType(STRING_TYPE_QNAME),
                                "org.kekrop.web.Header",
                                false));
        KekropInterface query =
                groupInterface(
                        "com.example.GuardedQuery",
                        "org.kekrop.web.QueryGroup",
                        member("count", intType(), "org.kekrop.web.Query", false));

        KekropComplexType unauthorizedType =
                complexType("org.kekrop.web.KekropUnauthorizedException");
        KekropMethodParameter authParam =
                new KekropMethodParameterBuilder("auth", complexType(authHeaders.getQName()))
                        .build();
        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withParameter(authParam)
                        .withThrowable(unauthorizedType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(unauthorizedType)
                                                        .withArgument(
                                                                new StringLiteralExpressionBuilder()
                                                                        .withValue("refused")
                                                                        .build())
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder("com.example.GuardingInterceptor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(complexType("org.kekrop.web.Interceptor"))
                        .withMethod(beforeMethod);
        KekropPlainClass interceptorSnapshot = interceptorBuilder.build();
        interceptorBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(interceptorSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        KekropPlainClass interceptor = interceptorBuilder.build();
        KekropAnnotationClass marker =
                new KekropAnnotationClassBuilder("com.example.GuardedRoute")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.Intercepts"))
                                        .withParameter(
                                                "value",
                                                complexType("java.lang.Class"),
                                                complexType("com.example.GuardingInterceptor"))
                                        .build())
                        .build();

        KekropPlainClass unguarded =
                withPathGroup
                        ? okController(
                                "com.example.GuardedRouteController",
                                "/guarded/{id}",
                                pathGroup,
                                query)
                        : okController("com.example.GuardedRouteController", "/guarded", query);
        KekropPlainClass controller =
                new KekropPlainClassBuilder(unguarded.getQName())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("com.example.GuardedRoute"))
                                        .build())
                        .withMethod(unguarded.getDeclaredMethods().getFirst())
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(authHeaders);
        h.writeAndVerify(query);
        h.writeAndVerify(interceptor);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.KekropUnauthorizedException.class);
        h.generateGroupImplViaHandler(authHeaders);
        h.generateGroupImplViaHandler(query);
        if (withPathGroup) {
            h.writeAndVerify(pathGroup);
            h.generateGroupImplViaHandler(pathGroup);
            h.generate(controller, HttpVerb.GET, marker, authHeaders, query, pathGroup);
        } else {
            h.generate(controller, HttpVerb.GET, marker, authHeaders, query);
        }
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        return h;
    }

    // Pins WEB-HANDLER-VALIDATION-3, WEB-HANDLER-INTERCEPTORS-9.
    @Test
    @DisplayName(
            "an interceptor's own before(...) group follows the same "
                    + "rules — a missing mandatory header answers 422 REQUIRED, in: header, and the interceptor "
                    + "itself never runs")
    void interceptorGroupMissingHeaderAnswers422WithoutRunningTheInterceptor(@TempDir Path dir)
            throws Exception {
        Harness h = generateGuardedRoute(dir);

        Harness.CapturedResponse response =
                h.invokeRegistrar(
                        "com.example.GuardedRouteController$GetKekropRegistrar",
                        h.newRequest(
                                "GET",
                                "/guarded",
                                Map.of(),
                                Map.of("count", List.of("1")),
                                Map.of(),
                                Map.of()));

        assertThat(response.status)
                .as("422 from the header group, not the interceptor's own 401")
                .isEqualTo(422);
        assertThat(errorsOf(bodyOf(response)))
                .containsExactly(Map.of("code", "REQUIRED", "field", "X-Api-Key", "in", "header"));
    }

    // Pins WEB-HANDLER-VALIDATION-3, WEB-HANDLER-INTERCEPTORS-9.
    @Test
    @DisplayName(
            "an interceptor's refusal still wins over a violation in the "
                    + "route method's OWN parameters — validation of the route's own groups runs after the "
                    + "interceptors, exactly the order the lazy accessors produced (401 before 422)")
    void interceptorRefusalPrecedesTheRouteMethodsOwnViolations(@TempDir Path dir)
            throws Exception {
        Harness h = generateGuardedRoute(dir);

        Harness.CapturedResponse response =
                h.invokeRegistrar(
                        "com.example.GuardedRouteController$GetKekropRegistrar",
                        h.newRequest(
                                "GET",
                                "/guarded",
                                Map.of(),
                                Map.of("count", List.of("x")),
                                Map.of("x-api-key", List.of("k")),
                                Map.of()));

        assertThat(response.status).isEqualTo(401);
        assertThat(new String(response.body, StandardCharsets.UTF_8))
                .contains("refused")
                .doesNotContain("count");
    }

    @NotNull
    private static KekropType parameterizedType(
            @NotNull String qName, @NotNull KekropType argument) {
        org.kekrop.model.ast.typearg.KekropTypeArgument typeArgument =
                new org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder(argument).build();
        return new KekropComplexTypeBuilder()
                .withQName(qName)
                .withArgumentList(
                        org.kekrop.model.ast.typearg.list.KekropTypeArgumentList.of(typeArgument))
                .build();
    }

    @NotNull
    private static KekropPlainClass itemDto2() {
        KekropClassField idField =
                new KekropClassFieldBuilder()
                        .withName("id")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.FINAL)
                        .withType(longType())
                        .build();
        KekropMethodParameter idParam = new KekropMethodParameterBuilder("id", longType()).build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder("com.example.Item2")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(idField);
        KekropPlainClass snapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(idParam)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .withStatement(
                                new VariableAssignmentStatementBuilder()
                                        .withTarget(
                                                new org.kekrop.model.ast.expression.fieldaccessor
                                                                .FieldAccessorExpressionBuilder()
                                                        .withTarget(
                                                                new org.kekrop.model.ast.expression
                                                                                .this_
                                                                                .ThisExpressionBuilder()
                                                                        .build())
                                                        .withField(idField)
                                                        .build())
                                        .withValue(paramRef(idParam))
                                        .build())
                        .build());
        return builder.build();
    }

    // Pins WEB-HANDLER-MULTIPART-3.
    @Test
    @DisplayName(
            "INVERTED: a multipart/form-data @Body now BUILDS and binds its ordinary "
                    + "field and its UploadedFile field, instead of failing the build")
    void multipartBodyBuildsAndBindsFields(@TempDir Path dir) throws Exception {
        UploadRoute route = buildUploadRoute(NoteNullability.UNANNOTATED);
        Harness h = setUpUploadRoute(dir, route);

        byte[] body =
                multipartBody(
                        "KekropTestBoundary", "hello note", "a.txt", "the file's own content");
        Map<String, List<String>> headers =
                Map.of("content-type", List.of("multipart/form-data; boundary=KekropTestBoundary"));
        Object request =
                h.newRequest("POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body);
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.UploadController$PostKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(200);
        String json = new String(captured.body, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(json).contains("\"note\":\"hello note\"").contains("\"fileName\":\"a.txt\"");
    }

    // Pins WEB-HANDLER-MULTIPART-8.
    @Test
    @DisplayName(
            "a multipart @Body's extra part with no matching field is ignored — a client sending more "
                    + "than the DTO declares must not fail (D19)")
    void multipartBodyExtraPartIsIgnored(@TempDir Path dir) throws Exception {
        UploadRoute route = buildUploadRoute(NoteNullability.UNANNOTATED);
        Harness h = setUpUploadRoute(dir, route);

        String boundary = "KekropTestBoundary";
        String extraBody =
                "--"
                        + boundary
                        + "\r\n"
                        + "Content-Disposition: form-data; name=\"unrecognizedExtra\"\r\n\r\n"
                        + "the DTO has no field for this\r\n"
                        + "--"
                        + boundary
                        + "\r\n"
                        + "Content-Disposition: form-data; name=\"note\"\r\n\r\n"
                        + "hello note\r\n"
                        + "--"
                        + boundary
                        + "\r\n"
                        + "Content-Disposition: form-data; name=\"file\"; filename=\"a.txt\"\r\n"
                        + "Content-Type: text/plain\r\n\r\n"
                        + "the file's own content\r\n"
                        + "--"
                        + boundary
                        + "--\r\n";
        byte[] body = extraBody.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Map<String, List<String>> headers =
                Map.of("content-type", List.of("multipart/form-data; boundary=" + boundary));
        Object request =
                h.newRequest("POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body);
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.UploadController$PostKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(200);
        String json = new String(captured.body, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(json).contains("\"note\":\"hello note\"").contains("\"fileName\":\"a.txt\"");
    }

    // Pins WEB-HANDLER-MULTIPART-7, WEB-HANDLER-BODYVALIDATION-5.
    @Test
    @DisplayName(
            "a multipart @Body's field carrying NO nullability annotation, with no matching part, "
                    + "is a 400 naming the missing part — required by D19's own default, not by an explicit "
                    + "@NotNull — never a null written through a declared not-null contract (D19)")
    void multipartBodyMissingRequiredUnannotatedPartIs400(@TempDir Path dir) throws Exception {
        assertMissingNotePartIs400(dir, NoteNullability.UNANNOTATED);
    }

    // Pins WEB-HANDLER-MULTIPART-7.
    @Test
    @DisplayName(
            "a multipart @Body's explicitly @NotNull field with no matching part is ALSO a 400 "
                    + "naming the missing part — the identical required behaviour as the unannotated case (D19)")
    void multipartBodyMissingRequiredExplicitNotNullPartIs400(@TempDir Path dir) throws Exception {
        assertMissingNotePartIs400(dir, NoteNullability.NOT_NULL);
    }

    /** Shared body for the two "required part absent" tests above — the ONLY thing that differs between
     * the unannotated and the explicitly {@code @NotNull} case is which annotation (if any) the DTO's
     * {@code note} field carries; the request, the route and the assertion are identical. Asserts against
     * the RFC 7807 {@code detail} field's own VALUE (a full "key":"value" substring), never against the
     * whole serialized document — {@code "title"} is itself a reserved RFC 7807 key
     * ({@code "title":"Bad Request"} appears in EVERY 400 this framework ever writes), which is exactly
     * why this fixture's own field is named {@code note} rather than {@code title} and why a bare
     * {@code contains} against the whole body would never have been able to fail. */
    private void assertMissingNotePartIs400(
            @NotNull Path dir, @NotNull NoteNullability noteNullability) throws Exception {
        UploadRoute route = buildUploadRoute(noteNullability);
        Harness h = setUpUploadRoute(dir, route);

        String boundary = "KekropTestBoundary";
        String fileOnlyBody =
                "--"
                        + boundary
                        + "\r\n"
                        + "Content-Disposition: form-data; name=\"file\"; filename=\"a.txt\"\r\n"
                        + "Content-Type: text/plain\r\n\r\n"
                        + "the file's own content\r\n"
                        + "--"
                        + boundary
                        + "--\r\n";
        byte[] body = fileOnlyBody.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Map<String, List<String>> headers =
                Map.of("content-type", List.of("multipart/form-data; boundary=" + boundary));
        Object request =
                h.newRequest("POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body);
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.UploadController$PostKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(400);
        String json = new String(captured.body, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(json)
                .contains(
                        "\"detail\":\"The multipart request is missing the required part 'note'.\"");
    }

    // Pins WEB-HANDLER-MULTIPART-7.
    @Test
    @DisplayName(
            "a multipart @Body's @Nullable field with no matching part binds null — the request "
                    + "still builds and succeeds (D19)")
    void multipartBodyMissingOptionalPartBindsNull(@TempDir Path dir) throws Exception {
        UploadRoute route = buildUploadRoute(NoteNullability.NULLABLE);
        Harness h = setUpUploadRoute(dir, route);

        String boundary = "KekropTestBoundary";
        String fileOnlyBody =
                "--"
                        + boundary
                        + "\r\n"
                        + "Content-Disposition: form-data; name=\"file\"; filename=\"a.txt\"\r\n"
                        + "Content-Type: text/plain\r\n\r\n"
                        + "the file's own content\r\n"
                        + "--"
                        + boundary
                        + "--\r\n";
        byte[] body = fileOnlyBody.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Map<String, List<String>> headers =
                Map.of("content-type", List.of("multipart/form-data; boundary=" + boundary));
        Object request =
                h.newRequest("POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body);
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.UploadController$PostKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(200);
        // KekropJson's own ObjectMapper omits null fields entirely (NON_NULL inclusion) rather than
        // writing a literal "note":null — the bound null therefore shows up as an ABSENT key.
        String json = new String(captured.body, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(json).doesNotContain("\"note\"").contains("\"fileName\":\"a.txt\"");
    }

    // Pins WEB-HANDLER-MULTIPART-2.
    @Test
    @DisplayName(
            "a multipart @Body request whose Content-Type does not declare multipart/form-data "
                    + "at all builds and now answers 415, through MultipartParser's own mapping")
    void multipartBodyWithWrongContentTypeIs415(@TempDir Path dir) throws Exception {
        UploadRoute route = buildUploadRoute(NoteNullability.UNANNOTATED);
        Harness h = setUpUploadRoute(dir, route);

        byte[] body = "{}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Map<String, List<String>> headers = Map.of("content-type", List.of("application/json"));
        Object request =
                h.newRequest("POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body);
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.UploadController$PostKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(415);
    }

    // Pins WEB-HANDLER-MULTIPART-2, WEB-HANDLER-ERRORCODES-6.
    @Test
    @DisplayName(
            "a multipart @Body whose framing is genuinely malformed (EOF before DONE) "
                    + "throws KekropMultipartParseException, caught by its own dedicated catch clause before the "
                    + "generic KekropBadRequestException one — 400 MALFORMED_REQUEST, never BAD_REQUEST")
    void multipartMalformedFramingReportsMalformedRequestCode(@TempDir Path dir) throws Exception {
        UploadRoute route = buildUploadRoute(NoteNullability.UNANNOTATED);
        Harness h = new Harness(dir);
        h.writeAndVerify(route.upload());
        h.writeAndVerify(route.uploadResult());
        h.writeAndVerify(route.controller());
        h.addRealClassToUniverse(org.kekrop.web.core.multipart.KekropMultipartParseException.class);
        h.generate(route.controller(), HttpVerb.POST);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        String boundary = "KekropTestBoundary";
        // Truncated: no closing boundary, no trailing CRLF — the parser reaches EOF still expecting
        // more, never DONE (MultipartParser's own javadoc: "throws KekropMultipartParseException
        // ... if
        // the body does not honour the multipart framing it declared").
        String truncatedBody =
                "--"
                        + boundary
                        + "\r\n"
                        + "Content-Disposition: form-data; name=\"note\"\r\n\r\n"
                        + "hello note";
        byte[] body = truncatedBody.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Map<String, List<String>> headers =
                Map.of("content-type", List.of("multipart/form-data; boundary=" + boundary));
        Object request =
                h.newRequest("POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body);
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.UploadController$PostKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(400);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"code\":\"MALFORMED_REQUEST\"")
                .doesNotContain("\"code\":\"BAD_REQUEST\"");
    }

    // Pins WEB-HANDLER-MULTIPART-2, WEB-CORE-METRICS-5.
    @Test
    @DisplayName(
            "a multipart @Body file part crossing the per-file hard size limit builds and the "
                    + "generated handle lets KekropPayloadTooLargeException propagate to the core (which answers 413)")
    void multipartBodyExceedingPerFileLimitPropagatesPayloadTooLarge(@TempDir Path dir)
            throws Exception {
        UploadRoute route = buildUploadRoute(NoteNullability.UNANNOTATED);
        Harness h = setUpUploadRoute(dir, route);

        // The generated dispatcher's own hardcoded KekropWebConfig (WEB-HANDLER-MULTIPART-2's own
        // recorded caveat) uses
        // the framework's DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES, 10 MiB — one byte past it must
        // trip 413.
        String boundary = "KekropTestBoundary";
        byte[] oversizedContent = new byte[10 * 1024 * 1024 + 1];
        java.util.Arrays.fill(oversizedContent, (byte) 'x');
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.writeBytes(
                ("--"
                                + boundary
                                + "\r\n"
                                + "Content-Disposition: form-data; name=\"note\"\r\n\r\n"
                                + "hello note\r\n"
                                + "--"
                                + boundary
                                + "\r\n"
                                + "Content-Disposition: form-data; name=\"file\"; filename=\"a.txt\"\r\n"
                                + "Content-Type: text/plain\r\n\r\n")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        out.writeBytes(oversizedContent);
        out.writeBytes(
                ("\r\n--" + boundary + "--\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] body = out.toByteArray();
        Map<String, List<String>> headers =
                Map.of("content-type", List.of("multipart/form-data; boundary=" + boundary));
        Object request =
                h.newRequest("POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body);

        // (WEB-CORE-METRICS-5): the generated handler no longer answers 413 itself; the
        // exception escapes to RequestDispatchHandler, which owns the 413 body and the counter.
        Throwable thrown = thrownBy(h, request);
        assertThat(thrown).isNotNull();
        assertThat(thrown.getClass().getName())
                .isEqualTo("org.kekrop.web.core.multipart.KekropPayloadTooLargeException");
    }

    // Pins WEB-HANDLER-MULTIPART-5, WEB-HANDLER-MULTIPART-2, WEB-CORE-METRICS-5.
    /**
     * THE oracle exists to add. A body FAR too small to ever trip the framework's own
     * {@code DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES} (10 MiB) — {@link #CONFIGURED_MAX_UPLOAD_SIZE_PER_FILE_BYTES}
     * bytes here — must still answer 413, because the server that accepted this request is configured
     * with a SMALLER limit than the framework default. If {@link DispatcherGenerator} ever regressed
     * back to building a fixed {@code KekropWebConfig} from its own {@code DEFAULT_*} constants (the
     * shape WEB-HANDLER-MULTIPART-2 originally shipped, and the shape since fixed), this exact request would not
     * overflow at all and the handler would answer 200 instead of propagating the exception, since a body this size never crosses any DEFAULT_* ceiling — that is precisely why this
     * test, and not {@link #multipartBodyExceedingPerFileLimitPropagatesPayloadTooLarge} above, is the one that actually
     * proves {@code request.config()} is read at request time rather than a value baked into the
     * generated code.
     */
    @Test
    @DisplayName(
            "a multipart @Body file part crossing a CONFIGURED per-file limit smaller than the "
                    + "framework default propagates the 413 exception — proves the generated dispatcher reads the live, "
                    + "operator-configured KekropWebConfig off the request, not a hardcoded DEFAULT_* one")
    void multipartBodyExceedingConfiguredPerFileLimitPropagatesPayloadTooLarge(@TempDir Path dir)
            throws Exception {
        UploadRoute route = buildUploadRoute(NoteNullability.UNANNOTATED);
        Harness h = setUpUploadRoute(dir, route);

        String fileContent = "x".repeat((int) CONFIGURED_MAX_UPLOAD_SIZE_PER_FILE_BYTES + 1);
        byte[] body = multipartBody("KekropTestBoundary", "hello note", "a.txt", fileContent);
        Map<String, List<String>> headers =
                Map.of("content-type", List.of("multipart/form-data; boundary=KekropTestBoundary"));
        Object config =
                h.configWithMaxUploadSizePerFileBytes(CONFIGURED_MAX_UPLOAD_SIZE_PER_FILE_BYTES);
        Object request =
                h.newRequest(
                        "POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body, config);

        // (WEB-CORE-METRICS-5): the generated handler no longer answers 413 itself; the
        // exception escapes to RequestDispatchHandler, which owns the 413 body and the counter.
        Throwable thrown = thrownBy(h, request);
        assertThat(thrown).isNotNull();
        assertThat(thrown.getClass().getName())
                .isEqualTo("org.kekrop.web.core.multipart.KekropPayloadTooLargeException");
    }

    // Pins WEB-HANDLER-MULTIPART-5.
    /**
     * The accepting half of the same oracle: a file part BELOW the identical configured, smaller-than-
     * default limit still builds and succeeds — the live config is enforced as a real ceiling, not
     * mistaken for an always-reject switch.
     */
    @Test
    @DisplayName(
            "a multipart @Body file part BELOW a CONFIGURED per-file limit smaller than the "
                    + "framework default still builds and succeeds")
    void multipartBodyWithinConfiguredPerFileLimitIsAccepted(@TempDir Path dir) throws Exception {
        UploadRoute route = buildUploadRoute(NoteNullability.UNANNOTATED);
        Harness h = setUpUploadRoute(dir, route);

        String fileContent = "x".repeat((int) CONFIGURED_MAX_UPLOAD_SIZE_PER_FILE_BYTES - 1);
        byte[] body = multipartBody("KekropTestBoundary", "hello note", "a.txt", fileContent);
        Map<String, List<String>> headers =
                Map.of("content-type", List.of("multipart/form-data; boundary=KekropTestBoundary"));
        Object config =
                h.configWithMaxUploadSizePerFileBytes(CONFIGURED_MAX_UPLOAD_SIZE_PER_FILE_BYTES);
        Object request =
                h.newRequest(
                        "POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body, config);
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.UploadController$PostKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(200);
        String json = new String(captured.body, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(json).contains("\"note\":\"hello note\"").contains("\"fileName\":\"a.txt\"");
    }

    // === size rejections are owned by the core (WEB-CORE-METRICS-5) ======================

    /** Unwraps the reflective {@code InvocationTargetException} around whatever the generated {@code handle} threw. */
    private static @Nullable Throwable thrownBy(@NotNull Harness h, @NotNull Object request)
            throws Exception {
        try {
            h.invokeRegistrar("com.example.UploadController$PostKekropRegistrar", request);
            return null;
        } catch (java.lang.reflect.InvocationTargetException e) {
            return e.getCause();
        }
    }

    private static @NotNull Object oversizedUploadRequest(@NotNull Harness h) throws Exception {
        String fileContent = "x".repeat((int) CONFIGURED_MAX_UPLOAD_SIZE_PER_FILE_BYTES + 1);
        byte[] body = multipartBody("KekropTestBoundary", "hello note", "a.txt", fileContent);
        Map<String, List<String>> headers =
                Map.of("content-type", List.of("multipart/form-data; boundary=KekropTestBoundary"));
        Object config =
                h.configWithMaxUploadSizePerFileBytes(CONFIGURED_MAX_UPLOAD_SIZE_PER_FILE_BYTES);
        return h.newRequest("POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body, config);
    }

    // Pins WEB-CORE-METRICS-5, WEB-HANDLER-MULTIPART-2.
    @Test
    @DisplayName(
            "a multipart upload over the configured limit lets KekropPayloadTooLargeException "
                    + "escape the generated handle, so the core's catch owns the 413 and the upload-size counter")
    void multipartOverLimitPropagatesPayloadTooLargeOutOfGeneratedHandle(@TempDir Path dir)
            throws Exception {
        Harness h = setUpUploadRoute(dir, buildUploadRoute(NoteNullability.UNANNOTATED));
        Object request = oversizedUploadRequest(h);

        Throwable thrown = thrownBy(h, request);

        assertThat(thrown)
                .as("the generated handle must not answer 413 itself; it must rethrow to the core")
                .isNotNull();
        assertThat(thrown.getClass().getName())
                .isEqualTo("org.kekrop.web.core.multipart.KekropPayloadTooLargeException");
    }

    // Pins WEB-CORE-METRICS-5, WEB-HANDLER-MULTIPART-2.
    @Test
    @DisplayName(
            "a multipart route declaring 'throws KekropWebException' still lets "
                    + "KekropPayloadTooLargeException escape, never mapped to the declared type's status (500 when none)")
    void routeDeclaringKekropWebExceptionStillPropagatesPayloadTooLarge(@TempDir Path dir)
            throws Exception {
        UploadRoute route =
                buildUploadRoute(
                        NoteNullability.UNANNOTATED,
                        complexType("org.kekrop.web.KekropWebException"));
        Harness h = new Harness(dir);
        h.writeAndVerify(route.upload());
        h.writeAndVerify(route.uploadResult());
        h.writeAndVerify(route.controller());
        h.addRealClassToUniverse(org.kekrop.web.KekropWebException.class);
        h.addRealClassToUniverse(
                org.kekrop.web.core.multipart.KekropPayloadTooLargeException.class);
        h.generate(route.controller(), HttpVerb.POST);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        Object request = oversizedUploadRequest(h);

        Throwable thrown = null;
        Harness.CapturedResponse captured = null;
        try {
            captured =
                    h.invokeRegistrar("com.example.UploadController$PostKekropRegistrar", request);
        } catch (java.lang.reflect.InvocationTargetException e) {
            thrown = e.getCause();
        }

        assertThat(thrown)
                .as(
                        "no exception escaped; the generated handle answered status "
                                + (captured == null ? "?" : captured.status)
                                + " itself")
                .isNotNull();
        assertThat(thrown.getClass().getName())
                .isEqualTo("org.kekrop.web.core.multipart.KekropPayloadTooLargeException");
    }

    // Pins WEB-CORE-METRICS-5, WEB-HANDLER-MULTIPART-2.
    @Test
    @DisplayName(
            "end to end through RequestDispatchHandler on a real server, an over-limit multipart "
                    + "upload answers 413 and increments http.server.requests.rejected{reason=upload-size} by one")
    void overLimitUploadIs413AndIncrementsUploadSizeRejectionCounter(@TempDir Path dir)
            throws Exception {
        setUpUploadRoute(dir, buildUploadRoute(NoteNullability.UNANNOTATED));
        Path services =
                dir.resolve("META-INF/services/org.kekrop.web.core.server.KekropWebRouteRegistrar");
        Files.createDirectories(services.getParent());
        Files.writeString(services, "com.example.UploadController$PostKekropRegistrar\n");
        String metricLine = "http_server_requests_rejected_total{reason=\"upload-size\"}";
        double before = rejectionCounter(metricLine);
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        org.kekrop.web.core.server.KekropWeb web = null;
        try (URLClassLoader appLoader =
                new URLClassLoader(new URL[] {dir.toUri().toURL()}, previous)) {
            Thread.currentThread().setContextClassLoader(appLoader);
            web = org.kekrop.web.core.server.KekropWeb.start(uploadLimitedConfig());
            Thread.currentThread().setContextClassLoader(previous);
            byte[] body =
                    multipartBody(
                            "KekropTestBoundary",
                            "hello note",
                            "a.txt",
                            "x".repeat((int) CONFIGURED_MAX_UPLOAD_SIZE_PER_FILE_BYTES + 1));

            java.net.http.HttpResponse<String> response;
            try (java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient()) {
                response =
                        client.send(
                                java.net.http.HttpRequest.newBuilder(
                                                URI.create(
                                                        "http://localhost:"
                                                                + web.port()
                                                                + "/upload"))
                                        .header(
                                                "Content-Type",
                                                "multipart/form-data; boundary=KekropTestBoundary")
                                        .POST(
                                                java.net.http.HttpRequest.BodyPublishers
                                                        .ofByteArray(body))
                                        .build(),
                                java.net.http.HttpResponse.BodyHandlers.ofString());
            }

            assertThat(response.statusCode()).isEqualTo(413);
            assertThat(rejectionCounter(metricLine)).isEqualTo(before + 1.0);
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
            if (web != null) {
                web.close();
            }
        }
    }

    private static org.kekrop.web.core.config.@NotNull KekropWebConfig uploadLimitedConfig() {
        // Every other member keeps its documented default (the builder's), exactly the values the
        // former
        // direct constructor call passed.
        return org.kekrop.web.core.config.KekropWebConfig.builder()
                .port(0)
                .maxUploadSizePerFileBytes(CONFIGURED_MAX_UPLOAD_SIZE_PER_FILE_BYTES)
                .build();
    }

    /** Reads one sample of the JVM-wide Prometheus scrape; {@code 0.0} when the line is not there yet. */
    private static double rejectionCounter(@NotNull String metricLine) {
        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile(
                                "^" + java.util.regex.Pattern.quote(metricLine) + " (\\S+)$",
                                java.util.regex.Pattern.MULTILINE)
                        .matcher(org.kekrop.metrics.KekropMetrics.scrape());
        return matcher.find() ? Double.parseDouble(matcher.group(1)) : 0.0;
    }

    /**
     * 64 bytes — a value no {@code KekropWebConfig} {@code DEFAULT_*} constant (10 MiB / 50 MiB) could
     * ever be mistaken for, and small enough that both oracle tests above build their multipart
     * body in memory with no size concession.
     */
    private static final long CONFIGURED_MAX_UPLOAD_SIZE_PER_FILE_BYTES = 64;

    /** The three model objects one multipart upload route needs — factored out so the eight tests
     * exercising various binding outcomes (happy path, extra/missing parts, 415/413) build the identical
     * route shape and differ only in the REQUEST they send it, never in the route itself. */
    private record UploadRoute(
            @NotNull KekropPlainClass upload,
            @NotNull KekropPlainClass uploadResult,
            @NotNull KekropPlainClass controller) {}

    @NotNull
    private static UploadRoute buildUploadRoute(@NotNull NoteNullability noteNullability) {
        return buildUploadRoute(noteNullability, null);
    }

    @NotNull
    private static UploadRoute buildUploadRoute(
            @NotNull NoteNullability noteNullability,
            @Nullable KekropComplexType declaredThrowable) {
        KekropPlainClass upload = uploadDto(noteNullability);
        KekropPlainClass uploadResult = uploadResultDto();
        KekropClassField noteField =
                Objects.requireNonNull(
                        upload.getFieldMap().get("note"), "uploadDto must declare a note field");
        KekropClassField fileField =
                Objects.requireNonNull(
                        upload.getFieldMap().get("file"), "uploadDto must declare a file field");
        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(upload.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropExpression noteRead =
                new org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder()
                        .withTarget(paramRef(bodyParam))
                        .withField(noteField)
                        .build();
        KekropExpression fileRead =
                new org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder()
                        .withTarget(paramRef(bodyParam))
                        .withField(fileField)
                        .build();
        KekropExpression fileNameCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(fileRead)
                        .withOwnerType(complexType("org.kekrop.web.UploadedFile"))
                        .withMethodName("fileName")
                        .withReturnType(returnTypeOf(complexType(STRING_TYPE_QNAME)))
                        .build();
        KekropExpression newResult =
                new NewExpressionBuilder()
                        .withType(complexType(uploadResult.getQName()))
                        .withArgument(noteRead)
                        .withArgument(fileNameCall)
                        .build();
        KekropPlainMethodBuilder postMethodBuilder =
                new KekropPlainMethodBuilder("upload")
                        .withReturnType(complexType(uploadResult.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                        .withParameter(bodyParam)
                        .withStatement(
                                new ReturnStatementBuilder().withExpression(newResult).build());
        if (declaredThrowable != null) {
            postMethodBuilder.withThrowable(declaredThrowable);
        }
        KekropPlainMethod postMethod = postMethodBuilder.build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.UploadController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(postMethod)
                        .build();
        return new UploadRoute(upload, uploadResult, controller);
    }

    @NotNull
    private static Harness setUpUploadRoute(@NotNull Path dir, @NotNull UploadRoute route)
            throws Exception {
        Harness h = new Harness(dir);
        h.writeAndVerify(route.upload());
        h.writeAndVerify(route.uploadResult());
        h.writeAndVerify(route.controller());
        h.generate(route.controller(), HttpVerb.POST);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        return h;
    }

    // Pins WEB-HANDLER-MULTIPART-3.
    @Test
    @DisplayName(
            "BUILD ERROR: a multipart @Body field declared final is rejected — multipart binding "
                    + "assigns each field AFTER construction, so every bound field must be mutable")
    void multipartBodyWithFinalFieldIsBuildError() {
        KekropClassField fileField =
                new KekropClassFieldBuilder()
                        .withName("file")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withType(complexType("org.kekrop.web.UploadedFile"))
                        .build();
        KekropClassField noteField =
                new KekropClassFieldBuilder()
                        .withName("note")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.FINAL)
                        .withType(complexType(STRING_TYPE_QNAME))
                        .build();
        KekropPlainClassBuilder uploadBuilder =
                new KekropPlainClassBuilder("com.example.UploadFinalField")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(fileField)
                        .withField(noteField);
        KekropPlainClass snapshot = uploadBuilder.build();
        uploadBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        KekropPlainClass upload = uploadBuilder.build();

        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(upload.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod postMethod =
                new KekropPlainMethodBuilder("upload")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                        .withParameter(bodyParam)
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.UploadFinalFieldController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(postMethod)
                        .build();

        FakeContext ctx = new FakeContext(controller, upload);

        assertThatThrownBy(() -> DispatcherGenerator.generate(ctx, HttpVerb.POST))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("is final");
    }

    // Pins WEB-HANDLER-SOCKET-17.
    @Test
    @DisplayName(
            "BUILD ERROR: a controller method parameter of type KekropSocketConnection has no source")
    void aConnectionParameterOfAControllerMethodIsBuildError() {
        KekropMethodParameter connection =
                new KekropMethodParameterBuilder(
                                "socketConnection",
                                complexType("org.kekrop.web.core.server.KekropSocketConnection"))
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("peek")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/peek"))
                        .withParameter(connection)
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.PeekController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();
        FakeContext ctx = new FakeContext(controller);

        assertThatThrownBy(() -> DispatcherGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("socketConnection");
    }

    // Pins WEB-HANDLER-MULTIPART-4.
    @Test
    @DisplayName(
            "BUILD ERROR: a multipart @Body field of an unsupported type is rejected — only String "
                    + "and UploadedFile fields are bound")
    void multipartBodyWithUnsupportedFieldTypeIsBuildError() {
        KekropClassField fileField =
                new KekropClassFieldBuilder()
                        .withName("file")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withType(complexType("org.kekrop.web.UploadedFile"))
                        .build();
        KekropClassField countField =
                new KekropClassFieldBuilder()
                        .withName("count")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withType(complexType("com.example.NotSupportedHere"))
                        .build();
        KekropPlainClassBuilder uploadBuilder =
                new KekropPlainClassBuilder("com.example.UploadUnsupportedField")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(fileField)
                        .withField(countField);
        KekropPlainClass snapshot = uploadBuilder.build();
        uploadBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        KekropPlainClass upload = uploadBuilder.build();

        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(upload.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod postMethod =
                new KekropPlainMethodBuilder("upload")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                        .withParameter(bodyParam)
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.UploadUnsupportedFieldController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(postMethod)
                        .build();

        FakeContext ctx = new FakeContext(controller, upload);

        assertThatThrownBy(() -> DispatcherGenerator.generate(ctx, HttpVerb.POST))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("unsupported type");
    }

    // Pins WEB-HANDLER-MULTIPART-3.
    @Test
    @DisplayName(
            "BUILD ERROR: a multipart @Body whose type has no no-argument constructor is rejected — "
                    + "multipart binding constructs the body type directly, it never uses a matching constructor")
    void multipartBodyWithNoNoArgConstructorIsBuildError() {
        KekropClassField fileField =
                new KekropClassFieldBuilder()
                        .withName("file")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withType(complexType("org.kekrop.web.UploadedFile"))
                        .build();
        KekropMethodParameter fileParam =
                new KekropMethodParameterBuilder("file", complexType("org.kekrop.web.UploadedFile"))
                        .build();
        KekropPlainClassBuilder uploadBuilder =
                new KekropPlainClassBuilder("com.example.UploadNoNoArgCtor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(fileField);
        KekropPlainClass uploadSnapshot = uploadBuilder.build();
        uploadBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(uploadSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(fileParam)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        KekropPlainClass upload = uploadBuilder.build();

        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(upload.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod postMethod =
                new KekropPlainMethodBuilder("upload")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                        .withParameter(bodyParam)
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.UploadNoNoArgCtorController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(postMethod)
                        .build();

        FakeContext ctx = new FakeContext(controller, upload);

        assertThatThrownBy(() -> DispatcherGenerator.generate(ctx, HttpVerb.POST))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("no no-argument constructor");
    }

    // === multipart @Body binding for a REAL Java record DTO =================

    // Pins WEB-HANDLER-RECORDS-7.
    @Test
    @DisplayName(
            "a multipart @Body declared as a REAL compiled Java record — "
                    + "read as a KekropRecord through BytecodeMapper, never a KekropRecordBuilder-built stand-in — "
                    + "BUILDS and binds through its own canonical constructor, instead of crashing with "
                    + "ClassCastException (isMultipart recognises a real KekropRecord)")
    void multipartBodyWithRecordDtoBuildsAndBindsViaCanonicalConstructor(@TempDir Path dir)
            throws Exception {
        KekropRecord upload =
                compileRecordIntoDir(
                        dir,
                        "com.example.UploadRecord541",
                        """
                        package com.example;
                        public record UploadRecord541(String note, org.kekrop.web.UploadedFile file) {
                        }
                        """);
        KekropPlainClass uploadResult = uploadResultDto();

        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(upload.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        // A record's own components are private — reading them back needs the record's own PUBLIC
        // accessor methods (note()/file()), never a direct field access, unlike uploadDto's own
        // plain-class fixture (FieldAccessorExpressionBuilder in buildUploadRoute).
        KekropExpression noteCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(bodyParam))
                        .withOwnerType(complexType(upload.getQName()))
                        .withMethodName("note")
                        .withReturnType(returnTypeOf(complexType(STRING_TYPE_QNAME)))
                        .build();
        KekropExpression fileCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(bodyParam))
                        .withOwnerType(complexType(upload.getQName()))
                        .withMethodName("file")
                        .withReturnType(returnTypeOf(complexType("org.kekrop.web.UploadedFile")))
                        .build();
        KekropExpression fileNameCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(fileCall)
                        .withOwnerType(complexType("org.kekrop.web.UploadedFile"))
                        .withMethodName("fileName")
                        .withReturnType(returnTypeOf(complexType(STRING_TYPE_QNAME)))
                        .build();
        KekropExpression newResult =
                new NewExpressionBuilder()
                        .withType(complexType(uploadResult.getQName()))
                        .withArgument(noteCall)
                        .withArgument(fileNameCall)
                        .build();
        KekropPlainMethod postMethod =
                new KekropPlainMethodBuilder("upload")
                        .withReturnType(complexType(uploadResult.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                        .withParameter(bodyParam)
                        .withStatement(
                                new ReturnStatementBuilder().withExpression(newResult).build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.UploadRecordController541")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(postMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(uploadResult);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.POST, upload);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        byte[] body =
                multipartBody(
                        "KekropTestBoundary", "hello note", "a.txt", "the file's own content");
        Map<String, List<String>> headers =
                Map.of("content-type", List.of("multipart/form-data; boundary=KekropTestBoundary"));
        Object request =
                h.newRequest("POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body);
        Harness.CapturedResponse captured =
                h.invokeRegistrar(
                        "com.example.UploadRecordController541$PostKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(200);
        String json = new String(captured.body, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(json).contains("\"note\":\"hello note\"").contains("\"fileName\":\"a.txt\"");
    }

    // Pins WEB-HANDLER-RECORDS-7, WEB-HANDLER-BODYVALIDATION-5.
    @Test
    @DisplayName(
            "a real compiled record's own non-nullable component with no "
                    + "matching multipart part is a 400 naming the missing part — the SAME automatic 400 the "
                    + "plain-class path already raises (D19), checked BEFORE the canonical constructor call since "
                    + "there is no later field assignment to defer it to")
    void multipartBodyWithRecordDtoMissingRequiredPartIs400(@TempDir Path dir) throws Exception {
        KekropRecord upload =
                compileRecordIntoDir(
                        dir,
                        "com.example.UploadRecordMissing541",
                        """
                        package com.example;
                        public record UploadRecordMissing541(String note, org.kekrop.web.UploadedFile file) {
                        }
                        """);

        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(upload.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod postMethod =
                new KekropPlainMethodBuilder("upload")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                        .withParameter(bodyParam)
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.UploadRecordMissingController541")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(postMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.POST, upload);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        String boundary = "KekropTestBoundary";
        String fileOnlyBody =
                "--"
                        + boundary
                        + "\r\n"
                        + "Content-Disposition: form-data; name=\"file\"; filename=\"a.txt\"\r\n"
                        + "Content-Type: text/plain\r\n\r\n"
                        + "the file's own content\r\n"
                        + "--"
                        + boundary
                        + "--\r\n";
        byte[] body = fileOnlyBody.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Map<String, List<String>> headers =
                Map.of("content-type", List.of("multipart/form-data; boundary=" + boundary));
        Object request =
                h.newRequest("POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body);
        Harness.CapturedResponse captured =
                h.invokeRegistrar(
                        "com.example.UploadRecordMissingController541$PostKekropRegistrar",
                        request);

        assertThat(captured.status).isEqualTo(400);
        String json = new String(captured.body, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(json)
                .contains(
                        "\"detail\":\"The multipart request is missing the required part 'note'.\"");
    }

    // Pins WEB-HANDLER-RECORDS-7, WEB-HANDLER-NULLABILITY-4.
    @Test
    @DisplayName(
            "a multipart @Body record whose component carries jetbrains @Nullable (which javac moves to "
                    + "the accessor, never the component itself) with no matching part binds null — the request "
                    + "reaches the route instead of a 400")
    void multipartBodyWithRecordDtoNullableComponentMissingPartBindsNull(@TempDir Path dir)
            throws Exception {
        Harness h = setUpNullableUploadRecordRoute(dir, "UploadRecordNullable814");

        Harness.CapturedResponse captured =
                postUploadRecordForm(h, "UploadRecordNullable814", fileOnlyForm());

        String json = new String(captured.body, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(captured.status).as("response body: %s", json).isEqualTo(200);
        assertThat(json).doesNotContain("\"note\"").contains("\"fileName\":\"a.txt\"");
    }

    // Pins WEB-HANDLER-RECORDS-7, WEB-HANDLER-NULLABILITY-4.
    @Test
    @DisplayName(
            "a multipart @Body record with a @Nullable note and a @NotNull file still answers 400 "
                    + "naming 'file' when the file part is absent — only the @Nullable component became optional")
    void multipartBodyWithRecordDtoNullableComponentMissingRequiredFileIs400(@TempDir Path dir)
            throws Exception {
        Harness h = setUpNullableUploadRecordRoute(dir, "UploadRecordNullableFile814");

        String boundary = "KekropTestBoundary";
        String noteOnly =
                "--"
                        + boundary
                        + "\r\n"
                        + "Content-Disposition: form-data; name=\"note\"\r\n\r\n"
                        + "hello note\r\n"
                        + "--"
                        + boundary
                        + "--\r\n";
        Harness.CapturedResponse captured =
                postUploadRecordForm(h, "UploadRecordNullableFile814", noteOnly);

        assertThat(captured.status).isEqualTo(400);
        String json = new String(captured.body, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(json)
                .contains(
                        "\"detail\":\"The multipart request is missing the required part 'file'.\"");
    }

    @NotNull
    private static String fileOnlyForm() {
        String boundary = "KekropTestBoundary";
        return "--"
                + boundary
                + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"a.txt\"\r\n"
                + "Content-Type: text/plain\r\n\r\n"
                + "the file's own content\r\n"
                + "--"
                + boundary
                + "--\r\n";
    }

    @NotNull
    private static Harness.CapturedResponse postUploadRecordForm(
            @NotNull Harness h, @NotNull String recordSimpleName, @NotNull String form)
            throws Exception {
        byte[] body = form.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Map<String, List<String>> headers =
                Map.of("content-type", List.of("multipart/form-data; boundary=KekropTestBoundary"));
        Object request =
                h.newRequest("POST", "/upload", Map.of(), Map.of(), headers, Map.of(), body);
        return h.invokeRegistrar(
                "com.example." + recordSimpleName + "Controller$PostKekropRegistrar", request);
    }

    /** Compiles {@code record <name>(@NotNull UploadedFile file, @Nullable String note)} with the real javac
     * (jetbrains annotations), and builds a {@code @Post /upload} route echoing note and file name. */
    @NotNull
    private Harness setUpNullableUploadRecordRoute(
            @NotNull Path dir, @NotNull String recordSimpleName) throws Exception {
        KekropRecord upload =
                compileRecordIntoDir(
                        dir,
                        "com.example." + recordSimpleName,
                        """
                        package com.example;
                        public record %s(@org.jetbrains.annotations.NotNull org.kekrop.web.UploadedFile file,
                                         @org.jetbrains.annotations.Nullable String note) {
                        }
                        """
                                .formatted(recordSimpleName));
        KekropPlainClass uploadResult = uploadResultDto();

        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(upload.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropExpression noteCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(bodyParam))
                        .withOwnerType(complexType(upload.getQName()))
                        .withMethodName("note")
                        .withReturnType(returnTypeOf(complexType(STRING_TYPE_QNAME)))
                        .build();
        KekropExpression fileCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(bodyParam))
                        .withOwnerType(complexType(upload.getQName()))
                        .withMethodName("file")
                        .withReturnType(returnTypeOf(complexType("org.kekrop.web.UploadedFile")))
                        .build();
        KekropExpression fileNameCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(fileCall)
                        .withOwnerType(complexType("org.kekrop.web.UploadedFile"))
                        .withMethodName("fileName")
                        .withReturnType(returnTypeOf(complexType(STRING_TYPE_QNAME)))
                        .build();
        KekropExpression newResult =
                new NewExpressionBuilder()
                        .withType(complexType(uploadResult.getQName()))
                        .withArgument(noteCall)
                        .withArgument(fileNameCall)
                        .build();
        KekropPlainMethod postMethod =
                new KekropPlainMethodBuilder("upload")
                        .withReturnType(complexType(uploadResult.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                        .withParameter(bodyParam)
                        .withStatement(
                                new ReturnStatementBuilder().withExpression(newResult).build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example." + recordSimpleName + "Controller")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(postMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(uploadResult);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.POST, upload);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        return h;
    }

    // Pins WEB-HANDLER-RECORDS-7.
    @Test
    @DisplayName(
            "BUILD ERROR: a multipart @Body record component of an unsupported type is rejected — "
                    + "only String and UploadedFile components are bound, the identical rule the plain-class path "
                    + "already enforces — never an unhandled ClassCastException")
    void multipartBodyWithRecordDtoUnsupportedComponentTypeIsBuildError() {
        KekropRecordComponent fileComponent =
                new KekropRecordComponentBuilder("file", complexType("org.kekrop.web.UploadedFile"))
                        .build();
        KekropRecordComponent countComponent =
                new KekropRecordComponentBuilder(
                                "count", complexType("com.example.NotSupportedHere"))
                        .build();
        KekropRecord upload =
                new KekropRecordBuilder("com.example.UploadUnsupportedComponent541")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withRecordComponent(fileComponent)
                        .withRecordComponent(countComponent)
                        .build();

        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(upload.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod postMethod =
                new KekropPlainMethodBuilder("upload")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                        .withParameter(bodyParam)
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.UploadUnsupportedComponentController541")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(postMethod)
                        .build();

        FakeContext ctx = new FakeContext(controller, upload);

        assertThatThrownBy(() -> DispatcherGenerator.generate(ctx, HttpVerb.POST))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("unsupported type")
                .hasMessageContaining("record component 'count'");
    }

    /**
     * Compiles {@code source} — declaring exactly one top-level record named {@code binaryName} — with
     * the real {@code javac}, straight into {@code dir} (the SAME directory {@link Harness#writeAndVerify}
     * writes every generated/fixture class into, and {@link Harness#freshLoader} already lists as a
     * classpath entry) and reads the resulting class file back through {@link BytecodeMapper} — the SAME
     * read path {@code kekrop-maven-plugin} drives against a user project's own compiled classes, proving
     * {@link DispatcherGenerator}'s canonical-constructor binding against a genuine {@link KekropRecord}
     * (component order, types, generated accessor methods) rather than a {@link KekropRecordBuilder}-built
     * approximation. Writing straight into {@code dir} — never a throwaway temp directory of its own —
     * means neither {@link Harness#freshLoader} nor {@link Harness#loadAll} needs any change to see it:
     * both already resolve against {@code dir}.
     */
    @NotNull
    private static KekropRecord compileRecordIntoDir(
            @NotNull Path dir, @NotNull String binaryName, @NotNull String source)
            throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler)
                .as("system Java compiler (the test JVM must be a JDK, not a JRE)")
                .isNotNull();
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            fileManager.setLocation(StandardLocation.CLASS_OUTPUT, List.of(dir.toFile()));
            StringWriter diagnostics = new StringWriter();
            JavaFileObject sourceFile = new RecordFixtureSource(binaryName, source);
            boolean succeeded =
                    compiler.getTask(
                                    diagnostics,
                                    fileManager,
                                    null,
                                    List.of("--release", "21"),
                                    null,
                                    List.of(sourceFile))
                            .call();
            assertThat(succeeded)
                    .as("javac compiled record fixture %s%n%s", binaryName, diagnostics)
                    .isTrue();
        }
        Path classFile = dir.resolve(binaryName.replace('.', '/') + ".class");
        byte[] bytes = Files.readAllBytes(classFile);
        KekropClass<?> model = new BytecodeMapper().read(bytes);
        assertThat(model)
                .as("javac-compiled record %s reads back as a KekropRecord", binaryName)
                .isInstanceOf(KekropRecord.class);
        return (KekropRecord) model;
    }

    /** An in-memory {@code javac} source file, keyed by binary name — the same shape {@code
     * kekrop-bytecode}'s own {@code RecordAdversarialAcceptanceTest} already uses. */
    private static final class RecordFixtureSource extends SimpleJavaFileObject {
        @NotNull private final String source;

        private RecordFixtureSource(@NotNull String binaryName, @NotNull String source) {
            super(
                    URI.create("string:///" + binaryName.replace('.', '/') + Kind.SOURCE.extension),
                    Kind.SOURCE);
            this.source = source;
        }

        @Override
        @NotNull
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
        }
    }

    // Pins WEB-HANDLER-MULTIPART-9.
    @Test
    @DisplayName(
            "INVERTED: a DownloadFile return now BUILDS and streams its own content, "
                    + "content type and file name, instead of failing the build")
    void downloadFileReturnBuildsAndStreams(@TempDir Path dir) throws Exception {
        // Deliberately NOT String#getBytes() here: calling ANY method whose OWNER is
        // java.lang.String
        // makes the write-side resolver read String's own classfile into the model to match the
        // overload, which throws ("duplicate method resolveConstantDesc in class java.lang.String")
        // on
        // this JDK — the exact model method-equality bridge-collision hazard already diagnosed for
        // String#toLowerCase()/startsWith(String) (named explicitly in the design).
        // KekropJson.writeValueAsBytes(Object) is already a proven-resolvable owner (the
        // JSON @Body/response paths already call it), so it stands in for "some bytes" here instead
        // — the
        // download path itself never touches JSON, only this test's own content-bytes plumbing
        // does.
        String content = "hello download";
        byte[] contentBytes = org.kekrop.web.core.json.KekropJson.writeValueAsBytes(content);
        KekropExpression contentLiteral =
                new StringLiteralExpressionBuilder().withValue(content).build();
        KekropExpression bytesCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(complexType("org.kekrop.web.core.json.KekropJson"))
                        .withMethodName("writeValueAsBytes")
                        .withReturnType(
                                returnTypeOf(
                                        new KekropArrayTypeBuilder()
                                                .withType(
                                                        new KekropSimpleTypeBuilder()
                                                                .withType(SimpleTypeEnum.BYTE)
                                                                .build())
                                                .build()))
                        .withParameterType(complexType("java.lang.Object"))
                        .withArgument(contentLiteral)
                        .build();
        KekropComplexType byteArrayInputStreamType = complexType("java.io.ByteArrayInputStream");
        KekropExpression newStream =
                new NewExpressionBuilder()
                        .withType(byteArrayInputStreamType)
                        .withArgument(bytesCall)
                        .build();
        KekropExpression downloadFileOf =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(complexType("org.kekrop.web.DownloadFile"))
                        .withMethodName("of")
                        .withReturnType(returnTypeOf(complexType("org.kekrop.web.DownloadFile")))
                        .withParameterType(complexType(STRING_TYPE_QNAME))
                        .withParameterType(complexType(STRING_TYPE_QNAME))
                        .withParameterType(longType())
                        .withParameterType(complexType("java.io.InputStream"))
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue("greeting.txt")
                                        .build())
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue("text/plain")
                                        .build())
                        .withArgument(
                                new org.kekrop.model.ast.expression.literal.long_
                                                .LongLiteralExpressionBuilder()
                                        .withValue(contentBytes.length)
                                        .build())
                        .withArgument(newStream)
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("download")
                        .withReturnType(complexType("org.kekrop.web.DownloadFile"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/file"))
                        .withStatement(
                                new ReturnStatementBuilder().withExpression(downloadFileOf).build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.DownloadController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/file", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.DownloadController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(200);
        assertThat(captured.headers.get("Content-Type")).containsExactly("text/plain");
        assertThat(captured.headers.get("Content-Disposition"))
                .containsExactly("attachment; filename=\"greeting.txt\"");
        assertThat(captured.headers.get("Content-Length"))
                .containsExactly(Integer.toString(contentBytes.length));
        assertThat(captured.streamedBody).isEqualTo(contentBytes);
    }

    /** A {@code multipart/form-data} body carrying one ordinary field ({@code note}) and one file part
     * ({@code file}), framed exactly the way {@code MultipartParser} expects. */
    private static byte @NotNull [] multipartBody(
            @NotNull String boundary,
            @NotNull String note,
            @NotNull String fileName,
            @NotNull String fileContent) {
        String body =
                "--"
                        + boundary
                        + "\r\n"
                        + "Content-Disposition: form-data; name=\"note\"\r\n\r\n"
                        + note
                        + "\r\n"
                        + "--"
                        + boundary
                        + "\r\n"
                        + "Content-Disposition: form-data; name=\"file\"; filename=\""
                        + fileName
                        + "\"\r\n"
                        + "Content-Type: text/plain\r\n\r\n"
                        + fileContent
                        + "\r\n"
                        + "--"
                        + boundary
                        + "--\r\n";
        return body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Which nullability annotation (if any) the multipart fixture DTO's {@code note} field carries.
     * WEB-HANDLER-MULTIPART-2's own rule is "required unless {@code @Nullable}" — that includes a field with NO
     * nullability annotation at all, not only one explicitly marked {@code @NotNull}; a consumer's DTO is under no
     * obligation to annotate at all, which is exactly why the default must be required rather than
     * inferred from an annotation's presence. {@link #UNANNOTATED} and {@link #NOT_NULL} therefore both
     * exercise the SAME "required" behaviour, as two genuinely distinct shapes — separate test cases,
     * never one standing in for the other. */
    private enum NoteNullability {
        UNANNOTATED,
        NOT_NULL,
        NULLABLE
    }

    /** A multipart {@code @Body} DTO: a mutable (non-{@code final}) {@code String} field and a mutable
     * {@code UploadedFile} field, plus the no-argument constructor multipart binding requires
     * (WEB-HANDLER-MULTIPART-2). The {@code note} field's own nullability annotation is selected by {@code
     * noteNullability} — {@link NoteNullability#UNANNOTATED} carries no annotation at all (required by
     * WEB-HANDLER-MULTIPART-2's own default, not by an explicit {@code @NotNull}), {@link NoteNullability#NULLABLE}
     * binds {@code null} when the part is absent, {@link NoteNullability#UNANNOTATED}/{@link NoteNullability#NOT_NULL}
     * both bind an automatic {@code 400} instead (WEB-HANDLER-MULTIPART-2). */
    @NotNull
    private static KekropPlainClass uploadDto(@NotNull NoteNullability noteNullability) {
        KekropClassField fileField =
                new KekropClassFieldBuilder()
                        .withName("file")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withType(complexType("org.kekrop.web.UploadedFile"))
                        .build();
        KekropClassFieldBuilder noteFieldBuilder =
                new KekropClassFieldBuilder()
                        .withName("note")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withType(complexType(STRING_TYPE_QNAME));
        switch (noteNullability) {
            case NOT_NULL ->
                    noteFieldBuilder.withAnnotation(
                            annotation("org.jetbrains.annotations.NotNull"));
            case NULLABLE ->
                    noteFieldBuilder.withAnnotation(
                            annotation("org.jetbrains.annotations.Nullable"));
            // no nullability annotation at all — still required by WEB-HANDLER-MULTIPART-2's
            // default
            case UNANNOTATED -> {
                /* required by default */
            }
        }
        KekropClassField noteField = noteFieldBuilder.build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder("com.example.Upload")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(fileField)
                        .withField(noteField);
        KekropPlainClass snapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        return builder.build();
    }

    /** The upload handler's own response body shape — echoes what multipart binding actually captured,
     * so the test can assert on the real, bound values rather than only on "the build did not throw". */
    @NotNull
    private static KekropPlainClass uploadResultDto() {
        KekropClassField noteField =
                new KekropClassFieldBuilder()
                        .withName("note")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.FINAL)
                        .withType(complexType(STRING_TYPE_QNAME))
                        .build();
        KekropClassField fileNameField =
                new KekropClassFieldBuilder()
                        .withName("fileName")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.FINAL)
                        .withType(complexType(STRING_TYPE_QNAME))
                        .build();
        KekropMethodParameter noteParam =
                new KekropMethodParameterBuilder("note", complexType(STRING_TYPE_QNAME)).build();
        KekropMethodParameter fileNameParam =
                new KekropMethodParameterBuilder("fileName", complexType(STRING_TYPE_QNAME))
                        .build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder("com.example.UploadResult")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(noteField)
                        .withField(fileNameField);
        KekropPlainClass snapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(noteParam)
                        .withParameter(fileNameParam)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .withStatement(
                                new VariableAssignmentStatementBuilder()
                                        .withTarget(
                                                new org.kekrop.model.ast.expression.fieldaccessor
                                                                .FieldAccessorExpressionBuilder()
                                                        .withTarget(
                                                                new org.kekrop.model.ast.expression
                                                                                .this_
                                                                                .ThisExpressionBuilder()
                                                                        .build())
                                                        .withField(noteField)
                                                        .build())
                                        .withValue(paramRef(noteParam))
                                        .build())
                        .withStatement(
                                new VariableAssignmentStatementBuilder()
                                        .withTarget(
                                                new org.kekrop.model.ast.expression.fieldaccessor
                                                                .FieldAccessorExpressionBuilder()
                                                        .withTarget(
                                                                new org.kekrop.model.ast.expression
                                                                                .this_
                                                                                .ThisExpressionBuilder()
                                                                        .build())
                                                        .withField(fileNameField)
                                                        .build())
                                        .withValue(paramRef(fileNameParam))
                                        .build())
                        .build());
        return builder.build();
    }

    // Pins WEB-HANDLER-DISPATCHER-3.
    @Test
    @DisplayName(
            "BUILD ERROR: two declared methods sharing a name under the same verb are rejected, "
                    + "never silently overwriting one another's dispatcher")
    void overloadedHandlerNameUnderSameVerbIsBuildError() {
        KekropMethodParameter intParam = new KekropMethodParameterBuilder("x", intType()).build();
        KekropPlainMethod first =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/a"))
                        .build();
        KekropPlainMethod second =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/b"))
                        .withParameter(intParam)
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.OverloadedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(first)
                        .withMethod(second)
                        .build();

        FakeContext ctx = new FakeContext(controller);

        assertThatThrownBy(() -> DispatcherGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("get")
                .hasMessageContaining("never overloads");
    }

    // Pins WEB-HANDLER-DISPATCHER-4.
    @Test
    @DisplayName(
            "an instance-field WARNING fires exactly once per controller, never once per verb it declares")
    void instanceFieldWarningFiresOncePerControllerNotPerVerb() {
        KekropClassField instanceField =
                new KekropClassFieldBuilder()
                        .withName("unreachable")
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(complexType(STRING_TYPE_QNAME))
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/a"))
                        .build();
        KekropPlainMethod postMethod =
                new KekropPlainMethodBuilder("create")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/a"))
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.MultiVerbController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(instanceField)
                        .withMethod(getMethod)
                        .withMethod(postMethod)
                        .build();

        RecordingLog log = new RecordingLog();
        FakeContext getCtx = new FakeContext(controller, log);
        FakeContext postCtx = new FakeContext(controller, log);
        DispatcherGenerator.generate(getCtx, HttpVerb.GET);
        DispatcherGenerator.generate(postCtx, HttpVerb.POST);

        long instanceFieldWarnings =
                log.warns.stream().filter(w -> w.contains("unreachable")).count();
        assertThat(instanceFieldWarnings)
                .as("warned once per controller, not once per verb dispatch")
                .isEqualTo(1);
    }

    // Pins WEB-HANDLER-INTERCEPTORS-12, WEB-HANDLER-INTERCEPTORS-9.
    @Test
    @DisplayName(
            "a parameter's own interceptor marker is served BEFORE the controller call, and "
                    + "its produced value reaches the parameter directly")
    void interceptorProducedValueReachesTheBoundParameter(@TempDir Path dir) throws Exception {
        KekropPlainClass item = itemDto();
        KekropAnnotation intercepts =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Intercepts"))
                        .withParameter(
                                "value",
                                complexType("java.lang.Class"),
                                complexType("com.example.SecuredInterceptor"))
                        .build();
        KekropAnnotationClass securedMarker =
                new KekropAnnotationClassBuilder("com.example.Secured")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(intercepts)
                        .build();

        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(complexType(item.getQName()))
                                                        .withArgument(
                                                                new LongLiteralExpressionBuilder()
                                                                        .withValue(77L)
                                                                        .build())
                                                        .build())
                                        .build())
                        .build();
        KekropComplexType interceptorInterfaceType =
                new KekropComplexTypeBuilder()
                        .withQName("org.kekrop.web.Interceptor")
                        .withArgumentList(
                                KekropTypeArgumentList.of(
                                        new KekropTypeArgumentBuilder(complexType(item.getQName()))
                                                .build()))
                        .build();
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder("com.example.SecuredInterceptor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(interceptorInterfaceType)
                        .withMethod(beforeMethod);
        KekropPlainClass interceptorSnapshot = interceptorBuilder.build();
        interceptorBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(interceptorSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        KekropPlainClass securedInterceptor = interceptorBuilder.build();

        KekropMethodParameter userParam =
                new KekropMethodParameterBuilder("user", complexType(item.getQName()))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("com.example.Secured"))
                                        .build())
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/"))
                        .withParameter(userParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(paramRef(userParam))
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.SecuredController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(securedInterceptor);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET, securedMarker);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.SecuredController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(200);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("{\"id\":77}");
    }

    // Pins WEB-HANDLER-INTERCEPTORS-12.
    @Test
    @DisplayName(
            "the SAME marker at class level AND on one parameter of one "
                    + "method invokes its interceptor's before() exactly ONCE per request — counted, not merely "
                    + "checked for a populated value")
    void interceptorRunsAtMostOncePerRequestForClassAndParameterPlacementCombined(@TempDir Path dir)
            throws Exception {
        KekropPlainClass item = itemDto();
        KekropAnnotation intercepts =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Intercepts"))
                        .withParameter(
                                "value",
                                complexType("java.lang.Class"),
                                complexType("com.example.CountingInterceptor"))
                        .build();
        KekropAnnotationClass countedMarker =
                new KekropAnnotationClassBuilder("com.example.Counted")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(intercepts)
                        .build();

        // CountingInterceptor implements Interceptor<Item>; before() increments a public static
        // counter
        // BEFORE returning its fixed Item — proves both the bound VALUE and the invocation COUNT in
        // one
        // dispatch, the oracle a mere "is the parameter populated" check cannot distinguish (one
        // call vs.
        // two would populate the parameter identically).
        KekropClassField counterField =
                new KekropClassFieldBuilder()
                        .withName("callCount")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withType(intType())
                        .build();
        KekropComplexType interceptorType = complexType("com.example.CountingInterceptor");
        KekropExpression counterRef =
                new org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder()
                        .withTarget(
                                new org.kekrop.model.ast.expression.staticclassref
                                                .StaticClassReferenceBuilder()
                                        .withType(interceptorType)
                                        .build())
                        .withField(counterField)
                        .build();
        KekropExpression increment =
                new org.kekrop.model.ast.expression.binaryoperation
                                .BinaryOperationExpressionBuilder()
                        .withLeft(counterRef)
                        .withOperator(org.kekrop.model.ast.expression.operator.BinaryOperator.PLUS)
                        .withRight(
                                new org.kekrop.model.ast.expression.literal.int_
                                                .IntLiteralExpressionBuilder()
                                        .withValue(1)
                                        .build())
                        .build();
        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withStatement(
                                new org.kekrop.model.ast.statement.variable.assignment
                                                .VariableAssignmentStatementBuilder()
                                        .withTarget(counterRef)
                                        .withValue(increment)
                                        .build())
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(complexType(item.getQName()))
                                                        .withArgument(
                                                                new LongLiteralExpressionBuilder()
                                                                        .withValue(1L)
                                                                        .build())
                                                        .build())
                                        .build())
                        .build();
        KekropComplexType interceptorInterfaceType =
                new KekropComplexTypeBuilder()
                        .withQName("org.kekrop.web.Interceptor")
                        .withArgumentList(
                                KekropTypeArgumentList.of(
                                        new KekropTypeArgumentBuilder(complexType(item.getQName()))
                                                .build()))
                        .build();
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder("com.example.CountingInterceptor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(counterField)
                        .withInterface(interceptorInterfaceType)
                        .withMethod(beforeMethod);
        KekropPlainClass interceptorSnapshot = interceptorBuilder.build();
        interceptorBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(interceptorSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        KekropPlainClass countingInterceptor = interceptorBuilder.build();

        KekropMethodParameter userParam =
                new KekropMethodParameterBuilder("user", complexType(item.getQName()))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("com.example.Counted"))
                                        .build())
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/"))
                        .withParameter(userParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(paramRef(userParam))
                                        .build())
                        .build();
        // The class ITSELF also carries @Counted (the motivating shape: a marker on the class for
        // every
        // method, plus once more on the one parameter that needs the produced value) — one run must
        // still
        // reach both places.
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.CountedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("com.example.Counted"))
                                        .build())
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(countingInterceptor);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET, countedMarker);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.CountedController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(200);
        assertThat(h.readStaticIntField("com.example.CountingInterceptor", "callCount"))
                .as("before() must run exactly once per request, not once per marker occurrence")
                .isEqualTo(1);
    }

    // Pins WEB-HANDLER-INTERCEPTORS-11, WEB-HANDLER-INTERCEPTORS-10.
    @Test
    @DisplayName(
            "an interceptor's own declared throwable that is a SUBTYPE of the "
                    + "controller method's own declared throwable is caught by its OWN status, never shadowed by "
                    + "the broader supertype's catch")
    void interceptorThrowableSubtypeOfControllerThrowableMapsToOwnStatus(@TempDir Path dir)
            throws Exception {
        KekropComplexType forbiddenType = complexType("org.kekrop.web.KekropForbiddenException");
        KekropAnnotation statusCode451 =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.StatusCode"))
                        .withParameter("value", intType(), 451)
                        .build();
        KekropMethodParameter messageParam =
                new KekropMethodParameterBuilder("message", complexType("java.lang.String"))
                        .build();
        KekropPlainClassBuilder subBuilder =
                new KekropPlainClassBuilder("com.example.SubForbidden")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(forbiddenType)
                        .withAnnotation(statusCode451);
        KekropPlainClass subSnapshot = subBuilder.build();
        subBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(subSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(messageParam)
                        .withStatement(
                                new SuperConstructorInvocationBuilder()
                                        .withArgument(paramRef(messageParam))
                                        .build())
                        .build());
        KekropPlainClass subForbidden = subBuilder.build();
        KekropComplexType subForbiddenType = complexType(subForbidden.getQName());

        KekropAnnotation intercepts =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Intercepts"))
                        .withParameter(
                                "value",
                                complexType("java.lang.Class"),
                                complexType("com.example.GuardInterceptor"))
                        .build();
        KekropAnnotationClass guardedMarker =
                new KekropAnnotationClassBuilder("com.example.Guarded")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(intercepts)
                        .build();

        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withThrowable(subForbiddenType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(subForbiddenType)
                                                        .withArgument(
                                                                new StringLiteralExpressionBuilder()
                                                                        .withValue("blocked")
                                                                        .build())
                                                        .build())
                                        .build())
                        .build();
        KekropComplexType interceptorInterfaceType =
                complexType("org.kekrop.web.Interceptor"); // raw: no produced value
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder("com.example.GuardInterceptor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(interceptorInterfaceType)
                        .withMethod(beforeMethod);
        KekropPlainClass interceptorSnapshot = interceptorBuilder.build();
        interceptorBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(interceptorSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        KekropPlainClass guardInterceptor = interceptorBuilder.build();

        // The controller method declares the SUPERTYPE (KekropForbiddenException, 403) — never
        // thrown by
        // the controller's own body — while the interceptor (which DOES throw) declares the SUBTYPE
        // (SubForbidden, 451). Merging naively in controller-then-interceptor order would emit the
        // 403
        // catch first, making the 451 catch unreachable; the fix must order SubForbidden first.
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/"))
                        .withThrowable(forbiddenType)
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.GuardedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("com.example.Guarded"))
                                        .build())
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(subForbidden);
        h.writeAndVerify(guardInterceptor);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.KekropForbiddenException.class);
        h.generate(controller, HttpVerb.GET, guardedMarker);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.GuardedController$GetKekropRegistrar", request);

        assertThat(captured.status)
                .as("the subtype's OWN @StatusCode, never its supertype's")
                .isEqualTo(451);
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("blocked");
    }

    // Pins WEB-HANDLER-ERRORHEADERS-1, WEB-HANDLER-INTERCEPTORS-9.
    @Test
    @DisplayName(
            "an interceptor refusing with the real KekropTooManyRequestsException "
                    + "maps to 429 and writes its own Retry-After response header alongside the ProblemDetails body")
    void interceptorRefusalWithTooManyRequestsWritesRetryAfterHeader(@TempDir Path dir)
            throws Exception {
        KekropComplexType tooManyRequestsType =
                complexType("org.kekrop.web.KekropTooManyRequestsException");
        KekropExpression refusal =
                new NewExpressionBuilder()
                        .withType(tooManyRequestsType)
                        .withArgument(
                                new StringLiteralExpressionBuilder().withValue("slow down").build())
                        .withArgument(
                                new org.kekrop.model.ast.expression.literal.int_
                                                .IntLiteralExpressionBuilder()
                                        .withValue(30)
                                        .build())
                        .build();
        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withThrowable(tooManyRequestsType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(refusal)
                                        .build())
                        .build();
        KekropComplexType interceptorInterfaceType =
                complexType("org.kekrop.web.Interceptor"); // raw: no produced value
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder("com.example.RateLimitInterceptor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(interceptorInterfaceType)
                        .withMethod(beforeMethod);
        KekropPlainClass interceptorSnapshot = interceptorBuilder.build();
        interceptorBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(interceptorSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        KekropPlainClass rateLimitInterceptor = interceptorBuilder.build();

        KekropAnnotation intercepts =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Intercepts"))
                        .withParameter(
                                "value",
                                complexType("java.lang.Class"),
                                complexType("com.example.RateLimitInterceptor"))
                        .build();
        KekropAnnotationClass rateLimitedMarker =
                new KekropAnnotationClassBuilder("com.example.RateLimited")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(intercepts)
                        .build();

        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.RateLimitedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("com.example.RateLimited"))
                                        .build())
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(rateLimitInterceptor);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.KekropTooManyRequestsException.class);
        h.generate(controller, HttpVerb.GET, rateLimitedMarker);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar("com.example.RateLimitedController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(429);
        assertThat(captured.headers).containsEntry("Retry-After", List.of("30"));
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"status\":429")
                .contains("\"code\":\"TOO_MANY_REQUESTS\"")
                .contains("slow down");
    }

    // Pins WEB-HANDLER-ERRORHEADERS-1.
    @Test
    @DisplayName(
            "a route handler method's own thrown KekropTooManyRequestsException "
                    + "maps to 429 and writes its Retry-After header too -- mirroring the interceptor-refusal case, "
                    + "since the generated catch is the SAME either way")
    void routeThrownTooManyRequestsWritesRetryAfterHeader(@TempDir Path dir) throws Exception {
        KekropComplexType tooManyRequestsType =
                complexType("org.kekrop.web.KekropTooManyRequestsException");
        KekropExpression refusal =
                new NewExpressionBuilder()
                        .withType(tooManyRequestsType)
                        .withArgument(
                                new StringLiteralExpressionBuilder().withValue("slow down").build())
                        .withArgument(
                                new org.kekrop.model.ast.expression.literal.int_
                                                .IntLiteralExpressionBuilder()
                                        .withValue(30)
                                        .build())
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/limited"))
                        .withThrowable(tooManyRequestsType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(refusal)
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.RouteRateLimitedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.KekropTooManyRequestsException.class);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/limited", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar(
                        "com.example.RouteRateLimitedController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(429);
        assertThat(captured.headers).containsEntry("Retry-After", List.of("30"));
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"status\":429")
                .contains("\"code\":\"TOO_MANY_REQUESTS\"")
                .contains("slow down");
    }

    // Pins WEB-HANDLER-ERRORHEADERS-3, WEB-HANDLER-DISPATCHER-10.
    @Test
    @DisplayName(
            "a KekropWebException resolving to 500 -- no "
                    + "@StatusCode anywhere in its own chain -- still writes its own attached header, never silently "
                    + "dropped, while the body stays the SAME generic, non-leaking 500 shape RequestDispatchHandler's "
                    + "own blanket fallback already produces")
    void kekropWebExceptionResolvingTo500StillWritesAttachedHeader(@TempDir Path dir)
            throws Exception {
        KekropComplexType kekropWebExceptionType = complexType("org.kekrop.web.KekropWebException");
        KekropMethodParameter messageParam =
                new KekropMethodParameterBuilder("message", complexType(STRING_TYPE_QNAME)).build();
        // Deliberately no @StatusCode/@ErrorCode anywhere on this fixture: resolveStatusCode walks
        // past
        // it, past KekropWebException itself (which carries none either, by design), and returns
        // null --
        // the "unresolvable" half of the fix's own widened skip condition, exercised alongside the
        // ordinary-KekropTooManyRequestsException tests above, which already cover an EXPLICIT
        // status.
        KekropPlainClassBuilder fixtureBuilder =
                new KekropPlainClassBuilder("com.example.UnmappedInternalException")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(kekropWebExceptionType);
        KekropPlainClass fixtureSnapshot = fixtureBuilder.build();
        fixtureBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(fixtureSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(messageParam)
                        .withStatement(
                                new SuperConstructorInvocationBuilder()
                                        .withArgument(paramRef(messageParam))
                                        .build())
                        .build());
        KekropPlainClass unmappedException = fixtureBuilder.build();
        KekropComplexType unmappedExceptionType = complexType(unmappedException.getQName());

        // throw new UnmappedInternalException("this message must never leak").header("X-Debug-Id",
        // "abc123");
        // -- the general mechanism (the user decision) attached via the inherited fluent
        // header(...), never a constructor argument, proving it works on a hand-rolled subclass
        // exactly
        // as it does on the two ready-made exceptions the other dispatcher tests already exercise.
        KekropExpression constructed =
                new NewExpressionBuilder()
                        .withType(unmappedExceptionType)
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue("this message must never leak")
                                        .build())
                        .build();
        KekropExpression withHeader =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(constructed)
                        .withOwnerType(kekropWebExceptionType)
                        .withMethodName("header")
                        .withReturnType(returnTypeOf(kekropWebExceptionType))
                        .withParameterType(complexType(STRING_TYPE_QNAME))
                        .withParameterType(complexType(STRING_TYPE_QNAME))
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue("X-Debug-Id")
                                        .build())
                        .withArgument(
                                new StringLiteralExpressionBuilder().withValue("abc123").build())
                        .build();

        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/boom"))
                        .withThrowable(unmappedExceptionType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(withHeader)
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.UnmappedInternalController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(unmappedException);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.KekropWebException.class);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/boom", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar(
                        "com.example.UnmappedInternalController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(500);
        assertThat(captured.headers).containsEntry("X-Debug-Id", List.of("abc123"));
        String body = new String(captured.body, java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body)
                .as(
                        "the SAME generic, non-leaking 500 body RequestDispatchHandler's own fallback would "
                                + "have produced -- title/detail/code identical, only the header differs")
                .contains("\"status\":500")
                .contains("\"title\":\"Internal Server Error\"")
                .contains("\"code\":\"INTERNAL_ERROR\"")
                .doesNotContain("this message must never leak");
    }

    // Pins WEB-HANDLER-ERRORHEADERS-2.
    @Test
    @DisplayName(
            "an existing error response with no attached header is byte-for-byte "
                    + "unchanged -- no Retry-After/any extra header, and the same ProblemDetails body as before")
    void recognizedExceptionWithNoAttachedHeaderIsUnchanged(@TempDir Path dir) throws Exception {
        KekropPlainClass item = itemDto();
        KekropComplexType notFoundType = complexType("org.kekrop.web.KekropNotFoundException");
        KekropExpression throwable =
                new NewExpressionBuilder()
                        .withType(notFoundType)
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue("no such item")
                                        .build())
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/missing"))
                        .withThrowable(notFoundType)
                        .withStatement(
                                new org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder()
                                        .withExpression(throwable)
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.HeaderlessNotFoundController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.KekropNotFoundException.class);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest("GET", "/missing", Map.of(), Map.of(), Map.of(), Map.of());
        Harness.CapturedResponse captured =
                h.invokeRegistrar(
                        "com.example.HeaderlessNotFoundController$GetKekropRegistrar", request);

        assertThat(captured.status).isEqualTo(404);
        assertThat(captured.headers)
                .as(
                        "a KekropWebException with no attached header writes no header of its own -- only "
                                + "the ordinary Content-Type writeProblem(...) always sets")
                .containsOnlyKeys("Content-Type");
        assertThat(new String(captured.body, java.nio.charset.StandardCharsets.UTF_8))
                .contains("\"status\":404")
                .contains("\"code\":\"NOT_FOUND\"")
                .contains("no such item");
    }

    // === fact-corpus coverage: rules of docs/kekrop-web-handler no test pinned before ======

    /** A public static route method answering the string {@code "ok"} — so a 200 proves it was reached. */
    @NotNull
    private static KekropPlainMethodBuilder okRouteMethod(
            @NotNull String name, @NotNull String verbQName, @NotNull String path) {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(complexType(STRING_TYPE_QNAME))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withOwnClass(dummyOwner())
                .withAnnotation(verbAnnotation(verbQName, path))
                .withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        new StringLiteralExpressionBuilder()
                                                .withValue("ok")
                                                .build())
                                .build());
    }

    /** A JSON {@code @Body} DTO: a public {@code String} field and a no-argument constructor. */
    @NotNull
    private static KekropPlainClass noteDto() {
        KekropClassField textField =
                new KekropClassFieldBuilder()
                        .withName("text")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withType(complexType(STRING_TYPE_QNAME))
                        .build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder("com.example.Note")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(textField);
        KekropPlainClass snapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        return builder.build();
    }

    /** A {@code RuntimeException} subclass carrying no {@code @StatusCode} and no {@code @ErrorCode}. */
    @NotNull
    private static KekropPlainClass bareException(@NotNull String qName) {
        KekropMethodParameter messageParam =
                new KekropMethodParameterBuilder("message", complexType(STRING_TYPE_QNAME)).build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType("java.lang.RuntimeException"));
        KekropPlainClass snapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(messageParam)
                        .withStatement(
                                new SuperConstructorInvocationBuilder()
                                        .withArgument(paramRef(messageParam))
                                        .build())
                        .build());
        return builder.build();
    }

    @NotNull
    private static ClassModel classModelOf(@NotNull Path dir, @NotNull String qName)
            throws Exception {
        return ClassFile.of()
                .parse(Files.readAllBytes(dir.resolve(qName.replace('.', '/') + ".class")));
    }

    @NotNull
    private static MethodModel methodNamed(@NotNull ClassModel model, @NotNull String name) {
        return model.methods().stream()
                .filter(m -> m.methodName().stringValue().equals(name))
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError(
                                "no method " + name + " in " + model.thisClass().asInternalName()));
    }

    /** The code elements (instructions, labels, exception-table entries) of {@code method}. */
    @NotNull
    private static CodeModel codeOf(@NotNull MethodModel method) {
        return method.code()
                .orElseThrow(() ->
                        new AssertionError("no code in " + method.methodName().stringValue()));
    }

    /** The invocation instructions of {@code method}, in emission order. */
    @NotNull
    private static List<InvokeInstruction> invocationsOf(@NotNull MethodModel method) {
        List<InvokeInstruction> calls = new ArrayList<>();
        for (CodeElement element : codeOf(method)) {
            if (element instanceof InvokeInstruction call) {
                calls.add(call);
            }
        }
        return calls;
    }

    /** The caught types (internal names) of {@code method}'s exception table, in table order; a catch-any is skipped. */
    @NotNull
    private static List<String> catchTypesIn(@NotNull MethodModel method) {
        return codeOf(method).exceptionHandlers().stream()
                .flatMap(handler -> handler.catchType().stream())
                .map(ClassEntry::asInternalName)
                .toList();
    }

    /** The caught exception types of the generated dispatcher's {@code handle}, in catch order. */
    @NotNull
    private static List<String> catchTypesOf(@NotNull Path dir, @NotNull String dispatcherQName)
            throws Exception {
        return catchTypesIn(methodNamed(classModelOf(dir, dispatcherQName), "handle")).stream()
                .map(type -> type.replace('/', '.'))
                .toList();
    }

    // Pins WEB-HANDLER-DISPATCHER-1, WEB-HANDLER-DISPATCHER-2.
    @Test
    @DisplayName(
            "each route method gets its own dispatcher and each controller+verb one registrar, all implementing "
                    + "the runtime interface directly; the dispatcher calls the static method with no reflection and no new")
    void
            registrarAndDispatchersImplementTheRuntimeInterfacesDirectlyAndCallTheStaticMethodsDirectly(
                    @TempDir Path dir) throws Exception {
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.ShapeController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(okRouteMethod("first", "org.kekrop.web.Get", "/first").build())
                        .withMethod(
                                okRouteMethod("second", "org.kekrop.web.Get", "/second").build())
                        .build();
        Harness h = new Harness(dir);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Class<?> registrar =
                Class.forName("com.example.ShapeController$GetKekropRegistrar", true, h.loader);
        assertThat(registrar.getSuperclass()).isEqualTo(Object.class);
        assertThat(registrar.getInterfaces())
                .extracting(Class::getName)
                .containsExactly("org.kekrop.web.core.server.KekropWebRouteRegistrar");
        for (String method : List.of("first", "second")) {
            String dispatcherQName = "com.example.ShapeController$GetKekropDispatcher$" + method;
            Class<?> dispatcher = Class.forName(dispatcherQName, true, h.loader);
            assertThat(dispatcher.getSuperclass()).isEqualTo(Object.class);
            assertThat(dispatcher.getInterfaces())
                    .extracting(Class::getName)
                    .containsExactly("org.kekrop.web.core.server.KekropWebHandler");

            MethodModel handle = methodNamed(classModelOf(dir, dispatcherQName), "handle");
            List<InvokeInstruction> calls = invocationsOf(handle);
            List<String> instantiated = new ArrayList<>();
            for (CodeElement insn : codeOf(handle)) {
                if (insn instanceof NewObjectInstruction create) {
                    instantiated.add(create.className().asInternalName());
                }
            }
            assertThat(calls)
                    .anySatisfy(call -> {
                        assertThat(call.opcode()).isEqualTo(Opcode.INVOKESTATIC);
                        assertThat(call.owner().asInternalName())
                                .isEqualTo("com/example/ShapeController");
                        assertThat(call.name().stringValue()).isEqualTo(method);
                    });
            assertThat(calls)
                    .noneMatch(call ->
                            call.owner().asInternalName().startsWith("java/lang/reflect")
                                    || call.owner().asInternalName().equals("java/lang/Class"));
            assertThat(instantiated).doesNotContain("com/example/ShapeController");
        }
        for (String path : List.of("/first", "/second")) {
            Harness.CapturedResponse captured =
                    h.invokeRegistrar(
                            "com.example.ShapeController$GetKekropRegistrar",
                            h.newRequest("GET", path, Map.of(), Map.of(), Map.of(), Map.of()));
            assertThat(captured.status).isEqualTo(200);
        }
    }

    // Pins WEB-HANDLER-CLASSPATH-6, WEB-HANDLER-CLASSPATH-7, WEB-HANDLER-HANDLERS-1.
    @Test
    @DisplayName(
            "a verb handler runs the dispatcher generator before the OpenAPI generator, never edits the controller "
                    + "and registers no META-INF/services resource")
    void aVerbHandlerGeneratesBesideTheControllerAndRegistersNoServicesFile() {
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.UntouchedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(okRouteMethod("ping", "org.kekrop.web.Get", "/ping").build())
                        .build();
        FakeContext ctx = new FakeContext(controller);

        new GetDispatcherHandler().handle(ctx);

        assertThat(ctx.events).first().asString().startsWith("class:");
        assertThat(ctx.events)
                .contains(
                        "class:com.example.UntouchedController$GetKekropRegistrar",
                        "class:com.example.UntouchedController$GetKekropDispatcher$ping");
        int lastClass = -1;
        int firstResource = Integer.MAX_VALUE;
        for (int i = 0; i < ctx.events.size(); i++) {
            if (ctx.events.get(i).startsWith("class:")) {
                lastClass = i;
            } else if (ctx.events.get(i).startsWith("resource:")
                    && firstResource == Integer.MAX_VALUE) {
                firstResource = i;
            }
        }
        assertThat(firstResource)
                .as("the OpenAPI fragment is registered")
                .isLessThan(Integer.MAX_VALUE);
        assertThat(lastClass)
                .as("every class is created before the OpenAPI fragment")
                .isLessThan(firstResource);
        assertThat(ctx.events).noneMatch(event -> event.startsWith("edit:"));
        assertThat(ctx.events).noneMatch(event -> event.contains("META-INF/services"));
        assertThat(ctx.events)
                .filteredOn(event -> event.startsWith("resource:"))
                .allMatch(event -> event.startsWith("resource:META-INF/kekrop/openapi/"));
    }

    // Pins WEB-HANDLER-ERRORCODES-6, WEB-HANDLER-DISPATCHER-10, WEB-HANDLER-DISPATCHER-11.
    @Test
    @DisplayName(
            "a route binding a query group and a JSON body catches the parse failures first, then its recognised "
                    + "throwables, then the automatic bad request; a plain exception resolving to 500 or to nothing gets no catch")
    void parseFailureCatchesComeFirstAndAPlainFiveHundredGetsNoCatch(@TempDir Path dir)
            throws Exception {
        KekropInterface query =
                groupInterface(
                        "com.example.CatchQuery",
                        "org.kekrop.web.QueryGroup",
                        member("count", intType(), "org.kekrop.web.Query", false));
        KekropPlainClass note = noteDto();
        KekropPlainClass plain500 =
                customStatusException("com.example.Plain500Exception", 500, null);
        KekropPlainClass bare = bareException("com.example.BareException");
        KekropPlainClass web500 =
                violationCarryingException("com.example.Web500Exception", 500, null, "X");
        KekropPlainClass plain409 =
                customStatusException("com.example.Plain409Exception", 409, null);
        KekropPlainMethod handle =
                okRouteMethod("handle", "org.kekrop.web.Post", "/notes")
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "query", complexType(query.getQName()))
                                        .build())
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "body", complexType(note.getQName()))
                                        .withAnnotation(annotation("org.kekrop.web.Body"))
                                        .build())
                        .withThrowable(complexType(plain500.getQName()))
                        .withThrowable(complexType(bare.getQName()))
                        .withThrowable(complexType(web500.getQName()))
                        .withThrowable(complexType(plain409.getQName()))
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.CatchController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(handle)
                        .build();
        Harness h = new Harness(dir);
        for (KekropClass<?> model :
                List.of(query, note, plain500, bare, web500, plain409, controller)) {
            h.writeAndVerify(model);
        }
        h.generateGroupImplViaHandler(query);
        h.generate(controller, HttpVerb.POST, query);
        h.buildWriteAndVerifyGenerated();

        List<String> types =
                catchTypesOf(dir, "com.example.CatchController$PostKekropDispatcher$handle");

        assertThat(types).hasSizeGreaterThanOrEqualTo(5);
        assertThat(types.get(0)).isEqualTo("org.kekrop.web.core.parse.KekropValueParseException");
        assertThat(types.get(1)).isEqualTo("org.kekrop.web.core.json.KekropJsonParseException");
        assertThat(types.getLast()).isEqualTo("org.kekrop.web.KekropBadRequestException");
        assertThat(types.subList(2, types.size() - 1))
                .containsExactlyInAnyOrder(
                        "com.example.Web500Exception", "com.example.Plain409Exception");
        assertThat(types)
                .doesNotContain("com.example.Plain500Exception", "com.example.BareException");
    }

    // Pins WEB-HANDLER-DISPATCHER-11.
    @Test
    @DisplayName("a route binding nothing and declaring nothing has no try/catch at all")
    void aRouteBindingNothingAndDeclaringNothingHasNoCatchClause(@TempDir Path dir)
            throws Exception {
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.NoCatchController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(okRouteMethod("handle", "org.kekrop.web.Get", "/plain").build())
                        .build();
        Harness h = new Harness(dir);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();

        assertThat(catchTypesOf(dir, "com.example.NoCatchController$GetKekropDispatcher$handle"))
                .isEmpty();
    }

    // Pins WEB-HANDLER-DISPATCHER-11, WEB-HANDLER-ERRORCODES-6.
    @Test
    @DisplayName(
            "a route declaring KekropBadRequestException and KekropJsonParseException itself gets each catch "
                    + "exactly once, not an automatic duplicate")
    void declaredBadRequestAndJsonParseAreCaughtOnceEach(@TempDir Path dir) throws Exception {
        KekropPlainClass note = noteDto();
        KekropPlainMethod handle =
                okRouteMethod("handle", "org.kekrop.web.Post", "/notes")
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "body", complexType(note.getQName()))
                                        .withAnnotation(annotation("org.kekrop.web.Body"))
                                        .build())
                        .withThrowable(complexType("org.kekrop.web.KekropBadRequestException"))
                        .withThrowable(
                                complexType("org.kekrop.web.core.json.KekropJsonParseException"))
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.DeclaredBadRequestController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(handle)
                        .build();
        Harness h = new Harness(dir);
        h.writeAndVerify(note);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.KekropWebException.class);
        h.addRealClassToUniverse(org.kekrop.web.KekropBadRequestException.class);
        h.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        h.generate(controller, HttpVerb.POST);
        h.buildWriteAndVerifyGenerated();

        assertThat(
                        catchTypesOf(
                                dir,
                                "com.example.DeclaredBadRequestController$PostKekropDispatcher$handle"))
                .containsExactly(
                        "org.kekrop.web.core.json.KekropJsonParseException",
                        "org.kekrop.web.KekropBadRequestException");
    }

    // Pins WEB-HANDLER-ERRORCODES-6, WEB-HANDLER-MULTIPART-2, WEB-CORE-METRICS-5.
    @Test
    @DisplayName(
            "a multipart route catches the multipart parse failure first, then the automatic bad request and 415, and never 413")
    void aMultipartRouteCatchesItsTwoFailureKindsAfterTheParseFailure(@TempDir Path dir)
            throws Exception {
        UploadRoute route = buildUploadRoute(NoteNullability.UNANNOTATED);
        Harness h = new Harness(dir);
        h.writeAndVerify(route.upload());
        h.writeAndVerify(route.uploadResult());
        h.writeAndVerify(route.controller());
        h.generate(route.controller(), HttpVerb.POST);
        h.buildWriteAndVerifyGenerated();

        assertThat(catchTypesOf(dir, "com.example.UploadController$PostKekropDispatcher$upload"))
                .containsExactly(
                        "org.kekrop.web.core.multipart.KekropMultipartParseException",
                        "org.kekrop.web.KekropBadRequestException",
                        "org.kekrop.web.core.multipart.KekropUnsupportedMediaTypeException");
    }

    // Pins WEB-HANDLER-INTERCEPTORS-10, WEB-HANDLER-DISPATCHER-11.
    @Test
    @DisplayName(
            "a throwable declared by both the route and its interceptor gets one catch clause, and the interceptor's "
                    + "own group makes the automatic bad request catch fire although the route binds nothing")
    void
            aThrowableDeclaredByRouteAndInterceptorIsCaughtOnceAndAnInterceptorGroupTriggersTheBadRequestCatch(
                    @TempDir Path dir) throws Exception {
        KekropInterface query =
                groupInterface(
                        "com.example.DupQuery",
                        "org.kekrop.web.QueryGroup",
                        member("count", intType(), "org.kekrop.web.Query", false));
        KekropPlainClass dupException =
                customStatusException("com.example.DupNotFoundException", 404, null);
        KekropComplexType dupType = complexType(dupException.getQName());
        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withParameter(
                                new KekropMethodParameterBuilder("q", complexType(query.getQName()))
                                        .build())
                        .withThrowable(dupType)
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder("com.example.DupInterceptor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(complexType("org.kekrop.web.Interceptor"))
                        .withMethod(beforeMethod);
        KekropPlainClass interceptorSnapshot = interceptorBuilder.build();
        interceptorBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(interceptorSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        KekropPlainClass interceptor = interceptorBuilder.build();
        KekropAnnotationClass marker =
                new KekropAnnotationClassBuilder("com.example.DupGuard")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.Intercepts"))
                                        .withParameter(
                                                "value",
                                                complexType("java.lang.Class"),
                                                complexType("com.example.DupInterceptor"))
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.DupController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("com.example.DupGuard"))
                                        .build())
                        .withMethod(
                                okRouteMethod("handle", "org.kekrop.web.Get", "/dup")
                                        .withThrowable(dupType)
                                        .build())
                        .build();
        Harness h = new Harness(dir);
        h.writeAndVerify(query);
        h.writeAndVerify(dupException);
        h.writeAndVerify(interceptor);
        h.writeAndVerify(controller);
        h.generateGroupImplViaHandler(query);
        h.generate(controller, HttpVerb.GET, marker, query);
        h.buildWriteAndVerifyGenerated();

        List<String> types =
                catchTypesOf(dir, "com.example.DupController$GetKekropDispatcher$handle");

        assertThat(types)
                .containsExactly(
                        "org.kekrop.web.core.parse.KekropValueParseException",
                        "com.example.DupNotFoundException",
                        "org.kekrop.web.KekropBadRequestException");
    }

    // Pins WEB-HANDLER-INTERCEPTORS-13.
    @Test
    @DisplayName(
            "BUILD ERROR: an interceptor's before method declaring a parameter that carries an interceptor marker")
    void aBeforeMethodCannotDeclareAnInterceptorMarkerParameter() {
        KekropAnnotationClass innerMarker =
                new KekropAnnotationClassBuilder("com.example.InnerMarker")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.Intercepts"))
                                        .withParameter(
                                                "value",
                                                complexType("java.lang.Class"),
                                                complexType("com.example.InnerInterceptor"))
                                        .build())
                        .build();
        KekropAnnotationClass outerMarker =
                new KekropAnnotationClassBuilder("com.example.OuterMarker")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.Intercepts"))
                                        .withParameter(
                                                "value",
                                                complexType("java.lang.Class"),
                                                complexType("com.example.OuterInterceptor"))
                                        .build())
                        .build();
        KekropPlainClass innerInterceptor =
                new KekropPlainClassBuilder("com.example.InnerInterceptor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(complexType("org.kekrop.web.Interceptor"))
                        .withMethod(
                                new KekropPlainMethodBuilder("before")
                                        .withReturnType(complexType(STRING_TYPE_QNAME))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .build();
        KekropPlainClass outerInterceptor =
                new KekropPlainClassBuilder("com.example.OuterInterceptor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(complexType("org.kekrop.web.Interceptor"))
                        .withMethod(
                                new KekropPlainMethodBuilder("before")
                                        .withReturnType(voidType())
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .withParameter(
                                                new KekropMethodParameterBuilder(
                                                                "nested",
                                                                complexType(STRING_TYPE_QNAME))
                                                        .withAnnotation(
                                                                annotation(
                                                                        "com.example.InnerMarker"))
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.NestedMarkerController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.OuterMarker"))
                        .withMethod(
                                okRouteMethod("handle", "org.kekrop.web.Get", "/nested").build())
                        .build();
        FakeContext ctx =
                new FakeContext(
                        controller, innerMarker, outerMarker, innerInterceptor, outerInterceptor);

        assertThatThrownBy(() -> DispatcherGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.OuterInterceptor#before()")
                .hasMessageContaining("cannot itself carry an interceptor marker");
    }

    // Pins WEB-HANDLER-PAGEQUERY-2.
    @Test
    @DisplayName(
            "a PageQuery bound by an interceptor's before is validated as members only: no range check on page and "
                    + "size, but a size that is not a number is still an INVALID_VALUE")
    void aPageQueryBoundByAnInterceptorIsNotRangeChecked(@TempDir Path dir) throws Exception {
        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "page", complexType("org.kekrop.web.PageQuery"))
                                        .build())
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder("com.example.PagingInterceptor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(complexType("org.kekrop.web.Interceptor"))
                        .withMethod(beforeMethod);
        KekropPlainClass interceptorSnapshot = interceptorBuilder.build();
        interceptorBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(interceptorSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        KekropPlainClass interceptor = interceptorBuilder.build();
        KekropAnnotationClass marker =
                new KekropAnnotationClassBuilder("com.example.Paged")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.Intercepts"))
                                        .withParameter(
                                                "value",
                                                complexType("java.lang.Class"),
                                                complexType("com.example.PagingInterceptor"))
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.PagedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.Paged"))
                        .withMethod(okRouteMethod("handle", "org.kekrop.web.Get", "/paged").build())
                        .build();
        Harness h = new Harness(dir);
        h.addRealClassToUniverse(org.kekrop.web.PageQuery.class);
        h.markAsLibrary("org.kekrop.web.PageQuery");
        h.writeAndVerify(interceptor);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET, marker);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        String registrar = "com.example.PagedController$GetKekropRegistrar";

        Harness.CapturedResponse outOfRange =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "GET",
                                "/paged",
                                Map.of(),
                                Map.of("size", List.of("0"), "page", List.of("-1")),
                                Map.of(),
                                Map.of()));
        Harness.CapturedResponse notANumber =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "GET",
                                "/paged",
                                Map.of(),
                                Map.of("size", List.of("abc")),
                                Map.of(),
                                Map.of()));

        assertThat(outOfRange.status)
                .as("the range check applies to the route method's own parameters only")
                .isEqualTo(200);
        assertThat(notANumber.status).isEqualTo(422);
        assertThat(errorsOf(bodyOf(notANumber)))
                .containsExactly(Map.of("code", "INVALID_VALUE", "field", "size", "in", "query"));
    }

    /** A body stream that counts how often the dispatcher read from it. */
    private static final class CountingBody extends InputStream {

        private final ByteArrayInputStream source;
        int reads;

        CountingBody(byte @NotNull [] content) {
            this.source = new ByteArrayInputStream(content);
        }

        @Override
        public int read() {
            reads++;
            return source.read();
        }

        @Override
        public int read(byte @NotNull [] buffer, int off, int len) {
            reads++;
            return source.read(buffer, off, len);
        }
    }

    // Pins WEB-HANDLER-DISPATCHER-14.
    @Test
    @DisplayName(
            "a JSON @Body without an application/json Content-Type answers 415 UNSUPPORTED_MEDIA_TYPE before "
                    + "the body is read and without running the route; a parameterised or differently cased "
                    + "application/json passes")
    void jsonBodyContentTypeGateAnswers415BeforeTheBodyIsRead(@TempDir Path dir) throws Exception {
        KekropPlainClass note = noteDto();
        KekropPlainMethod handle =
                okRouteMethod("handle", "org.kekrop.web.Post", "/notes")
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "body", complexType(note.getQName()))
                                        .withAnnotation(annotation("org.kekrop.web.Body"))
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.GateController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(handle)
                        .build();
        Harness h = new Harness(dir);
        h.writeAndVerify(note);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        h.generate(controller, HttpVerb.POST);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        String registrar = "com.example.GateController$PostKekropRegistrar";
        byte[] valid = "{\"text\":\"hi\"}".getBytes(StandardCharsets.UTF_8);
        CountingBody missingBody = new CountingBody(valid);
        CountingBody textBody = new CountingBody(valid);

        Harness.CapturedResponse missing =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "POST",
                                "/notes",
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                Map.of(),
                                missingBody));
        Harness.CapturedResponse wrongType =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "POST",
                                "/notes",
                                Map.of(),
                                Map.of(),
                                Map.of("content-type", List.of("text/plain")),
                                Map.of(),
                                textBody));
        Harness.CapturedResponse withCharset =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "POST",
                                "/notes",
                                Map.of(),
                                Map.of(),
                                Map.of("content-type", List.of("application/json; charset=UTF-8")),
                                Map.of(),
                                valid));
        Harness.CapturedResponse upperCase =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "POST",
                                "/notes",
                                Map.of(),
                                Map.of(),
                                Map.of("content-type", List.of("Application/JSON")),
                                Map.of(),
                                valid));

        for (Harness.CapturedResponse refused : List.of(missing, wrongType)) {
            assertThat(refused.status).isEqualTo(415);
            assertThat(bodyOf(refused).get("code")).isEqualTo("UNSUPPORTED_MEDIA_TYPE");
            assertThat(bodyOf(refused).get("detail"))
                    .isEqualTo("The request body's Content-Type must be application/json.");
        }
        assertThat(missingBody.reads)
                .as("the body of a request with no Content-Type is never read")
                .isZero();
        assertThat(textBody.reads).as("the body of a text/plain request is never read").isZero();
        assertThat(withCharset.status).isEqualTo(200);
        assertThat(upperCase.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-ERRORCODES-7, WEB-HANDLER-VALIDATION-3, WEB-HANDLER-ERRORCODES-6.
    @Test
    @DisplayName(
            "a malformed JSON body answers 400 MALFORMED_REQUEST, and a route's own violation in the same request "
                    + "is reported first, as a 422, before the body is parsed")
    void malformedJsonBodyAnswersMalformedRequestAfterTheRoutesOwnValidation(@TempDir Path dir)
            throws Exception {
        KekropInterface query =
                groupInterface(
                        "com.example.BodyQuery",
                        "org.kekrop.web.QueryGroup",
                        member("count", intType(), "org.kekrop.web.Query", false));
        KekropPlainClass note = noteDto();
        KekropPlainMethod handle =
                okRouteMethod("handle", "org.kekrop.web.Post", "/notes")
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "query", complexType(query.getQName()))
                                        .build())
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "body", complexType(note.getQName()))
                                        .withAnnotation(annotation("org.kekrop.web.Body"))
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.BodyController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(handle)
                        .build();
        Harness h = new Harness(dir);
        h.writeAndVerify(query);
        h.writeAndVerify(note);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        h.generateGroupImplViaHandler(query);
        h.generate(controller, HttpVerb.POST, query);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        String registrar = "com.example.BodyController$PostKekropRegistrar";
        byte[] malformed = "{ this is not json".getBytes(StandardCharsets.UTF_8);
        Map<String, List<String>> json = Map.of("content-type", List.of("application/json"));

        Harness.CapturedResponse malformedBody =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "POST",
                                "/notes",
                                Map.of(),
                                Map.of("count", List.of("1")),
                                json,
                                Map.of(),
                                malformed));
        Harness.CapturedResponse badQueryAndBody =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "POST",
                                "/notes",
                                Map.of(),
                                Map.of("count", List.of("x")),
                                json,
                                Map.of(),
                                malformed));
        Harness.CapturedResponse wellFormed =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest(
                                "POST",
                                "/notes",
                                Map.of(),
                                Map.of("count", List.of("1")),
                                json,
                                Map.of(),
                                "{\"text\":\"hi\"}".getBytes(StandardCharsets.UTF_8)));

        assertThat(malformedBody.status).isEqualTo(400);
        assertThat(bodyOf(malformedBody).get("code")).isEqualTo("MALFORMED_REQUEST");
        assertThat(badQueryAndBody.status).isEqualTo(422);
        assertThat(bodyOf(badQueryAndBody).get("code")).isEqualTo("INVALID_PARAMETER");
        assertThat(wellFormed.status).isEqualTo(200);
    }

    // === JSON body required-member validation (WEB-HANDLER-BODYVALIDATION-*)
    // ===================================

    private static final String SIGNUP_QNAME = "com.example.Signup";

    /** The Oracle's body: {@code Signup} with a primitive, a {@code @Nullable} member, a nested DTO and a list of DTOs. */
    @NotNull
    private static Map<String, String> signupSources() {
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        sources.put(
                SIGNUP_QNAME,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.jetbrains.annotations.Nullable;
                public record Signup(@NotNull String email, int age, @Nullable String nickname,
                                     @NotNull Address address, @NotNull java.util.List<Item> items) {
                }
                """);
        sources.put(
                "com.example.Address",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Address(@NotNull String city) {
                }
                """);
        sources.put(
                "com.example.Item",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Item(@NotNull String name) {
                }
                """);
        return sources;
    }

    private static final String SIGNUP_VALID_JSON =
            "{\"email\":\"a@b.c\",\"age\":0,\"address\":{\"city\":\"Oslo\"},\"items\":[{\"name\":\"a\"}]}";

    private record JsonBodyRoute(@NotNull Harness harness, @NotNull String registrar) {}

    /**
     * Compiles every record of {@code sources} together with the real {@code javac} into {@code dir}
     * and reads each back through {@link BytecodeMapper}, keyed by binary name.
     */
    @NotNull
    static Map<String, KekropClass<?>> compileRecordsIntoDir(
            @NotNull Path dir, @NotNull Map<String, String> sources) throws Exception {
        if (sources.isEmpty()) {
            return Map.of();
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler)
                .as("system Java compiler (the test JVM must be a JDK, not a JRE)")
                .isNotNull();
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            fileManager.setLocation(StandardLocation.CLASS_OUTPUT, List.of(dir.toFile()));
            StringWriter diagnostics = new StringWriter();
            List<JavaFileObject> files = new ArrayList<>();
            for (Map.Entry<String, String> source : sources.entrySet()) {
                files.add(new RecordFixtureSource(source.getKey(), source.getValue()));
            }
            boolean succeeded =
                    compiler.getTask(
                                    diagnostics,
                                    fileManager,
                                    null,
                                    List.of("--release", "21"),
                                    null,
                                    files)
                            .call();
            assertThat(succeeded).as("javac compiled the body fixtures%n%s", diagnostics).isTrue();
        }
        Map<String, KekropClass<?>> records = new java.util.LinkedHashMap<>();
        for (String binaryName : sources.keySet()) {
            KekropClass<?> model =
                    new BytecodeMapper()
                            .read(
                                    Files.readAllBytes(
                                            dir.resolve(binaryName.replace('.', '/') + ".class")));
            assertThat(model).as("%s reads back", binaryName).isNotNull();
            records.put(binaryName, model);
        }
        return records;
    }

    /**
     * Builds, generates, verifies (through the harness's {@code BytecodeAssertions}) and loads a
     * {@code POST /body} route over {@code bodyType}, optionally preceded by a query group with one
     * mandatory {@code int count} member. The route answers {@code "ok"} — a 200 proves it was reached
     * — or, with {@code echoAccessor}, the String accessor of the body it received.
     */
    @NotNull
    private static JsonBodyRoute jsonBodyRoute(
            @NotNull Path dir,
            @NotNull String controllerName,
            @NotNull Map<String, String> sources,
            @NotNull KekropType bodyType,
            boolean withQuery,
            @Nullable String echoAccessor)
            throws Exception {
        Map<String, KekropClass<?>> records = compileRecordsIntoDir(dir, sources);
        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", bodyType)
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropExpression result =
                echoAccessor == null
                        ? new StringLiteralExpressionBuilder().withValue("ok").build()
                        : new ExternalMethodInvocationExpressionBuilder()
                                .withTarget(paramRef(bodyParam))
                                .withOwnerType(complexType(bodyType.getName()))
                                .withMethodName(echoAccessor)
                                .withReturnType(returnTypeOf(complexType(STRING_TYPE_QNAME)))
                                .build();
        KekropPlainMethodBuilder route =
                new KekropPlainMethodBuilder("handle")
                        .withReturnType(complexType(STRING_TYPE_QNAME))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/body"));
        KekropInterface query = null;
        if (withQuery) {
            query =
                    groupInterface(
                            "com.example." + controllerName + "Query",
                            "org.kekrop.web.QueryGroup",
                            member("count", intType(), "org.kekrop.web.Query", false));
            route.withParameter(
                    new KekropMethodParameterBuilder("query", complexType(query.getQName()))
                            .build());
        }
        route.withParameter(bodyParam)
                .withStatement(new ReturnStatementBuilder().withExpression(result).build());
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example." + controllerName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(route.build())
                        .build();

        Harness h = new Harness(dir);
        List<KekropClass<?>> neighbors = new ArrayList<>(records.values());
        if (query != null) {
            h.writeAndVerify(query);
            neighbors.add(query);
        }
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        if (query != null) {
            h.generateGroupImplViaHandler(query);
        }
        h.generate(controller, HttpVerb.POST, neighbors.toArray(new KekropClass<?>[0]));
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        return new JsonBodyRoute(h, "com.example." + controllerName + "$PostKekropRegistrar");
    }

    @NotNull
    private static Harness.CapturedResponse postJsonBody(
            @NotNull JsonBodyRoute route, @NotNull String json) throws Exception {
        return postJsonBody(route, Map.of(), json);
    }

    @NotNull
    private static Harness.CapturedResponse postJsonBody(
            @NotNull JsonBodyRoute route,
            @NotNull Map<String, List<String>> query,
            @NotNull String json)
            throws Exception {
        return route.harness()
                .invokeRegistrar(
                        route.registrar(),
                        route.harness()
                                .newRequest(
                                        "POST",
                                        "/body",
                                        Map.of(),
                                        query,
                                        Map.of("content-type", List.of("application/json")),
                                        Map.of(),
                                        json.getBytes(StandardCharsets.UTF_8)));
    }

    /** Asserts one 422 INVALID_BODY answer whose entries are exactly {@code fields}, each REQUIRED with no in/allowed. */
    private static void assertInvalidBody(
            @NotNull Harness.CapturedResponse response, @NotNull String... fields)
            throws Exception {
        assertThat(response.status).isEqualTo(422);
        Map<String, Object> body = bodyOf(response);
        assertThat(body.get("code")).isEqualTo("INVALID_BODY");
        List<Map<String, Object>> errors = errorsOf(body);
        assertThat(errors)
                .extracting(e -> (String) e.get("field"))
                .containsExactlyInAnyOrder(fields);
        assertThat(errors)
                .allSatisfy(e -> {
                    assertThat(e.get("code")).isEqualTo("REQUIRED");
                    assertThat(e).doesNotContainKey("in").doesNotContainKey("allowed");
                });
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-2,
    // WEB-HANDLER-BODYVALIDATION-3, WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "the Oracle body: a missing reference member, a missing primitive, a nested DTO member and a list "
                    + "element member are all reported together as one 422 INVALID_BODY by path, and the route is not reached")
    void bodyMissingRequiredMembersAnswersOneInvalidBodyWithEveryPath(@TempDir Path dir)
            throws Exception {
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "SignupOracleController",
                        signupSources(),
                        complexType(SIGNUP_QNAME),
                        false,
                        null);

        Harness.CapturedResponse response =
                postJsonBody(route, "{\"address\":{},\"items\":[{\"name\":\"a\"},{}]}");

        assertInvalidBody(response, "email", "age", "address.city", "items.1.name");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "an explicit null for a required member is reported like an absent one, and only that member")
    void explicitNullRequiredMemberIsReported(@TempDir Path dir) throws Exception {
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "SignupNullController",
                        signupSources(),
                        complexType(SIGNUP_QNAME),
                        false,
                        null);

        Harness.CapturedResponse response =
                postJsonBody(
                        route,
                        "{\"email\":null,\"age\":3,\"address\":{\"city\":\"Oslo\"},\"items\":[]}");

        assertInvalidBody(response, "email");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-2,
    // WEB-HANDLER-BODYVALIDATION-6.
    @Test
    @DisplayName(
            "a full valid body (an explicit primitive 0, the @Nullable nickname absent or null) reaches the "
                    + "route method unchanged")
    void validBodyReachesTheRouteUnchanged(@TempDir Path dir) throws Exception {
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "SignupValidController",
                        signupSources(),
                        complexType(SIGNUP_QNAME),
                        false,
                        "email");

        Harness.CapturedResponse nicknameAbsent = postJsonBody(route, SIGNUP_VALID_JSON);
        Harness.CapturedResponse nicknameNull =
                postJsonBody(
                        route,
                        "{\"email\":\"n@b.c\",\"age\":7,\"nickname\":null,\"address\":{\"city\":\"Oslo\"},\"items\":[]}");

        assertThat(nicknameAbsent.status).isEqualTo(200);
        assertThat(new String(nicknameAbsent.body, StandardCharsets.UTF_8)).isEqualTo("\"a@b.c\"");
        assertThat(nicknameNull.status).isEqualTo(200);
        assertThat(new String(nicknameNull.body, StandardCharsets.UTF_8)).isEqualTo("\"n@b.c\"");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a @JsonProperty-renamed required member (reference and primitive) that is present is never "
                    + "reported missing")
    void renamedRequiredMembersThatArePresentAreNotReported(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Renamed",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonProperty;
                        import org.jetbrains.annotations.NotNull;
                        public record Renamed(@NotNull @JsonProperty("user_name") String userName,
                                              @JsonProperty("visit_count") int visitCount) {
                        }
                        """);
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "RenamedController",
                        sources,
                        complexType("com.example.Renamed"),
                        false,
                        "userName");

        Harness.CapturedResponse present =
                postJsonBody(route, "{\"user_name\":\"u\",\"visit_count\":0}");

        assertThat(present.status).isEqualTo(200);
        assertThat(new String(present.body, StandardCharsets.UTF_8)).isEqualTo("\"u\"");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-BODYVALIDATION-4,
    // WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a @JsonProperty-renamed required member that is absent is reported, and the other present "
                    + "member is not")
    void renamedRequiredMemberThatIsAbsentIsReported(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.RenamedAbsent",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonProperty;
                        import org.jetbrains.annotations.NotNull;
                        public record RenamedAbsent(@NotNull @JsonProperty("user_name") String userName, @NotNull String plain) {
                        }
                        """);
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "RenamedAbsentController",
                        sources,
                        complexType("com.example.RenamedAbsent"),
                        false,
                        null);

        Harness.CapturedResponse response = postJsonBody(route, "{\"plain\":\"p\"}");

        assertThat(response.status).isEqualTo(422);
        assertThat(bodyOf(response).get("code")).isEqualTo("INVALID_BODY");
        assertThat(errorsOf(bodyOf(response))).hasSize(1);
        assertThat(errorsOf(bodyOf(response)).getFirst().get("code")).isEqualTo("REQUIRED");
        assertThat((String) errorsOf(bodyOf(response)).getFirst().get("field"))
                .isEqualTo("userName");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-3,
    // WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "a List<String> body is validated per element: a null element reports its index as the path; "
                    + "a list without null elements reaches the route")
    void stringListBodyReportsANullElementByIndex(@TempDir Path dir) throws Exception {
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "StringListController",
                        Map.of(),
                        parameterizedType("java.util.List", complexType(STRING_TYPE_QNAME)),
                        false,
                        null);

        Harness.CapturedResponse withNull = postJsonBody(route, "[\"a\",null,\"c\"]");
        Harness.CapturedResponse clean = postJsonBody(route, "[\"a\",\"b\"]");

        assertInvalidBody(withNull, "1");
        assertThat(clean.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-3,
    // WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "a List<Item> body reports a missing element member as <index>.<member> and every null element "
                    + "by its index, all in one answer")
    void dtoListBodyReportsElementMembersByIndexPath(@TempDir Path dir) throws Exception {
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "ItemListController",
                        signupSources(),
                        parameterizedType("java.util.List", complexType("com.example.Item")),
                        false,
                        null);

        Harness.CapturedResponse missingMember =
                postJsonBody(route, "[{\"name\":\"a\"},{\"name\":\"b\"},{}]");
        Harness.CapturedResponse nullAndMissing = postJsonBody(route, "[null,{\"name\":\"b\"},{}]");
        Harness.CapturedResponse clean = postJsonBody(route, "[{\"name\":\"a\"}]");

        assertInvalidBody(missingMember, "2.name");
        assertInvalidBody(nullAndMissing, "0", "2.name");
        assertThat(clean.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-VALIDATION-3.
    @Test
    @DisplayName(
            "a request with an invalid query parameter and a body violation answers 422 INVALID_PARAMETER "
                    + "alone, never mixed with INVALID_BODY; with the parameter fixed the body violation answers")
    void parameterViolationsAnswerBeforeTheBodyCheckAndNeverMix(@TempDir Path dir)
            throws Exception {
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "SignupQueryController",
                        signupSources(),
                        complexType(SIGNUP_QNAME),
                        true,
                        null);
        String invalidBody = "{\"address\":{},\"items\":[]}";

        Harness.CapturedResponse both =
                postJsonBody(route, Map.of("count", List.of("x")), invalidBody);
        Harness.CapturedResponse bodyOnly =
                postJsonBody(route, Map.of("count", List.of("1")), invalidBody);
        Harness.CapturedResponse clean =
                postJsonBody(route, Map.of("count", List.of("1")), SIGNUP_VALID_JSON);

        assertThat(both.status).isEqualTo(422);
        assertThat(bodyOf(both).get("code")).isEqualTo("INVALID_PARAMETER");
        assertThat(errorsOf(bodyOf(both))).extracting(e -> e.get("field")).containsExactly("count");
        assertInvalidBody(bodyOnly, "email", "age", "address.city");
        assertThat(clean.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-5.
    @Test
    @DisplayName(
            "a malformed body and the JSON literal null still answer 400 MALFORMED_REQUEST, never INVALID_BODY")
    void malformedAndNullBodiesKeepTheirAnswer(@TempDir Path dir) throws Exception {
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "SignupMalformedController",
                        signupSources(),
                        complexType(SIGNUP_QNAME),
                        false,
                        null);

        Harness.CapturedResponse malformed = postJsonBody(route, "{ this is not json");
        Harness.CapturedResponse literalNull = postJsonBody(route, "null");

        assertThat(malformed.status).isEqualTo(400);
        assertThat(bodyOf(malformed).get("code")).isEqualTo("MALFORMED_REQUEST");
        assertThat(literalNull.status).isEqualTo(400);
        assertThat(bodyOf(literalNull).get("code")).isEqualTo("MALFORMED_REQUEST");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-5.
    @Test
    @DisplayName(
            "a DTO body whose JSON is an array, a string or a number answers 400 MALFORMED_REQUEST, never 422")
    void dtoBodyOfTheWrongJsonShapeAnswers400(@TempDir Path dir) throws Exception {
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "SignupShapeController",
                        signupSources(),
                        complexType(SIGNUP_QNAME),
                        false,
                        null);

        Harness.CapturedResponse array = postJsonBody(route, "[]");
        Harness.CapturedResponse string = postJsonBody(route, "\"x\"");
        Harness.CapturedResponse number = postJsonBody(route, "5");

        for (Harness.CapturedResponse response : List.of(array, string, number)) {
            assertThat(response.status).isEqualTo(400);
            assertThat(bodyOf(response).get("code")).isEqualTo("MALFORMED_REQUEST");
        }
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-5.
    @Test
    @DisplayName(
            "a List<Item> body whose JSON is an object answers 400 MALFORMED_REQUEST, never 422")
    void listBodyOfTheWrongJsonShapeAnswers400(@TempDir Path dir) throws Exception {
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "ItemListShapeController",
                        signupSources(),
                        parameterizedType("java.util.List", complexType("com.example.Item")),
                        false,
                        null);

        Harness.CapturedResponse response = postJsonBody(route, "{}");

        assertThat(response.status).isEqualTo(400);
        assertThat(bodyOf(response).get("code")).isEqualTo("MALFORMED_REQUEST");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-5,
    // WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName(
            "a nested DTO member given as a string, and a nested List member given as an object, answer 422 "
                    + "INVALID_BODY with INVALID_VALUE at address and items, never 400")
    void nestedMemberOfTheWrongJsonShapeAnswers422InvalidValue(@TempDir Path dir) throws Exception {
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "SignupNestedShapeController",
                        signupSources(),
                        complexType(SIGNUP_QNAME),
                        false,
                        null);

        Harness.CapturedResponse nestedDto =
                postJsonBody(
                        route,
                        "{\"email\":\"a@b.c\",\"age\":0,\"address\":\"str\",\"items\":[{\"name\":\"a\"}]}");
        Harness.CapturedResponse nestedList =
                postJsonBody(
                        route,
                        "{\"email\":\"a@b.c\",\"age\":0,\"address\":{\"city\":\"Oslo\"},\"items\":{}}");

        assertInvalidValueAt(nestedDto, "address");
        assertInvalidValueAt(nestedList, "items");
    }

    private static void assertInvalidValueAt(
            @NotNull Harness.CapturedResponse response, @NotNull String field) throws Exception {
        assertThat(response.status).isEqualTo(422);
        Map<String, Object> body = bodyOf(response);
        assertThat(body.get("code")).isEqualTo("INVALID_BODY");
        assertThat(errorsOf(body))
                .extracting(e -> e.get("code"), e -> e.get("field"))
                .containsExactly(org.assertj.core.api.Assertions.tuple("INVALID_VALUE", field));
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-5,
    // WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName(
            "a body that passes the check but cannot bind to its type (a member outside the type-checked set, "
                    + "a UUID sent \"zzz\") answers 400 MALFORMED_REQUEST")
    void bodyThatPassesTheCheckButCannotBindAnswers400(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Tagged",
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        public record Tagged(@NotNull String email, @NotNull java.util.UUID id) {
                        }
                        """);
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "SignupUnbindableController",
                        sources,
                        complexType("com.example.Tagged"),
                        false,
                        null);

        Harness.CapturedResponse response =
                postJsonBody(route, "{\"email\":\"a@b.c\",\"id\":\"zzz\"}");

        assertThat(response.status).isEqualTo(400);
        assertThat(bodyOf(response).get("code")).isEqualTo("MALFORMED_REQUEST");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-3, WEB-HANDLER-BODYVALIDATION-10.
    @Test
    @org.junit.jupiter.api.Timeout(60)
    @DisplayName(
            "a self-referencing DTO validates the actual finite data, a @Nullable member that is absent or "
                    + "null is not descended into, and the build terminates")
    void selfReferencingDtoValidatesFiniteDataAndTheBuildTerminates(@TempDir Path dir)
            throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Node",
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        import org.jetbrains.annotations.Nullable;
                        public record Node(@NotNull String name, @Nullable Node next, @NotNull java.util.List<Node> children) {
                        }
                        """);
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "NodeController",
                        sources,
                        complexType("com.example.Node"),
                        false,
                        null);

        Harness.CapturedResponse deep =
                postJsonBody(
                        route,
                        "{\"name\":\"a\",\"next\":{\"name\":\"b\",\"next\":{\"children\":[]},\"children\":[]},"
                                + "\"children\":[{\"name\":\"c\",\"children\":[{\"children\":[]}]}]}");
        Harness.CapturedResponse leafAbsent =
                postJsonBody(route, "{\"name\":\"a\",\"children\":[]}");
        Harness.CapturedResponse leafNull =
                postJsonBody(route, "{\"name\":\"a\",\"next\":null,\"children\":[]}");

        assertInvalidBody(deep, "next.next.name", "children.0.children.0.name");
        assertThat(leafAbsent.status).isEqualTo(200);
        assertThat(leafNull.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "a @Nullable DTO member that is absent is not descended into; one that is present is checked")
    void nullableDtoMemberIsCheckedOnlyWhenPresent(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Profile",
                                """
                                package com.example;
                                import org.jetbrains.annotations.NotNull;
                                import org.jetbrains.annotations.Nullable;
                                public record Profile(@NotNull String id, @Nullable Address home) {
                                }
                                """,
                        "com.example.Address",
                                """
                                package com.example;
                                import org.jetbrains.annotations.NotNull;
                                public record Address(@NotNull String city) {
                                }
                                """);
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "ProfileController",
                        sources,
                        complexType("com.example.Profile"),
                        false,
                        null);

        Harness.CapturedResponse absent = postJsonBody(route, "{\"id\":\"i\"}");
        Harness.CapturedResponse present = postJsonBody(route, "{\"id\":\"i\",\"home\":{}}");

        assertThat(absent.status).isEqualTo(200);
        assertInvalidBody(present, "home.city");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "a parameterised DTO body checks its substituted member types: Box<Address> reports value.city")
    void parameterisedDtoBodyChecksItsSubstitutedMemberTypes(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Box",
                                """
                                package com.example;
                                import org.jetbrains.annotations.NotNull;
                                public record Box<T>(@NotNull T value) {
                                }
                                """,
                        "com.example.Address",
                                """
                                package com.example;
                                import org.jetbrains.annotations.NotNull;
                                public record Address(@NotNull String city) {
                                }
                                """);
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "BoxController",
                        sources,
                        parameterizedType("com.example.Box", complexType("com.example.Address")),
                        false,
                        null);

        Harness.CapturedResponse missingCity = postJsonBody(route, "{\"value\":{}}");
        Harness.CapturedResponse missingValue = postJsonBody(route, "{}");
        Harness.CapturedResponse clean = postJsonBody(route, "{\"value\":{\"city\":\"Oslo\"}}");

        assertInvalidBody(missingCity, "value.city");
        assertInvalidBody(missingValue, "value");
        assertThat(clean.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-5.
    @Test
    @DisplayName("a scalar JSON body is not checked: a String body reaches the route")
    void scalarBodyIsNotChecked(@TempDir Path dir) throws Exception {
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "ScalarBodyController",
                        Map.of(),
                        complexType(STRING_TYPE_QNAME),
                        false,
                        null);

        Harness.CapturedResponse response = postJsonBody(route, "\"hello\"");

        assertThat(response.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a @JsonAlias name of a required member is honoured: the member is never reported missing while "
                    + "present under an alias")
    void aliasedRequiredMemberPresentUnderItsAliasIsNotReported(@TempDir Path dir)
            throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Aliased",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonAlias;
                        import org.jetbrains.annotations.NotNull;
                        public record Aliased(@NotNull @JsonAlias({"user", "login"}) String userName) {
                        }
                        """);
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "AliasedController",
                        sources,
                        complexType("com.example.Aliased"),
                        false,
                        "userName");

        Harness.CapturedResponse byAlias = postJsonBody(route, "{\"login\":\"x\"}");
        Harness.CapturedResponse byName = postJsonBody(route, "{\"userName\":\"y\"}");

        assertThat(byAlias.status).isEqualTo(200);
        assertThat(new String(byAlias.body, StandardCharsets.UTF_8)).isEqualTo("\"x\"");
        assertThat(byName.status).isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName("a @JsonIgnore'd member is never reported, however it is declared")
    void jsonIgnoredMemberIsNeverReported(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Ignoring",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonIgnore;
                        import org.jetbrains.annotations.NotNull;
                        public record Ignoring(@NotNull String name, @JsonIgnore @NotNull String secret, @JsonIgnore int hidden) {
                        }
                        """);
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "IgnoringController",
                        sources,
                        complexType("com.example.Ignoring"),
                        false,
                        null);

        Harness.CapturedResponse response = postJsonBody(route, "{\"name\":\"n\"}");

        assertThat(response.status).isEqualTo(200);
    }

    /**
     * A {@code POST /body} route whose class-level {@code @Gated} interceptor binds
     * {@code before([GateQuery query,] @Body Gate body)}: the interceptor counts its own calls in the
     * static {@code GateInterceptor.beforeCalls}, the route method answers {@code "ok"}.
     */
    @NotNull
    private static JsonBodyRoute interceptorBodyRoute(@NotNull Path dir, boolean withQuery)
            throws Exception {
        Map<String, KekropClass<?>> records =
                compileRecordsIntoDir(
                        dir,
                        Map.of(
                                "com.example.Gate",
                                """
                                package com.example;
                                import org.jetbrains.annotations.NotNull;
                                public record Gate(@NotNull String token, int level) {
                                }
                                """));
        KekropInterface query =
                groupInterface(
                        "com.example.GateQuery",
                        "org.kekrop.web.QueryGroup",
                        member("count", intType(), "org.kekrop.web.Query", false));
        KekropClassField counterField =
                new KekropClassFieldBuilder()
                        .withName("beforeCalls")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withType(intType())
                        .build();
        KekropComplexType interceptorType = complexType("com.example.GateInterceptor");
        KekropExpression counterRef =
                new org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder()
                        .withTarget(
                                new org.kekrop.model.ast.expression.staticclassref
                                                .StaticClassReferenceBuilder()
                                        .withType(interceptorType)
                                        .build())
                        .withField(counterField)
                        .build();
        KekropExpression increment =
                new org.kekrop.model.ast.expression.binaryoperation
                                .BinaryOperationExpressionBuilder()
                        .withLeft(counterRef)
                        .withOperator(org.kekrop.model.ast.expression.operator.BinaryOperator.PLUS)
                        .withRight(
                                new org.kekrop.model.ast.expression.literal.int_
                                                .IntLiteralExpressionBuilder()
                                        .withValue(1)
                                        .build())
                        .build();
        KekropPlainMethodBuilder before =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner());
        if (withQuery) {
            before.withParameter(
                    new KekropMethodParameterBuilder("query", complexType(query.getQName()))
                            .build());
        }
        before.withParameter(
                        new KekropMethodParameterBuilder("body", complexType("com.example.Gate"))
                                .withAnnotation(annotation("org.kekrop.web.Body"))
                                .build())
                .withStatement(
                        new org.kekrop.model.ast.statement.variable.assignment
                                        .VariableAssignmentStatementBuilder()
                                .withTarget(counterRef)
                                .withValue(increment)
                                .build());
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder("com.example.GateInterceptor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(counterField)
                        .withInterface(complexType("org.kekrop.web.Interceptor"))
                        .withMethod(before.build());
        KekropPlainClass interceptorSnapshot = interceptorBuilder.build();
        interceptorBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(interceptorSnapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        KekropPlainClass interceptor = interceptorBuilder.build();
        KekropAnnotationClass marker =
                new KekropAnnotationClassBuilder("com.example.Gated")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.Intercepts"))
                                        .withParameter(
                                                "value",
                                                complexType("java.lang.Class"),
                                                complexType("com.example.GateInterceptor"))
                                        .build())
                        .build();
        KekropPlainMethod routeMethod =
                okRouteMethod("handle", "org.kekrop.web.Post", "/body").build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.GatedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("com.example.Gated"))
                                        .build())
                        .withMethod(routeMethod)
                        .build();

        Harness h = new Harness(dir);
        List<KekropClass<?>> neighbors = new ArrayList<>(records.values());
        neighbors.add(marker);
        if (withQuery) {
            h.writeAndVerify(query);
            neighbors.add(query);
        }
        h.writeAndVerify(interceptor);
        h.writeAndVerify(controller);
        h.addRealClassToUniverse(org.kekrop.web.core.json.KekropJsonParseException.class);
        if (withQuery) {
            h.generateGroupImplViaHandler(query);
        }
        h.generate(controller, HttpVerb.POST, neighbors.toArray(new KekropClass<?>[0]));
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        return new JsonBodyRoute(h, "com.example.GatedController$PostKekropRegistrar");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-2,
    // WEB-HANDLER-BODYVALIDATION-4, WEB-HANDLER-BODYVALIDATION-7.
    @Test
    @DisplayName(
            "an interceptor's JSON DTO @Body missing a required member answers 422 INVALID_BODY, and neither "
                    + "before(...) nor the route method runs; a valid body passes through both")
    void interceptorBodyMissingRequiredMemberAnswers422BeforeTheInterceptorRuns(@TempDir Path dir)
            throws Exception {
        JsonBodyRoute route = interceptorBodyRoute(dir, false);

        Harness.CapturedResponse invalid = postJsonBody(route, "{}");
        int callsAfterInvalid =
                route.harness().readStaticIntField("com.example.GateInterceptor", "beforeCalls");
        Harness.CapturedResponse valid = postJsonBody(route, "{\"token\":\"t\",\"level\":0}");
        int callsAfterValid =
                route.harness().readStaticIntField("com.example.GateInterceptor", "beforeCalls");

        assertInvalidBody(invalid, "token", "level");
        assertThat(callsAfterInvalid).as("before(...) must not run for an invalid body").isZero();
        assertThat(valid.status).isEqualTo(200);
        assertThat(callsAfterValid).as("before(...) runs once for the valid body").isEqualTo(1);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-VALIDATION-3, WEB-HANDLER-BODYVALIDATION-7.
    @Test
    @DisplayName(
            "an interceptor with an invalid parameter group AND an invalid body answers 422 INVALID_PARAMETER "
                    + "only; with the group valid its body check answers, still before before(...) runs")
    void interceptorParameterViolationsAnswerBeforeItsBodyCheck(@TempDir Path dir)
            throws Exception {
        JsonBodyRoute route = interceptorBodyRoute(dir, true);

        Harness.CapturedResponse both = postJsonBody(route, Map.of("count", List.of("x")), "{}");
        Harness.CapturedResponse bodyOnly =
                postJsonBody(route, Map.of("count", List.of("1")), "{}");
        Harness.CapturedResponse clean =
                postJsonBody(route, Map.of("count", List.of("1")), "{\"token\":\"t\",\"level\":2}");

        assertThat(both.status).isEqualTo(422);
        assertThat(bodyOf(both).get("code")).isEqualTo("INVALID_PARAMETER");
        assertThat(errorsOf(bodyOf(both))).extracting(e -> e.get("field")).containsExactly("count");
        assertInvalidBody(bodyOnly, "token", "level");
        assertThat(clean.status).isEqualTo(200);
        assertThat(route.harness().readStaticIntField("com.example.GateInterceptor", "beforeCalls"))
                .isEqualTo(1);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a class-level @JsonNaming(SnakeCaseStrategy) DTO: a valid snake_case body is not refused and a "
                    + "missing snake_case required member is reported by its Java name")
    void snakeCaseNamingStrategyIsHonoured(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Snaked",
                        """
                        package com.example;
                        import com.fasterxml.jackson.databind.PropertyNamingStrategies;
                        import com.fasterxml.jackson.databind.annotation.JsonNaming;
                        import org.jetbrains.annotations.NotNull;
                        @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
                        public record Snaked(@NotNull String firstName, int loginCount) {
                        }
                        """);
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "SnakedController",
                        sources,
                        complexType("com.example.Snaked"),
                        false,
                        "firstName");

        Harness.CapturedResponse valid =
                postJsonBody(route, "{\"first_name\":\"a\",\"login_count\":0}");
        Harness.CapturedResponse missing = postJsonBody(route, "{\"login_count\":1}");

        assertThat(valid.status).isEqualTo(200);
        assertThat(new String(valid.body, StandardCharsets.UTF_8)).isEqualTo("\"a\"");
        assertInvalidBody(missing, "firstName");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a @JsonSetter(\"x\") required member present as x is not reported; absent it is reported by its "
                    + "Java name")
    void jsonSetterNameIsHonoured(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Setty",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonSetter;
                        import org.jetbrains.annotations.NotNull;
                        public class Setty {
                            @NotNull
                            @JsonSetter("x")
                            public String name;
                        }
                        """);
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "SettyController",
                        sources,
                        complexType("com.example.Setty"),
                        false,
                        null);

        Harness.CapturedResponse present = postJsonBody(route, "{\"x\":\"v\"}");
        Harness.CapturedResponse absent = postJsonBody(route, "{}");

        assertThat(present.status).isEqualTo(200);
        assertInvalidBody(absent, "name");
    }

    /** Asserts a body whose DTO the check cannot model: a valid body and one missing a required member both reach the route. */
    private static void assertUnmodelledDtoIsNotChecked(
            @NotNull Path dir,
            @NotNull String controllerName,
            @NotNull Map<String, String> sources,
            @NotNull String qName,
            @NotNull String validJson,
            @NotNull String missingJson)
            throws Exception {
        JsonBodyRoute route =
                jsonBodyRoute(dir, controllerName, sources, complexType(qName), false, null);

        Harness.CapturedResponse valid = postJsonBody(route, validJson);
        Harness.CapturedResponse missing = postJsonBody(route, missingJson);

        assertThat(valid.status).as("a valid body is never refused").isEqualTo(200);
        assertThat(missing.status)
                .as("an unmodelled DTO is not checked, so the body reaches the route")
                .isEqualTo(200);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a DTO with @JsonUnwrapped is not checked: a valid body and a body missing a required member both reach the route")
    void jsonUnwrappedDtoIsNotChecked(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        sources.put(
                "com.example.Outer",
                """
                package com.example;
                import com.fasterxml.jackson.annotation.JsonUnwrapped;
                import org.jetbrains.annotations.NotNull;
                public class Outer {
                    @NotNull
                    public String id;
                    @NotNull
                    @JsonUnwrapped
                    public Inner inner;
                }
                """);
        sources.put(
                "com.example.Inner",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public class Inner {
                    @NotNull
                    public String city;
                }
                """);

        assertUnmodelledDtoIsNotChecked(
                dir,
                "UnwrappedController",
                sources,
                "com.example.Outer",
                "{\"id\":\"i\",\"city\":\"c\"}",
                "{\"city\":\"c\"}");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a DTO with @JsonAnySetter is not checked: a valid body and a body missing a required member both reach the route")
    void jsonAnySetterDtoIsNotChecked(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Anything",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonAnySetter;
                        import org.jetbrains.annotations.NotNull;
                        public class Anything {
                            @NotNull
                            public String name;
                            public java.util.Map<String, Object> extras = new java.util.HashMap<>();
                            @JsonAnySetter
                            public void extra(String key, Object value) {
                                extras.put(key, value);
                            }
                        }
                        """);

        assertUnmodelledDtoIsNotChecked(
                dir,
                "AnythingController",
                sources,
                "com.example.Anything",
                "{\"name\":\"n\",\"other\":1}",
                "{\"other\":1}");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a DTO with a custom @JsonDeserialize is not checked: a valid body and a body missing a required member both reach the route")
    void customDeserializerDtoIsNotChecked(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        sources.put(
                "com.example.Custom",
                """
                package com.example;
                import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
                import org.jetbrains.annotations.NotNull;
                @JsonDeserialize(using = CustomDeserializer.class)
                public class Custom {
                    @NotNull
                    public String name;
                }
                """);
        sources.put(
                "com.example.CustomDeserializer",
                """
                package com.example;
                public class CustomDeserializer extends com.fasterxml.jackson.databind.JsonDeserializer<Custom> {
                    @Override
                    public Custom deserialize(com.fasterxml.jackson.core.JsonParser parser,
                                              com.fasterxml.jackson.databind.DeserializationContext context)
                            throws java.io.IOException {
                        parser.skipChildren();
                        return new Custom();
                    }
                }
                """);

        assertUnmodelledDtoIsNotChecked(
                dir, "CustomController", sources, "com.example.Custom", "{\"name\":\"n\"}", "{}");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a DTO with a custom naming-strategy class is not checked: a valid body and a body missing a required "
                    + "member both reach the route")
    void customNamingStrategyDtoIsNotChecked(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        sources.put(
                "com.example.Named",
                """
                package com.example;
                import com.fasterxml.jackson.databind.annotation.JsonNaming;
                import org.jetbrains.annotations.NotNull;
                @JsonNaming(PrefixNaming.class)
                public class Named {
                    @NotNull
                    public String name;
                }
                """);
        sources.put(
                "com.example.PrefixNaming",
                """
                package com.example;
                public class PrefixNaming extends com.fasterxml.jackson.databind.PropertyNamingStrategies.NamingBase {
                    @Override
                    public String translate(String propertyName) {
                        return "p_" + propertyName;
                    }
                }
                """);

        assertUnmodelledDtoIsNotChecked(
                dir, "NamedController", sources, "com.example.Named", "{\"p_name\":\"n\"}", "{}");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a DTO with a @JsonCreator constructor beside a no-argument constructor is not checked: a valid body "
                    + "and a body missing a required member both reach the route")
    void jsonCreatorConstructorDtoIsNotChecked(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Created",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonCreator;
                        import com.fasterxml.jackson.annotation.JsonProperty;
                        import org.jetbrains.annotations.NotNull;
                        public class Created {
                            @NotNull
                            public String name;
                            public Created() {
                                this.name = "";
                            }
                            @JsonCreator
                            public Created(@JsonProperty("name") String name) {
                                this.name = name;
                            }
                        }
                        """);

        assertUnmodelledDtoIsNotChecked(
                dir, "CreatedController", sources, "com.example.Created", "{\"name\":\"n\"}", "{}");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName(
            "a record with a @JsonCreator canonical constructor is not checked: a valid body and a body missing "
                    + "a required member both reach the route")
    void jsonCreatorRecordConstructorDtoIsNotChecked(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.CreatedRecord",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonCreator;
                        import com.fasterxml.jackson.annotation.JsonProperty;
                        import org.jetbrains.annotations.NotNull;
                        public record CreatedRecord(@NotNull String name) {
                            @JsonCreator
                            public CreatedRecord(@JsonProperty("name") String name) {
                                this.name = name;
                            }
                        }
                        """);

        assertUnmodelledDtoIsNotChecked(
                dir,
                "CreatedRecordController",
                sources,
                "com.example.CreatedRecord",
                "{\"name\":\"n\"}",
                "{}");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName(
            "a plain class with no no-argument constructor and no @JsonCreator is checked: a body missing a "
                    + "required member answers 422 INVALID_BODY")
    void plainClassWithoutNoArgumentConstructorAndWithoutJsonCreatorIsChecked(@TempDir Path dir)
            throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Plain",
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        public class Plain {
                            @NotNull
                            public final String name;
                            public Plain(String name) {
                                this.name = name;
                            }
                        }
                        """);
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "PlainController",
                        sources,
                        complexType("com.example.Plain"),
                        false,
                        null);

        Harness.CapturedResponse missing = postJsonBody(route, "{}");

        assertInvalidBody(missing, "name");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a DTO with a @JsonCreator static factory is not checked: a valid body and a body missing a required "
                    + "member both reach the route")
    void jsonCreatorFactoryDtoIsNotChecked(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Made",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonCreator;
                        import com.fasterxml.jackson.annotation.JsonProperty;
                        import org.jetbrains.annotations.NotNull;
                        public class Made {
                            @NotNull
                            public String name;
                            @JsonCreator
                            public static Made of(@JsonProperty("name") String name) {
                                Made made = new Made();
                                made.name = name;
                                return made;
                            }
                        }
                        """);

        assertUnmodelledDtoIsNotChecked(
                dir, "MadeController", sources, "com.example.Made", "{\"name\":\"n\"}", "{}");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a DTO with @JsonTypeInfo is not checked: a valid body and a body missing a required member both "
                    + "reach the route")
    void jsonTypeInfoDtoIsNotChecked(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Typed",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonTypeInfo;
                        import org.jetbrains.annotations.NotNull;
                        @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "kind",
                                defaultImpl = Typed.class)
                        public class Typed {
                            @NotNull
                            public String name;
                        }
                        """);

        assertUnmodelledDtoIsNotChecked(
                dir,
                "TypedController",
                sources,
                "com.example.Typed",
                "{\"kind\":\"typed\",\"name\":\"n\"}",
                "{\"kind\":\"typed\"}");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a @JsonGetter(\"n\") name is honoured: a member present as n is not reported; absent it is "
                    + "reported by its Java name")
    void jsonGetterNameIsHonoured(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Getty",
                        """
                        package com.example;
                        import com.fasterxml.jackson.annotation.JsonGetter;
                        import org.jetbrains.annotations.NotNull;
                        public class Getty {
                            @NotNull
                            public String name;
                            @JsonGetter("n")
                            public String getName() {
                                return name;
                            }
                        }
                        """);
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "GettyController",
                        sources,
                        complexType("com.example.Getty"),
                        false,
                        null);

        Harness.CapturedResponse present = postJsonBody(route, "{\"n\":\"v\"}");
        Harness.CapturedResponse absent = postJsonBody(route, "{}");

        assertThat(present.status).isEqualTo(200);
        assertInvalidBody(absent, "name");
    }

    private void assertStandardStrategyIsHonoured(
            @NotNull Path dir, @NotNull String strategy, @NotNull String jsonName)
            throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Strategic",
                        """
                        package com.example;
                        import com.fasterxml.jackson.databind.PropertyNamingStrategies;
                        import com.fasterxml.jackson.databind.annotation.JsonNaming;
                        import org.jetbrains.annotations.NotNull;
                        @JsonNaming(PropertyNamingStrategies.%s.class)
                        public record Strategic(@NotNull String firstName) {
                        }
                        """
                                .formatted(strategy));
        JsonBodyRoute route =
                jsonBodyRoute(
                        dir,
                        "StrategicController",
                        sources,
                        complexType("com.example.Strategic"),
                        false,
                        "firstName");

        Harness.CapturedResponse valid = postJsonBody(route, "{\"" + jsonName + "\":\"a\"}");
        Harness.CapturedResponse missing = postJsonBody(route, "{}");

        assertThat(valid.status).isEqualTo(200);
        assertThat(new String(valid.body, StandardCharsets.UTF_8)).isEqualTo("\"a\"");
        assertInvalidBody(missing, "firstName");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a class-level @JsonNaming(KebabCaseStrategy) is honoured: first-name is present, a missing member is "
                    + "reported by its Java name")
    void kebabCaseNamingStrategyIsHonoured(@TempDir Path dir) throws Exception {
        assertStandardStrategyIsHonoured(dir, "KebabCaseStrategy", "first-name");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-8.
    @Test
    @DisplayName(
            "a class-level @JsonNaming(UpperCamelCaseStrategy) is honoured: FirstName is present, a missing "
                    + "member is reported by its Java name")
    void upperCamelNamingStrategyIsHonoured(@TempDir Path dir) throws Exception {
        assertStandardStrategyIsHonoured(dir, "UpperCamelCaseStrategy", "FirstName");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-10, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @org.junit.jupiter.api.Timeout(120)
    @DisplayName(
            "a DTO whose type arguments grow with every level fails the build with an error naming the type")
    void growingGenericDtoFailsTheBuildNamingTheType(@TempDir Path dir) {
        Map<String, String> sources =
                Map.of(
                        "com.example.Grow",
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        import org.jetbrains.annotations.Nullable;
                        public record Grow<T>(@NotNull T value, @Nullable Grow<java.util.List<T>> next) {
                        }
                        """);

        assertThatThrownBy(() ->
                        jsonBodyRoute(
                                dir,
                                "GrowController",
                                sources,
                                parameterizedType(
                                        "com.example.Grow", complexType(STRING_TYPE_QNAME)),
                                false,
                                null))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("com.example.Grow")
                .hasMessageContaining("com.example.GrowController")
                .hasMessageNotContaining("distinct")
                .hasMessageNotContaining("more than")
                .hasMessageNotContaining("256");
    }

    // Pins WEB-HANDLER-VALIDATION-2.
    @Test
    @DisplayName("a bad path value answers the standard 404 ahead of an interceptor's own refusal")
    void aBadPathValueAnswers404AheadOfAnInterceptorRefusal(@TempDir Path dir) throws Exception {
        Harness h = generateGuardedRoute(dir, true);

        Harness.CapturedResponse response =
                h.invokeRegistrar(
                        "com.example.GuardedRouteController$GetKekropRegistrar",
                        h.newRequest(
                                "GET",
                                "/guarded/abc",
                                Map.of("id", "abc"),
                                Map.of("count", List.of("1")),
                                Map.of("x-api-key", List.of("k")),
                                Map.of()));

        assertThat(response.status)
                .as("404 from the path check, not the interceptor's 401")
                .isEqualTo(404);
        assertThat(bodyOf(response).get("code")).isEqualTo("NOT_FOUND");
    }

    // Pins WEB-HANDLER-DISPATCHER-8.
    @Test
    @DisplayName(
            "the success status is the @Status value else 200, a void route answers 204 whatever @Status says")
    void successStatusIsTheDeclaredStatusElse200AndVoidAnswers204(@TempDir Path dir)
            throws Exception {
        KekropAnnotation created =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Status"))
                        .withParameter("value", intType(), 201)
                        .build();
        KekropPlainMethod gone =
                new KekropPlainMethodBuilder("gone")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/gone"))
                        .withAnnotation(created)
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.StatusController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(
                                okRouteMethod("created", "org.kekrop.web.Post", "/created")
                                        .withAnnotation(created)
                                        .build())
                        .withMethod(okRouteMethod("plain", "org.kekrop.web.Post", "/plain").build())
                        .withMethod(gone)
                        .build();
        Harness h = new Harness(dir);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.POST);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        String registrar = "com.example.StatusController$PostKekropRegistrar";

        Harness.CapturedResponse createdResponse =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest("POST", "/created", Map.of(), Map.of(), Map.of(), Map.of()));
        Harness.CapturedResponse plainResponse =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest("POST", "/plain", Map.of(), Map.of(), Map.of(), Map.of()));
        Harness.CapturedResponse goneResponse =
                h.invokeRegistrar(
                        registrar,
                        h.newRequest("POST", "/gone", Map.of(), Map.of(), Map.of(), Map.of()));

        assertThat(createdResponse.status).isEqualTo(201);
        assertThat(plainResponse.status).isEqualTo(200);
        assertThat(goneResponse.status).isEqualTo(204);
        assertThat(goneResponse.body).isEmpty();
    }

    // Pins WEB-HANDLER-DISPATCHER-6.
    @Test
    @DisplayName(
            "a Response whose body is null still carries its headers on the 404 of a @Nullable return")
    void aNullableResponseWithANullBodyStillCarriesItsAttachedHeadersOnTheNotFound(
            @TempDir Path dir) throws Exception {
        KekropPlainClass item = itemDto();
        KekropComplexType responseType = complexType("org.kekrop.web.Response");
        KekropExpression ofNull =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(responseType)
                        .withMethodName("of")
                        .withReturnType(returnTypeOf(responseType))
                        .withParameterType(complexType("java.lang.Object"))
                        .withArgument(new NullExpressionBuilder().build())
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(
                                parameterizedType(
                                        "org.kekrop.web.Response", complexType(item.getQName())))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/missing"))
                        .withAnnotation(annotation("org.jetbrains.annotations.Nullable"))
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                headerCall(
                                                        ofNull, responseType, "X-Reason", "gone"))
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.NullResponseController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();
        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Harness.CapturedResponse captured =
                h.invokeRegistrar(
                        "com.example.NullResponseController$GetKekropRegistrar",
                        h.newRequest("GET", "/missing", Map.of(), Map.of(), Map.of(), Map.of()));

        assertThat(captured.status).isEqualTo(404);
        assertThat(captured.headers.get("X-Reason")).containsExactly("gone");
        assertThat(captured.body).isEmpty();
    }

    // Pins WEB-HANDLER-HEADERS-3.
    @Test
    @DisplayName(
            "registrars list header names sorted: the same source in a different member order emits an identical class")
    void declaredHeaderNamesAreCollectedSortedSoTwoBuildsEmitTheSameClass(
            @TempDir Path firstDir, @TempDir Path secondDir) throws Exception {
        byte[] first = registrarBytesWithHeaderOrder(firstDir, "zetaKey", "alphaKey");
        byte[] second = registrarBytesWithHeaderOrder(secondDir, "alphaKey", "zetaKey");

        assertThat(first).isEqualTo(second);
        ClassModel node = ClassFile.of().parse(first);
        List<Object> constants = new ArrayList<>();
        for (CodeElement insn : codeOf(methodNamed(node, "declaredHeaderNames"))) {
            if (insn instanceof ConstantInstruction.LoadConstantInstruction ldc
                    && ldc.constantEntry() instanceof StringEntry text) {
                constants.add(text.stringValue());
            }
        }
        assertThat(constants).containsExactly("Alpha-Key", "Zeta-Key");
    }

    private byte[] registrarBytesWithHeaderOrder(
            @NotNull Path dir, @NotNull String firstMember, @NotNull String secondMember)
            throws Exception {
        KekropInterface headers =
                groupInterface(
                        "com.example.SortedHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerMethod(firstMember),
                        headerMethod(secondMember));
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.SortedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(
                                okRouteMethod("handle", "org.kekrop.web.Get", "/sorted")
                                        .withParameter(
                                                new KekropMethodParameterBuilder(
                                                                "headers",
                                                                complexType(headers.getQName()))
                                                        .build())
                                        .build())
                        .build();
        Harness h = new Harness(dir);
        h.writeAndVerify(headers);
        h.writeAndVerify(controller);
        h.generateGroupImplViaHandler(headers);
        h.generate(controller, HttpVerb.GET, headers);
        h.buildWriteAndVerifyGenerated();
        return Files.readAllBytes(
                dir.resolve("com/example/SortedController$GetKekropRegistrar.class"));
    }

    // Pins WEB-HANDLER-MULTIPART-4.
    @Test
    @DisplayName(
            "BUILD ERROR: a multipart @Body field that is repeated, nested or another scalar type is rejected")
    void multipartBodyFieldsThatAreRepeatedNestedOrOtherScalarsAreBuildErrors() {
        List<KekropType> unsupported =
                List.of(
                        parameterizedType(
                                "java.util.List", complexType("org.kekrop.web.UploadedFile")),
                        parameterizedType("java.util.List", complexType(STRING_TYPE_QNAME)),
                        complexType("com.example.NestedDto"),
                        intType());
        for (KekropType type : unsupported) {
            KekropClassField fileField =
                    new KekropClassFieldBuilder()
                            .withName("file")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withType(complexType("org.kekrop.web.UploadedFile"))
                            .build();
            KekropClassField extraField =
                    new KekropClassFieldBuilder()
                            .withName("extra")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withType(type)
                            .build();
            KekropPlainClassBuilder uploadBuilder =
                    new KekropPlainClassBuilder("com.example.UploadVariant")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withField(fileField)
                            .withField(extraField);
            KekropPlainClass snapshot = uploadBuilder.build();
            uploadBuilder.withConstructor(
                    new KekropConstructorBuilder()
                            .withOwnClass(snapshot)
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withStatement(new SuperConstructorInvocationBuilder().build())
                            .build());
            KekropPlainClass upload = uploadBuilder.build();
            KekropPlainMethod postMethod =
                    new KekropPlainMethodBuilder("upload")
                            .withReturnType(voidType())
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withModifier(KekropModifier.STATIC)
                            .withOwnClass(dummyOwner())
                            .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                            .withParameter(
                                    new KekropMethodParameterBuilder(
                                                    "body", complexType(upload.getQName()))
                                            .withAnnotation(annotation("org.kekrop.web.Body"))
                                            .build())
                            .build();
            KekropPlainClass controller =
                    new KekropPlainClassBuilder("com.example.UploadVariantController")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withMethod(postMethod)
                            .build();
            FakeContext ctx = new FakeContext(controller, upload);

            assertThatThrownBy(() -> DispatcherGenerator.generate(ctx, HttpVerb.POST))
                    .as(type.getName())
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining("field 'extra'")
                    .hasMessageContaining("unsupported type");
        }
    }

    @NotNull
    private static KekropExpression downloadFileExpression(@NotNull String content) {
        byte[] contentBytes = org.kekrop.web.core.json.KekropJson.writeValueAsBytes(content);
        KekropExpression bytesCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(complexType("org.kekrop.web.core.json.KekropJson"))
                        .withMethodName("writeValueAsBytes")
                        .withReturnType(
                                returnTypeOf(
                                        new KekropArrayTypeBuilder()
                                                .withType(
                                                        new KekropSimpleTypeBuilder()
                                                                .withType(SimpleTypeEnum.BYTE)
                                                                .build())
                                                .build()))
                        .withParameterType(complexType("java.lang.Object"))
                        .withArgument(
                                new StringLiteralExpressionBuilder().withValue(content).build())
                        .build();
        KekropExpression newStream =
                new NewExpressionBuilder()
                        .withType(complexType("java.io.ByteArrayInputStream"))
                        .withArgument(bytesCall)
                        .build();
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(complexType("org.kekrop.web.DownloadFile"))
                .withMethodName("of")
                .withReturnType(returnTypeOf(complexType("org.kekrop.web.DownloadFile")))
                .withParameterType(complexType(STRING_TYPE_QNAME))
                .withParameterType(complexType(STRING_TYPE_QNAME))
                .withParameterType(longType())
                .withParameterType(complexType("java.io.InputStream"))
                .withArgument(
                        new StringLiteralExpressionBuilder().withValue("greeting.txt").build())
                .withArgument(new StringLiteralExpressionBuilder().withValue("text/plain").build())
                .withArgument(
                        new org.kekrop.model.ast.expression.literal.long_
                                        .LongLiteralExpressionBuilder()
                                .withValue(contentBytes.length)
                                .build())
                .withArgument(newStream)
                .build();
    }

    // Pins WEB-HANDLER-MULTIPART-9.
    @Test
    @DisplayName(
            "a Response<DownloadFile> unwraps like any Response: its header survives and only the final write streams")
    void responseOfDownloadFileKeepsItsHeadersAndStreamsTheFile(@TempDir Path dir)
            throws Exception {
        String content = "hello download";
        byte[] contentBytes = org.kekrop.web.core.json.KekropJson.writeValueAsBytes(content);
        KekropComplexType responseType = complexType("org.kekrop.web.Response");
        KekropExpression ofCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(responseType)
                        .withMethodName("of")
                        .withReturnType(returnTypeOf(responseType))
                        .withParameterType(complexType("java.lang.Object"))
                        .withArgument(downloadFileExpression(content))
                        .build();
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("download")
                        .withReturnType(
                                parameterizedType(
                                        "org.kekrop.web.Response",
                                        complexType("org.kekrop.web.DownloadFile")))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/wrapped"))
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                headerCall(ofCall, responseType, "X-Extra", "1"))
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.WrappedDownloadController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();
        Harness h = new Harness(dir);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Harness.CapturedResponse captured =
                h.invokeRegistrar(
                        "com.example.WrappedDownloadController$GetKekropRegistrar",
                        h.newRequest("GET", "/wrapped", Map.of(), Map.of(), Map.of(), Map.of()));

        assertThat(captured.status).isEqualTo(200);
        assertThat(captured.headers.get("X-Extra")).containsExactly("1");
        assertThat(captured.headers.get("Content-Disposition"))
                .containsExactly("attachment; filename=\"greeting.txt\"");
        assertThat(captured.streamedBody).isEqualTo(contentBytes);
    }

    // Pins WEB-HANDLER-MULTIPART-9.
    @Test
    @DisplayName("a @Nullable DownloadFile return that is null answers 404, like any nullable body")
    void aNullableDownloadFileReturningNullAnswers404(@TempDir Path dir) throws Exception {
        KekropPlainMethod getMethod =
                new KekropPlainMethodBuilder("download")
                        .withReturnType(complexType("org.kekrop.web.DownloadFile"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/nothing"))
                        .withAnnotation(annotation("org.jetbrains.annotations.Nullable"))
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(new NullExpressionBuilder().build())
                                        .build())
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.NoDownloadController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(getMethod)
                        .build();
        Harness h = new Harness(dir);
        h.writeAndVerify(controller);
        h.generate(controller, HttpVerb.GET);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Harness.CapturedResponse captured =
                h.invokeRegistrar(
                        "com.example.NoDownloadController$GetKekropRegistrar",
                        h.newRequest("GET", "/nothing", Map.of(), Map.of(), Map.of(), Map.of()));

        assertThat(captured.status).isEqualTo(404);
        assertThat(captured.streamedBody).isNull();
    }

    /** Records every {@code warn} line, so a test can pin how MANY times a warning fired. */
    private static final class RecordingLog implements EngineLog {
        @NotNull final List<String> warns = new ArrayList<>();

        @Override
        public void info(@NotNull String message) {}

        @Override
        public void warn(@NotNull String message) {
            warns.add(message);
        }
    }

    @NotNull
    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    // === fixtures
    // =======================================================================================

    @NotNull
    private static KekropPlainClass itemDto() {
        KekropClassField idField =
                new KekropClassFieldBuilder()
                        .withName("id")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.FINAL)
                        .withType(longType())
                        .build();
        KekropMethodParameter idParam = new KekropMethodParameterBuilder("id", longType()).build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder("com.example.Item")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(idField);
        KekropPlainClass snapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(idParam)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .withStatement(
                                new VariableAssignmentStatementBuilder()
                                        .withTarget(
                                                new org.kekrop.model.ast.expression.fieldaccessor
                                                                .FieldAccessorExpressionBuilder()
                                                        .withTarget(
                                                                new org.kekrop.model.ast.expression
                                                                                .this_
                                                                                .ThisExpressionBuilder()
                                                                        .build())
                                                        .withField(idField)
                                                        .build())
                                        .withValue(paramRef(idParam))
                                        .build())
                        .build());
        return builder.build();
    }

    /**
     * A plain {@code RuntimeException}-rooted, {@code @StatusCode}-carrying exception class — never a
     * {@code KekropWebException} subtype (the oracle: a declared exception recognized via its
     * own {@code @StatusCode}/{@code @ErrorCode} need not extend it at all). {@code errorCode}, when
     * non-{@code null}, adds an explicit {@code @ErrorCode(errorCode)} declaration; {@code null} leaves
     * the class with {@code @StatusCode} alone, so its code must be resolved from the status-derived
     * fallback.
     */
    @NotNull
    private static KekropPlainClass customStatusException(
            @NotNull String qName, int status, @Nullable String errorCode) {
        KekropMethodParameter messageParam =
                new KekropMethodParameterBuilder("message", complexType(STRING_TYPE_QNAME)).build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType("java.lang.RuntimeException"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.StatusCode"))
                                        .withParameter("value", intType(), status)
                                        .build());
        if (errorCode != null) {
            builder.withAnnotation(
                    new KekropAnnotationBuilder(complexType("org.kekrop.web.ErrorCode"))
                            .withParameter("value", complexType(STRING_TYPE_QNAME), errorCode)
                            .build());
        }
        KekropPlainClass snapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(messageParam)
                        .withStatement(
                                new SuperConstructorInvocationBuilder()
                                        .withArgument(paramRef(messageParam))
                                        .build())
                        .build());
        return builder.build();
    }

    /**
     * A {@code KekropWebException}-rooted, {@code @StatusCode}-carrying exception class whose own {@code
     * errors()} override returns ONE fixed, non-empty violation (the Major
     * finding: neither branch of {@code DispatcherGenerator#errorsExpressionFor} was ever exercised
     * against a genuinely non-empty violation list before this fixture existed). Built as {@code
     * violations = new ArrayList<>(); violations.add(KekropViolation.of(violationCode)); return
     * violations;} — never {@code List.of(...)}, the identical "static interface method"
     * {@code ClasspathExternalCallResolver} limitation {@code DispatcherGenerator#errorsExpressionFor}'s
     * own javadoc already documents (verified directly: {@code ArrayList} is an ordinary final class, so
     * its own zero-argument constructor and its inherited, non-static {@code add(Object)} both resolve
     * cleanly, unlike {@code List}'s own static {@code of(...)} factory). {@code errorCode}, when
     * non-{@code null}, adds an explicit {@code @ErrorCode(errorCode)} declaration; {@code null} leaves
     * the class with {@code @StatusCode} alone, so its code must be resolved from the status-derived
     * fallback — the identical {@code customStatusException} contract, restated here for a fixture that
     * also carries violations.
     */
    @NotNull
    private static KekropPlainClass violationCarryingException(
            @NotNull String qName,
            int status,
            @Nullable String errorCode,
            @NotNull String violationCode) {
        KekropComplexType arrayListType = complexType("java.util.ArrayList");
        KekropComplexType listType = complexType("java.util.List");
        KekropComplexType violationType = complexType("org.kekrop.web.KekropViolation");
        KekropMethodParameter messageParam =
                new KekropMethodParameterBuilder("message", complexType(STRING_TYPE_QNAME)).build();

        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType("org.kekrop.web.KekropWebException"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.StatusCode"))
                                        .withParameter("value", intType(), status)
                                        .build());
        if (errorCode != null) {
            builder.withAnnotation(
                    new KekropAnnotationBuilder(complexType("org.kekrop.web.ErrorCode"))
                            .withParameter("value", complexType(STRING_TYPE_QNAME), errorCode)
                            .build());
        }
        KekropPlainClass snapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(messageParam)
                        .withStatement(
                                new SuperConstructorInvocationBuilder()
                                        .withArgument(paramRef(messageParam))
                                        .build())
                        .build());

        org.kekrop.model.ast.field.localvar.KekropLocalVariable listVar =
                new org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder(
                                "violations", arrayListType)
                        .build();
        org.kekrop.model.ast.expression.KekropExpression listRef =
                new org.kekrop.model.ast.expression.localvar
                                .LocalVariableReferenceExpressionBuilder()
                        .withLocalVariable(listVar)
                        .build();
        KekropExpression violation =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(violationType)
                        .withMethodName("of")
                        .withReturnType(returnTypeOf(violationType))
                        .withParameterType(complexType(STRING_TYPE_QNAME))
                        .withArgument(
                                new StringLiteralExpressionBuilder()
                                        .withValue(violationCode)
                                        .build())
                        .build();
        KekropExpression addCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(listRef)
                        .withOwnerType(arrayListType)
                        .withMethodName("add")
                        .withReturnType(
                                returnTypeOf(
                                        new KekropSimpleTypeBuilder()
                                                .withType(SimpleTypeEnum.BOOLEAN)
                                                .build()))
                        .withParameterType(complexType("java.lang.Object"))
                        .withArgument(violation)
                        .build();
        KekropPlainMethod errorsMethod =
                new KekropPlainMethodBuilder("errors")
                        .withReturnType(listType)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot)
                        .withStatement(
                                new org.kekrop.model.ast.statement.variable.definition
                                                .VariableDefinitionStatementBuilder()
                                        .withLocalVariable(listVar)
                                        .withInitializer(
                                                new NewExpressionBuilder()
                                                        .withType(arrayListType)
                                                        .build())
                                        .build())
                        .withStatement(addCall)
                        .withStatement(new ReturnStatementBuilder().withExpression(listRef).build())
                        .build();
        builder.withMethod(errorsMethod);
        return builder.build();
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

    /** A mandatory {@code @HeaderGroup} member with no explicit key — its derived, Kebab-Case name is
     * {@link RouteTableBuilder#deriveKey} applied to {@code name} (the oracle). */
    @NotNull
    private static KekropPlainMethod headerMethod(@NotNull String name) {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(complexType(STRING_TYPE_QNAME))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.ABSTRACT)
                .withOwnClass(dummyOwner())
                .withAnnotation(annotation("org.kekrop.web.Header"))
                .build();
    }

    /** A {@code @HeaderGroup} member with an EXPLICIT key that differs from its derived (Kebab-Case)
     * one — the oracle requirement: a fixture whose derived and explicit keys coincide
     * (e.g. {@code authorization()}/{@code "Authorization"}) would pass whether or not the explicit
     * name is actually honoured, which is exactly how the original defect went unnoticed. */
    @NotNull
    private static KekropPlainMethod headerMethodWithExplicitKey(
            @NotNull String name, @NotNull String explicitKey) {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(complexType(STRING_TYPE_QNAME))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.ABSTRACT)
                .withOwnClass(dummyOwner())
                .withAnnotation(
                        new KekropAnnotationBuilder(complexType("org.kekrop.web.Header"))
                                .withParameter("value", complexType(STRING_TYPE_QNAME), explicitKey)
                                .build())
                .build();
    }

    /** A mandatory {@code @QueryGroup} member with no explicit key — its derived name is the declaring
     * method's own name, unchanged ({@code Query}'s own javadoc: unlike a header, a query key is not a
     * physical schema identifier, so it carries no Kebab-Case derivation). */
    @NotNull
    private static KekropPlainMethod queryMethod(@NotNull String name) {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(complexType(STRING_TYPE_QNAME))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.ABSTRACT)
                .withOwnClass(dummyOwner())
                .withAnnotation(annotation("org.kekrop.web.Query"))
                .build();
    }

    @NotNull
    private static KekropAnnotation annotation(@NotNull String qName) {
        return new KekropAnnotationBuilder(complexType(qName)).build();
    }

    @NotNull
    private static KekropAnnotation verbAnnotation(
            @NotNull String verbQName, @NotNull String path) {
        return new KekropAnnotationBuilder(complexType(verbQName))
                .withParameter("value", complexType(STRING_TYPE_QNAME), path)
                .build();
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
    private static KekropClass<?> dummyOwner() {
        return new KekropPlainClassBuilder("com.example.Owner").build();
    }

    /**
     * Reads {@code type}'s OWN already-compiled {@code .class} bytes off this test's own classpath —
     * a JDK class (e.g. {@code java.lang.Throwable}) included, since the JDK's own {@code .class}
     * resources are ordinary classpath resources too — and returns the model the real engine would
     * build for it (the whole point is a JDK ancestor's genuine "implicit Object superclass"
     * encoding, which no hand-built fixture can honestly stand in for). A standalone counterpart to
     * {@link Harness#addRealClassToUniverse}, for a test that needs no full generation harness at all —
     * {@link DispatcherGenerator#orderThrowablesMostSpecificFirst} is a plain function over a resolver.
     */
    @NotNull
    private static KekropClass<?> realClass(@NotNull Class<?> type) throws java.io.IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        byte[] bytes;
        try (InputStream in =
                DispatcherGeneratorTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            bytes = in.readAllBytes();
        }
        return new BytecodeMapper().read(bytes);
    }

    // === real bytecode generate/write/verify/load/invoke harness
    // ======================================

    static final class Harness {

        @NotNull private final Path dir;
        @NotNull private final Map<String, KekropClass<?>> universe = new HashMap<>();

        @NotNull
        private final Map<String, KekropPlainClassBuilder> created =
                new java.util.LinkedHashMap<>();

        // Entries of `created` already written+verified by generateGroupImplViaHandler — kept in
        // `created` itself (never removed) so a genuine SECOND createClass(...) for the same name
        // still
        // collides exactly as a live Context would; only skipped by buildWriteAndVerifyGenerated so
        // they
        // are not written twice.
        @NotNull private final java.util.Set<String> alreadyWritten = new java.util.HashSet<>();
        // qNames simulated as resolved from the compile CLASSPATH rather than classesDir —
        // see FakeContext#editNeighbor's own javadoc for why this is the one fixture-side lever
        // needed.
        @NotNull private final java.util.Set<String> libraryQNames = new java.util.HashSet<>();
        private URLClassLoader loader;

        Harness(@NotNull Path dir) {
            this.dir = dir;
        }

        /**
         * Marks {@code qName} as resolved from this run's compile classpath rather than {@code
         * classesDir} — the fixture-side counterpart of a real dependency-jar interface like
         * {@code org.kekrop.web.PageQuery}: no owning {@code Handler} ever dispatches on it (it is not
         * part of the build being processed), so {@link #generateGroupImplViaHandler} must never be
         * called for it — {@link DispatcherGenerator} is expected to create its implementation itself.
         */
        void markAsLibrary(@NotNull String qName) {
            libraryQNames.add(qName);
        }

        void writeAndVerify(@NotNull KekropClass<?> model) throws Exception {
            universe.put(model.getQName(), model);
            // A resolver is supplied unconditionally: a hand-built fixture's own body may call an
            // external method (a group interface's own accessor, Response.of/header/cookie, ...),
            // and
            // the dir already carries every earlier-written fixture's .class by the time this runs,
            // so
            // one resolver scoped to (dir + the runtime jars) always has everything it needs to
            // resolve.
            URLClassLoader probeLoader = freshLoader();
            byte[] bytes =
                    new BytecodeMapper()
                            .write(
                                    model,
                                    WriteOptions.defaults()
                                            .withHierarchyResolver(
                                                    java.lang.classfile.ClassHierarchyResolver
                                                            .ofResourceParsing(probeLoader)
                                                            .orElse(
                                                                    java.lang.classfile
                                                                            .ClassHierarchyResolver
                                                                            .defaultResolver()))
                                            .withExternalCallResolver(
                                                    new ClasspathExternalCallResolver(
                                                            probeLoader)));
            probeLoader.close();
            verifyAndSave(model.getQName(), bytes);
        }

        /**
         * Builds and writes the real {@code <Iface>KekropImpl} bytecode a live engine run would produce
         * for {@code iface} — via the actual, {@code @AutoService}-registered {@code Handler} that owns
         * {@code iface}'s own group-marker annotation, never by calling {@link
         * GroupImplementationGenerator#generate(KekropPlainClassBuilder, KekropInterface, Map)} directly.
         * This is the oracle exists to make possible: a harness that kept building the
         * implementation class by hand would prove nothing about whether a real build actually produces
         * it, which is precisely the original defect ("a test that keeps
         * performing it proves nothing"). The generated dispatcher's own {@code new <Iface>KekropImpl(...)}
         * call needs this class to genuinely exist on the classpath this test loads, exactly as a real
         * build's own handler dispatch would have already produced it before {@link DispatcherGenerator}'s
         * own handler ever runs.
         */
        void generateGroupImplViaHandler(@NotNull KekropInterface iface) throws Exception {
            FakeContext ctx = new FakeContext(iface, universe, created);
            handlerFor(iface).handle(ctx);
            String implQName = GroupImplementationGenerator.implementationQName(iface.getQName());
            KekropPlainClassBuilder implBuilder = created.get(implQName);
            assertThat(implBuilder)
                    .as("the owning Handler must have created " + implQName)
                    .isNotNull();
            writeAndVerify(implBuilder.build());
            // Left in `created` (never removed) so a genuine second create attempt for this same
            // name
            // still collides exactly as a live Context would; `alreadyWritten` only stops
            // buildWriteAndVerifyGenerated() from re-processing it.
            alreadyWritten.add(implQName);
        }

        /**
         * Resolves which of the four thin group-implementation handlers owns {@code iface}'s
         * own group-marker annotation — the identical resolution {@link RouteTableBuilder#groupSource}
         * already performs for the build-time validation step, reused here rather than re-derived.
         */
        @NotNull
        private Handler handlerFor(@NotNull KekropInterface iface) {
            ParameterSource source = RouteTableBuilder.groupSource(iface);
            if (source == null) {
                throw new IllegalStateException(
                        "not a resolvable group interface: " + iface.getQName());
            }
            return switch (source) {
                case PATH -> new PathGroupImplementationHandler();
                case QUERY -> new QueryGroupImplementationHandler();
                case HEADER -> new HeaderGroupImplementationHandler();
                case COOKIE -> new CookieGroupImplementationHandler();
                default -> throw new IllegalStateException("not a group source: " + source);
            };
        }

        /**
         * Reads {@code compiledClass}'s OWN already-compiled {@code .class} bytes (a real javac output on
         * this test's own classpath, e.g. a ready-made {@code kekrop-web} exception) into the fixture
         * universe {@link FakeContext#neighbor} resolves against — the identical need {@code
         * GroupImplementationGeneratorTest#readCompiledEnumFixture} already documents for an enum fixture,
         * here for a real {@code @StatusCode}-carrying exception this test's own controller declares
         * {@code throws}, which {@link RouteTableBuilder#resolveStatusCode} must resolve by name to build
         * the right catch clause.
         */
        void addRealClassToUniverse(@NotNull Class<?> compiledClass) throws Exception {
            String resource = compiledClass.getName().replace('.', '/') + ".class";
            byte[] bytes;
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
                assertThat(in).as("compiled .class for " + compiledClass.getName()).isNotNull();
                bytes = in.readAllBytes();
            }
            universe.put(compiledClass.getName(), new BytecodeMapper().read(bytes));
        }

        /**
         * {@link #addRealClassToUniverse}, plus the same real {@code .class} bytes copied into {@code dir}
         * — for a class the GENERATED code names and must classload or verify against (an enum's class
         * literal), which {@link #freshLoader} only finds under {@code dir}.
         */
        void addRealClassToUniverseAndDisk(@NotNull Class<?> compiledClass) throws Exception {
            addRealClassToUniverse(compiledClass);
            String resource = compiledClass.getName().replace('.', '/') + ".class";
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
                assertThat(in).as("compiled .class for " + compiledClass.getName()).isNotNull();
                Path target = dir.resolve(resource);
                Files.createDirectories(target.getParent());
                Files.write(target, in.readAllBytes());
            }
        }

        void generate(
                @NotNull KekropPlainClass controller,
                @NotNull HttpVerb verb,
                @NotNull KekropClass<?>... extraNeighbors) {
            for (KekropClass<?> extra : extraNeighbors) {
                universe.put(extra.getQName(), extra);
            }
            FakeContext ctx =
                    new FakeContext(
                            controller, universe, created, EngineLog.console(), libraryQNames);
            DispatcherGenerator.generate(ctx, verb);
        }

        /**
         * Two-phase, deliberately: every un-written {@code created} entry is WRITTEN to
         * disk first, in a first full pass over the map, and only THEN verified, in a second full pass —
         * never interleaved write-then-verify one entry at a time, the way this method's own predecessor
         * worked. A class created LAZILY, mid-generation (a LIBRARY group interface's own DIRECT-use
         * implementation, {@code GroupImplementationGenerator#resolveDirectUseImplementationQName}), can
         * land in {@code created}'s own insertion order AFTER the very dispatcher class that already
         * references it by name — {@link #verifyAndSave}'s own comment already documents why
         * verification needs the referenced class's {@code .class} bytes on disk (a real classload
         * against the supplied loader); the OLD single-pass order verified that dispatcher before its own
         * referenced-but-not-yet-written implementation ever reached disk. A real engine run has no such
         * ordering hazard at all (write-once-at-end, `AGENTS.md`'s own "Change tracking"); this harness's
         * own former single-pass shape was the one place order could still matter, and this fixes it.
         */
        void buildWriteAndVerifyGenerated() throws Exception {
            URLClassLoader probeLoader = freshLoader();
            ClasspathExternalCallResolver resolver = new ClasspathExternalCallResolver(probeLoader);
            Map<String, byte[]> pending = new java.util.LinkedHashMap<>();
            for (Map.Entry<String, KekropPlainClassBuilder> entry : created.entrySet()) {
                if (alreadyWritten.contains(entry.getKey())) {
                    continue;
                }
                KekropPlainClass built = entry.getValue().build();
                byte[] bytes =
                        new BytecodeMapper()
                                .write(
                                        built,
                                        WriteOptions.defaults()
                                                .withHierarchyResolver(
                                                        java.lang.classfile.ClassHierarchyResolver
                                                                .ofResourceParsing(probeLoader)
                                                                .orElse(
                                                                        java.lang.classfile
                                                                                .ClassHierarchyResolver
                                                                                .defaultResolver()))
                                                .withExternalCallResolver(resolver));
                pending.put(entry.getKey(), bytes);
            }
            probeLoader.close();
            for (Map.Entry<String, byte[]> entry : pending.entrySet()) {
                writeBytes(entry.getKey(), entry.getValue());
            }
            for (Map.Entry<String, byte[]> entry : pending.entrySet()) {
                verifyBytes(entry.getValue());
            }
        }

        void loadAll() throws Exception {
            loader = freshLoader();
        }

        @NotNull
        private URLClassLoader freshLoader() throws Exception {
            List<URL> urls = new ArrayList<>();
            urls.add(dir.toUri().toURL());
            urls.add(codeSourceUrl(org.kekrop.web.KekropBadRequestException.class));
            urls.add(codeSourceUrl(org.kekrop.web.core.server.KekropWebResponse.class));
            // The idempotency module (test scope): the build classpath an @Idempotent dispatcher
            // resolves the store on.
            urls.add(codeSourceUrl(org.kekrop.web.idempotency.KekropIdempotencyStore.class));
            // KekropJson reads an enum constant's @Code through Jackson, so a body enum binds only
            // with it visible.
            urls.add(codeSourceUrl(org.kekrop.enum_.code.Code.class));
            urls.add(codeSourceUrl(com.fasterxml.jackson.databind.ObjectMapper.class));
            urls.add(codeSourceUrl(com.fasterxml.jackson.core.JsonProcessingException.class));
            urls.add(codeSourceUrl(com.fasterxml.jackson.annotation.JsonInclude.class));
            // ProblemDetails.titleFor reaches the status table at runtime.
            urls.add(codeSourceUrl(org.eclipse.jetty.http.HttpStatus.class));
            // KekropWebRequest#headers itemises a header with Jetty's QuotedCSV (jetty-http), which
            // links
            // against jetty-io and jetty-util; this isolated loader sees only what is listed here.
            urls.add(codeSourceUrl(org.eclipse.jetty.io.QuietException.class));
            urls.add(codeSourceUrl(org.eclipse.jetty.util.StringUtil.class));
            return new URLClassLoader(
                    urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
        }

        @NotNull
        private static URL codeSourceUrl(@NotNull Class<?> type) {
            return type.getProtectionDomain().getCodeSource().getLocation();
        }

        private void verifyAndSave(@NotNull String qName, byte @NotNull [] bytes) throws Exception {
            // Written to disk BEFORE verifying, deliberately — see writeBytes/verifyBytes's own
            // javadoc.
            writeBytes(qName, bytes);
            verifyBytes(bytes);
        }

        /** Writes {@code qName}'s already-generated {@code bytes} to disk, under {@code dir} — the write
         * half of {@link #verifyAndSave}, split out so {@link #buildWriteAndVerifyGenerated}
         * can write every pending class BEFORE verifying any of them (see its own javadoc for why). */
        private void writeBytes(@NotNull String qName, byte @NotNull [] bytes) throws Exception {
            Path target = dir.resolve(qName.replace('.', '/') + ".class");
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
        }

        /**
         * Verifies the already-generated {@code bytes} with {@code BytecodeAssertions} — the
         * verify half of {@link #verifyAndSave}, split out. the verifier's own
         * SimpleVerifier resolves a referenced type's identity (e.g. "is IdPath actually an interface?",
         * needed to check an invokeinterface's own owner) via a real classload against the SUPPLIED
         * loader, never skipped just because loadClass=false — a hand-built test fixture (never on the
         * real test classpath) is therefore invisible to it unless its own {@code .class} already sits in
         * {@code dir}, which this loader also covers — so a caller MUST have already written every class
         * {@code bytes} references (directly or not) before calling this, {@link #writeBytes} included.
         */
        private void verifyBytes(byte @NotNull [] bytes) throws Exception {
            try (URLClassLoader verifyLoader = freshLoader()) {
                BytecodeAssertions.assertValid(bytes, verifyLoader);
            }
        }

        @NotNull
        Object newRequest(
                @NotNull String verbName,
                @NotNull String path,
                @NotNull Map<String, String> pathVariables,
                @NotNull Map<String, List<String>> queryParams,
                @NotNull Map<String, List<String>> headers,
                @NotNull Map<String, String> cookies)
                throws Exception {
            return newRequest(
                    verbName, path, pathVariables, queryParams, headers, cookies, new byte[0]);
        }

        /**
         * Same as the six-argument overload, with an explicit request body (the multipart
         * tests), and the harness's own {@link #defaultConfig} — see the eight-argument overload below
         * for a request built against a NON-default {@code KekropWebConfig} (the oracle).
         */
        @NotNull
        Object newRequest(
                @NotNull String verbName,
                @NotNull String path,
                @NotNull Map<String, String> pathVariables,
                @NotNull Map<String, List<String>> queryParams,
                @NotNull Map<String, List<String>> headers,
                @NotNull Map<String, String> cookies,
                byte @NotNull [] body)
                throws Exception {
            Class<?> configClass =
                    Class.forName("org.kekrop.web.core.config.KekropWebConfig", true, loader);
            return newRequest(
                    verbName,
                    path,
                    pathVariables,
                    queryParams,
                    headers,
                    cookies,
                    body,
                    defaultConfig(configClass));
        }

        /**
         * Same as the seven-argument overload, with an explicit {@code KekropWebConfig} instance rather
         * than the harness's own {@link #defaultConfig} — the oracle: a {@code
         * KekropWebRequest} built with a NON-default config (see {@link #configWithMaxUploadSizePerFileBytes})
         * lets a test prove the generated dispatcher's multipart binding actually reads {@code
         * request.config()} at request time, rather than a value baked into the generated code, since a
         * limit only THIS config carries could never be satisfied by a hardcoded {@code DEFAULT_*} one.
         * Builds a {@code KekropWebRequest} without naming its constructor's parameter list by
         * position —, following the same discipline {@link #buildResponse} already established for
         * {@code
         * KekropWebResponse}: naming the parameters by position pins this harness to the
         * class's current arity, which is exactly what broke when gave the constructor its
         * ninth parameter, {@code KekropWebConfig config}. Instead this resolves whichever single
         * constructor {@code KekropWebRequest} actually declares and matches each parameter to a value by
         * its own type — {@code HttpVerb}, {@code InputStream} and {@code KekropWebConfig} are each
         * unique, so a NEW uniquely-typed parameter (like {@code config} itself) is picked up
         * automatically. {@code String} and {@code Map} are NOT unique (path/remoteAddress both erase to
         * {@code String}; pathVariables/cookies and queryParams/headers erase to the same raw
         * {@code Map}), so those four are additionally split by their {@code Map}-vs-{@code List} generic
         * shape and then consumed in the method's own declared argument order — the one place this method
         * still relies on an ORDERING rather than pure identity, scoped narrowly to values that are
         * genuinely indistinguishable by type alone.
         *
         * <p><b>{@code scheme} is a THIRD {@code String} parameter, and is handled
         * by POSITION relative to {@code config} rather than added to the {@code strings} iterator above —
         * deliberately, not an oversight.</b> Feeding it through the same ordered iterator as
         * {@code path}/{@code remoteAddress} would silently break the instant a third value were queued
         * there with nothing to signal the mismatch until this iterator itself ran dry (exactly what
         * happened before this fix: {@code NoSuchElementException} in every test exercising this overload).
         * {@code scheme} is instead identified as "whichever {@code String}-typed parameter comes AFTER
         * {@code config} in the constructor's own declared order" — true today because it is the
         * constructor's last parameter, and this harness needs no particular value for it (the
         * generated-dispatcher scope never reads {@code KekropWebRequest#scheme()}), so {@code null} is
         * always correct here regardless of what a future caller might eventually want to test.
         */
        @NotNull
        Object newRequest(
                @NotNull String verbName,
                @NotNull String path,
                @NotNull Map<String, String> pathVariables,
                @NotNull Map<String, List<String>> queryParams,
                @NotNull Map<String, List<String>> headers,
                @NotNull Map<String, String> cookies,
                byte @NotNull [] body,
                @NotNull Object config)
                throws Exception {
            return newRequest(
                    verbName,
                    path,
                    pathVariables,
                    queryParams,
                    headers,
                    cookies,
                    new ByteArrayInputStream(body),
                    config);
        }

        /** Same as the stream overload below, with the harness's own {@link #defaultConfig}. */
        @NotNull
        Object newRequest(
                @NotNull String verbName,
                @NotNull String path,
                @NotNull Map<String, String> pathVariables,
                @NotNull Map<String, List<String>> queryParams,
                @NotNull Map<String, List<String>> headers,
                @NotNull Map<String, String> cookies,
                @NotNull InputStream bodyStream)
                throws Exception {
            Class<?> configClass =
                    Class.forName("org.kekrop.web.core.config.KekropWebConfig", true, loader);
            return newRequest(
                    verbName,
                    path,
                    pathVariables,
                    queryParams,
                    headers,
                    cookies,
                    bodyStream,
                    defaultConfig(configClass));
        }

        /**
         * Same as the byte-array overload, with the caller's own body stream, so a test can observe whether
         * the generated dispatcher read it at all.
         */
        @NotNull
        Object newRequest(
                @NotNull String verbName,
                @NotNull String path,
                @NotNull Map<String, String> pathVariables,
                @NotNull Map<String, List<String>> queryParams,
                @NotNull Map<String, List<String>> headers,
                @NotNull Map<String, String> cookies,
                @NotNull InputStream bodyStream,
                @NotNull Object config)
                throws Exception {
            Class<?> verbClass = Class.forName("org.kekrop.web.core.route.HttpVerb", true, loader);
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object verb = Enum.valueOf((Class) verbClass, verbName);
            Class<?> requestClass =
                    Class.forName("org.kekrop.web.core.server.KekropWebRequest", true, loader);
            Class<?> configClass =
                    Class.forName("org.kekrop.web.core.config.KekropWebConfig", true, loader);

            Constructor<?>[] declaredCtors = requestClass.getDeclaredConstructors();
            if (declaredCtors.length != 1) {
                throw new IllegalStateException(
                        "KekropWebRequest: expected exactly one declared constructor, found "
                                + declaredCtors.length);
            }
            Constructor<?> ctor = declaredCtors[0];
            ctor.setAccessible(true);

            // path, target (the path as sent, no query), remoteAddress: the String parameters
            // before config, in order.
            Iterator<String> strings = List.of(path, path, "127.0.0.1").iterator();
            Iterator<Map<String, String>> stringMaps = List.of(pathVariables, cookies).iterator();
            Iterator<Map<String, List<String>>> listMaps = List.of(queryParams, headers).iterator();

            Class<?>[] paramTypes = ctor.getParameterTypes();
            Type[] genericParamTypes = ctor.getGenericParameterTypes();
            int configIndex = -1;
            for (int i = 0; i < paramTypes.length; i++) {
                if (paramTypes[i] == configClass) {
                    configIndex = i;
                    break;
                }
            }
            Object[] args = new Object[paramTypes.length];
            for (int i = 0; i < paramTypes.length; i++) {
                Class<?> paramType = paramTypes[i];
                if (paramType == verbClass) {
                    args[i] = verb;
                } else if (paramType == InputStream.class) {
                    args[i] = bodyStream;
                } else if (paramType == configClass) {
                    args[i] = config;
                } else if (paramType == String.class) {
                    // A String parameter AFTER config is a later trailing addition (e.g. scheme),
                    // never one of the original path/remoteAddress values - see this method's own
                    // Javadoc for why null is always correct here.
                    args[i] = (configIndex >= 0 && i > configIndex) ? null : strings.next();
                } else if (paramType == Map.class) {
                    args[i] =
                            genericParamTypes[i].getTypeName().contains("List")
                                    ? listMaps.next()
                                    : stringMaps.next();
                } else {
                    throw new IllegalStateException(
                            "KekropWebRequest: unsupported constructor parameter type "
                                    + paramType);
                }
            }
            return ctor.newInstance(args);
        }

        /**
         * Builds a default {@code KekropWebConfig} — a record — without naming its own canonical
         * constructor's parameter list either: reads {@code KekropWebConfig}'s record
         * components (which the JVM guarantees are declared, and therefore returned, in the exact same
         * order as the canonical constructor's own parameters) and looks up each one's own
         * {@code DEFAULT_<COMPONENT_NAME>} constant by name — the convention {@code KekropWebConfig}'s own
         * Javadoc already documents for every component. This survives a component being added, removed
         * or reordered the same way {@link #newRequest} now survives a constructor parameter change.
         */
        @NotNull
        private Object defaultConfig(@NotNull Class<?> configClass) throws Exception {
            return configWithOverride(configClass, null, null);
        }

        /**
         * Same as {@link #defaultConfig}, with exactly one named record component overridden to an
         * explicit value rather than its {@code DEFAULT_<COMPONENT_NAME>} constant — the
         * oracle seam: a test reaches a {@code KekropWebConfig} carrying a limit no {@code DEFAULT_*}
         * constant could be mistaken for, through the SAME reflective, arity-agnostic construction
         * {@link #defaultConfig} already uses, rather than a hardcoded constructor call that would pin
         * this harness back to {@code KekropWebConfig}'s current component order/arity.
         */
        @NotNull
        private Object configWithOverride(
                @NotNull Class<?> configClass,
                @Nullable String overrideComponentName,
                @Nullable Object overrideValue)
                throws Exception {
            RecordComponent[] components = configClass.getRecordComponents();
            if (components == null) {
                throw new IllegalStateException("KekropWebConfig: expected a record, found none");
            }
            Constructor<?>[] declaredCtors = configClass.getDeclaredConstructors();
            if (declaredCtors.length != 1) {
                throw new IllegalStateException(
                        "KekropWebConfig: expected exactly one declared constructor, found "
                                + declaredCtors.length);
            }
            Constructor<?> ctor = declaredCtors[0];
            ctor.setAccessible(true);
            Object[] args = new Object[components.length];
            for (int i = 0; i < components.length; i++) {
                if (components[i].getName().equals(overrideComponentName)) {
                    args[i] = overrideValue;
                } else {
                    String constantName = "DEFAULT_" + toUpperSnakeCase(components[i].getName());
                    args[i] = configClass.getField(constantName).get(null);
                }
            }
            return ctor.newInstance(args);
        }

        /**
         * A {@code KekropWebConfig} identical to {@link #defaultConfig} except for
         * {@code maxUploadSizePerFileBytes}, set to {@code maxUploadSizePerFileBytes} — the
         * oracle: this value is chosen by every call site far below {@code
         * KekropWebConfig#DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES} (10 MiB), so a generated dispatcher that
         * regressed back to the hardcoded {@code DEFAULT_*} constants would accept a file this small
         * request the DEFAULT-sized ceiling was never going to reject — the same request the configured,
         * live ceiling correctly rejects, and the ONLY way a test can tell the two apart.
         */
        @NotNull
        Object configWithMaxUploadSizePerFileBytes(long maxUploadSizePerFileBytes)
                throws Exception {
            Class<?> configClass =
                    Class.forName("org.kekrop.web.core.config.KekropWebConfig", true, loader);
            return configWithOverride(
                    configClass, "maxUploadSizePerFileBytes", maxUploadSizePerFileBytes);
        }

        @NotNull
        private static String toUpperSnakeCase(@NotNull String camelCase) {
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < camelCase.length(); i++) {
                char c = camelCase.charAt(i);
                if (Character.isUpperCase(c) && i > 0) {
                    result.append('_');
                }
                result.append(Character.toUpperCase(c));
            }
            return result.toString();
        }

        @NotNull
        CapturedResponse invokeRegistrar(@NotNull String registrarQName, @NotNull Object request)
                throws Exception {
            CapturedResponse captured = new CapturedResponse();
            invokeRegistrar(registrarQName, request, captured);
            return captured;
        }

        /** As above, into {@code captured}, which stays readable when the handler throws. */
        void invokeRegistrar(
                @NotNull String registrarQName,
                @NotNull Object request,
                @NotNull CapturedResponse captured)
                throws Exception {
            Class<?> requestClass =
                    Class.forName("org.kekrop.web.core.server.KekropWebRequest", true, loader);
            Class<?> responseClass =
                    Class.forName("org.kekrop.web.core.server.KekropWebResponse", true, loader);
            Class<?> handlerIface =
                    Class.forName("org.kekrop.web.core.server.KekropWebHandler", true, loader);
            Class<?> routeTableClass =
                    Class.forName("org.kekrop.web.core.route.RouteTable", true, loader);
            Class<?> builderClass =
                    Class.forName("org.kekrop.web.core.route.RouteTable$Builder", true, loader);
            Class<?> verbClass = Class.forName("org.kekrop.web.core.route.HttpVerb", true, loader);
            Class<?> handledClass =
                    Class.forName("org.kekrop.web.core.route.RouteMatch$Handled", true, loader);

            Object builder = routeTableClass.getMethod("builder").invoke(null);
            Class<?> registrarClass = Class.forName(registrarQName, true, loader);
            Object registrar = registrarClass.getDeclaredConstructor().newInstance();
            registrarClass.getMethod("register", builderClass).invoke(registrar, builder);
            Object table = builderClass.getMethod("build").invoke(builder);

            Object verb = requestClass.getMethod("verb").invoke(request);
            String path = (String) requestClass.getMethod("path").invoke(request);
            Object match =
                    table.getClass()
                            .getMethod("match", String.class, verbClass)
                            .invoke(table, path, verb);
            assertThat(handledClass.isInstance(match)).as("route must match").isTrue();
            Object handler = handledClass.getMethod("handler").invoke(match);

            Object response = buildResponse(captured);
            handlerIface
                    .getMethod("handle", requestClass, responseClass)
                    .invoke(handler, request, response);
        }

        /**
         * Reads the generated registrar's own {@code declaredHeaderNames()} override directly — no
         * request/response plumbing needed, unlike {@link #invokeRegistrar}, since this member is never
         * invoked per request ({@code KekropWebRouteRegistrar#declaredHeaderNames}'s own
         * javadoc).
         */
        @NotNull
        @SuppressWarnings("unchecked")
        Set<String> declaredHeaderNames(@NotNull String registrarQName) throws Exception {
            Class<?> registrarClass = Class.forName(registrarQName, true, loader);
            Object registrar = registrarClass.getDeclaredConstructor().newInstance();
            return (Set<String>) registrarClass.getMethod("declaredHeaderNames").invoke(registrar);
        }

        /**
         * Registers {@code registrarQName} into a fresh {@code RouteTable.Builder}, matches {@code path}
         * / {@code verbName} against the built table, and reads back {@code RouteMatch.Handled
         * #maxBodySizeBytes()} — the "did the resolved per-route cap actually
         * reach the core route registration" oracle, no request/response plumbing needed, the same
         * shape {@link #declaredHeaderNames} already uses for a registrar-only read.
         */
        @Nullable
        Long matchMaxBodySizeBytes(
                @NotNull String registrarQName, @NotNull String path, @NotNull String verbName)
                throws Exception {
            Class<?> routeTableClass =
                    Class.forName("org.kekrop.web.core.route.RouteTable", true, loader);
            Class<?> builderClass =
                    Class.forName("org.kekrop.web.core.route.RouteTable$Builder", true, loader);
            Class<?> verbClass = Class.forName("org.kekrop.web.core.route.HttpVerb", true, loader);
            Class<?> handledClass =
                    Class.forName("org.kekrop.web.core.route.RouteMatch$Handled", true, loader);

            Object builder = routeTableClass.getMethod("builder").invoke(null);
            Class<?> registrarClass = Class.forName(registrarQName, true, loader);
            Object registrar = registrarClass.getDeclaredConstructor().newInstance();
            registrarClass.getMethod("register", builderClass).invoke(registrar, builder);
            Object table = builderClass.getMethod("build").invoke(builder);

            @SuppressWarnings({"unchecked", "rawtypes"})
            Object verb = Enum.valueOf((Class) verbClass, verbName);
            Object match =
                    table.getClass()
                            .getMethod("match", String.class, verbClass)
                            .invoke(table, path, verb);
            assertThat(handledClass.isInstance(match)).as("route must match").isTrue();
            return (Long) handledClass.getMethod("maxBodySizeBytes").invoke(match);
        }

        /**
         * Reads a {@code public static int} field's own CURRENT value off an already-loaded class — the
         * "at most once per request" oracle: a real invocation COUNT, not merely
         * a bound value, is what actually distinguishes one call from two.
         */
        int readStaticIntField(@NotNull String qName, @NotNull String fieldName) throws Exception {
            Class<?> clazz = Class.forName(qName, true, loader);
            return clazz.getField(fieldName).getInt(null);
        }

        /**
         * Builds a {@code KekropWebResponse} without naming its constructor's parameter list.
         * Naming the parameters by position pins this harness to the class's current arity; instead this
         * resolves whichever single constructor {@code KekropWebResponse} actually declares and matches
         * each parameter to a value **by type**, so adding, removing or reordering a constructor
         * parameter never breaks this method again. The three JDK functional types are matched to the
         * capturing lambdas below; the body sink and the stream sink (both matched by name, since this
         * harness must actually capture what each writes to assert on it — added the stream
         * sink capture, {@code writeDownload}'s own seam) get a capturing proxy each; any OTHER interface
         * parameter gets a generic no-op proxy, since nothing this test exercises needs it to do anything
         * but satisfy the constructor's own {@code @NotNull} contract.
         */
        @NotNull
        // Every InvocationHandler built below is a throwaway, single-purpose dispatcher for exactly
        // one expected interface method call - none is ever compared, hashed or stringified by this
        // test, so the inspection's premise (hashCode/equals/toString must be implemented) never
        // applies.
        @SuppressWarnings("SuspiciousInvocationHandlerImplementation")
        private Object buildResponse(@NotNull CapturedResponse captured) throws Exception {
            Class<?> responseClass =
                    Class.forName("org.kekrop.web.core.server.KekropWebResponse", true, loader);
            Class<?> bodySinkClass =
                    Class.forName(
                            "org.kekrop.web.core.server.KekropWebResponse$BodySink", true, loader);
            Class<?> streamSinkClass =
                    Class.forName(
                            "org.kekrop.web.core.server.KekropWebResponse$StreamSink",
                            true,
                            loader);

            Constructor<?>[] declaredCtors = responseClass.getDeclaredConstructors();
            if (declaredCtors.length != 1) {
                throw new IllegalStateException(
                        "KekropWebResponse: expected exactly one declared constructor, found "
                                + declaredCtors.length);
            }
            Constructor<?> ctor = declaredCtors[0];
            ctor.setAccessible(true);

            IntConsumer statusWriter = code -> captured.status = code;
            BiConsumer<String, String> headerWriter =
                    (name, value) ->
                            captured.headers
                                    .computeIfAbsent(name, ignored -> new ArrayList<>())
                                    .add(value);
            Consumer<Object> cookieWriter = captured.cookies::add;
            InvocationHandler bodySinkHandler =
                    (proxy, method, args) -> {
                        captured.body = (byte[]) args[0];
                        return null;
                    };
            Object bodySinkProxy =
                    Proxy.newProxyInstance(
                            bodySinkClass.getClassLoader(),
                            new Class<?>[] {bodySinkClass},
                            bodySinkHandler);
            InvocationHandler streamSinkHandler =
                    (proxy, method, args) -> {
                        try (InputStream content = (InputStream) args[0]) {
                            captured.streamedBody = content.readAllBytes();
                        }
                        return null;
                    };
            Object streamSinkProxy =
                    Proxy.newProxyInstance(
                            streamSinkClass.getClassLoader(),
                            new Class<?>[] {streamSinkClass},
                            streamSinkHandler);

            Class<?>[] paramTypes = ctor.getParameterTypes();
            Object[] args = new Object[paramTypes.length];
            for (int i = 0; i < paramTypes.length; i++) {
                Class<?> paramType = paramTypes[i];
                if (paramType == IntConsumer.class) {
                    args[i] = statusWriter;
                } else if (paramType == BiConsumer.class) {
                    args[i] = headerWriter;
                } else if (paramType == Consumer.class) {
                    args[i] = cookieWriter;
                } else if (paramType == bodySinkClass) {
                    args[i] = bodySinkProxy;
                } else if (paramType == streamSinkClass) {
                    args[i] = streamSinkProxy;
                } else if (paramType.isInterface()) {
                    InvocationHandler noOpHandler = (proxy, method, methodArgs) -> null;
                    args[i] =
                            Proxy.newProxyInstance(
                                    paramType.getClassLoader(),
                                    new Class<?>[] {paramType},
                                    noOpHandler);
                } else {
                    throw new IllegalStateException(
                            "KekropWebResponse: unsupported constructor parameter type "
                                    + paramType);
                }
            }
            return ctor.newInstance(args);
        }

        static final class CapturedResponse {
            int status = 200;
            byte[] body = new byte[0];
            byte @Nullable [] streamedBody;
            @NotNull final Map<String, List<String>> headers = new HashMap<>();
            @NotNull final List<Object> cookies = new ArrayList<>();
        }
    }

    /**
     * A {@link Context} test double whose {@link #createClass} ACTUALLY creates and tracks a real
     * {@link KekropPlainClassBuilder} (unlike {@code OpenApiFragmentGeneratorTest}'s own {@code
     * FakeContext}, which never needs one) — {@link DispatcherGenerator} calls it to create both the
     * registrar and every per-method dispatcher class, and one of the four thin
     * group-implementation handlers calls it to create the group's own implementation class. {@code
     * current} is a plain {@link KekropClass}, not narrowed to {@link KekropPlainClass}, precisely so
     * the SAME double can stand in for a group INTERFACE being handled, not only a controller.
     */
    private static final class FakeContext implements Context {

        @NotNull private final Map<Class<?>, Object> runState = new HashMap<>();

        // A verb handler gathers its routes through the run-scoped store; a plain map is enough
        // here.
        @NotNull
        @Override
        public <T> T runState(
                @NotNull Class<T> key, @NotNull java.util.function.Supplier<? extends T> factory) {
            return key.cast(runState.computeIfAbsent(key, k -> factory.get()));
        }

        @NotNull private final KekropClass<?> current;
        @NotNull private final Map<String, KekropClass<?>> universe;
        @NotNull private final Map<String, KekropPlainClassBuilder> created;
        @NotNull private final EngineLog log;
        // qNames this fixture simulates as resolved from the run's compile CLASSPATH (a
        // dependency-jar interface, e.g. the real org.kekrop.web.PageQuery) rather than classesDir
        // —
        // editNeighbor fails fast for these, mirroring the real ClassWorld's own read-only
        // distinction
        // , which is the ONLY signal GroupImplementationGenerator#isLibraryInterface needs.
        @NotNull private final Set<String> libraryQNames;
        // the ordered record of what the generators did through this Context - "class:<qName>"
        // per createClass, "resource:<path>" per registerResource, "edit:<qName>" per
        // editClass/editNeighbor.
        @NotNull final List<String> events = new ArrayList<>();

        FakeContext(@NotNull KekropClass<?> current, @NotNull KekropClass<?>... neighbors) {
            this(current, universeOf(current, neighbors), new HashMap<>(), EngineLog.console());
        }

        FakeContext(@NotNull KekropClass<?> current, @NotNull EngineLog log) {
            this(current, universeOf(current), new HashMap<>(), log);
        }

        FakeContext(
                @NotNull KekropClass<?> current,
                @NotNull Map<String, KekropClass<?>> universe,
                @NotNull Map<String, KekropPlainClassBuilder> created) {
            this(current, universe, created, EngineLog.console());
        }

        FakeContext(
                @NotNull KekropClass<?> current,
                @NotNull Map<String, KekropClass<?>> universe,
                @NotNull Map<String, KekropPlainClassBuilder> created,
                @NotNull EngineLog log) {
            this(current, universe, created, log, java.util.Set.of());
        }

        FakeContext(
                @NotNull KekropClass<?> current,
                @NotNull Map<String, KekropClass<?>> universe,
                @NotNull Map<String, KekropPlainClassBuilder> created,
                @NotNull EngineLog log,
                @NotNull Set<String> libraryQNames) {
            this.current = current;
            this.universe = universe;
            this.universe.put(current.getQName(), current);
            this.created = created;
            this.log = log;
            this.libraryQNames = libraryQNames;
        }

        @NotNull
        private static Map<String, KekropClass<?>> universeOf(
                @NotNull KekropClass<?> current, @NotNull KekropClass<?>... neighbors) {
            Map<String, KekropClass<?>> map = new HashMap<>();
            map.put(current.getQName(), current);
            for (KekropClass<?> neighbor : neighbors) {
                map.put(neighbor.getQName(), neighbor);
            }
            return map;
        }

        @NotNull
        @Override
        public KekropClass<?> currentClass() {
            return current;
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editClass() {
            events.add("edit:" + current.getQName());
            throw new UnsupportedOperationException("not needed by DispatcherGenerator");
        }

        @NotNull
        @Override
        public KekropClass<?> neighbor(@NotNull String qName) {
            KekropClass<?> found = universe.get(qName);
            if (found != null) {
                return found;
            }
            // the real ClassWorld backs neighbor()/createClass() with the SAME entries map
            // (verified directly against ClassWorld#loadNeighbor/#createClass — a class
            // Context#createClass
            // registered earlier this run is found by a later Context#neighbor(...) call for the
            // identical
            // qName, no re-read). This fixture's own `universe`/`created` split would otherwise
            // make that
            // reuse invisible here, which is exactly the "one per package, shared" property
            // GroupImplementationGenerator#resolveDirectUseImplementationQName depends on to avoid
            // a
            // second createClass(...) collision for a qName it already created earlier this run.
            KekropPlainClassBuilder createdBuilder = created.get(qName);
            if (createdBuilder != null) {
                return createdBuilder.build();
            }
            throw new EngineException("no such neighbor in this fixture universe: " + qName);
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editNeighbor(@NotNull String qName) {
            events.add("edit:" + qName);
            // GroupImplementationGenerator#isLibraryInterface probes this exact call to tell
            // a library (classpath-resolved, read-only) group interface apart from an in-build one
            // —
            // mirrors the real ClassWorld.Entry#edit()'s own readOnly-checked-first fail-fast,
            // never mutating anything (the returned builder, when one is returned, is a fresh
            // fabrication over the fixture's own current model, exactly like the real
            // Entry#edit()'s
            // first-call builder seed).
            if (libraryQNames.contains(qName)) {
                throw new EngineException(
                        "cannot edit neighbor "
                                + qName
                                + ": simulated compile-classpath"
                                + " (read-only) fixture");
            }
            KekropClass<?> found = universe.get(qName);
            if (found == null) {
                throw new EngineException("no such neighbor in this fixture universe: " + qName);
            }
            return found.createBuilder();
        }

        @NotNull
        @Override
        public KekropPlainClassBuilder createClass(@NotNull String qName) {
            // Mirrors the real Context#createClass contract's own duplicate-registration refusal:
            // a fake that silently overwrote a second create for the same name would let a design
            // that (wrongly) tried to create a group's implementation once per verb/controller look
            // like
            // it worked in this harness while it would actually collide against a live engine.
            if (created.containsKey(qName)) {
                throw new EngineException("class already registered this run: " + qName);
            }
            KekropPlainClassBuilder builder = new KekropPlainClassBuilder(qName);
            created.put(qName, builder);
            events.add("class:" + qName);
            return builder;
        }

        @Override
        public void registerResource(@NotNull String path, byte @NotNull [] content) {
            events.add("resource:" + path);
        }

        @NotNull
        @Override
        public List<MethodTrigger> triggeringMethods() {
            return List.of();
        }

        @Override
        public void relocateBodyToHelper(
                @NotNull KekropPlainMethod method, @NotNull String helperName) {
            throw new UnsupportedOperationException("not needed by DispatcherGenerator");
        }

        @NotNull
        @Override
        public EngineLog log() {
            return log;
        }
    }
}
