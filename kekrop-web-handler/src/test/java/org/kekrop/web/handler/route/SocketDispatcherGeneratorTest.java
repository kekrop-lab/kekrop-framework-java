package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.reflect.Constructor;
import java.lang.reflect.Type;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.WriteOptions;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.ClasspathExternalCallResolver;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.Handler;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameterBuilder;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClassBuilder;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReferenceBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;

/**
 * The end-to-end oracle for {@link SocketDispatcherGenerator}: every build-error case
 * is proven against a hand-built fixture, and the happy path is proven by
 * actually generating the registrar/dispatcher pair to real bytecode, verifying it with ASM's {@code
 * ClassFile.verify} ({@code qa/project_patterns.md}), loading it via a fresh classloader, and invoking
 * it through the SAME {@code org.kekrop.web.core.server}/{@code route} runtime classes a live server
 * actually uses — the same style {@link DispatcherGeneratorTest} already established for this
 * module.
 */
class SocketDispatcherGeneratorTest {

    private static final String STRING_TYPE_QNAME = "java.lang.String";

    // Pins WEB-HANDLER-SOCKET-3, WEB-HANDLER-SOCKET-8.
    @Test
    @DisplayName(
            "a @PathGroup-bound @Socket connects, receives a @ToSender welcome, dispatches an "
                    + "@OnMessage by its 'type' label, and closes with a @ToSender echo of the group binding read "
                    + "BACK off the connection's keyed attachment slot")
    void happyPathConnectDispatchClose(@TempDir Path dir) throws Exception {
        KekropInterface campaignPath =
                groupInterface(
                        "com.example.CampaignPath",
                        "org.kekrop.web.PathGroup",
                        plainMethod("campaignId", longType()));
        KekropPlainClass item = itemDto();
        KekropPlainClass moveMessage = moveMessageDto();

        KekropMethodParameter welcomeParam =
                new KekropMethodParameterBuilder("p", complexType(campaignPath.getQName())).build();
        KekropExpression welcomeId =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(welcomeParam))
                        .withOwnerType(complexType(campaignPath.getQName()))
                        .withMethodName("campaignId")
                        .withReturnType(returnTypeOf(longType()))
                        .build();
        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .withParameter(welcomeParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(complexType(item.getQName()))
                                                        .withArgument(welcomeId)
                                                        .build())
                                        .build())
                        .build();

        KekropMethodParameter moveParam =
                new KekropMethodParameterBuilder("msg", complexType(moveMessage.getQName()))
                        .build();
        KekropPlainMethod move =
                new KekropPlainMethodBuilder("move")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.OnMessage"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), "move")
                                        .build())
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .withParameter(moveParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(complexType(item.getQName()))
                                                        .withArgument(
                                                                new org.kekrop.model.ast.expression
                                                                                .literal.long_
                                                                                .LongLiteralExpressionBuilder()
                                                                        .withValue(99L)
                                                                        .build())
                                                        .build())
                                        .build())
                        .build();

        // leave (@OnClose) is the ONLY callback in this fixture that reads a group binding BACK off
        // the
        // connection's attachment slot (welcome reads it straight off the connect-time
        // KekropWebRequest;
        // move binds no group at all) — it is therefore given a @ToSender echo of the group-bound
        // value,
        // asserted below, so a wrong/swapped FRAMEWORK_BINDINGS_KEY or a broken keyed read produces
        // a
        // visible, failing assertion instead of an NPE silently swallowed into the generated
        // try/catch's
        // {"type":"error",...} send.
        KekropMethodParameter leaveParam =
                new KekropMethodParameterBuilder("p", complexType(campaignPath.getQName())).build();
        KekropExpression leaveId =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(leaveParam))
                        .withOwnerType(complexType(campaignPath.getQName()))
                        .withMethodName("campaignId")
                        .withReturnType(returnTypeOf(longType()))
                        .build();
        KekropPlainMethod leave =
                new KekropPlainMethodBuilder("leave")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnClose"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .withParameter(leaveParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(complexType(item.getQName()))
                                                        .withArgument(leaveId)
                                                        .build())
                                        .build())
                        .build();

        KekropPlainClass socketClass =
                new KekropPlainClassBuilder("com.example.GameSocket")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value",
                                                complexType(STRING_TYPE_QNAME),
                                                "/game/{campaignId}")
                                        .build())
                        .withMethod(welcome)
                        .withMethod(move)
                        .withMethod(leave)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(campaignPath);
        h.writeAndVerify(item);
        h.writeAndVerify(moveMessage);
        h.writeAndVerify(socketClass);
        h.generateGroupImplViaHandler(campaignPath);
        h.generate(socketClass);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        List<Object> sent = new ArrayList<>();
        Object connection = h.newConnection("/game/7", sent::add);
        Object request = h.newRequest(Map.of("campaignId", "7"));
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.GameSocket$KekropSocketRegistrar", "/game/7");

        h.callOnOpen(dispatcher, connection, request);
        assertThat(sent)
                .as("welcome (@OnOpen @ToSender) must have sent exactly one message")
                .hasSize(1);
        assertThat(h.fieldValue(sent.getFirst(), "id")).isEqualTo(7L);

        h.callOnMessage(dispatcher, connection, "{\"type\":\"move\",\"direction\":\"north\"}");
        assertThat(sent)
                .as("move (@OnMessage(\"move\") @ToSender) must have sent a second message")
                .hasSize(2);
        assertThat(h.fieldValue(sent.get(1), "id")).isEqualTo(99L);

        // An unrecognized label sends the SAME {"type":"error",...} shape and never throws
        // (the connection stays open on any failure).
        h.callOnMessage(dispatcher, connection, "{\"type\":\"unknown\"}");
        assertThat(sent).hasSize(3);
        assertThat(h.fieldValue(sent.get(2), "type")).isEqualTo("error");

        h.callOnClose(dispatcher, connection);
        assertThat(sent)
                .as(
                        "leave (@OnClose @ToSender) must have sent a fourth message, reading the "
                                + "connect-time group binding BACK off the connection's keyed attachment slot")
                .hasSize(4);
        assertThat(h.fieldValue(sent.get(3), "id")).isEqualTo(7L);
    }

    // Pins WEB-HANDLER-GROUPS-13.
    @Test
    @DisplayName(
            "a @HeaderGroup-bound @OnOpen callback constructs its group implementation with an "
                    + "argument type-assignable to the constructor's own Map parameter — never a NoSuchMethodError "
                    + "(SocketDispatcherGenerator#buildGroupConstructionExpr)")
    void headerGroupBindingInvokesGeneratedConstructor(@TempDir Path dir) throws Exception {
        KekropInterface apiHeaders =
                groupInterface(
                        "com.example.ApiHeaders",
                        "org.kekrop.web.HeaderGroup",
                        nullableHeaderMethod("apiKey"));
        KekropPlainClass item = itemDto();

        KekropMethodParameter headersParam =
                new KekropMethodParameterBuilder("h", complexType(apiHeaders.getQName())).build();
        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .withParameter(headersParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(complexType(item.getQName()))
                                                        .withArgument(
                                                                new org.kekrop.model.ast.expression
                                                                                .literal.long_
                                                                                .LongLiteralExpressionBuilder()
                                                                        .withValue(1L)
                                                                        .build())
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass socketClass = socketClassOf("com.example.ApiSocket", "/api", welcome);

        Harness h = new Harness(dir);
        h.writeAndVerify(apiHeaders);
        h.writeAndVerify(item);
        h.writeAndVerify(socketClass);
        h.generateGroupImplViaHandler(apiHeaders);
        h.generate(socketClass);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        List<Object> sent = new ArrayList<>();
        Object connection = h.newConnection("/api", sent::add);
        Object request = h.newRequest(Map.of());
        Object dispatcher =
                h.invokeRegistrarAndSelect("com.example.ApiSocket$KekropSocketRegistrar", "/api");

        h.callOnOpen(dispatcher, connection, request);

        assertThat(sent)
                .as(
                        "welcome (@OnOpen @ToSender) must have sent exactly one message despite the "
                                + "@HeaderGroup argument never being PATH-sourced")
                .hasSize(1);
        assertThat(h.fieldValue(sent.getFirst(), "id")).isEqualTo(1L);
    }

    // Pins WEB-HANDLER-BINDING-9.
    @Test
    @DisplayName(
            "a @CookieGroup member whose explicit @Cookie(value) key differs from its derived "
                    + "(unchanged method-name) key is looked up under the SAME explicit key the socket dispatcher "
                    + "wrote it under — SocketDispatcherGenerator#describeGroup honours the explicit @Cookie "
                    + "name instead of always deriving the key, so the accessor's own lookup hits and the member "
                    + "does not answer null")
    void cookieGroupMemberWithMismatchedExplicitKeyIsBoundCorrectly(@TempDir Path dir)
            throws Exception {
        KekropInterface sessionCookies =
                groupInterface(
                        "com.example.SessionCookies",
                        "org.kekrop.web.CookieGroup",
                        cookieMethodWithExplicitKey("session", "X-Session-Id"));
        KekropPlainClass stringItem = stringItemDto();

        KekropMethodParameter cookiesParam =
                new KekropMethodParameterBuilder("c", complexType(sessionCookies.getQName()))
                        .build();
        KekropExpression sessionCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(cookiesParam))
                        .withOwnerType(complexType(sessionCookies.getQName()))
                        .withMethodName("session")
                        .withReturnType(returnTypeOf(complexType(STRING_TYPE_QNAME)))
                        .build();
        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(complexType(stringItem.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .withParameter(cookiesParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(
                                                                complexType(stringItem.getQName()))
                                                        .withArgument(sessionCall)
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass socketClass =
                socketClassOf("com.example.SessionSocket", "/session", welcome);

        Harness h = new Harness(dir);
        h.writeAndVerify(sessionCookies);
        h.writeAndVerify(stringItem);
        h.writeAndVerify(socketClass);
        h.generateGroupImplViaHandler(sessionCookies);
        h.generate(socketClass);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        List<Object> sent = new ArrayList<>();
        Object connection = h.newConnection("/session", sent::add);
        Object request =
                h.newRequest(Map.of(), Map.of(), Map.of(), Map.of("X-Session-Id", "abc123"));
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.SessionSocket$KekropSocketRegistrar", "/session");

        h.callOnOpen(dispatcher, connection, request);

        assertThat(sent)
                .as("welcome (@OnOpen @ToSender) must have sent exactly one message")
                .hasSize(1);
        assertThat(h.fieldValue(sent.getFirst(), "value")).isEqualTo("abc123");
    }

    /** A mandatory {@code @HeaderGroup} member {@code List<elementType>} bound to {@code key}. */
    @NotNull
    private static KekropPlainMethod headerListMember(
            @NotNull String name, @NotNull String key, @NotNull KekropType elementType) {
        KekropType listType =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(
                                KekropTypeArgumentList.of(
                                        new KekropTypeArgumentBuilder(elementType).build()))
                        .build();
        return new KekropPlainMethodBuilder(name)
                .withReturnType(listType)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.ABSTRACT)
                .withOwnClass(dummyOwner())
                .withAnnotation(
                        new KekropAnnotationBuilder(complexType("org.kekrop.web.Header"))
                                .withParameter("value", complexType(STRING_TYPE_QNAME), key)
                                .build())
                .build();
    }

    // Pins WEB-HANDLER-BINDING-4, WEB-HANDLER-SOCKET-8.
    @Test
    @DisplayName(
            "a connect-time @HeaderGroup List<String> member hands the @OnOpen callback every "
                    + "comma-separated item of the header in arrival order, and an empty list when the header is absent")
    void connectTimeListHeaderMemberAnswersEveryItemAndAbsentIsEmpty(@TempDir Path dir)
            throws Exception {
        KekropInterface languages =
                groupInterface(
                        "com.example.LanguageHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerListMember(
                                "languages", "Accept-Language", complexType(STRING_TYPE_QNAME)));
        KekropPlainClass stringItem = stringItemDto();
        KekropMethodParameter headersParam =
                new KekropMethodParameterBuilder("h", complexType(languages.getQName())).build();
        KekropType listType =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(
                                KekropTypeArgumentList.of(
                                        new KekropTypeArgumentBuilder(
                                                        complexType(STRING_TYPE_QNAME))
                                                .build()))
                        .build();
        KekropExpression languagesCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(headersParam))
                        .withOwnerType(complexType(languages.getQName()))
                        .withMethodName("languages")
                        .withReturnType(returnTypeOf(listType))
                        .build();
        // String.valueOf(h.languages()) renders the list as "[a, b, c]", so the item count and
        // order show.
        KekropExpression rendered =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(complexType(STRING_TYPE_QNAME))
                        .withMethodName("valueOf")
                        .withReturnType(returnTypeOf(complexType(STRING_TYPE_QNAME)))
                        .withParameterType(complexType("java.lang.Object"))
                        .withArgument(languagesCall)
                        .build();
        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(complexType(stringItem.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .withParameter(headersParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(
                                                                complexType(stringItem.getQName()))
                                                        .withArgument(rendered)
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass socketClass =
                socketClassOf("com.example.LanguageSocket", "/lang", welcome);
        Harness h = new Harness(dir);
        h.writeAndVerify(languages);
        h.writeAndVerify(stringItem);
        h.writeAndVerify(socketClass);
        h.generateGroupImplViaHandler(languages);
        h.generate(socketClass);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.LanguageSocket$KekropSocketRegistrar", "/lang");

        List<Object> sentPresent = new ArrayList<>();
        h.callOnOpen(
                dispatcher,
                h.newConnection("/lang", sentPresent::add),
                h.newRequest(
                        Map.of(),
                        Map.of(),
                        Map.of("accept-language", List.of("de", "ru;q=0.9", "en;q=0.8")),
                        Map.of()));
        List<Object> sentAbsent = new ArrayList<>();
        h.callOnOpen(dispatcher, h.newConnection("/lang", sentAbsent::add), h.newRequest(Map.of()));

        assertThat(sentPresent).hasSize(1);
        assertThat(h.fieldValue(sentPresent.getFirst(), "value"))
                .isEqualTo("[de, ru;q=0.9, en;q=0.8]");
        assertThat(sentAbsent).hasSize(1);
        assertThat(h.fieldValue(sentAbsent.getFirst(), "value")).isEqualTo("[]");
    }

    // Pins WEB-HANDLER-BINDING-4, WEB-HANDLER-VALIDATION-1.
    @Test
    @DisplayName(
            "a connect-time @HeaderGroup List<Integer> member with a non-numeric item is Refused(422 "
                    + "INVALID_PARAMETER) with ONE INVALID_VALUE violation for the member; numeric items are Accepted")
    void connectTimeListHeaderMemberWithANonNumericItemIsRefusedWith422(@TempDir Path dir)
            throws Exception {
        KekropInterface headers =
                groupInterface(
                        "com.example.IdHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerListMember("ids", "X-Ids", complexType("java.lang.Integer")));
        Harness h =
                generateGroupsSocket(
                        dir, groupsSocket("com.example.IdSocket", "/ids", headers), headers);
        Object dispatcher =
                h.invokeRegistrarAndSelect("com.example.IdSocket$KekropSocketRegistrar", "/ids");

        Object refused =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(
                                Map.of(),
                                Map.of(),
                                Map.of("x-ids", List.of("1", "x", "y")),
                                Map.of()));
        Object accepted =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(
                                Map.of(), Map.of(), Map.of("x-ids", List.of("1", "2")), Map.of()));

        assertThat(h.isAccepted(refused)).isFalse();
        Object problem = h.refusedProblem(refused);
        assertThat(h.problemStatus(problem)).isEqualTo(422);
        assertThat(h.problemCode(problem)).isEqualTo("INVALID_PARAMETER");
        assertThat(h.problemErrors(problem))
                .containsExactly(Map.of("code", "INVALID_VALUE", "field", "X-Ids", "in", "header"));
        assertThat(h.isAccepted(accepted)).isTrue();
    }

    // === members of one group reading the same key with different shapes (WEB-HANDLER-GROUPS-14)
    // ===

    @NotNull
    private static KekropType stringListType() {
        return new KekropComplexTypeBuilder()
                .withQName("java.util.List")
                .withArgumentList(
                        KekropTypeArgumentList.of(
                                new KekropTypeArgumentBuilder(complexType(STRING_TYPE_QNAME))
                                        .build()))
                .build();
    }

    /** A group member bound by {@code bindingQName} to {@code key}: a {@code String} ({@code @Nullable} when
     * {@code nullable}) or, when {@code list}, a {@code List<String>}. */
    @NotNull
    private static KekropPlainMethod sharedKeyMember(
            @NotNull String name,
            @NotNull String bindingQName,
            @NotNull String key,
            boolean list,
            boolean nullable) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name)
                        .withReturnType(list ? stringListType() : complexType(STRING_TYPE_QNAME))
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

    /** A socket whose {@code @OnOpen @ToSender} callback takes {@code group} and sends
     * {@code String.valueOf(group.scalar()) + "|" + String.valueOf(group.items())}. */
    @NotNull
    private static KekropPlainClass sharedKeySocket(
            @NotNull String qName,
            @NotNull String path,
            @NotNull KekropInterface group,
            @NotNull KekropPlainClass stringItem) {
        org.kekrop.model.ast.type.complex.KekropComplexType string = complexType(STRING_TYPE_QNAME);
        KekropMethodParameter groupParam =
                new KekropMethodParameterBuilder("group", complexType(group.getQName())).build();
        KekropExpression scalar = sharedKeyValueOf(groupParam, group.getQName(), "scalar", string);
        KekropExpression items =
                sharedKeyValueOf(groupParam, group.getQName(), "items", stringListType());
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
        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(complexType(stringItem.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .withParameter(groupParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(
                                                                complexType(stringItem.getQName()))
                                                        .withArgument(rendering)
                                                        .build())
                                        .build())
                        .build();
        return socketClassOf(qName, path, welcome);
    }

    /** Generates, verifies and loads {@code socketClass} over {@code group}, then opens it once with the given
     * request pieces and answers the one message the callback sent. */
    @NotNull
    private static Object openSharedKeySocket(
            @NotNull Path dir,
            @NotNull KekropPlainClass socketClass,
            @NotNull KekropInterface group,
            @NotNull String path,
            @NotNull Map<String, List<String>> query,
            @NotNull Map<String, List<String>> headers)
            throws Exception {
        java.nio.file.Files.createDirectories(dir);
        KekropPlainClass stringItem = stringItemDto();
        Harness h = new Harness(dir);
        h.writeAndVerify(group);
        h.writeAndVerify(stringItem);
        h.writeAndVerify(socketClass);
        h.generateGroupImplViaHandler(group);
        h.generate(socketClass);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        Object dispatcher =
                h.invokeRegistrarAndSelect(socketClass.getQName() + "$KekropSocketRegistrar", path);

        List<Object> sent = new ArrayList<>();
        h.callOnOpen(
                dispatcher,
                h.newConnection(path, sent::add),
                h.newRequest(Map.of(), query, headers, Map.of()));

        assertThat(sent).hasSize(1);
        assertThat(sent.getFirst().getClass().getName())
                .as("the callback's own message, not the error frame the wholesale catch sends")
                .isEqualTo(stringItem.getQName());
        return h.fieldValue(sent.getFirst(), "value");
    }

    // Pins WEB-HANDLER-GROUPS-14, WEB-CORE-REQUEST-12, WEB-CORE-REQUEST-13.
    @Test
    @DisplayName(
            "a connect-time @HeaderGroup reading Accept-Language through a @Nullable String member and a "
                    + "List<String> member: the String member gets the whole value, the List member the items; an absent "
                    + "header is null and an empty list")
    void connectTimeStringAndListMembersOnOneHeaderEachGetTheirOwnShape(@TempDir Path dir)
            throws Exception {
        KekropInterface headers =
                groupInterface(
                        "com.example.SharedLangHeaders",
                        "org.kekrop.web.HeaderGroup",
                        sharedKeyMember(
                                "scalar", "org.kekrop.web.Header", "Accept-Language", false, true),
                        sharedKeyMember(
                                "items", "org.kekrop.web.Header", "Accept-Language", true, false));
        KekropPlainClass socket =
                sharedKeySocket(
                        "com.example.SharedLangSocket", "/shared-lang", headers, stringItemDto());

        Object present =
                openSharedKeySocket(
                        dir.resolve("present"),
                        socket,
                        headers,
                        "/shared-lang",
                        Map.of(),
                        Map.of("accept-language", List.of("de, ru;q=0.9")));
        Object absent =
                openSharedKeySocket(
                        dir.resolve("absent"), socket, headers, "/shared-lang", Map.of(), Map.of());

        assertThat(present).isEqualTo("de, ru;q=0.9|[de, ru;q=0.9]");
        assertThat(absent).isEqualTo("null|[]");
    }

    // Pins WEB-HANDLER-GROUPS-14, WEB-GROUP-9.
    @Test
    @DisplayName(
            "a connect-time @QueryGroup reading one key through a @Nullable String member and a List<String> "
                    + "member: each gets its own shape; an absent key is null and an empty list")
    void connectTimeStringAndListMembersOnOneQueryKeyEachGetTheirOwnShape(@TempDir Path dir)
            throws Exception {
        KekropInterface query =
                groupInterface(
                        "com.example.SharedTagQuery",
                        "org.kekrop.web.QueryGroup",
                        sharedKeyMember("scalar", "org.kekrop.web.Query", "tag", false, true),
                        sharedKeyMember("items", "org.kekrop.web.Query", "tag", true, false));
        KekropPlainClass socket =
                sharedKeySocket(
                        "com.example.SharedTagSocket", "/shared-tag", query, stringItemDto());

        Object present =
                openSharedKeySocket(
                        dir.resolve("present"),
                        socket,
                        query,
                        "/shared-tag",
                        Map.of("tag", List.of("a")),
                        Map.of());
        Object absent =
                openSharedKeySocket(
                        dir.resolve("absent"), socket, query, "/shared-tag", Map.of(), Map.of());

        assertThat(present).isEqualTo("a|[a]");
        assertThat(absent).isEqualTo("null|[]");
    }

    // === build-error cases (the list) =========================================================

    // Pins WEB-HANDLER-SOCKET-11.
    @Test
    @DisplayName("two methods declaring the same (event, recipient) pair is a build ERROR")
    void duplicateEventRecipientPairIsError() {
        KekropPlainMethod first = onOpenMethod("first", "org.kekrop.web.ToSender");
        KekropPlainMethod second = onOpenMethod("second", "org.kekrop.web.ToSender");
        KekropPlainClass socketClass = socketClassOf("com.example.DupOnOpen", "/x", first, second);

        assertThatThrownBy(() -> SocketDispatcherGenerator.generate(new FakeContext(socketClass)))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("OnOpen")
                .hasMessageContaining("SENDER");
    }

    // Pins WEB-HANDLER-SOCKET-11.
    @Test
    @DisplayName("a duplicate @OnMessage label for the same recipient is a build ERROR")
    void duplicateOnMessageLabelForSameRecipientIsError() {
        KekropPlainMethod first = onMessageMethod("first", "move", "org.kekrop.web.ToSender");
        KekropPlainMethod second = onMessageMethod("second", "move", "org.kekrop.web.ToSender");
        KekropPlainClass socketClass = socketClassOf("com.example.DupLabel", "/x", first, second);

        assertThatThrownBy(() -> SocketDispatcherGenerator.generate(new FakeContext(socketClass)))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("move")
                .hasMessageContaining("SENDER");
    }

    // Pins WEB-HANDLER-SOCKET-9.
    @Test
    @DisplayName("a message method whose parameters cannot be bound is a build ERROR")
    void unbindableParameterIsError() {
        KekropMethodParameter badParam =
                new KekropMethodParameterBuilder("weird", intType()).build();
        KekropPlainMethod bad =
                new KekropPlainMethodBuilder("onOpenBad")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withParameter(badParam)
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass socketClass = socketClassOf("com.example.Unbindable", "/x", bad);

        assertThatThrownBy(() -> SocketDispatcherGenerator.generate(new FakeContext(socketClass)))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("cannot be bound");
    }

    // Pins WEB-HANDLER-SOCKET-10.
    @Test
    @DisplayName("a @Socket path template with no matching @PathGroup method is a build ERROR")
    void pathTemplateWithNoMatchingGroupMethodIsError() {
        KekropPlainMethod onOpen = onOpenMethod("onOpen", null);
        KekropPlainClass socketClass =
                socketClassOf("com.example.NoGroupForTemplate", "/game/{campaignId}", onOpen);

        assertThatThrownBy(() -> SocketDispatcherGenerator.generate(new FakeContext(socketClass)))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("campaignId");
    }

    // Pins WEB-HANDLER-SOCKET-10.
    @Test
    @DisplayName(
            "a @PathGroup method with no matching @Socket template segment is a build ERROR (the reverse)")
    void groupMethodWithNoMatchingTemplateIsError() {
        KekropInterface campaignPath =
                groupInterface(
                        "com.example.CampaignPath2",
                        "org.kekrop.web.PathGroup",
                        plainMethod("campaignId", longType()));
        KekropMethodParameter param =
                new KekropMethodParameterBuilder("p", complexType(campaignPath.getQName())).build();
        KekropPlainMethod onOpen =
                new KekropPlainMethodBuilder("onOpen")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withParameter(param)
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        // No {campaignId} template in the socket's own path — the group member has nothing to bind
        // to.
        KekropPlainClass socketClass =
                socketClassOf("com.example.NoTemplateForGroup", "/game", onOpen);

        assertThatThrownBy(() ->
                        SocketDispatcherGenerator.generate(
                                new FakeContext(socketClass, campaignPath)))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("campaignId");
    }

    // Pins WEB-HANDLER-SOCKET-12.
    @Test
    @DisplayName("a non-static socket callback is a build ERROR")
    void nonStaticCallbackIsError() {
        KekropPlainMethod onOpen =
                new KekropPlainMethodBuilder("onOpen")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass socketClass = socketClassOf("com.example.NonStatic", "/x", onOpen);

        assertThatThrownBy(() -> SocketDispatcherGenerator.generate(new FakeContext(socketClass)))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("static");
    }

    // Pins WEB-HANDLER-SOCKET-12.
    @Test
    @DisplayName("a mutable (non-final) static field on a socket class is a build ERROR")
    void mutableStaticFieldIsError() {
        KekropClassField mutableStatic =
                new KekropClassFieldBuilder()
                        .withName("counter")
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withModifier(KekropModifier.STATIC)
                        .withType(intType())
                        .build();
        KekropPlainClass socketClass =
                new KekropPlainClassBuilder("com.example.MutableStaticField")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), "/x")
                                        .build())
                        .withField(mutableStatic)
                        .build();

        assertThatThrownBy(() -> SocketDispatcherGenerator.generate(new FakeContext(socketClass)))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("counter")
                .hasMessageContaining("static");
    }

    // === connect-time interceptors =============================================================

    // Pins WEB-HANDLER-CONNECT-1, WEB-HANDLER-CONNECT-2, WEB-HANDLER-CONNECT-7.
    @Test
    @DisplayName(
            "a connect-time interceptor runs exactly ONCE, its produced value reaches "
                    + "both an @OnOpen and an @OnMessage parameter bound to its own marker, and onConnect answers "
                    + "Accepted carrying that same value keyed by the marker's own qualified name")
    void connectTimeInterceptorRunsOnceAndReachesEveryCallback(@TempDir Path dir) throws Exception {
        KekropPlainClass item = itemDto();
        KekropPlainClass moveMessage = moveMessageDto();
        KekropAnnotationClass authMarker =
                markerAnnotationDeclaration("com.example.Auth", "com.example.AuthInterceptor");
        KekropPlainClass authInterceptor =
                countingInterceptorClass(
                        "com.example.AuthInterceptor", item.getQName(), "callCount", 42L);

        KekropMethodParameter welcomeParam =
                new KekropMethodParameterBuilder("p", complexType(item.getQName()))
                        .withAnnotation(annotation("com.example.Auth"))
                        .build();
        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .withParameter(welcomeParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(paramRef(welcomeParam))
                                        .build())
                        .build();

        KekropMethodParameter msgParam =
                new KekropMethodParameterBuilder("msg", complexType(moveMessage.getQName()))
                        .build();
        KekropMethodParameter meParam =
                new KekropMethodParameterBuilder("me", complexType(item.getQName()))
                        .withAnnotation(annotation("com.example.Auth"))
                        .build();
        KekropPlainMethod move =
                new KekropPlainMethodBuilder("move")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.OnMessage"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), "move")
                                        .build())
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .withParameter(msgParam)
                        .withParameter(meParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(paramRef(meParam))
                                        .build())
                        .build();

        KekropMethodParameter byeParam =
                new KekropMethodParameterBuilder("me", complexType(item.getQName()))
                        .withAnnotation(annotation("com.example.Auth"))
                        .build();
        KekropPlainMethod leave =
                new KekropPlainMethodBuilder("leave")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnClose"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .withParameter(byeParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(paramRef(byeParam))
                                        .build())
                        .build();

        KekropPlainClass socketClass =
                socketClassOf("com.example.AuthSocket", "/auth", welcome, move, leave);

        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(moveMessage);
        h.writeAndVerify(authInterceptor);
        h.writeAndVerify(socketClass);
        h.generate(socketClass, authMarker);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        List<Object> sent = new ArrayList<>();
        Object connection = h.newConnection("/auth", sent::add);
        Object request = h.newRequest(Map.of());
        Object dispatcher =
                h.invokeRegistrarAndSelect("com.example.AuthSocket$KekropSocketRegistrar", "/auth");

        Object outcome = h.callOnConnect(dispatcher, request);
        assertThat(h.isAccepted(outcome))
                .as("no refusal is declared here — onConnect must accept")
                .isTrue();
        Map<Object, Object> produced = h.acceptedInterceptorValues(outcome);
        assertThat(produced)
                .as("keyed by the marker's own qualified name")
                .containsOnlyKeys("com.example.Auth");
        assertThat(h.fieldValue(produced.get("com.example.Auth"), "id")).isEqualTo(42L);
        h.attachInterceptorValues(connection, produced);

        h.callOnOpen(dispatcher, connection, request);
        assertThat(sent)
                .as("welcome (@OnOpen @ToSender) must read the interceptor value straight back")
                .hasSize(1);
        assertThat(h.fieldValue(sent.getFirst(), "id")).isEqualTo(42L);

        h.callOnMessage(dispatcher, connection, "{\"type\":\"move\",\"direction\":\"north\"}");
        assertThat(sent)
                .as("move (@OnMessage(\"move\") @ToSender) must read the SAME interceptor value")
                .hasSize(2);
        assertThat(h.fieldValue(sent.get(1), "id")).isEqualTo(42L);

        h.callOnClose(dispatcher, connection);
        assertThat(sent)
                .as(
                        "leave (@OnClose @ToSender) reads the SAME interceptor value off the connection")
                .hasSize(3);
        assertThat(h.fieldValue(sent.get(2), "id")).isEqualTo(42L);
        assertThat(
                        java.util.Arrays.stream(dispatcher.getClass().getDeclaredMethods())
                                .map(java.lang.reflect.Method::getName))
                .as("a connect-time interceptor makes the dispatcher override onConnect")
                .contains("onConnect");

        assertThat(h.readStaticIntField("com.example.AuthInterceptor", "callCount"))
                .as(
                        "before() must run exactly once per connection, however many callbacks bind its marker")
                .isEqualTo(1);
    }

    // Pins WEB-HANDLER-CONNECT-8.
    @Test
    @DisplayName(
            "a declared refusal from a connect-time interceptor's before() is mapped to "
                    + "SocketConnectOutcome.Refused carrying the thrown exception's own @StatusCode")
    void connectTimeInterceptorRefusalMapsToStatus(@TempDir Path dir) throws Exception {
        KekropPlainClass refusedException =
                statusCodeExceptionClass("com.example.AuthFailedException", 403);
        KekropAnnotationClass guardMarker =
                markerAnnotationDeclaration("com.example.Guard", "com.example.GuardInterceptor2");
        KekropPlainClass guardInterceptor =
                throwingInterceptorClass(
                        "com.example.GuardInterceptor2", refusedException.getQName());

        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass socketClass =
                new KekropPlainClassBuilder("com.example.GuardedSocket")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.Guard"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), "/guarded")
                                        .build())
                        .withMethod(welcome)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(refusedException);
        h.writeAndVerify(guardInterceptor);
        h.writeAndVerify(socketClass);
        h.generate(socketClass, guardMarker);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest(Map.of());
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.GuardedSocket$KekropSocketRegistrar", "/guarded");

        Object outcome = h.callOnConnect(dispatcher, request);
        assertThat(h.isAccepted(outcome))
                .as("a declared refusal must answer Refused, never Accepted")
                .isFalse();
        Object problem = h.refusedProblem(outcome);
        assertThat(h.problemStatus(problem)).isEqualTo(403);
    }

    // Pins WEB-HANDLER-DISPATCHER-13.
    @Test
    @DisplayName(
            "a connect-time refusal with @StatusCode(422) carries the title "
                    + "\"Unprocessable Entity\", resolved through the same lookup as the HTTP half")
    void connectRefusalWithUnlistedStandardStatusCarriesItsReasonPhrase(@TempDir Path dir)
            throws Exception {
        assertThat(refusalTitle(dir.resolve("a"), 422, "Unproc")).isEqualTo("Unprocessable Entity");
    }

    // Pins WEB-HANDLER-DISPATCHER-13.
    @Test
    @DisplayName(
            "a connect-time refusal with a non-standard status (499) carries the title \"Error\"; "
                    + "403 stays \"Forbidden\"")
    void connectRefusalTitlesForNonStandardAndPreviouslyListedStatuses(@TempDir Path dir)
            throws Exception {
        assertThat(refusalTitle(dir.resolve("a"), 499, "Closed")).isEqualTo("Error");
        assertThat(refusalTitle(dir.resolve("b"), 403, "Denied")).isEqualTo("Forbidden");
    }

    /** Runs a connect whose interceptor throws a {@code @StatusCode(status)} exception and returns the
     * title of the {@code Refused} problem. {@code name} keeps the generated class names unique. */
    @NotNull
    private static String refusalTitle(@NotNull Path dir, int status, @NotNull String name)
            throws Exception {
        java.nio.file.Files.createDirectories(dir);
        KekropPlainClass refusedException =
                statusCodeExceptionClass("com.example." + name + "Exception", status);
        KekropAnnotationClass guardMarker =
                markerAnnotationDeclaration(
                        "com.example." + name + "Guard",
                        "com.example." + name + "GuardInterceptor");
        KekropPlainClass guardInterceptor =
                throwingInterceptorClass(
                        "com.example." + name + "GuardInterceptor", refusedException.getQName());
        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass socketClass =
                new KekropPlainClassBuilder("com.example." + name + "Socket")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example." + name + "Guard"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), "/titled")
                                        .build())
                        .withMethod(welcome)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(refusedException);
        h.writeAndVerify(guardInterceptor);
        h.writeAndVerify(socketClass);
        h.generate(socketClass, guardMarker);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest(Map.of());
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example." + name + "Socket$KekropSocketRegistrar", "/titled");
        Object outcome = h.callOnConnect(dispatcher, request);
        assertThat(h.isAccepted(outcome)).isFalse();
        Object problem = h.refusedProblem(outcome);
        assertThat(h.problemStatus(problem)).isEqualTo(status);
        return (String) problem.getClass().getMethod("title").invoke(problem);
    }

    // Pins WEB-HANDLER-CONNECT-8.
    @Test
    @DisplayName(
            "a connect-time interceptor's declared refusal, "
                    + "carrying an explicit @ErrorCode, reports that code on the Refused outcome — the socket-half "
                    + "mirror of DispatcherGeneratorTest#closestErrorCodeInChainWins")
    void connectTimeInterceptorRefusalReportsExplicitErrorCode(@TempDir Path dir) throws Exception {
        KekropPlainClass refusedException =
                statusCodeExceptionClassWithErrorCode(
                        "com.example.RateLimitedSocketException", 429, "RATE_LIMITED");
        KekropAnnotationClass guardMarker =
                markerAnnotationDeclaration(
                        "com.example.GuardCode", "com.example.GuardInterceptorCode");
        KekropPlainClass guardInterceptor =
                throwingInterceptorClass(
                        "com.example.GuardInterceptorCode", refusedException.getQName());

        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass socketClass =
                new KekropPlainClassBuilder("com.example.GuardedCodeSocket")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.GuardCode"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value",
                                                complexType(STRING_TYPE_QNAME),
                                                "/guarded-code")
                                        .build())
                        .withMethod(welcome)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(refusedException);
        h.writeAndVerify(guardInterceptor);
        h.writeAndVerify(socketClass);
        h.generate(socketClass, guardMarker);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest(Map.of());
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.GuardedCodeSocket$KekropSocketRegistrar", "/guarded-code");

        Object outcome = h.callOnConnect(dispatcher, request);
        assertThat(h.isAccepted(outcome)).isFalse();
        Object problem = h.refusedProblem(outcome);
        assertThat(h.problemStatus(problem)).isEqualTo(429);
        assertThat(h.problemCode(problem)).isEqualTo("RATE_LIMITED");
    }

    // Pins WEB-HANDLER-CONNECT-8.
    @Test
    @DisplayName(
            "a connect-time interceptor's declared refusal with "
                    + "no @ErrorCode falls back to the RFC 9110 reason phrase for its resolved status (409 -> "
                    + "CONFLICT) — the socket-half mirror of DispatcherGeneratorTest#noErrorCodeFallsBackToStatusDerivedReasonPhrase")
    void connectTimeInterceptorRefusalFallsBackToStatusDerivedCode(@TempDir Path dir)
            throws Exception {
        KekropPlainClass refusedException =
                statusCodeExceptionClass("com.example.SlugTakenSocketException", 409);
        KekropAnnotationClass guardMarker =
                markerAnnotationDeclaration(
                        "com.example.GuardFallback", "com.example.GuardInterceptorFallback");
        KekropPlainClass guardInterceptor =
                throwingInterceptorClass(
                        "com.example.GuardInterceptorFallback", refusedException.getQName());

        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass socketClass =
                new KekropPlainClassBuilder("com.example.GuardedFallbackSocket")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.GuardFallback"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value",
                                                complexType(STRING_TYPE_QNAME),
                                                "/guarded-fallback")
                                        .build())
                        .withMethod(welcome)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(refusedException);
        h.writeAndVerify(guardInterceptor);
        h.writeAndVerify(socketClass);
        h.generate(socketClass, guardMarker);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object request = h.newRequest(Map.of());
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.GuardedFallbackSocket$KekropSocketRegistrar",
                        "/guarded-fallback");

        Object outcome = h.callOnConnect(dispatcher, request);
        assertThat(h.isAccepted(outcome)).isFalse();
        Object problem = h.refusedProblem(outcome);
        assertThat(h.problemStatus(problem)).isEqualTo(409);
        assertThat(h.problemCode(problem)).isEqualTo("CONFLICT");
    }

    // Pins WEB-HANDLER-CONNECT-9.
    @Test
    @DisplayName(
            "a connect-time interceptor's "
                    + "group member whose raw value fails to PARSE is caught by the per-stage validation BEFORE "
                    + "before(...) — 422 INVALID_PARAMETER with an INVALID_VALUE entry, no longer 400 "
                    + "MALFORMED_REQUEST")
    void connectTimeInterceptorUnparseableGroupValueReportsInvalidValueIn422(@TempDir Path dir)
            throws Exception {
        KekropPlainClass item = itemDto();
        KekropInterface numericHeaders =
                groupInterface(
                        "com.example.NumericHeaders",
                        "org.kekrop.web.HeaderGroup",
                        plainMethod("limit", longType()));
        KekropAnnotationClass guardMarker =
                markerAnnotationDeclaration(
                        "com.example.GuardParse", "com.example.GuardInterceptorParse");
        KekropPlainClass guardInterceptor =
                numericGroupReadingInterceptorClass(
                        "com.example.GuardInterceptorParse",
                        numericHeaders.getQName(),
                        item.getQName());

        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass socketClass =
                new KekropPlainClassBuilder("com.example.GuardedParseSocket")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.GuardParse"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value",
                                                complexType(STRING_TYPE_QNAME),
                                                "/guarded-parse")
                                        .build())
                        .withMethod(welcome)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(numericHeaders);
        h.generateGroupImplViaHandler(numericHeaders);
        h.writeAndVerify(guardInterceptor);
        h.writeAndVerify(socketClass);
        h.addRealClassToUniverse(org.kekrop.web.core.parse.KekropValueParseException.class);
        h.generate(socketClass, guardMarker);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        // "limit" is a mandatory (non-@Nullable) long header member — present, but not a valid
        // long,
        // which ValueParsers#parseLong turns into KekropValueParseException the moment the
        // GENERATED
        // group implementation's own accessor is actually called (this interceptor's own
        // before(...)).
        Object request =
                h.newRequest(
                        Map.of(), Map.of(), Map.of("limit", List.of("not-a-number")), Map.of());
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.GuardedParseSocket$KekropSocketRegistrar", "/guarded-parse");

        Object outcome = h.callOnConnect(dispatcher, request);
        assertThat(h.isAccepted(outcome))
                .as("an unparseable mandatory group value must answer Refused(400), never Accepted")
                .isFalse();
        Object problem = h.refusedProblem(outcome);
        assertThat(h.problemStatus(problem)).isEqualTo(422);
        assertThat(h.problemCode(problem)).isEqualTo("INVALID_PARAMETER");
        assertThat(h.problemErrors(problem))
                .containsExactly(Map.of("code", "INVALID_VALUE", "field", "Limit", "in", "header"));
    }

    // Pins WEB-HANDLER-CONNECT-9.
    @Test
    @DisplayName(
            "a connect-time interceptor reading a MANDATORY "
                    + "@HeaderGroup member whose value is missing answers the collected 422 REQUIRED, never the generic 500 a bare KekropBadRequestException escaping onConnect would "
                    + "otherwise fall through to")
    void connectTimeInterceptorMissingMandatoryGroupValueAnswersCollected422(@TempDir Path dir)
            throws Exception {
        KekropPlainClass item = itemDto();
        KekropInterface authHeaders =
                groupInterface(
                        "com.example.AuthHeaders3",
                        "org.kekrop.web.HeaderGroup",
                        plainMethod("apiKey", complexType(STRING_TYPE_QNAME)));
        KekropAnnotationClass guardMarker =
                markerAnnotationDeclaration("com.example.Guard3", "com.example.GuardInterceptor4");
        KekropPlainClass guardInterceptor =
                groupReadingInterceptorClass(
                        "com.example.GuardInterceptor4", authHeaders.getQName(), item.getQName());

        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass socketClass =
                new KekropPlainClassBuilder("com.example.GuardedSocket2")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.Guard3"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value",
                                                complexType(STRING_TYPE_QNAME),
                                                "/guarded2")
                                        .build())
                        .withMethod(welcome)
                        .build();

        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(authHeaders);
        h.generateGroupImplViaHandler(authHeaders);
        h.writeAndVerify(guardInterceptor);
        h.writeAndVerify(socketClass);
        h.generate(socketClass, guardMarker);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        // No headers at all — the mandatory "Api-Key" header this interceptor's own before(...)
        // reads
        // is missing, which the GENERATED group implementation's own accessor (never this
        // interceptor's
        // own code) must turn into KekropBadRequestException the moment it is actually called.
        Object request = h.newRequest(Map.of());
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.GuardedSocket2$KekropSocketRegistrar", "/guarded2");

        Object outcome = h.callOnConnect(dispatcher, request);
        assertThat(h.isAccepted(outcome))
                .as("a missing mandatory group value must answer Refused(400), never Accepted")
                .isFalse();
        Object problem = h.refusedProblem(outcome);
        assertThat(h.problemStatus(problem))
                .as("validated before before(...), never a generic 500")
                .isEqualTo(422);
        assertThat(h.problemCode(problem)).isEqualTo("INVALID_PARAMETER");
        assertThat(h.problemErrors(problem)).hasSize(1);
        assertThat(h.problemErrors(problem).getFirst())
                .containsEntry("code", "REQUIRED")
                .containsEntry("in", "header");
    }

    // Pins WEB-HANDLER-CONNECT-4.
    @Test
    @DisplayName(
            "an @Intercepts naming an unresolvable interceptor is a build ERROR, reported "
                    + "socket-shaped (never the HTTP half's \"route ...\" text)")
    void unresolvableInterceptorIsSocketShapedBuildError() {
        KekropAnnotationClass marker =
                markerAnnotationDeclaration("com.example.Broken", "com.example.NoSuchInterceptor");
        KekropMethodParameter param =
                new KekropMethodParameterBuilder("v", complexType("java.lang.Long"))
                        .withAnnotation(annotation("com.example.Broken"))
                        .build();
        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withParameter(param)
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass socketClass =
                socketClassOf("com.example.BrokenSocket", "/broken", welcome);

        assertThatThrownBy(() ->
                        SocketDispatcherGenerator.generate(new FakeContext(socketClass, marker)))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("socket " + socketClass.getQName())
                .hasMessageContaining("cannot be resolved")
                .satisfies(e -> assertThat(e.getMessage()).doesNotStartWith("route "));
    }

    // Pins WEB-HANDLER-CONNECT-4, WEB-HANDLER-CONNECT-5.
    @Test
    @DisplayName(
            "a parameter's declared type disagreeing with its interceptor's produced type "
                    + "is a build ERROR naming both, reported socket-shaped")
    void producedDeclaredTypeMismatchIsSocketShapedBuildError() {
        KekropPlainClass item = itemDto();
        KekropAnnotationClass marker =
                markerAnnotationDeclaration(
                        "com.example.Mismatch", "com.example.MismatchInterceptor");
        KekropPlainClass interceptor =
                countingInterceptorClass(
                        "com.example.MismatchInterceptor", item.getQName(), "callCount", 1L);
        KekropMethodParameter param =
                new KekropMethodParameterBuilder("v", complexType("java.lang.String"))
                        .withAnnotation(annotation("com.example.Mismatch"))
                        .build();
        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withParameter(param)
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass socketClass =
                socketClassOf("com.example.MismatchSocket", "/mismatch", welcome);

        assertThatThrownBy(() ->
                        SocketDispatcherGenerator.generate(
                                new FakeContext(socketClass, marker, interceptor, item)))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("socket " + socketClass.getQName())
                .hasMessageContaining("java.lang.String")
                .hasMessageContaining(item.getQName())
                .satisfies(e -> assertThat(e.getMessage()).doesNotStartWith("route "));
    }

    // Pins WEB-HANDLER-CONNECT-4, WEB-HANDLER-CONNECT-2.
    @Test
    @DisplayName(
            "a cycle in @Intercepts#after() across the connect-time interceptor set is a "
                    + "build ERROR, reported socket-shaped")
    void connectTimeInterceptorCycleIsSocketShapedBuildError() {
        KekropAnnotationClass markerA =
                markerAnnotationDeclaration(
                        "com.example.CycleA",
                        "com.example.CycleInterceptorA",
                        "com.example.CycleB");
        KekropAnnotationClass markerB =
                markerAnnotationDeclaration(
                        "com.example.CycleB",
                        "com.example.CycleInterceptorB",
                        "com.example.CycleA");
        KekropPlainClass interceptorA =
                countingInterceptorClass(
                        "com.example.CycleInterceptorA", "java.lang.Void", "n", 0L);
        KekropPlainClass interceptorB =
                countingInterceptorClass(
                        "com.example.CycleInterceptorB", "java.lang.Void", "n", 0L);
        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass socketClass =
                new KekropPlainClassBuilder("com.example.CycleSocket")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.CycleA"))
                        .withAnnotation(annotation("com.example.CycleB"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), "/cycle")
                                        .build())
                        .withMethod(welcome)
                        .build();

        assertThatThrownBy(() ->
                        SocketDispatcherGenerator.generate(
                                new FakeContext(
                                        socketClass, markerA, markerB, interceptorA, interceptorB)))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("socket " + socketClass.getQName())
                .hasMessageContaining("cycle")
                .satisfies(e -> assertThat(e.getMessage()).doesNotStartWith("route "));
    }

    // === fact-corpus coverage: rules of docs/kekrop-web-handler no test pinned before ======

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

    /** A static {@code @OnMessage(label)} callback returning an {@code Item}, with the given recipient
     * annotation ({@code null} for none). */
    @NotNull
    private static KekropPlainMethod onMessageReturningItem(
            @NotNull String name,
            @NotNull String label,
            @org.jetbrains.annotations.Nullable String recipientQName) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name)
                        .withReturnType(complexType("com.example.Item"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.OnMessage"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), label)
                                        .build())
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(complexType("com.example.Item"))
                                                        .withArgument(
                                                                new LongLiteralExpressionBuilder()
                                                                        .withValue(5L)
                                                                        .build())
                                                        .build())
                                        .build());
        if (recipientQName != null) {
            builder.withAnnotation(annotation(recipientQName));
        }
        return builder.build();
    }

    // Pins WEB-HANDLER-SOCKET-1, WEB-HANDLER-CLASSPATH-6, WEB-HANDLER-CLASSPATH-7,
    // WEB-HANDLER-ASYNCAPI-1.
    @Test
    @DisplayName(
            "the socket handler creates exactly one dispatcher and one registrar, each implementing the runtime "
                    + "interface directly, before the AsyncAPI fragment, without editing the class or writing a services file")
    void theSocketHandlerGeneratesBesideTheSocketClassAndRegistersNoServicesFile() {
        KekropPlainClass socketClass =
                socketClassOf("com.example.ShapeSocket", "/shape", onOpenMethod("welcome", null));
        Map<String, KekropPlainClassBuilder> created = new java.util.LinkedHashMap<>();
        FakeContext ctx = new FakeContext(socketClass, new HashMap<>(), created);

        new SocketDispatcherHandler().handle(ctx);

        assertThat(created)
                .containsOnlyKeys(
                        "com.example.ShapeSocket$KekropSocketDispatcher",
                        "com.example.ShapeSocket$KekropSocketRegistrar");
        KekropPlainClass dispatcher =
                created.get("com.example.ShapeSocket$KekropSocketDispatcher").build();
        KekropPlainClass registrar =
                created.get("com.example.ShapeSocket$KekropSocketRegistrar").build();
        assertThat(dispatcher.getInterfaceList())
                .extracting(KekropComplexType::getName)
                .containsExactly("org.kekrop.web.core.server.KekropSocketHandler");
        assertThat(registrar.getInterfaceList())
                .extracting(KekropComplexType::getName)
                .containsExactly("org.kekrop.web.core.server.KekropSocketRouteRegistrar");
        assertThat(dispatcher.getSuperClassType()).isNull();
        assertThat(registrar.getSuperClassType()).isNull();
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
        assertThat(ctx.events)
                .contains("resource:META-INF/kekrop/asyncapi/com/example/ShapeSocket.json");
        assertThat(lastClass)
                .as("the AsyncAPI fragment follows the dispatcher generator")
                .isLessThan(firstResource);
        assertThat(ctx.events).noneMatch(event -> event.startsWith("edit:"));
        assertThat(ctx.events).noneMatch(event -> event.contains("META-INF/services"));
    }

    // Pins WEB-HANDLER-SOCKET-5.
    @Test
    @DisplayName(
            "a failed callback, an unknown or non-string type and an unparseable message each send the error frame "
                    + "to the sender, and nothing in the dispatcher closes the connection")
    void
            aFailedCallbackAnUnknownLabelAndAnUnparseableMessageEachSendAnErrorFrameAndKeepTheConnectionOpen(
                    @TempDir Path dir) throws Exception {
        KekropPlainClass item = itemDto();
        KekropPlainMethod explode =
                new KekropPlainMethodBuilder("explode")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.OnMessage"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), "explode")
                                        .build())
                        .withStatement(
                                new ThrowStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(
                                                                complexType(
                                                                        "java.lang.RuntimeException"))
                                                        .withArgument(
                                                                new StringLiteralExpressionBuilder()
                                                                        .withValue("kaput")
                                                                        .build())
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass socketClass =
                socketClassOf(
                        "com.example.ErrorSocket",
                        "/err",
                        explode,
                        onMessageReturningItem("ping", "ping", "org.kekrop.web.ToSender"));
        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(socketClass);
        h.generate(socketClass);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        List<Object> sent = new ArrayList<>();
        Object connection = h.newConnection("/err", sent::add);
        Object dispatcher =
                h.invokeRegistrarAndSelect("com.example.ErrorSocket$KekropSocketRegistrar", "/err");

        h.callOnMessage(dispatcher, connection, "{\"type\":\"explode\"}");
        h.callOnMessage(dispatcher, connection, "this is not json");
        h.callOnMessage(dispatcher, connection, "{\"type\":42}");
        h.callOnMessage(dispatcher, connection, "{\"type\":\"ping\"}");

        assertThat(sent).hasSize(4);
        for (int i = 0; i < 3; i++) {
            assertThat(h.fieldValue(sent.get(i), "type")).isEqualTo("error");
        }
        assertThat(h.fieldValue(sent.getFirst(), "reason")).isEqualTo("kaput");
        assertThat(h.fieldValue(sent.get(3), "id"))
                .as("the connection still serves the next message")
                .isEqualTo(5L);

        ClassModel dispatcherNode =
                classModelOf(dir, "com.example.ErrorSocket$KekropSocketDispatcher");
        for (String callback : List.of("onOpen", "onMessage", "onClose")) {
            MethodModel method = methodNamed(dispatcherNode, callback);
            if (callback.equals("onMessage")) {
                assertThat(catchTypesIn(method)).as(callback).contains("java/lang/Exception");
            }
            for (InvokeInstruction call : invocationsOf(method)) {
                assertThat(call.name().stringValue())
                        .as(callback + " never closes")
                        .isNotEqualTo("close");
            }
        }
    }

    // Pins WEB-HANDLER-SOCKET-7.
    @Test
    @DisplayName(
            "within one event the recipient-less method runs first, then the sender's, then the address's")
    void withinOneEventTheRecipientLessMethodRunsFirstThenTheSenderThenTheAddress(@TempDir Path dir)
            throws Exception {
        KekropPlainClass item = itemDto();
        KekropPlainClass socketClass =
                socketClassOf(
                        "com.example.OrderSocket",
                        "/order",
                        onMessageReturningItem("toAddress", "go", "org.kekrop.web.ToAddress"),
                        onMessageReturningItem("recipientLess", "go", null),
                        onMessageReturningItem("toSender", "go", "org.kekrop.web.ToSender"));
        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(socketClass);
        h.generate(socketClass);
        h.buildWriteAndVerifyGenerated();

        List<String> invoked = new ArrayList<>();
        for (InvokeInstruction call :
                invocationsOf(
                        methodNamed(
                                classModelOf(dir, "com.example.OrderSocket$KekropSocketDispatcher"),
                                "onMessage"))) {
            if (call.owner().asInternalName().equals("com/example/OrderSocket")) {
                invoked.add(call.name().stringValue());
            }
        }

        assertThat(invoked).containsExactly("recipientLess", "toSender", "toAddress");
    }

    // Pins WEB-HANDLER-SOCKET-9.
    @Test
    @DisplayName(
            "a message DTO is legal once on @OnMessage only: a second one, or one on @OnOpen, cannot be bound")
    void aMessageDtoIsLegalOnceOnOnMessageAndNowhereElse() {
        KekropMethodParameter first =
                new KekropMethodParameterBuilder("a", complexType("com.example.MoveMessage"))
                        .build();
        KekropMethodParameter second =
                new KekropMethodParameterBuilder("b", complexType("com.example.MoveMessage"))
                        .build();
        KekropPlainMethod twoDtos =
                new KekropPlainMethodBuilder("twoDtos")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.OnMessage"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), "two")
                                        .build())
                        .withParameter(first)
                        .withParameter(second)
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainMethod dtoOnOpen =
                new KekropPlainMethodBuilder("dtoOnOpen")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "m", complexType("com.example.MoveMessage"))
                                        .build())
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();

        for (KekropPlainMethod bad : List.of(twoDtos, dtoOnOpen)) {
            KekropPlainClass socketClass = socketClassOf("com.example.DtoRulesSocket", "/dto", bad);

            assertThatThrownBy(
                            () -> SocketDispatcherGenerator.generate(new FakeContext(socketClass)))
                    .as(bad.getName())
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining(bad.getName())
                    .hasMessageContaining("cannot be bound");
        }
    }

    // Pins WEB-HANDLER-SOCKET-11.
    @Test
    @DisplayName("two @OnClose methods for the same recipient are a build error")
    void duplicateOnCloseRecipientIsError() {
        KekropPlainMethod first =
                new KekropPlainMethodBuilder("first")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnClose"))
                        .withAnnotation(annotation("org.kekrop.web.ToAddress"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainMethod second =
                new KekropPlainMethodBuilder("second")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnClose"))
                        .withAnnotation(annotation("org.kekrop.web.ToAddress"))
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainClass socketClass = socketClassOf("com.example.DupOnClose", "/x", first, second);

        assertThatThrownBy(() -> SocketDispatcherGenerator.generate(new FakeContext(socketClass)))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("OnClose")
                .hasMessageContaining("ADDRESS");
    }

    // Pins WEB-HANDLER-CONNECT-1.
    @Test
    @DisplayName(
            "a socket with neither a connect-time interceptor nor a connect-time group keeps the interface's "
                    + "default onConnect, which accepts with no produced values")
    void aSocketWithNoInterceptorAndNoGroupDeclaresNoOnConnect(@TempDir Path dir) throws Exception {
        KekropPlainClass socketClass =
                socketClassOf("com.example.PlainSocket", "/plain", onOpenMethod("welcome", null));
        Harness h = new Harness(dir);
        h.writeAndVerify(socketClass);
        h.generate(socketClass);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.PlainSocket$KekropSocketRegistrar", "/plain");

        assertThat(
                        java.util.Arrays.stream(dispatcher.getClass().getDeclaredMethods())
                                .map(java.lang.reflect.Method::getName))
                .doesNotContain("onConnect")
                .contains("onOpen", "onMessage", "onClose");
        Object outcome = h.callOnConnect(dispatcher, h.newRequest(Map.of()));
        assertThat(h.isAccepted(outcome)).isTrue();
        assertThat(h.acceptedInterceptorValues(outcome)).isEmpty();
    }

    // Pins WEB-HANDLER-CONNECT-8.
    @Test
    @DisplayName(
            "a connect-time refusal gets a dedicated catch only for a declared throwable resolving to a status other "
                    + "than 500; a 500 or unresolvable one gets none")
    void connectTimeRefusalCatchesOnlyAThrowableResolvingToANon500Status(@TempDir Path dir)
            throws Exception {
        KekropPlainClass refused = statusCodeExceptionClass("com.example.RefusedWith403", 403);
        KekropPlainClass plain500 = statusCodeExceptionClass("com.example.RefusedWith500", 500);
        KekropPlainClass unresolved =
                new KekropPlainClassBuilder("com.example.RefusedWithNoStatus")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType("java.lang.RuntimeException"))
                        .build();
        KekropAnnotationClass marker =
                markerAnnotationDeclaration(
                        "com.example.MultiGuard", "com.example.MultiGuardInterceptor");
        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withThrowable(complexType(refused.getQName()))
                        .withThrowable(complexType(plain500.getQName()))
                        .withThrowable(complexType(unresolved.getQName()))
                        .withStatement(
                                new ThrowStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(complexType(refused.getQName()))
                                                        .withArgument(
                                                                new StringLiteralExpressionBuilder()
                                                                        .withValue("refused")
                                                                        .build())
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder("com.example.MultiGuardInterceptor")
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
        KekropPlainClass socketClass =
                new KekropPlainClassBuilder("com.example.MultiGuardSocket")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.MultiGuard"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), "/multi")
                                        .build())
                        .withMethod(onOpenMethod("welcome", null))
                        .build();
        Harness h = new Harness(dir);
        h.writeAndVerify(refused);
        h.writeAndVerify(plain500);
        h.writeAndVerify(unresolved);
        h.writeAndVerify(interceptor);
        h.writeAndVerify(socketClass);
        h.generate(socketClass, marker);
        h.buildWriteAndVerifyGenerated();

        MethodModel onConnect =
                methodNamed(
                        classModelOf(dir, "com.example.MultiGuardSocket$KekropSocketDispatcher"),
                        "onConnect");

        assertThat(catchTypesIn(onConnect)).containsExactly("com/example/RefusedWith403");
    }

    // === keep-alive members of @Socket
    // ===========================================================================

    // Pins WEB-HANDLER-SOCKET-20.
    @Test
    @DisplayName(
            "a pingIntervalSeconds above 0 gives the dispatcher a keep-alive with the written values, an "
                    + "unwritten member having its default")
    void aPingIntervalAboveZeroGivesAKeepAliveWithTheValuesOfSocket(@TempDir Path dir)
            throws Exception {
        List<Map<String, Integer>> written =
                List.of(
                        Map.of("pingIntervalSeconds", 1),
                        Map.of("pingIntervalSeconds", 2, "pongTimeoutSeconds", 7),
                        Map.of("pingIntervalSeconds", 3, "pongTimeoutCloseCode", 4123),
                        Map.of(
                                "pingIntervalSeconds", 30,
                                "pongTimeoutSeconds", 1,
                                "pongTimeoutCloseCode", 1000),
                        Map.of("pingIntervalSeconds", 1, "pongTimeoutCloseCode", 3000),
                        Map.of("pingIntervalSeconds", 1, "pongTimeoutCloseCode", 4999));
        List<List<Integer>> expected =
                List.of(
                        List.of(1, 10, 4408),
                        List.of(2, 7, 4408),
                        List.of(3, 10, 4123),
                        List.of(30, 1, 1000),
                        List.of(1, 10, 3000),
                        List.of(1, 10, 4999));

        for (int i = 0; i < written.size(); i++) {
            List<Integer> keepAlive = generatedKeepAlive(dir.resolve("case" + i), written.get(i));

            assertThat(keepAlive).as("%s", written.get(i)).isEqualTo(expected.get(i));
        }
    }

    // Pins WEB-HANDLER-SOCKET-21.
    @Test
    @DisplayName(
            "a socket that writes none of the keep-alive members, or only pingIntervalSeconds = 0, builds and "
                    + "asks for no keep-alive")
    void withoutAPingIntervalAboveZeroThereIsNoKeepAlive(@TempDir Path dir) throws Exception {
        List<Integer> unwritten = generatedKeepAlive(dir.resolve("unwritten"), Map.of());
        List<Integer> zero =
                generatedKeepAlive(dir.resolve("zero"), Map.of("pingIntervalSeconds", 0));

        assertThat(unwritten).isNull();
        assertThat(zero).isNull();
    }

    // Pins WEB-HANDLER-SOCKET-22.
    @Test
    @DisplayName(
            "a negative pingIntervalSeconds is a build ERROR naming the class, the member and the allowed values")
    void aNegativePingIntervalIsABuildError() {
        assertKeepAliveRefused(
                Map.of("pingIntervalSeconds", -1), "pingIntervalSeconds", "0 or above");
    }

    // Pins WEB-HANDLER-SOCKET-23.
    @Test
    @DisplayName(
            "a pongTimeoutSeconds of 0 or -1 is a build ERROR naming the class, the member and the allowed values")
    void aPongTimeoutBelowOneIsABuildError() {
        for (int seconds : new int[] {0, -1}) {
            assertKeepAliveRefused(
                    Map.of("pingIntervalSeconds", 1, "pongTimeoutSeconds", seconds),
                    "pongTimeoutSeconds",
                    "1 or above");
        }
    }

    // Pins WEB-HANDLER-SOCKET-24.
    @Test
    @DisplayName(
            "a pongTimeoutCloseCode other than 1000 and 3000 to 4999 is a build ERROR naming the class, the "
                    + "member and the allowed values")
    void aCloseCodeAKeepAliveDoesNotAcceptIsABuildError() {
        for (int code : new int[] {-1, 0, 999, 1001, 2999, 5000}) {
            assertKeepAliveRefused(
                    Map.of("pingIntervalSeconds", 1, "pongTimeoutCloseCode", code),
                    "pongTimeoutCloseCode",
                    "1000",
                    "3000 to 4999");
        }
    }

    // Pins WEB-HANDLER-SOCKET-25.
    @Test
    @DisplayName(
            "pongTimeoutSeconds or pongTimeoutCloseCode written without a pingIntervalSeconds above 0, the "
                    + "default value included, is a build ERROR saying that pingIntervalSeconds has to be set")
    void aTimeOrACodeWithoutAPingIntervalIsABuildError() {
        Map<String, Integer> others =
                Map.of("pongTimeoutSeconds", 10, "pongTimeoutCloseCode", 4408);

        for (Map.Entry<String, Integer> member : others.entrySet()) {
            for (boolean zeroWritten : new boolean[] {false, true}) {
                Map<String, Integer> written = new HashMap<>();
                written.put(member.getKey(), member.getValue());
                if (zeroWritten) {
                    written.put("pingIntervalSeconds", 0);
                }

                assertThatThrownBy(() -> generateKeepAliveSocket(written))
                        .as("%s", written)
                        .isInstanceOf(RouteTableException.class)
                        .hasMessageContaining("com.example.AliveSocket")
                        .hasMessageContaining(member.getKey())
                        .message()
                        .containsPattern(
                                "pingIntervalSeconds\\b.{0,60}\\bset\\b|\\bset\\b.{0,60}"
                                        + "\\bpingIntervalSeconds\\b");
            }
        }
    }

    // Pins WEB-HANDLER-SOCKET-23, WEB-HANDLER-SOCKET-24.
    @Test
    @DisplayName(
            "a bad pongTimeoutSeconds or pongTimeoutCloseCode written without a pingIntervalSeconds above 0 "
                    + "names the allowed values")
    void aBadTimeOrCodeWithoutAPingIntervalNamesTheAllowedValues() {
        assertKeepAliveRefused(Map.of("pongTimeoutSeconds", 0), "pongTimeoutSeconds", "1 or above");
        assertKeepAliveRefused(
                Map.of("pingIntervalSeconds", 0, "pongTimeoutCloseCode", 1001),
                "pongTimeoutCloseCode",
                "1000",
                "3000 to 4999");
    }

    private static void assertKeepAliveRefused(
            @NotNull Map<String, Integer> written, @NotNull String... named) {
        var refusal =
                assertThatThrownBy(() -> generateKeepAliveSocket(written))
                        .as("%s", written)
                        .isInstanceOf(RouteTableException.class)
                        .hasMessageContaining("com.example.AliveSocket");
        for (String part : named) {
            refusal.hasMessageContaining(part);
        }
    }

    private static void generateKeepAliveSocket(@NotNull Map<String, Integer> members) {
        SocketDispatcherGenerator.generate(new FakeContext(keepAliveSocket(members)));
    }

    /** A socket class at {@code /alive} whose {@code @Socket} writes exactly {@code members}. */
    @NotNull
    private static KekropPlainClass keepAliveSocket(@NotNull Map<String, Integer> members) {
        KekropAnnotationBuilder socket =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                        .withParameter("value", complexType(STRING_TYPE_QNAME), "/alive");
        members.forEach((name, value) -> socket.withParameter(name, intType(), value));
        return new KekropPlainClassBuilder("com.example.AliveSocket")
                .withAccessLevel(AccessLevel.PUBLIC)
                .withAnnotation(socket.build())
                .withMethod(onOpenMethod("welcome", null))
                .build();
    }

    /**
     * Generates, verifies and loads the dispatcher of {@link #keepAliveSocket} and returns what its
     * {@code keepAlive()} answers: interval, time without an answer and close code, or {@code null}.
     */
    private static List<Integer> generatedKeepAlive(
            @NotNull Path dir, @NotNull Map<String, Integer> members) throws Exception {
        KekropPlainClass socketClass = keepAliveSocket(members);
        Files.createDirectories(dir);
        Harness h = new Harness(dir);
        h.writeAndVerify(socketClass);
        h.generate(socketClass);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.AliveSocket$KekropSocketRegistrar", "/alive");

        Object keepAlive =
                Class.forName("org.kekrop.web.core.server.KekropSocketHandler", true, h.loader)
                        .getMethod("keepAlive")
                        .invoke(dispatcher);

        if (keepAlive == null) {
            return null;
        }
        List<Integer> values = new ArrayList<>();
        for (String component : List.of("intervalSeconds", "pongTimeoutSeconds", "closeCode")) {
            values.add((Integer) keepAlive.getClass().getMethod(component).invoke(keepAlive));
        }
        return values;
    }

    // === fixture helpers
    // ===================================================================================

    @NotNull
    private static KekropPlainMethod onOpenMethod(
            @NotNull String name, @org.jetbrains.annotations.Nullable String recipientQName) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name)
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withStatement(new ReturnStatementBuilder().build());
        if (recipientQName != null) {
            builder.withAnnotation(annotation(recipientQName));
        }
        return builder.build();
    }

    @NotNull
    private static KekropPlainMethod onMessageMethod(
            @NotNull String name, @NotNull String label, @NotNull String recipientQName) {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(voidType())
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withOwnClass(dummyOwner())
                .withAnnotation(
                        new KekropAnnotationBuilder(complexType("org.kekrop.web.OnMessage"))
                                .withParameter("value", complexType(STRING_TYPE_QNAME), label)
                                .build())
                .withAnnotation(annotation(recipientQName))
                .withStatement(new ReturnStatementBuilder().build())
                .build();
    }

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
                                new org.kekrop.model.ast.statement.variable.assignment
                                                .VariableAssignmentStatementBuilder()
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

    /** A String-valued sibling of {@link #itemDto()} — the oracle: proving a mismatched
     * explicit key is bound to a String cookie/header value needs a DTO whose own field carries that
     * value straight through, rather than {@code itemDto()}'s {@code long id}. */
    @NotNull
    private static KekropPlainClass stringItemDto() {
        KekropClassField valueField =
                new KekropClassFieldBuilder()
                        .withName("value")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.FINAL)
                        .withType(complexType(STRING_TYPE_QNAME))
                        .build();
        KekropMethodParameter valueParam =
                new KekropMethodParameterBuilder("value", complexType(STRING_TYPE_QNAME)).build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder("com.example.StringItem")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(valueField);
        KekropPlainClass snapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(valueParam)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .withStatement(
                                new org.kekrop.model.ast.statement.variable.assignment
                                                .VariableAssignmentStatementBuilder()
                                        .withTarget(
                                                new org.kekrop.model.ast.expression.fieldaccessor
                                                                .FieldAccessorExpressionBuilder()
                                                        .withTarget(
                                                                new org.kekrop.model.ast.expression
                                                                                .this_
                                                                                .ThisExpressionBuilder()
                                                                        .build())
                                                        .withField(valueField)
                                                        .build())
                                        .withValue(paramRef(valueParam))
                                        .build())
                        .build());
        return builder.build();
    }

    /** A no-arg-constructed, public-mutable-field message DTO — Jackson's own default field visibility
     * (PUBLIC_ONLY) auto-detects a public field with no getter/setter needed, so this shape deserializes
     * with no annotation at all. */
    @NotNull
    private static KekropPlainClass moveMessageDto() {
        KekropClassField directionField =
                new KekropClassFieldBuilder()
                        .withName("direction")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withType(complexType(STRING_TYPE_QNAME))
                        .build();
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder("com.example.MoveMessage")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(directionField);
        KekropPlainClass snapshot = builder.build();
        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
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

    /** An optional {@code @HeaderGroup} member — {@code @Nullable} on the return type, so an absent
     * header resolves to {@code null} rather than the mandatory-parameter 400 (mirrors {@code
     * DispatcherGeneratorTest#headerMethod}, nullable here since this harness's {@link
     * Harness#newRequest} carries no header values to bind). */
    @NotNull
    private static KekropPlainMethod nullableHeaderMethod(@NotNull String name) {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(
                        new KekropReturnTypeBuilder(complexType(STRING_TYPE_QNAME))
                                .withAnnotation(annotation("org.jetbrains.annotations.Nullable"))
                                .build())
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.ABSTRACT)
                .withOwnClass(dummyOwner())
                .withAnnotation(annotation("org.kekrop.web.Header"))
                .build();
    }

    @NotNull
    private static KekropAnnotation annotation(@NotNull String qName) {
        return new KekropAnnotationBuilder(complexType(qName)).build();
    }

    // === message DTO required-member validation (WEB-HANDLER-SOCKET-13, WEB-HANDLER-SOCKET-14)
    // ===============

    private static final String CHAT_QNAME = "com.example.Chat";

    private static final com.fasterxml.jackson.databind.ObjectMapper FRAME_MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper();

    /** The Oracle's message: {@code Chat} with a required text and a required nested {@code Address}. */
    @NotNull
    private static Map<String, String> chatSources() {
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        sources.put(
                CHAT_QNAME,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Chat(@NotNull String text, @NotNull Address to) {
                }
                """);
        sources.put(
                "com.example.Address",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Address(@NotNull String room) {
                }
                """);
        return sources;
    }

    private record ChatSocket(
            @NotNull Object dispatcher,
            @NotNull Object connection,
            @NotNull List<Object> sent,
            @NotNull Harness harness) {

        void receive(@NotNull String json) throws Exception {
            harness.callOnMessage(dispatcher, connection, json);
        }
    }

    /**
     * Compiles {@code sources} with the real {@code javac}, then generates, verifies (through the harness's
     * {@code BytecodeAssertions}) and loads a socket with {@code @OnMessage("chat")} taking {@code messageQName}
     * and sending {@code Item(99)} to the sender (so an invoked callback is visible as a sent {@code Item}),
     * plus a parameterless {@code @OnMessage("ping")} sending {@code Item(7)}.
     */
    @NotNull
    private static ChatSocket chatSocket(
            @NotNull Path dir,
            @NotNull String socketName,
            @NotNull Map<String, String> sources,
            @NotNull String messageQName)
            throws Exception {
        javax.tools.JavaCompiler compiler = javax.tools.ToolProvider.getSystemJavaCompiler();
        assertThat(compiler)
                .as("system Java compiler (the test JVM must be a JDK, not a JRE)")
                .isNotNull();
        try (javax.tools.StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(
                        null, null, java.nio.charset.StandardCharsets.UTF_8)) {
            fileManager.setLocation(
                    javax.tools.StandardLocation.CLASS_OUTPUT, List.of(dir.toFile()));
            java.io.StringWriter diagnostics = new java.io.StringWriter();
            List<javax.tools.JavaFileObject> files = new ArrayList<>();
            for (Map.Entry<String, String> source : sources.entrySet()) {
                files.add(new MessageFixtureSource(source.getKey(), source.getValue()));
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
            assertThat(succeeded)
                    .as("javac compiled the message fixtures%n%s", diagnostics)
                    .isTrue();
        }
        List<KekropClass<?>> neighbors = new ArrayList<>();
        for (String binaryName : sources.keySet()) {
            KekropClass<?> model =
                    new BytecodeMapper()
                            .read(
                                    Files.readAllBytes(
                                            dir.resolve(binaryName.replace('.', '/') + ".class")));
            assertThat(model).as("%s reads back", binaryName).isNotNull();
            neighbors.add(model);
        }
        KekropPlainClass item = itemDto();

        KekropMethodParameter msg =
                new KekropMethodParameterBuilder("msg", complexType(messageQName)).build();
        KekropPlainMethod chat = itemReturningCallback("chat", "chat", 99L, msg);
        KekropPlainMethod ping = itemReturningCallback("ping", "ping", 7L, null);
        KekropPlainClass socketClass =
                socketClassOf("com.example." + socketName, "/chat", chat, ping);

        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(socketClass);
        h.generate(socketClass, neighbors.toArray(new KekropClass<?>[0]));
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        List<Object> sent = new ArrayList<>();
        Object connection = h.newConnection("/chat", sent::add);
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example." + socketName + "$KekropSocketRegistrar", "/chat");
        return new ChatSocket(dispatcher, connection, sent, h);
    }

    @NotNull
    private static KekropPlainMethod itemReturningCallback(
            @NotNull String name,
            @NotNull String label,
            long id,
            @org.jetbrains.annotations.Nullable KekropMethodParameter parameter) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name)
                        .withReturnType(complexType("com.example.Item"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.OnMessage"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), label)
                                        .build())
                        .withAnnotation(annotation("org.kekrop.web.ToSender"));
        if (parameter != null) {
            builder.withParameter(parameter);
        }
        return builder.withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        new NewExpressionBuilder()
                                                .withType(complexType("com.example.Item"))
                                                .withArgument(
                                                        new LongLiteralExpressionBuilder()
                                                                .withValue(id)
                                                                .build())
                                                .build())
                                .build())
                .build();
    }

    /** An in-memory {@code javac} source file, keyed by binary name. */
    private static final class MessageFixtureSource extends javax.tools.SimpleJavaFileObject {
        @NotNull private final String source;

        private MessageFixtureSource(@NotNull String binaryName, @NotNull String source) {
            super(
                    java.net.URI.create(
                            "string:///" + binaryName.replace('.', '/') + Kind.SOURCE.extension),
                    Kind.SOURCE);
            this.source = source;
        }

        @Override
        @NotNull
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
        }
    }

    /** The sent object read as a JSON object, whatever its runtime shape. */
    @NotNull
    private static Map<String, Object> frameOf(@NotNull Object sent) {
        return FRAME_MAPPER.convertValue(
                sent, new com.fasterxml.jackson.core.type.TypeReference<>() {});
    }

    @NotNull
    private static List<Map<String, Object>> violationsOf(@NotNull Map<String, Object> frame) {
        assertThat(frame).containsKey("errors");
        return FRAME_MAPPER.convertValue(
                frame.get("errors"), new com.fasterxml.jackson.core.type.TypeReference<>() {});
    }

    /** Asserts one error frame whose {@code errors} are exactly {@code fields}, in order, each REQUIRED with no in/allowed. */
    private static void assertViolationFrame(@NotNull Object sent, @NotNull String... fields) {
        Map<String, Object> frame = frameOf(sent);
        assertThat(frame.get("type")).isEqualTo("error");
        assertThat(frame.get("reason")).isInstanceOf(String.class);
        assertThat((String) frame.get("reason")).isNotBlank();
        List<Map<String, Object>> errors = violationsOf(frame);
        assertThat(errors).extracting(e -> (String) e.get("field")).containsExactly(fields);
        assertThat(errors)
                .allSatisfy(e -> {
                    assertThat(e.get("code")).isEqualTo("REQUIRED");
                    assertThat(e).containsOnlyKeys("code", "field");
                });
    }

    // Pins WEB-HANDLER-SOCKET-13, WEB-HANDLER-SOCKET-14, WEB-HANDLER-SOCKET-5,
    // WEB-HANDLER-BODYVALIDATION-4.
    @Test
    @DisplayName(
            "the Oracle message {\"type\":\"chat\",\"to\":{}}: the callback is not invoked and the sender gets one "
                    + "error frame listing text and to.room as REQUIRED, in encounter order")
    void messageMissingRequiredMembersIsAnsweredWithErrorFrameAndNotDelivered(@TempDir Path dir)
            throws Exception {
        ChatSocket socket = chatSocket(dir, "OracleChatSocket", chatSources(), CHAT_QNAME);

        socket.receive("{\"type\":\"chat\",\"to\":{}}");

        assertThat(socket.sent())
                .as("the callback's Item is never sent, only the error frame")
                .hasSize(1);
        assertViolationFrame(socket.sent().getFirst(), "text", "to.room");
    }

    // Pins WEB-HANDLER-SOCKET-14, WEB-HANDLER-SOCKET-5.
    @Test
    @DisplayName(
            "after a rejected message the connection stays open: a following valid message is delivered and "
                    + "answered by the callback")
    void followingValidMessageIsDeliveredAfterARejectedOne(@TempDir Path dir) throws Exception {
        ChatSocket socket = chatSocket(dir, "ReopenChatSocket", chatSources(), CHAT_QNAME);

        socket.receive("{\"type\":\"chat\",\"to\":{}}");
        socket.receive("{\"type\":\"chat\",\"text\":\"hi\",\"to\":{\"room\":\"r\"}}");

        assertThat(socket.sent()).hasSize(2);
        assertViolationFrame(socket.sent().getFirst(), "text", "to.room");
        assertThat(socket.harness().fieldValue(socket.sent().get(1), "id")).isEqualTo(99L);
    }

    // Pins WEB-HANDLER-SOCKET-14.
    @Test
    @DisplayName(
            "the reason is one fixed text: two different violating messages carry the identical reason")
    void reasonIsTheSameForEveryRejectedMessage(@TempDir Path dir) throws Exception {
        ChatSocket socket = chatSocket(dir, "ReasonChatSocket", chatSources(), CHAT_QNAME);

        socket.receive("{\"type\":\"chat\",\"to\":{}}");
        socket.receive("{\"type\":\"chat\",\"text\":\"hi\"}");

        assertViolationFrame(socket.sent().get(0), "text", "to.room");
        assertViolationFrame(socket.sent().get(1), "to");
        assertThat(frameOf(socket.sent().get(1)).get("reason"))
                .isEqualTo(frameOf(socket.sent().get(0)).get("reason"));
    }

    // Pins WEB-HANDLER-SOCKET-13.
    @Test
    @DisplayName(
            "the \"type\" entry that selects the callback is never reported missing, only the DTO's own members are")
    void typeEntryIsNeverReported(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Note",
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        public record Note(@NotNull String text) {
                        }
                        """);
        ChatSocket socket = chatSocket(dir, "TypeEntryChatSocket", sources, "com.example.Note");

        socket.receive("{\"type\":\"chat\"}");

        assertThat(socket.sent()).hasSize(1);
        assertViolationFrame(socket.sent().getFirst(), "text");
    }

    // Pins WEB-HANDLER-SOCKET-13, WEB-HANDLER-BODYVALIDATION-3.
    @Test
    @DisplayName(
            "the check descends into list elements with the HTTP body's path convention: a missing member of the "
                    + "second element is reported as rooms.1.room")
    void listElementMemberIsReportedByIndexedPath(@TempDir Path dir) throws Exception {
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        sources.put(
                "com.example.Batch",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Batch(@NotNull java.util.List<Address> rooms) {
                }
                """);
        sources.put(
                "com.example.Address",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Address(@NotNull String room) {
                }
                """);
        ChatSocket socket = chatSocket(dir, "BatchChatSocket", sources, "com.example.Batch");

        socket.receive("{\"type\":\"chat\",\"rooms\":[{\"room\":\"a\"},{}]}");

        assertThat(socket.sent()).hasSize(1);
        assertViolationFrame(socket.sent().getFirst(), "rooms.1.room");
    }

    // Pins WEB-HANDLER-SOCKET-5, WEB-HANDLER-SOCKET-14.
    @Test
    @DisplayName("an unknown type label still answers an error frame, with no errors member")
    void unknownTypeLabelErrorFrameCarriesNoErrors(@TempDir Path dir) throws Exception {
        ChatSocket socket = chatSocket(dir, "UnknownChatSocket", chatSources(), CHAT_QNAME);

        socket.receive("{\"type\":\"nope\"}");

        assertThat(socket.sent()).hasSize(1);
        Map<String, Object> frame = frameOf(socket.sent().getFirst());
        assertThat(frame.get("type")).isEqualTo("error");
        assertThat(frame).doesNotContainKey("errors");
    }

    // Guard: WEB-HANDLER-SOCKET-13, WEB-HANDLER-SOCKET-14, WEB-HANDLER-BODYVALIDATION-5,
    // WEB-HANDLER-BODYVALIDATION-12.
    @Test
    @DisplayName(
            "guard: the type check is for HTTP bodies only: a message member of the wrong JSON type is not "
                    + "answered with an INVALID_VALUE entry, it stays the unparseable-message error frame with no errors")
    void messageMemberOfTheWrongTypeIsNotTypeChecked(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                Map.of(
                        "com.example.Counter",
                        """
                        package com.example;
                        public record Counter(int count) {
                        }
                        """);
        ChatSocket socket = chatSocket(dir, "TypedChatSocket", sources, "com.example.Counter");

        socket.receive("{\"type\":\"chat\",\"count\":\"abc\"}");

        assertThat(socket.sent()).hasSize(1);
        Map<String, Object> frame = frameOf(socket.sent().getFirst());
        assertThat(frame.get("type")).isEqualTo("error");
        assertThat(frame).doesNotContainKey("errors");
    }

    // Pins WEB-HANDLER-SOCKET-5, WEB-HANDLER-SOCKET-14.
    @Test
    @DisplayName("an unparseable message still answers an error frame, with no errors member")
    void unparseableMessageErrorFrameCarriesNoErrors(@TempDir Path dir) throws Exception {
        ChatSocket socket = chatSocket(dir, "GarbageChatSocket", chatSources(), CHAT_QNAME);

        socket.receive("this is not json");

        assertThat(socket.sent()).hasSize(1);
        Map<String, Object> frame = frameOf(socket.sent().getFirst());
        assertThat(frame.get("type")).isEqualTo("error");
        assertThat(frame).doesNotContainKey("errors");
    }

    // Pins WEB-HANDLER-SOCKET-13.
    @Test
    @DisplayName(
            "a callback with no message DTO parameter is not checked: a message with only its type reaches it")
    void callbackWithoutMessageDtoIsNotChecked(@TempDir Path dir) throws Exception {
        ChatSocket socket = chatSocket(dir, "PingChatSocket", chatSources(), CHAT_QNAME);

        socket.receive("{\"type\":\"ping\"}");

        assertThat(socket.sent()).hasSize(1);
        assertThat(socket.harness().fieldValue(socket.sent().getFirst(), "id")).isEqualTo(7L);
    }

    // Pins WEB-HANDLER-SOCKET-13, WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName(
            "a message DTO the HTTP check skips (@JsonTypeInfo) is not checked: a message missing its required "
                    + "member reaches the callback")
    void skippedMessageDtoIsNotChecked(@TempDir Path dir) throws Exception {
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
        ChatSocket socket = chatSocket(dir, "TypedChatSocket", sources, "com.example.Typed");

        socket.receive("{\"type\":\"chat\",\"kind\":\"typed\"}");

        assertThat(socket.sent()).hasSize(1);
        assertThat(socket.harness().fieldValue(socket.sent().getFirst(), "id")).isEqualTo(99L);
    }

    // Pins WEB-HANDLER-SOCKET-13, WEB-HANDLER-BODYVALIDATION-9.
    @Test
    @DisplayName(
            "a message DTO with a @JsonCreator constructor beside a no-argument constructor is not checked: a "
                    + "message missing its required member reaches the callback")
    void jsonCreatorMessageDtoIsNotChecked(@TempDir Path dir) throws Exception {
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
        ChatSocket socket = chatSocket(dir, "CreatedChatSocket", sources, "com.example.Created");

        socket.receive("{\"type\":\"chat\"}");

        assertThat(socket.sent()).hasSize(1);
        assertThat(socket.harness().fieldValue(socket.sent().getFirst(), "id")).isEqualTo(99L);
    }

    // === (WEB-HANDLER-CONNECT-9): connect-time bindings follow the one bound-value contract
    // ====

    private static final String COLOR_QNAME = "org.kekrop.web.handler.route.fixture.Color";

    /** A {@code @OnOpen} callback taking one parameter per group, sending nothing — the connect-time
     * groups are all this socket binds. */
    @NotNull
    private static KekropPlainClass groupsSocket(
            @NotNull String qName, @NotNull String path, @NotNull KekropInterface... groups) {
        KekropPlainMethodBuilder onOpen =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withStatement(new ReturnStatementBuilder().build());
        int i = 0;
        for (KekropInterface group : groups) {
            onOpen.withParameter(
                    new KekropMethodParameterBuilder("g" + i++, complexType(group.getQName()))
                            .build());
        }
        return socketClassOf(qName, path, onOpen.build());
    }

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

    /** Generates, writes, verifies and loads {@code socketClass} with every group's implementation
     * produced the way a real build does (through the owning Handlers), plus the {@code Color} enum. */
    @NotNull
    private static Harness generateGroupsSocket(
            @NotNull Path dir,
            @NotNull KekropPlainClass socketClass,
            @NotNull KekropInterface... groups)
            throws Exception {
        Harness h = new Harness(dir);
        h.addRealClassToUniverseAndDisk(org.kekrop.web.handler.route.fixture.Color.class);
        for (KekropInterface group : groups) {
            h.writeAndVerify(group);
        }
        h.writeAndVerify(socketClass);
        for (KekropInterface group : groups) {
            h.generateGroupImplViaHandler(group);
        }
        h.generate(socketClass, groups);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        return h;
    }

    // Pins WEB-HANDLER-CONNECT-9.
    @Test
    @DisplayName(
            "an unknown enum constant in the socket's own connect-time query answers "
                    + "Refused(422 INVALID_PARAMETER) with an UNKNOWN_VALUE entry naming the field, in: query and the "
                    + "allowed constants — never an Accepted outcome, so no upgrade; a valid value is Accepted")
    void unknownEnumOnConnectIsRefusedWith422AndAllowedValues(@TempDir Path dir) throws Exception {
        KekropInterface query =
                groupInterface(
                        "com.example.ColorQuery",
                        "org.kekrop.web.QueryGroup",
                        member("color", complexType(COLOR_QNAME), "org.kekrop.web.Query", false));
        Harness h =
                generateGroupsSocket(
                        dir, groupsSocket("com.example.PaintSocket", "/paint", query), query);
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.PaintSocket$KekropSocketRegistrar", "/paint");

        Object refused =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(
                                Map.of(), Map.of("color", List.of("PURPLE")), Map.of(), Map.of()));

        assertThat(h.isAccepted(refused))
                .as("a refused connect must never be Accepted — that is the upgrade")
                .isFalse();
        Object problem = h.refusedProblem(refused);
        assertThat(h.problemStatus(problem)).isEqualTo(422);
        assertThat(h.problemCode(problem)).isEqualTo("INVALID_PARAMETER");
        assertThat(h.problemErrors(problem))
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

        Object accepted =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(
                                Map.of(), Map.of("color", List.of("RED")), Map.of(), Map.of()));
        assertThat(h.isAccepted(accepted)).isTrue();
    }

    // Pins WEB-HANDLER-CONNECT-9.
    @Test
    @DisplayName(
            "every violation of the connect request is reported at once — an "
                    + "unparsable and an unknown-enum query value, a missing mandatory header (REQUIRED), an "
                    + "unparsable cookie — across every group the socket binds, on ANY callback (here @OnOpen and "
                    + "@OnClose), each with its own in; an @Nullable member left out contributes nothing")
    void everyConnectViolationIsReportedAtOnce(@TempDir Path dir) throws Exception {
        KekropInterface query =
                groupInterface(
                        "com.example.MixedQuery",
                        "org.kekrop.web.QueryGroup",
                        member("count", intType(), "org.kekrop.web.Query", false),
                        member("color", complexType(COLOR_QNAME), "org.kekrop.web.Query", false),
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
        KekropPlainMethod onOpen =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withParameter(
                                new KekropMethodParameterBuilder("q", complexType(query.getQName()))
                                        .build())
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "h", complexType(headers.getQName()))
                                        .build())
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        KekropPlainMethod onClose =
                new KekropPlainMethodBuilder("bye")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnClose"))
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "c", complexType(cookies.getQName()))
                                        .build())
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        Harness h =
                generateGroupsSocket(
                        dir,
                        socketClassOf("com.example.MixedSocket", "/mixed", onOpen, onClose),
                        query,
                        headers,
                        cookies);
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.MixedSocket$KekropSocketRegistrar", "/mixed");

        Object refused =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(
                                Map.of(),
                                Map.of("count", List.of("x"), "color", List.of("PURPLE")),
                                Map.of(),
                                Map.of("visits", "z")));

        assertThat(h.isAccepted(refused)).isFalse();
        Object problem = h.refusedProblem(refused);
        assertThat(h.problemStatus(problem)).isEqualTo(422);
        assertThat(h.problemCode(problem)).isEqualTo("INVALID_PARAMETER");
        assertThat(h.problemErrors(problem))
                .containsExactlyInAnyOrder(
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
                        Map.of("code", "REQUIRED", "field", "X-Trace-Id", "in", "header"),
                        Map.of("code", "INVALID_VALUE", "field", "visits", "in", "cookie"));
    }

    // Pins WEB-HANDLER-CONNECT-9.
    @Test
    @DisplayName(
            "a path value that cannot be converted — an unknown enum constant "
                    + "here — is Refused(404) with the router's own not-found body and no violation detail, and a bad "
                    + "query value on the same socket does not turn it into a 422: the path is checked first")
    void unconvertiblePathValueOnConnectIsRefusedWith404BeforeAnyQueryViolation(@TempDir Path dir)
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
                generateGroupsSocket(
                        dir,
                        groupsSocket("com.example.PathSocket", "/paint/{color}", path, query),
                        path,
                        query);
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.PathSocket$KekropSocketRegistrar", "/paint/RED");

        Object refused =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(
                                Map.of("color", "PURPLE"),
                                Map.of("count", List.of("x")),
                                Map.of(),
                                Map.of()));

        assertThat(h.isAccepted(refused)).isFalse();
        Object problem = h.refusedProblem(refused);
        assertThat(h.problemStatus(problem)).isEqualTo(404);
        assertThat(h.problemCode(problem)).isEqualTo("NOT_FOUND");
        assertThat(h.problemErrors(problem)).isEmpty();

        Object accepted =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(
                                Map.of("color", "RED"),
                                Map.of("count", List.of("1")),
                                Map.of(),
                                Map.of()));
        assertThat(h.isAccepted(accepted)).isTrue();
    }

    // Pins WEB-HANDLER-CONNECT-9.
    @Test
    @DisplayName(
            "a connect-time interceptor's refusal still wins over the socket's own "
                    + "422 — the interceptor runs (and refuses, 403) before the socket's own groups are validated")
    void interceptorRefusalBeatsTheSocketsOwn422(@TempDir Path dir) throws Exception {
        KekropPlainClass refusedException =
                statusCodeExceptionClass("com.example.SocketAuthFailedException", 403);
        KekropAnnotationClass guardMarker =
                markerAnnotationDeclaration(
                        "com.example.GuardFirst", "com.example.GuardFirstInterceptor");
        KekropPlainClass guardInterceptor =
                throwingInterceptorClass(
                        "com.example.GuardFirstInterceptor", refusedException.getQName());
        KekropInterface query =
                groupInterface(
                        "com.example.RefusedQuery",
                        "org.kekrop.web.QueryGroup",
                        member("color", complexType(COLOR_QNAME), "org.kekrop.web.Query", false));
        KekropPlainClass socketClass =
                markedGroupsSocket(
                        "com.example.RefusedSocket", "/refused", "com.example.GuardFirst", query);

        Harness h = new Harness(dir);
        h.addRealClassToUniverseAndDisk(org.kekrop.web.handler.route.fixture.Color.class);
        h.writeAndVerify(refusedException);
        h.writeAndVerify(guardInterceptor);
        h.writeAndVerify(query);
        h.writeAndVerify(socketClass);
        h.generateGroupImplViaHandler(query);
        h.generate(socketClass, guardMarker, query);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.RefusedSocket$KekropSocketRegistrar", "/refused");

        Object refused =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(
                                Map.of(), Map.of("color", List.of("PURPLE")), Map.of(), Map.of()));

        assertThat(h.isAccepted(refused)).isFalse();
        assertThat(h.problemStatus(h.refusedProblem(refused)))
                .as("the interceptor's 403, not a 422")
                .isEqualTo(403);
    }

    // Pins WEB-HANDLER-CONNECT-9.
    @Test
    @DisplayName(
            "validation is per stage — a connect-time interceptor's own group is "
                    + "validated right before its before(...) and, when bad, answers the 422 alone: the socket's own "
                    + "bad value is not reported in the same response; with the interceptor's group valid, the "
                    + "socket's own 422 is answered")
    void interceptorGroupIsValidatedBeforeTheSocketsOwnGroups(@TempDir Path dir) throws Exception {
        KekropPlainClass item = itemDto();
        KekropInterface authHeaders =
                groupInterface(
                        "com.example.SocketAuthHeaders",
                        "org.kekrop.web.HeaderGroup",
                        plainMethod("apiKey", complexType(STRING_TYPE_QNAME)));
        KekropAnnotationClass guardMarker =
                markerAnnotationDeclaration(
                        "com.example.GuardStage", "com.example.GuardStageInterceptor");
        KekropPlainClass guardInterceptor =
                groupReadingInterceptorClass(
                        "com.example.GuardStageInterceptor",
                        authHeaders.getQName(),
                        item.getQName());
        KekropInterface query =
                groupInterface(
                        "com.example.StageQuery",
                        "org.kekrop.web.QueryGroup",
                        member("color", complexType(COLOR_QNAME), "org.kekrop.web.Query", false));
        KekropPlainClass socketClass =
                markedGroupsSocket(
                        "com.example.StageSocket", "/stage", "com.example.GuardStage", query);

        Harness h = new Harness(dir);
        h.addRealClassToUniverseAndDisk(org.kekrop.web.handler.route.fixture.Color.class);
        h.writeAndVerify(item);
        h.writeAndVerify(authHeaders);
        h.writeAndVerify(query);
        h.generateGroupImplViaHandler(authHeaders);
        h.generateGroupImplViaHandler(query);
        h.writeAndVerify(guardInterceptor);
        h.writeAndVerify(socketClass);
        h.generate(socketClass, guardMarker, query);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.StageSocket$KekropSocketRegistrar", "/stage");

        // Both bad: the interceptor's mandatory header is missing AND the socket's own enum is
        // unknown.
        Object first =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(
                                Map.of(), Map.of("color", List.of("PURPLE")), Map.of(), Map.of()));
        assertThat(h.isAccepted(first)).isFalse();
        assertThat(h.problemStatus(h.refusedProblem(first))).isEqualTo(422);
        assertThat(h.problemErrors(h.refusedProblem(first)))
                .containsExactly(Map.of("code", "REQUIRED", "field", "Api-Key", "in", "header"));

        // The interceptor's header is present: now the socket's own group is validated.
        Object second =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(
                                Map.of(),
                                Map.of("color", List.of("PURPLE")),
                                Map.of("api-key", List.of("k")),
                                Map.of()));
        assertThat(h.isAccepted(second)).isFalse();
        assertThat(h.problemErrors(h.refusedProblem(second)))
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
    }

    // Pins WEB-HANDLER-CONNECT-12.
    @Test
    @DisplayName(
            "a socket binding PageQuery DIRECTLY at connect "
                    + "gets its implementation generated into the CONSUMING socket class's own package (never "
                    + "org.kekrop.web), and page/size out of range are Refused(422) OUT_OF_RANGE before the upgrade")
    void pageQueryUsedDirectlyOnAConnectIsRangeCheckedAndImplemented(@TempDir Path dir)
            throws Exception {
        KekropPlainClass socketClass =
                groupsSocketBindingType(
                        "com.example.pagesocket.ListSocket", "/list", "org.kekrop.web.PageQuery");
        Harness h = new Harness(dir);
        h.addRealClassToUniverse(org.kekrop.web.PageQuery.class);
        h.markAsLibrary("org.kekrop.web.PageQuery");
        h.writeAndVerify(socketClass);
        // Deliberately NO generateGroupImplViaHandler(...) for PageQuery: no Handler is ever
        // dispatched on
        // a dependency-jar interface — SocketDispatcherGenerator itself must create the
        // implementation.
        h.generate(socketClass);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();

        assertThat(dir.resolve("com/example/pagesocket/PageQueryKekropImpl.class")).exists();
        assertThat(dir.resolve("org/kekrop/web/PageQueryKekropImpl.class")).doesNotExist();
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.pagesocket.ListSocket$KekropSocketRegistrar", "/list");

        Object refused =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(
                                Map.of(),
                                Map.of("page", List.of("-1"), "size", List.of("0")),
                                Map.of(),
                                Map.of()));
        assertThat(h.isAccepted(refused)).isFalse();
        Object problem = h.refusedProblem(refused);
        assertThat(h.problemStatus(problem)).isEqualTo(422);
        assertThat(h.problemCode(problem)).isEqualTo("INVALID_PARAMETER");
        assertThat(h.problemErrors(problem))
                .containsExactlyInAnyOrder(
                        Map.of("code", "OUT_OF_RANGE", "field", "page", "in", "query"),
                        Map.of("code", "OUT_OF_RANGE", "field", "size", "in", "query"));

        Object notANumber =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(Map.of(), Map.of("size", List.of("abc")), Map.of(), Map.of()));
        assertThat(h.problemErrors(h.refusedProblem(notANumber)))
                .containsExactly(Map.of("code", "INVALID_VALUE", "field", "size", "in", "query"));

        Object accepted = h.callOnConnect(dispatcher, h.newRequest(Map.of()));
        assertThat(h.isAccepted(accepted))
                .as("the defaults (page 0, size 25) are in range")
                .isTrue();
    }

    // Pins WEB-HANDLER-CONNECT-9.
    @Test
    @DisplayName(
            "a consumer @QueryGroup that EXTENDS PageQuery on a socket merges "
                    + "the range check into the SAME collected 422 as its own member violations")
    void pageQueryExtensionOnAConnectMergesRangeCheckWithMemberViolations(@TempDir Path dir)
            throws Exception {
        KekropInterface userListQuery =
                new KekropInterfaceBuilder("com.example.mergesocket.UserListQuery")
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
        KekropPlainClass socketClass =
                groupsSocket("com.example.mergesocket.UserSocket", "/users", userListQuery);
        Harness h = new Harness(dir);
        h.addRealClassToUniverseAndDisk(org.kekrop.web.handler.route.fixture.Color.class);
        h.addRealClassToUniverse(org.kekrop.web.PageQuery.class);
        h.markAsLibrary("org.kekrop.web.PageQuery");
        h.writeAndVerify(userListQuery);
        h.writeAndVerify(socketClass);
        h.generateGroupImplViaHandler(userListQuery);
        h.generate(socketClass, userListQuery);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        Object dispatcher =
                h.invokeRegistrarAndSelect(
                        "com.example.mergesocket.UserSocket$KekropSocketRegistrar", "/users");

        Object refused =
                h.callOnConnect(
                        dispatcher,
                        h.newRequest(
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

        assertThat(h.isAccepted(refused)).isFalse();
        assertThat(h.problemErrors(h.refusedProblem(refused)))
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
    }

    // Pins WEB-HANDLER-CONNECT-1.
    @Test
    @DisplayName(
            "a socket with connect-time groups and NO interceptor still gets a "
                    + "generated onConnect, and a valid connect is Accepted with an empty produced-values map while "
                    + "onOpen still reads the group values back")
    void validConnectWithoutInterceptorIsAcceptedAndOnOpenStillBinds(@TempDir Path dir)
            throws Exception {
        KekropInterface query =
                groupInterface(
                        "com.example.OkQuery",
                        "org.kekrop.web.QueryGroup",
                        member("count", longType(), "org.kekrop.web.Query", false));
        KekropPlainClass item = itemDto();
        KekropMethodParameter groupParam =
                new KekropMethodParameterBuilder("q", complexType(query.getQName())).build();
        KekropExpression countCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(groupParam))
                        .withOwnerType(complexType(query.getQName()))
                        .withMethodName("count")
                        .withReturnType(returnTypeOf(longType()))
                        .build();
        KekropPlainMethod welcome =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(complexType(item.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withAnnotation(annotation("org.kekrop.web.ToSender"))
                        .withParameter(groupParam)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(complexType(item.getQName()))
                                                        .withArgument(countCall)
                                                        .build())
                                        .build())
                        .build();
        KekropPlainClass socketClass = socketClassOf("com.example.OkSocket", "/ok", welcome);
        Harness h = new Harness(dir);
        h.writeAndVerify(item);
        h.writeAndVerify(query);
        h.writeAndVerify(socketClass);
        h.generateGroupImplViaHandler(query);
        h.generate(socketClass, query);
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        Object dispatcher =
                h.invokeRegistrarAndSelect("com.example.OkSocket$KekropSocketRegistrar", "/ok");
        Object request = h.newRequest(Map.of(), Map.of("count", List.of("7")), Map.of(), Map.of());

        assertThat(
                        java.util.Arrays.stream(dispatcher.getClass().getDeclaredMethods())
                                .map(java.lang.reflect.Method::getName))
                .as("a connect-time group makes the dispatcher override onConnect")
                .contains("onConnect");
        Object outcome = h.callOnConnect(dispatcher, request);
        assertThat(h.isAccepted(outcome)).isTrue();
        assertThat(h.acceptedInterceptorValues(outcome)).isEmpty();

        List<Object> sent = new ArrayList<>();
        Object connection = h.newConnection("/ok", sent::add);
        h.attachInterceptorValues(connection, h.acceptedInterceptorValues(outcome));
        h.callOnOpen(dispatcher, connection, request);
        assertThat(sent).hasSize(1);
        assertThat(h.fieldValue(sent.getFirst(), "id")).isEqualTo(7L);
    }

    /** A class-level-marked socket with one {@code @OnOpen} callback taking the given groups. */
    @NotNull
    private static KekropPlainClass markedGroupsSocket(
            @NotNull String qName,
            @NotNull String path,
            @NotNull String markerQName,
            @NotNull KekropInterface... groups) {
        KekropPlainMethodBuilder onOpen =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withStatement(new ReturnStatementBuilder().build());
        int i = 0;
        for (KekropInterface group : groups) {
            onOpen.withParameter(
                    new KekropMethodParameterBuilder("g" + i++, complexType(group.getQName()))
                            .build());
        }
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withAnnotation(annotation(markerQName))
                .withAnnotation(
                        new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                .withParameter("value", complexType(STRING_TYPE_QNAME), path)
                                .build())
                .withMethod(onOpen.build())
                .build();
    }

    /** A socket whose {@code @OnOpen} takes ONE parameter of the given (library) group type. */
    @NotNull
    private static KekropPlainClass groupsSocketBindingType(
            @NotNull String qName, @NotNull String path, @NotNull String groupTypeQName) {
        KekropPlainMethod onOpen =
                new KekropPlainMethodBuilder("welcome")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(annotation("org.kekrop.web.OnOpen"))
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "page", complexType(groupTypeQName))
                                        .build())
                        .withStatement(new ReturnStatementBuilder().build())
                        .build();
        return socketClassOf(qName, path, onOpen);
    }

    // === interceptor fixtures (mirrors RouteTableBuilderTest/DispatcherGeneratorTest's own
    // identically-shaped fixtures — a marker's own @Intercepts declaration, a concrete
    // Interceptor<T>
    // implementation, an exception carrying @StatusCode)
    // =================================================

    /**
     * A marker annotation's own declaration, carrying {@code @Intercepts(<interceptorQName>.class,
     * after = {<afterMarkerQNames>...})} — ported from {@code RouteTableBuilderTest}'s own identically
     * named fixture, never re-derived.
     */
    @NotNull
    private static KekropAnnotationClass markerAnnotationDeclaration(
            @NotNull String markerQName,
            @NotNull String interceptorQName,
            @NotNull String... afterMarkerQNames) {
        KekropAnnotationBuilder interceptsBuilder =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Intercepts"))
                        .withParameter(
                                "value",
                                complexType("java.lang.Class"),
                                complexType(interceptorQName));
        if (afterMarkerQNames.length > 0) {
            KekropAnnotationParameterBuilder afterBuilder =
                    new KekropAnnotationParameterBuilder(complexType("java.lang.Class"));
            for (String after : afterMarkerQNames) {
                afterBuilder.withValue(complexType(after));
            }
            interceptsBuilder.withParameter("after", afterBuilder.build());
        }
        return new KekropAnnotationClassBuilder(markerQName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withAnnotation(interceptsBuilder.build())
                .build();
    }

    /**
     * A concrete {@code Interceptor<producedTypeQName>} implementation, declaring one no-argument
     * {@code before()} that increments a public static int counter (the "at most once" oracle) and
     * returns {@code new <producedTypeQName>(fixedLongArg)} — {@code producedTypeQName}'s own
     * constructor is expected to take exactly one {@code long} argument (this file's own {@code
     * itemDto()} shape). {@code "java.lang.Void"} names a RAW usage instead (no produced value, no
     * return statement needed beyond a plain {@code return null;}), used by the cycle-ordering fixture,
     * which never runs any interceptor body at all.
     */
    @NotNull
    private static KekropPlainClass countingInterceptorClass(
            @NotNull String qName,
            @NotNull String producedTypeQName,
            @NotNull String counterFieldName,
            long fixedLongArg) {
        KekropClassField counterField =
                new KekropClassFieldBuilder()
                        .withName(counterFieldName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withType(intType())
                        .build();
        KekropExpression counterRef =
                new FieldAccessorExpressionBuilder()
                        .withTarget(
                                new StaticClassReferenceBuilder()
                                        .withType(complexType(qName))
                                        .build())
                        .withField(counterField)
                        .build();
        KekropExpression increment =
                new BinaryOperationExpressionBuilder()
                        .withLeft(counterRef)
                        .withOperator(BinaryOperator.PLUS)
                        .withRight(new IntLiteralExpressionBuilder().withValue(1).build())
                        .build();
        boolean raw = "java.lang.Void".equals(producedTypeQName);
        KekropPlainMethodBuilder beforeBuilder =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(complexType(producedTypeQName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withStatement(
                                new VariableAssignmentStatementBuilder()
                                        .withTarget(counterRef)
                                        .withValue(increment)
                                        .build());
        beforeBuilder.withStatement(
                new ReturnStatementBuilder()
                        .withExpression(
                                raw
                                        ? new org.kekrop.model.ast.expression.literal.null_
                                                        .NullExpressionBuilder()
                                                .build()
                                        : new NewExpressionBuilder()
                                                .withType(complexType(producedTypeQName))
                                                .withArgument(
                                                        new LongLiteralExpressionBuilder()
                                                                .withValue(fixedLongArg)
                                                                .build())
                                                .build())
                        .build());
        KekropComplexType interceptorInterfaceType =
                raw
                        ? complexType("org.kekrop.web.Interceptor")
                        : new KekropComplexTypeBuilder()
                                .withQName("org.kekrop.web.Interceptor")
                                .withArgumentList(
                                        KekropTypeArgumentList.of(
                                                new KekropTypeArgumentBuilder(
                                                                complexType(producedTypeQName))
                                                        .build()))
                                .build();
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(counterField)
                        .withInterface(interceptorInterfaceType)
                        .withMethod(beforeBuilder.build());
        KekropPlainClass snapshot = interceptorBuilder.build();
        interceptorBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        return interceptorBuilder.build();
    }

    /** A RAW {@code Interceptor} implementation whose no-argument {@code before()} unconditionally
     * throws {@code new <exceptionQName>("refused")} — the connect-time refusal oracle. */
    @NotNull
    private static KekropPlainClass throwingInterceptorClass(
            @NotNull String qName, @NotNull String exceptionQName) {
        KekropExpression newException =
                new NewExpressionBuilder()
                        .withType(complexType(exceptionQName))
                        .withArgument(
                                new StringLiteralExpressionBuilder().withValue("refused").build())
                        .build();
        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withThrowable(complexType(exceptionQName))
                        .withStatement(
                                new ThrowStatementBuilder().withExpression(newException).build())
                        .build();
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(complexType("org.kekrop.web.Interceptor"))
                        .withMethod(beforeMethod);
        KekropPlainClass snapshot = interceptorBuilder.build();
        interceptorBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        return interceptorBuilder.build();
    }

    /** An {@code Interceptor<producedTypeQName>} implementation whose {@code before(<groupIfaceQName>
     * g)} calls {@code g.apiKey()} as a bare statement — never assigned, never returned — BEFORE
     * returning a fixed produced value. the oracle: the missing-mandatory-value
     * check lives inside the GENERATED group implementation's own accessor
     * ({@code GroupImplementationGenerator#buildMissingValueException}), thrown lazily only once that
     * accessor is actually invoked — never eagerly at construction — so this fixture must genuinely
     * call it, exactly as a real interceptor reading {@code @Auth Player p}'s own mandatory header
     * would, for the missing-value path to ever be exercised at all. */
    @NotNull
    private static KekropPlainClass groupReadingInterceptorClass(
            @NotNull String qName,
            @NotNull String groupIfaceQName,
            @NotNull String producedTypeQName) {
        KekropMethodParameter groupParam =
                new KekropMethodParameterBuilder("g", complexType(groupIfaceQName)).build();
        KekropExpression readCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(groupParam))
                        .withOwnerType(complexType(groupIfaceQName))
                        .withMethodName("apiKey")
                        .withReturnType(returnTypeOf(complexType(STRING_TYPE_QNAME)))
                        .build();
        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(complexType(producedTypeQName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withParameter(groupParam)
                        .withStatement(readCall)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(complexType(producedTypeQName))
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
                                        new KekropTypeArgumentBuilder(
                                                        complexType(producedTypeQName))
                                                .build()))
                        .build();
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(interceptorInterfaceType)
                        .withMethod(beforeMethod);
        KekropPlainClass snapshot = interceptorBuilder.build();
        interceptorBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        return interceptorBuilder.build();
    }

    /** The identical shape {@link #groupReadingInterceptorClass} already documents, reading a NUMERIC
     * ({@code long}) member by name instead of the fixed {@code apiKey()} string accessor: the value-PARSE path, distinct from the missing-value path
     * {@code groupReadingInterceptorClass} already covers, needs a member whose raw string value can
     * fail to parse; a {@code String} member never can. The call is a bare statement, exactly like its
     * sibling, so the GENERATED group implementation's own accessor — where {@code ValueParsers#parseLong}
     * actually runs — is genuinely invoked. */
    @NotNull
    private static KekropPlainClass numericGroupReadingInterceptorClass(
            @NotNull String qName,
            @NotNull String groupIfaceQName,
            @NotNull String producedTypeQName) {
        KekropMethodParameter groupParam =
                new KekropMethodParameterBuilder("g", complexType(groupIfaceQName)).build();
        KekropExpression readCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(paramRef(groupParam))
                        .withOwnerType(complexType(groupIfaceQName))
                        .withMethodName("limit")
                        .withReturnType(returnTypeOf(longType()))
                        .build();
        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(complexType(producedTypeQName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withParameter(groupParam)
                        .withStatement(readCall)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(complexType(producedTypeQName))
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
                                        new KekropTypeArgumentBuilder(
                                                        complexType(producedTypeQName))
                                                .build()))
                        .build();
        KekropPlainClassBuilder interceptorBuilder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withInterface(interceptorInterfaceType)
                        .withMethod(beforeMethod);
        KekropPlainClass snapshot = interceptorBuilder.build();
        interceptorBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());
        return interceptorBuilder.build();
    }

    /** A concrete exception extending {@code java.lang.RuntimeException}, carrying {@code
     * @StatusCode(status)} directly on its own declaration (so {@code RouteTableBuilder#resolveStatusCode}
     * resolves it without ever needing to walk up to the real {@code RuntimeException} class), with one
     * public {@code (String message)} constructor. */
    @NotNull
    private static KekropPlainClass statusCodeExceptionClass(@NotNull String qName, int status) {
        KekropMethodParameter messageParam =
                new KekropMethodParameterBuilder("message", complexType(STRING_TYPE_QNAME)).build();
        KekropPlainClassBuilder exceptionBuilder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType("java.lang.RuntimeException"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.StatusCode"))
                                        .withParameter("value", intType(), status)
                                        .build());
        KekropPlainClass snapshot = exceptionBuilder.build();
        exceptionBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(messageParam)
                        .withStatement(
                                new SuperConstructorInvocationBuilder()
                                        .withArgument(paramRef(messageParam))
                                        .build())
                        .build());
        return exceptionBuilder.build();
    }

    /** {@link #statusCodeExceptionClass}, plus an explicit {@code @ErrorCode(errorCode)} declaration
     * (Critical finding: the socket half's own explicit-code-honoured path was
     * never exercised). */
    @NotNull
    private static KekropPlainClass statusCodeExceptionClassWithErrorCode(
            @NotNull String qName, int status, @NotNull String errorCode) {
        KekropMethodParameter messageParam =
                new KekropMethodParameterBuilder("message", complexType(STRING_TYPE_QNAME)).build();
        KekropPlainClassBuilder exceptionBuilder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType("java.lang.RuntimeException"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.StatusCode"))
                                        .withParameter("value", intType(), status)
                                        .build())
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.ErrorCode"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE_QNAME), errorCode)
                                        .build());
        KekropPlainClass snapshot = exceptionBuilder.build();
        exceptionBuilder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(messageParam)
                        .withStatement(
                                new SuperConstructorInvocationBuilder()
                                        .withArgument(paramRef(messageParam))
                                        .build())
                        .build());
        return exceptionBuilder.build();
    }

    // === the connection parameter ===============================================================

    // Pins WEB-SOCKET-15, WEB-SOCKET-16, WEB-HANDLER-SOCKET-8.
    @Test
    @DisplayName(
            "a connection parameter at any position beside path, interceptor, client address and message "
                    + "DTO receives, in every callback, the connection that callback was called with, and the "
                    + "connection is not put into the bindings attachment")
    void everyCallbackReceivesTheConnectionItWasCalledWithAtAnyPosition(@TempDir Path dir)
            throws Exception {
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        sources.put(
                "com.example.KeepPath",
                """
                package com.example;
                @org.kekrop.web.PathGroup
                public interface KeepPath {
                    long id();
                }
                """);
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
                "com.example.AuthInterceptor",
                """
                package com.example;
                public final class AuthInterceptor implements org.kekrop.web.Interceptor<String> {
                    public String before() {
                        return "alice";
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
                "com.example.KeepSocket",
                """
                package com.example;
                import java.util.List;
                import java.util.concurrent.CopyOnWriteArrayList;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.*;
                import org.kekrop.web.core.server.KekropSocketConnection;
                @Socket("/keep/{id}")
                public final class KeepSocket {
                    public static final List<Object> OPENED = new CopyOnWriteArrayList<>();
                    public static final List<Object> NOTED = new CopyOnWriteArrayList<>();
                    public static final List<Object> CLOSED = new CopyOnWriteArrayList<>();
                    public static final List<String> BOUND = new CopyOnWriteArrayList<>();

                    @OnOpen
                    public static void opened(@NotNull KekropSocketConnection connection,
                            @NotNull KeepPath path, @Auth @NotNull String user,
                            @ClientIp @NotNull String ip) {
                        OPENED.add(connection);
                        BOUND.add("open " + path.id() + " " + user + " " + ip);
                    }

                    @OnMessage("note")
                    public static void noted(@Auth @NotNull String user, @NotNull KeepPath path,
                            @NotNull KekropSocketConnection connection, @NotNull Note note,
                            @ClientIp @NotNull String ip) {
                        NOTED.add(connection);
                        BOUND.add("note " + path.id() + " " + user + " " + ip + " " + note.text());
                    }

                    @OnClose
                    public static void closed(@ClientIp @NotNull String ip, @NotNull KeepPath path,
                            @Auth @NotNull String user, @NotNull KekropSocketConnection connection) {
                        CLOSED.add(connection);
                        BOUND.add("close " + path.id() + " " + user + " " + ip);
                    }
                }
                """);
        CompiledSocket socket = compiledSocket(dir, sources, "com.example.KeepSocket", "/keep/7");
        Harness h = socket.harness();
        Object request = h.newRequest(Map.of("id", "7"));
        Map<Object, Object> produced =
                h.acceptedInterceptorValues(h.callOnConnect(socket.dispatcher(), request));
        List<Object> sent = new ArrayList<>();
        Object first = h.newConnection("/keep/7", sent::add);
        Object second = h.newConnection("/keep/7", sent::add);
        h.attachInterceptorValues(first, produced);
        h.attachInterceptorValues(second, produced);

        h.callOnOpen(socket.dispatcher(), first, request);
        h.callOnOpen(socket.dispatcher(), second, request);
        h.callOnMessage(socket.dispatcher(), second, "{\"type\":\"note\",\"text\":\"b\"}");
        h.callOnMessage(socket.dispatcher(), first, "{\"type\":\"note\",\"text\":\"a\"}");
        h.callOnClose(socket.dispatcher(), second);

        assertThat(sent).as("no error frame").isEmpty();
        assertThat(socket.staticList("OPENED")).containsExactly(first, second);
        assertThat(socket.staticList("NOTED")).containsExactly(second, first);
        assertThat(socket.staticList("CLOSED")).containsExactly(second);
        assertThat(socket.staticList("BOUND"))
                .containsExactly(
                        "open 7 alice 127.0.0.1",
                        "open 7 alice 127.0.0.1",
                        "note 7 alice 127.0.0.1 b",
                        "note 7 alice 127.0.0.1 a",
                        "close 7 alice 127.0.0.1");
        Map<?, ?> bindings = h.bindingsOf(first);
        assertThat(bindings).isNotEmpty();
        assertThat(bindings.values().stream().anyMatch(value -> value == first))
                .as("the connection is not stored among the bindings")
                .isFalse();
    }

    // Pins WEB-HANDLER-SOCKET-15, WEB-HANDLER-SOCKET-9.
    @Test
    @DisplayName(
            "on @OnMessage the connection parameter before or after the message DTO leaves the DTO read and "
                    + "checked as without it, and a method with the connection alone has no message DTO")
    void theConnectionParameterIsNotTheMessageDtoOfAnOnMessageCallback(@TempDir Path dir)
            throws Exception {
        CompiledSocket socket = talkSocket(dir);
        Harness h = socket.harness();
        List<Object> sent = new ArrayList<>();
        Object connection = h.newConnection("/talk", sent::add);

        h.callOnMessage(socket.dispatcher(), connection, "{\"type\":\"dtoFirst\",\"text\":\"a\"}");
        h.callOnMessage(socket.dispatcher(), connection, "{\"type\":\"dtoLast\",\"text\":\"b\"}");
        h.callOnMessage(socket.dispatcher(), connection, "{\"type\":\"bare\"}");
        h.callOnMessage(socket.dispatcher(), connection, "{\"type\":\"dtoLast\"}");

        assertThat(sent).hasSize(4);
        assertThat(sent.subList(0, 3))
                .extracting(reply -> frameOf(reply).get("text"))
                .containsExactly("a", "b", "bare");
        assertViolationFrame(sent.get(3), "text");
        assertThat(socket.staticList("SEEN"))
                .as("the message with a missing member is not delivered")
                .containsExactly(connection, connection, connection);
    }

    // Pins WEB-SOCKET-18.
    @Test
    @DisplayName(
            "a callback that takes its connection sends its return value to the sender with @ToSender and "
                    + "sends nothing without a recipient marker")
    void takingTheConnectionDoesNotChangeWhatTheReturnValueSends(@TempDir Path dir)
            throws Exception {
        CompiledSocket socket = talkSocket(dir);
        Harness h = socket.harness();
        List<Object> sent = new ArrayList<>();
        Object connection = h.newConnection("/talk", sent::add);

        h.callOnMessage(socket.dispatcher(), connection, "{\"type\":\"silent\"}");
        h.callOnMessage(socket.dispatcher(), connection, "{\"type\":\"bare\"}");

        assertThat(socket.staticList("SEEN")).containsExactly(connection, connection);
        assertThat(sent).extracting(reply -> frameOf(reply).get("text")).containsExactly("bare");
    }

    // Pins WEB-SOCKET-19.
    @Test
    @DisplayName(
            "a callback that closes its own connection and returns a value sends nothing to it and no error "
                    + "frame")
    void aCallbackThatClosedItsOwnConnectionSendsNothingMoreToIt(@TempDir Path dir)
            throws Exception {
        CompiledSocket socket = talkSocket(dir);
        Harness h = socket.harness();
        List<Object> sent = new ArrayList<>();
        List<String> closes = new ArrayList<>();
        Object connection = h.newConnection("/talk", sent::add, closes);

        h.callOnMessage(socket.dispatcher(), connection, "{\"type\":\"logout\"}");

        assertThat(closes).containsExactly("4000 bye");
        assertThat(sent).isEmpty();
    }

    // Pins WEB-SOCKET-17.
    @Test
    @DisplayName("a connection kept from @OnOpen is sent to and closed later from another thread")
    void aKeptConnectionIsSentToAndClosedLaterFromAnotherThread(@TempDir Path dir)
            throws Exception {
        CompiledSocket socket = talkSocket(dir);
        Harness h = socket.harness();
        List<Object> sent = new java.util.concurrent.CopyOnWriteArrayList<>();
        List<String> closes = new java.util.concurrent.CopyOnWriteArrayList<>();
        Object connection = h.newConnection("/talk", sent::add, closes);
        h.callOnOpen(socket.dispatcher(), connection, h.newRequest(Map.of()));
        assertThat(socket.staticList("SEEN")).containsExactly(connection);
        Object kept = socket.staticList("SEEN").getFirst();

        java.util.concurrent.CompletableFuture.runAsync(
                        () -> {
                            try {
                                kept.getClass()
                                        .getMethod("send", Object.class)
                                        .invoke(kept, "later");
                                kept.getClass()
                                        .getMethod("close", int.class, String.class)
                                        .invoke(kept, 4401, "Session expired");
                            } catch (ReflectiveOperationException e) {
                                throw new AssertionError(e);
                            }
                        })
                .get(5, java.util.concurrent.TimeUnit.SECONDS);

        assertThat(sent).containsExactly("later");
        assertThat(closes).containsExactly("4401 Session expired");
    }

    @Test
    @DisplayName("two connection parameters of one method receive the same instance")
    void twoConnectionParametersReceiveTheSameInstance(@TempDir Path dir) throws Exception {
        CompiledSocket socket = talkSocket(dir);
        Harness h = socket.harness();
        List<Object> sent = new ArrayList<>();
        Object connection = h.newConnection("/talk", sent::add);

        h.callOnMessage(socket.dispatcher(), connection, "{\"type\":\"twice\"}");

        assertThat(sent).isEmpty();
        assertThat(socket.staticList("SEEN")).containsExactly(connection, connection);
    }

    // Pins WEB-HANDLER-SOCKET-19.
    @Test
    @DisplayName(
            "the build error for an unbindable @OnOpen, @OnMessage or @OnClose parameter names "
                    + "KekropSocketConnection among the allowed parameters")
    void theErrorForAnUnbindableCallbackParameterNamesTheConnection() {
        for (String event : List.of("OnOpen", "OnMessage", "OnClose")) {
            KekropPlainMethodBuilder bad =
                    new KekropPlainMethodBuilder("bad")
                            .withReturnType(voidType())
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withModifier(KekropModifier.STATIC)
                            .withOwnClass(dummyOwner())
                            .withStatement(new ReturnStatementBuilder().build());
            if (event.equals("OnMessage")) {
                bad.withAnnotation(
                        new KekropAnnotationBuilder(complexType("org.kekrop.web.OnMessage"))
                                .withParameter("value", complexType(STRING_TYPE_QNAME), "bad")
                                .build());
                bad.withParameter(
                        new KekropMethodParameterBuilder(
                                        "message", complexType("com.example.MoveMessage"))
                                .build());
            } else {
                bad.withAnnotation(annotation("org.kekrop.web." + event));
            }
            bad.withParameter(new KekropMethodParameterBuilder("weird", intType()).build());
            KekropPlainClass socketClass =
                    socketClassOf("com.example.Unbindable", "/x", bad.build());

            assertThatThrownBy(
                            () -> SocketDispatcherGenerator.generate(new FakeContext(socketClass)))
                    .as(event)
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining("weird")
                    .hasMessageContaining("cannot be bound")
                    .hasMessageContaining("KekropSocketConnection");
        }
    }

    // Pins WEB-HANDLER-SOCKET-18.
    @Test
    @DisplayName(
            "a KekropSocketConnection parameter of a connect-time interceptor's before() is a build ERROR")
    void aConnectionParameterOfAConnectTimeInterceptorIsABuildError(@TempDir Path dir)
            throws Exception {
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        sources.put(
                "com.example.Peek",
                """
                package com.example;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.lang.annotation.Target;
                @Target(ElementType.PARAMETER)
                @Retention(RetentionPolicy.CLASS)
                @org.kekrop.web.Intercepts(PeekInterceptor.class)
                public @interface Peek {
                }
                """);
        sources.put(
                "com.example.PeekInterceptor",
                """
                package com.example;
                import org.kekrop.web.core.server.KekropSocketConnection;
                public final class PeekInterceptor implements org.kekrop.web.Interceptor<String> {
                    public String before(KekropSocketConnection early) {
                        return "x";
                    }
                }
                """);
        sources.put(
                "com.example.PeekSocket",
                """
                package com.example;
                @org.kekrop.web.Socket("/peek")
                public final class PeekSocket {
                    @org.kekrop.web.OnOpen
                    public static void opened(@Peek String value) {
                    }
                }
                """);
        Map<String, KekropClass<?>> models = compileModels(dir, sources);
        KekropPlainClass socketClass = (KekropPlainClass) models.get("com.example.PeekSocket");
        Harness h = new Harness(dir);
        h.addRealClassToUniverse(org.kekrop.web.core.server.KekropSocketConnection.class);

        assertThatThrownBy(() ->
                        h.generate(socketClass, models.values().toArray(new KekropClass<?>[0])))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("org.kekrop.web.core.server.KekropSocketConnection")
                .hasMessageContaining("cannot be bound at connect time");
    }

    /**
     * {@code TalkSocket}: callbacks that record the connection they receive in {@code SEEN}, one per
     * shape the tests above need.
     */
    @NotNull
    private static CompiledSocket talkSocket(@NotNull Path dir) throws Exception {
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        sources.put(
                "com.example.Note",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Note(@NotNull String text) {
                }
                """);
        sources.put(
                "com.example.Reply",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Reply(@NotNull String text) {
                }
                """);
        sources.put(
                "com.example.TalkSocket",
                """
                package com.example;
                import java.util.List;
                import java.util.concurrent.CopyOnWriteArrayList;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.*;
                import org.kekrop.web.core.server.KekropSocketConnection;
                @Socket("/talk")
                public final class TalkSocket {
                    public static final List<Object> SEEN = new CopyOnWriteArrayList<>();

                    @OnOpen
                    public static void opened(@NotNull KekropSocketConnection connection) {
                        SEEN.add(connection);
                    }

                    @OnMessage("dtoFirst")
                    @ToSender
                    public static @NotNull Reply dtoFirst(@NotNull Note note,
                            @NotNull KekropSocketConnection connection) {
                        SEEN.add(connection);
                        return new Reply(note.text());
                    }

                    @OnMessage("dtoLast")
                    @ToSender
                    public static @NotNull Reply dtoLast(@NotNull KekropSocketConnection connection,
                            @NotNull Note note) {
                        SEEN.add(connection);
                        return new Reply(note.text());
                    }

                    @OnMessage("bare")
                    @ToSender
                    public static @NotNull Reply bare(@NotNull KekropSocketConnection connection) {
                        SEEN.add(connection);
                        return new Reply("bare");
                    }

                    @OnMessage("silent")
                    public static @NotNull Reply silent(@NotNull KekropSocketConnection connection) {
                        SEEN.add(connection);
                        return new Reply("silent");
                    }

                    @OnMessage("logout")
                    @ToSender
                    public static @NotNull Reply logout(@NotNull KekropSocketConnection connection) {
                        connection.close(4000, "bye");
                        return new Reply("late");
                    }

                    @OnMessage("twice")
                    public static void twice(@NotNull KekropSocketConnection one,
                            @NotNull KekropSocketConnection two) {
                        SEEN.add(one);
                        SEEN.add(two);
                    }
                }
                """);
        return compiledSocket(dir, sources, "com.example.TalkSocket", "/talk");
    }

    private record CompiledSocket(
            @NotNull Harness harness, @NotNull Object dispatcher, @NotNull String qName) {

        @SuppressWarnings("unchecked")
        @NotNull
        List<Object> staticList(@NotNull String field) throws Exception {
            return (List<Object>)
                    Class.forName(qName, true, harness.loader).getField(field).get(null);
        }
    }

    /** Compiles {@code sources} with the real {@code javac} into {@code dir} and reads every class back. */
    @NotNull
    private static Map<String, KekropClass<?>> compileModels(
            @NotNull Path dir, @NotNull Map<String, String> sources) throws Exception {
        javax.tools.JavaCompiler compiler = javax.tools.ToolProvider.getSystemJavaCompiler();
        try (javax.tools.StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(
                        null, null, java.nio.charset.StandardCharsets.UTF_8)) {
            fileManager.setLocation(
                    javax.tools.StandardLocation.CLASS_OUTPUT, List.of(dir.toFile()));
            java.io.StringWriter diagnostics = new java.io.StringWriter();
            List<javax.tools.JavaFileObject> files = new ArrayList<>();
            for (Map.Entry<String, String> source : sources.entrySet()) {
                files.add(new MessageFixtureSource(source.getKey(), source.getValue()));
            }
            boolean succeeded =
                    compiler.getTask(
                                    diagnostics,
                                    fileManager,
                                    null,
                                    List.of("--release", "21", "-g", "-parameters"),
                                    null,
                                    files)
                            .call();
            assertThat(succeeded).as("javac compiled the fixtures%n%s", diagnostics).isTrue();
        }
        Map<String, KekropClass<?>> models = new java.util.LinkedHashMap<>();
        for (String binaryName : sources.keySet()) {
            KekropClass<?> model =
                    new BytecodeMapper()
                            .read(
                                    Files.readAllBytes(
                                            dir.resolve(binaryName.replace('.', '/') + ".class")));
            assertThat(model).as("%s reads back", binaryName).isNotNull();
            models.put(binaryName, model);
        }
        return models;
    }

    /**
     * Compiles {@code sources}, then generates, verifies and loads the dispatcher of {@code socketQName}
     * and the implementation of every group interface among the sources.
     */
    @NotNull
    private static CompiledSocket compiledSocket(
            @NotNull Path dir,
            @NotNull Map<String, String> sources,
            @NotNull String socketQName,
            @NotNull String path)
            throws Exception {
        Map<String, KekropClass<?>> models = compileModels(dir, sources);
        Harness h = new Harness(dir);
        h.universe.putAll(models);
        for (KekropClass<?> model : models.values()) {
            if (model instanceof KekropInterface group
                    && RouteTableBuilder.groupSource(group) != null) {
                h.generateGroupImplViaHandler(group);
            }
        }
        h.generate((KekropPlainClass) models.get(socketQName));
        h.buildWriteAndVerifyGenerated();
        h.loadAll();
        Object dispatcher =
                h.invokeRegistrarAndSelect(socketQName + "$KekropSocketRegistrar", path);
        return new CompiledSocket(h, dispatcher, socketQName);
    }

    /** A {@code @CookieGroup} member with an EXPLICIT key that differs from its derived (unchanged
     * method-name) one — the oracle requirement: a fixture whose derived and explicit keys
     * happen to coincide would pass whether or not the explicit name is actually honoured, exactly how
     * the original defect went unnoticed for so long. */
    @NotNull
    private static KekropPlainMethod cookieMethodWithExplicitKey(
            @NotNull String name, @NotNull String explicitKey) {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(complexType(STRING_TYPE_QNAME))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.ABSTRACT)
                .withOwnClass(dummyOwner())
                .withAnnotation(
                        new KekropAnnotationBuilder(complexType("org.kekrop.web.Cookie"))
                                .withParameter("value", complexType(STRING_TYPE_QNAME), explicitKey)
                                .build())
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
    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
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

    // === real bytecode generate/write/verify/load/invoke harness
    // ==========================================

    private static final class Harness {

        @NotNull private final Path dir;
        @NotNull private final Map<String, KekropClass<?>> universe = new HashMap<>();

        @NotNull
        private final Map<String, KekropPlainClassBuilder> created =
                new java.util.LinkedHashMap<>();

        // qNames simulated as resolved from the compile CLASSPATH (a dependency-jar interface,
        // e.g. the real org.kekrop.web.PageQuery) rather than classesDir — see
        // FakeContext#editNeighbor.
        @NotNull private final java.util.Set<String> libraryQNames = new java.util.HashSet<>();
        private URLClassLoader loader;

        Harness(@NotNull Path dir) {
            this.dir = dir;
        }

        /** Marks {@code qName} as a library (read-only, classpath-resolved) neighbor — the fixture-side
         * counterpart of a real dependency-jar interface: no owning {@code Handler} ever dispatches on it,
         * so {@link #generateGroupImplViaHandler} must never be called for it. */
        void markAsLibrary(@NotNull String qName) {
            libraryQNames.add(qName);
        }

        /** {@link #addRealClassToUniverse}, plus the same real {@code .class} bytes copied into {@code
         * dir} — for a class the GENERATED code names and must classload or verify against (an enum). */
        void addRealClassToUniverseAndDisk(@NotNull Class<?> compiledClass) throws Exception {
            addRealClassToUniverse(compiledClass);
            String resource = compiledClass.getName().replace('.', '/') + ".class";
            try (java.io.InputStream in =
                    getClass().getClassLoader().getResourceAsStream(resource)) {
                assertThat(in).as("compiled .class for " + compiledClass.getName()).isNotNull();
                Path target = dir.resolve(resource);
                Files.createDirectories(target.getParent());
                Files.write(target, in.readAllBytes());
            }
        }

        void writeAndVerify(@NotNull KekropClass<?> model) throws Exception {
            universe.put(model.getQName(), model);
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
         * Reads {@code compiledClass}'s OWN already-compiled {@code .class} bytes into the fixture
         * universe {@link FakeContext#neighbor} resolves against (the identical
         * need {@code DispatcherGeneratorTest#addRealClassToUniverse} already documents, mirrored here
         * since the socket half's own {@code buildOnConnectMethod} resolves {@code @ErrorCode}/
         * {@code @StatusCode} through this SAME {@code universe}-backed resolver at generation time, never the
         * real classpath — a framework class like {@code KekropValueParseException} must be registered
         * explicitly or its own annotation is silently unreachable, falling back to the status-derived
         * code instead of the declared one).
         */
        void addRealClassToUniverse(@NotNull Class<?> compiledClass) throws Exception {
            String resource = compiledClass.getName().replace('.', '/') + ".class";
            byte[] bytes;
            try (java.io.InputStream in =
                    getClass().getClassLoader().getResourceAsStream(resource)) {
                assertThat(in).as("compiled .class for " + compiledClass.getName()).isNotNull();
                bytes = in.readAllBytes();
            }
            universe.put(compiledClass.getName(), new BytecodeMapper().read(bytes));
        }

        /**
         * Builds and writes the real {@code <Iface>KekropImpl} bytecode a live engine run would produce
         * for {@code iface} — via the actual, {@code @AutoService}-registered {@code Handler} that owns
         * {@code iface}'s own group-marker annotation, never by calling {@link
         * GroupImplementationGenerator#generate(KekropPlainClassBuilder, KekropInterface, Map)} directly.
         * A {@code @PathGroup}/etc. binding on a socket callback is produced through the identical
         * per-interface handler dispatch the HTTP half uses ({@code DispatcherGeneratorTest}'s own
         * {@code generateGroupImplViaHandler}) — nothing about group-implementation creation is
         * socket-specific.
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

        void generate(
                @NotNull KekropPlainClass socketClass, @NotNull KekropClass<?>... extraNeighbors) {
            for (KekropClass<?> extra : extraNeighbors) {
                universe.put(extra.getQName(), extra);
            }
            FakeContext ctx = new FakeContext(socketClass, universe, created, libraryQNames);
            SocketDispatcherGenerator.generate(ctx);
        }

        void buildWriteAndVerifyGenerated() throws Exception {
            URLClassLoader probeLoader = freshLoader();
            ClasspathExternalCallResolver resolver = new ClasspathExternalCallResolver(probeLoader);
            for (Map.Entry<String, KekropPlainClassBuilder> entry : created.entrySet()) {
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
                verifyAndSave(entry.getKey(), bytes);
            }
            probeLoader.close();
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
            Path target = dir.resolve(qName.replace('.', '/') + ".class");
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);

            try (URLClassLoader verifyLoader = freshLoader()) {
                BytecodeAssertions.assertValid(bytes, verifyLoader);
            }
        }

        @NotNull
        Object newConnection(
                @NotNull String address,
                @NotNull Consumer<Object> sender,
                @NotNull List<String> closes)
                throws Exception {
            Class<?> connectionClass =
                    Class.forName(
                            "org.kekrop.web.core.server.KekropSocketConnection", true, loader);
            Constructor<?> ctor =
                    connectionClass.getDeclaredConstructor(
                            String.class,
                            Consumer.class,
                            Runnable.class,
                            java.util.function.BiConsumer.class);
            ctor.setAccessible(true);
            Runnable closeStarted = () -> {};
            java.util.function.BiConsumer<Object, Object> closeFrame =
                    (code, reason) -> closes.add(code + " " + reason);
            return ctor.newInstance(address, sender, closeStarted, closeFrame);
        }

        @NotNull
        Map<?, ?> bindingsOf(@NotNull Object connection) throws Exception {
            Object key = connection.getClass().getField("FRAMEWORK_BINDINGS_KEY").get(null);
            return (Map<?, ?>)
                    connection
                            .getClass()
                            .getMethod("attachment", Object.class)
                            .invoke(connection, key);
        }

        @NotNull
        Object newConnection(@NotNull String address, @NotNull Consumer<Object> sender)
                throws Exception {
            Class<?> connectionClass =
                    Class.forName(
                            "org.kekrop.web.core.server.KekropSocketConnection", true, loader);
            Constructor<?> ctor =
                    connectionClass.getDeclaredConstructor(String.class, Consumer.class);
            ctor.setAccessible(true);
            return ctor.newInstance(address, sender);
        }

        /**
         * Builds a {@code KekropWebRequest} without naming its constructor's parameter list by
         * position —, the same discipline {@code DispatcherGeneratorTest#buildResponse}/{@code
         * #newRequest}
         * already apply for the identical reason: naming the parameters by position pins
         * this harness to the class's current arity, which is exactly what broke when gave the
         * constructor its ninth parameter, {@code KekropWebConfig config}. Resolves whichever single
         * constructor {@code KekropWebRequest} actually declares and matches each parameter by its own
         * type; {@code String} and {@code Map} are not unique (see the sibling harness's own javadoc for
         * why), so those are additionally split by generic shape and then consumed in this method's own
         * declared order.
         */
        @NotNull
        Object newRequest(@NotNull Map<String, String> pathVariables) throws Exception {
            return newRequest(pathVariables, Map.of(), Map.of(), Map.of());
        }

        /**
         * Same as the one-argument overload, with explicit query/header/cookie values — the
         * oracle needs a genuine, non-empty header/cookie map to prove a mismatched explicit key is
         * actually looked up under the SAME key the socket dispatcher wrote it under, which the
         * one-argument overload's own always-empty maps could never exercise.
         *
         * <p><b>{@code scheme} is a THIRD {@code String} parameter, handled by
         * POSITION relative to {@code config} — see the sibling copy in {@code DispatcherGeneratorTest}'s
         * own Javadoc for the full rationale; {@code null} is always correct here since the
         * generated-dispatcher scope never reads {@code KekropWebRequest#scheme()}.</b>
         */
        @NotNull
        Object newRequest(
                @NotNull Map<String, String> pathVariables,
                @NotNull Map<String, List<String>> queryParams,
                @NotNull Map<String, List<String>> headers,
                @NotNull Map<String, String> cookies)
                throws Exception {
            Class<?> verbClass = Class.forName("org.kekrop.web.core.route.HttpVerb", true, loader);
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object verb = Enum.valueOf((Class) verbClass, "GET");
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

            java.io.InputStream emptyBody = new java.io.ByteArrayInputStream(new byte[0]);
            Object config = defaultConfig(configClass);
            Iterator<String> strings = List.of("/game/7", "/game/7", "127.0.0.1").iterator();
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
                } else if (paramType == java.io.InputStream.class) {
                    args[i] = emptyBody;
                } else if (paramType == configClass) {
                    args[i] = config;
                } else if (paramType == String.class) {
                    // A String parameter AFTER config is a later trailing addition (e.g. scheme),
                    // never one of the original path/remoteAddress values.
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
         * Builds a default {@code KekropWebConfig} without naming its own canonical constructor's
         * parameter list either — see the sibling copy in {@code DispatcherGeneratorTest} for
         * the full rationale; not shared between the two files since each Harness is a private, unrelated
         * nested class.
         */
        @NotNull
        private Object defaultConfig(@NotNull Class<?> configClass) throws Exception {
            java.lang.reflect.RecordComponent[] components = configClass.getRecordComponents();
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
                String constantName = "DEFAULT_" + toUpperSnakeCase(components[i].getName());
                args[i] = configClass.getField(constantName).get(null);
            }
            return ctor.newInstance(args);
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

        /** Registers {@code registrarQName}'s own dispatcher into a real {@code SocketAddressTable} and
         * returns the ONE dispatcher instance matched for {@code path} — the same discovery path {@code
         * KekropWeb#prepare} runs, minus the {@code ServiceLoader} scan itself (the job). */
        @NotNull
        Object invokeRegistrarAndSelect(@NotNull String registrarQName, @NotNull String path)
                throws Exception {
            Class<?> tableClass =
                    Class.forName("org.kekrop.web.core.route.SocketAddressTable", true, loader);
            Class<?> builderClass =
                    Class.forName(
                            "org.kekrop.web.core.route.SocketAddressTable$Builder", true, loader);
            Class<?> matchedClass =
                    Class.forName("org.kekrop.web.core.route.SocketMatch$Matched", true, loader);

            Object builder = tableClass.getMethod("builder").invoke(null);
            Class<?> registrarClass = Class.forName(registrarQName, true, loader);
            Object registrar = registrarClass.getDeclaredConstructor().newInstance();
            registrarClass.getMethod("register", builderClass).invoke(registrar, builder);
            Object table = builderClass.getMethod("build").invoke(builder);

            Object match = table.getClass().getMethod("match", String.class).invoke(table, path);
            assertThat(matchedClass.isInstance(match)).as("socket address must match").isTrue();
            return matchedClass.getMethod("handler").invoke(match);
        }

        void callOnOpen(
                @NotNull Object dispatcher, @NotNull Object connection, @NotNull Object request)
                throws Exception {
            Class<?> connectionClass =
                    Class.forName(
                            "org.kekrop.web.core.server.KekropSocketConnection", true, loader);
            Class<?> requestClass =
                    Class.forName("org.kekrop.web.core.server.KekropWebRequest", true, loader);
            Class<?> handlerIface =
                    Class.forName("org.kekrop.web.core.server.KekropSocketHandler", true, loader);
            handlerIface
                    .getMethod("onOpen", connectionClass, requestClass)
                    .invoke(dispatcher, connection, request);
        }

        void callOnMessage(
                @NotNull Object dispatcher, @NotNull Object connection, @NotNull String message)
                throws Exception {
            Class<?> connectionClass =
                    Class.forName(
                            "org.kekrop.web.core.server.KekropSocketConnection", true, loader);
            Class<?> handlerIface =
                    Class.forName("org.kekrop.web.core.server.KekropSocketHandler", true, loader);
            handlerIface
                    .getMethod("onMessage", connectionClass, String.class)
                    .invoke(dispatcher, connection, message);
        }

        void callOnClose(@NotNull Object dispatcher, @NotNull Object connection) throws Exception {
            Class<?> connectionClass =
                    Class.forName(
                            "org.kekrop.web.core.server.KekropSocketConnection", true, loader);
            Class<?> handlerIface =
                    Class.forName("org.kekrop.web.core.server.KekropSocketHandler", true, loader);
            handlerIface.getMethod("onClose", connectionClass).invoke(dispatcher, connection);
        }

        /** invokes the generated {@code onConnect} directly (never through Jetty, which this
         * module's own suites never spin up) and returns the {@code SocketConnectOutcome} it produced. */
        @NotNull
        Object callOnConnect(@NotNull Object dispatcher, @NotNull Object request) throws Exception {
            Class<?> requestClass =
                    Class.forName("org.kekrop.web.core.server.KekropWebRequest", true, loader);
            Class<?> handlerIface =
                    Class.forName("org.kekrop.web.core.server.KekropSocketHandler", true, loader);
            return handlerIface.getMethod("onConnect", requestClass).invoke(dispatcher, request);
        }

        /** True iff {@code outcome} (as returned by {@link #callOnConnect}) is a {@code
         * SocketConnectOutcome.Accepted}, never a {@code Refused}. */
        boolean isAccepted(@NotNull Object outcome) throws Exception {
            Class<?> acceptedClass =
                    Class.forName(
                            "org.kekrop.web.core.server.SocketConnectOutcome$Accepted",
                            true,
                            loader);
            return acceptedClass.isInstance(outcome);
        }

        /** The {@code interceptorValues()} map an {@code Accepted} outcome carries. */
        @NotNull
        @SuppressWarnings("unchecked")
        Map<Object, Object> acceptedInterceptorValues(@NotNull Object outcome) throws Exception {
            return (Map<Object, Object>)
                    outcome.getClass().getMethod("interceptorValues").invoke(outcome);
        }

        /** The {@code ProblemDetails} a {@code Refused} outcome carries — {@code status()}/{@code
         * title()}/{@code detail()} readable straight off the returned record instance via reflection. */
        @NotNull
        Object refusedProblem(@NotNull Object outcome) throws Exception {
            return outcome.getClass().getMethod("problem").invoke(outcome);
        }

        int problemStatus(@NotNull Object problem) throws Exception {
            return (int) problem.getClass().getMethod("status").invoke(problem);
        }

        /** the {@code ProblemDetails#errors()} entries of {@code problem}, each flattened to
         * a map of its non-null {@code code}/{@code field}/{@code in}/{@code allowed} components — {@code in}
         * as its wire name — or an empty list when the problem carries none. */
        @NotNull
        List<Map<String, Object>> problemErrors(@NotNull Object problem) throws Exception {
            Object errors = problem.getClass().getMethod("errors").invoke(problem);
            List<Map<String, Object>> result = new ArrayList<>();
            if (errors == null) {
                return result;
            }
            for (Object violation : (List<?>) errors) {
                Map<String, Object> flat = new java.util.LinkedHashMap<>();
                for (String component : List.of("code", "field", "in", "allowed")) {
                    Object value = violation.getClass().getMethod(component).invoke(violation);
                    if (value != null) {
                        flat.put(
                                component,
                                "in".equals(component)
                                        ? value.toString().toLowerCase(java.util.Locale.ROOT)
                                        : value);
                    }
                }
                result.add(flat);
            }
            return result;
        }

        /** the {@code ProblemDetails} record's own {@code code()} component. */
        @NotNull
        String problemCode(@NotNull Object problem) throws Exception {
            return (String) problem.getClass().getMethod("code").invoke(problem);
        }

        /** Attaches {@code values} (an {@code Accepted} outcome's own produced map) onto {@code
         * connection} under {@code KekropSocketConnection.FRAMEWORK_INTERCEPTOR_KEY} — exactly what
         * {@code SocketDispatchHandler} itself does, BEFORE {@code onOpen} ever runs;
         * this harness never spins up Jetty, so it performs that one wiring step by hand. */
        void attachInterceptorValues(
                @NotNull Object connection, @NotNull Map<Object, Object> values) throws Exception {
            Class<?> connectionClass =
                    Class.forName(
                            "org.kekrop.web.core.server.KekropSocketConnection", true, loader);
            Object key = connectionClass.getField("FRAMEWORK_INTERCEPTOR_KEY").get(null);
            connectionClass
                    .getMethod("attach", Object.class, Object.class)
                    .invoke(connection, key, values);
        }

        /** Reads a {@code public static int} field's own CURRENT value off an already-loaded class — the
         * "at most once per connection" oracle (mirroring DispatcherGeneratorTest's identical
         * "at most once per request" one): a real invocation COUNT, not merely a bound value,
         * is what actually distinguishes one call from two. */
        int readStaticIntField(@NotNull String qName, @NotNull String fieldName) throws Exception {
            Class<?> clazz = Class.forName(qName, true, loader);
            return clazz.getField(fieldName).getInt(null);
        }

        @NotNull
        Object fieldValue(@NotNull Object sentDto, @NotNull String fieldName) throws Exception {
            if (sentDto instanceof Map<?, ?> map) {
                return map.get(fieldName);
            }
            java.lang.reflect.Field field = sentDto.getClass().getField(fieldName);
            return field.get(sentDto);
        }
    }

    /**
     * A {@link Context} test double whose {@link #createClass} ACTUALLY creates and tracks a real
     * {@link KekropPlainClassBuilder} — {@link SocketDispatcherGenerator} calls it to create both the
     * registrar and the dispatcher class, and one of the four thin group-implementation
     * handlers calls it to create a bound group's own implementation class. {@code current} is a plain
     * {@link KekropClass}, not narrowed to {@link KekropPlainClass}, precisely so the SAME double can
     * stand in for a group INTERFACE being handled, not only the socket class.
     */
    private static final class FakeContext implements Context {

        @NotNull private final KekropClass<?> current;
        @NotNull private final Map<String, KekropClass<?>> universe;
        @NotNull private final Map<String, KekropPlainClassBuilder> created;
        // qNames this fixture simulates as resolved from the run's compile CLASSPATH (a
        // dependency-jar interface) — editNeighbor fails fast for these, mirroring the real
        // ClassWorld's own
        // read-only distinction, the ONLY signal GroupImplementationGenerator#isLibraryInterface
        // needs.
        @NotNull private final java.util.Set<String> libraryQNames;
        // the ordered record of what the generators did through this Context - "class:<qName>"
        // per createClass, "resource:<path>" per registerResource, "edit:<qName>" per
        // editClass/editNeighbor.
        @NotNull final List<String> events = new ArrayList<>();

        FakeContext(@NotNull KekropClass<?> current, @NotNull KekropClass<?>... neighbors) {
            this(current, universeOf(current, neighbors), new HashMap<>());
        }

        FakeContext(
                @NotNull KekropClass<?> current,
                @NotNull Map<String, KekropClass<?>> universe,
                @NotNull Map<String, KekropPlainClassBuilder> created) {
            this(current, universe, created, java.util.Set.of());
        }

        FakeContext(
                @NotNull KekropClass<?> current,
                @NotNull Map<String, KekropClass<?>> universe,
                @NotNull Map<String, KekropPlainClassBuilder> created,
                @NotNull java.util.Set<String> libraryQNames) {
            this.current = current;
            this.universe = universe;
            this.universe.put(current.getQName(), current);
            this.created = created;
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
            throw new UnsupportedOperationException("not needed by SocketDispatcherGenerator");
        }

        @NotNull
        @Override
        public KekropClass<?> neighbor(@NotNull String qName) {
            KekropClass<?> found = universe.get(qName);
            if (found != null) {
                return found;
            }
            // A class Context#createClass registered earlier this run is found by a later
            // neighbor(...)
            // call for the identical qName (the real ClassWorld backs both with one map) — the "one
            // per
            // package, shared" property resolveDirectUseImplementationQName depends on.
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
            // GroupImplementationGenerator#isLibraryInterface probes exactly this call;
            // never mutates anything — the builder, when one is returned, is a fresh fabrication.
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
            // Mirrors the real Context#createClass contract's own duplicate-registration refusal.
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
            throw new UnsupportedOperationException("not needed by SocketDispatcherGenerator");
        }
    }
}
