package org.kekrop.logger.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.logger.KekropLogger;
import org.kekrop.logger.LogLevel;
import org.kekrop.logger.Loggable;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.annotation.enumconstant.KekropEnumConstantRefBuilder;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.enum_.KekropEnumBuilder;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.class_.record.KekropRecordBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpression;
import org.kekrop.model.ast.expression.cast.CastExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpression;
import org.kekrop.model.ast.expression.literal.char_.CharLiteralExpression;
import org.kekrop.model.ast.expression.literal.class_.ClassLiteralExpression;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpression;
import org.kekrop.model.ast.expression.literal.enum_.EnumLiteralExpression;
import org.kekrop.model.ast.expression.literal.float_.FloatLiteralExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpression;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpression;
import org.kekrop.model.ast.expression.literal.null_.NullExpression;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpression;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpression;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpression;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpression;
import org.kekrop.model.ast.expression.newarr.NewArrayExpression;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReference;
import org.kekrop.model.ast.expression.this_.ThisExpression;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.list.ReadOnlyKekropFieldList;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializerBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.block.BlockStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatement;
import org.kekrop.model.ast.statement.throw_.ThrowStatement;
import org.kekrop.model.ast.statement.try_.CatchClause;
import org.kekrop.model.ast.statement.try_.TryStatement;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatement;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatement;
import org.kekrop.model.ast.throwable.KekropThrowableBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/**
 * Behavioral contract oracle for {@link LoggableHandler}.
 * <p>
 * <b>Field injection.</b> The handler injects exactly one {@code private static final} field named
 * {@code logger} of type {@link KekropLogger} — but <b>only into a plain class</b>: an interface, enum or
 * record target is left untouched (no field, no wrap).
 * <p>
 * <b>Wrapper generation.</b> The body-wrap-by-delegation wrapper declares its synthetic locals under
 * a reserved {@code $kekrop$} prefix so they can never collide with a user parameter of the wrapped method —
 * kekrop-bytecode keys a method's parameters and its body-declared locals in a single name&rarr;slot map, so a
 * synthetic local sharing a parameter's name would silently overwrite that parameter's slot and forward the
 * wrong value. This is locked here as a Bucket-A invariant (a synthetic local must never share a name with a
 * wrapper parameter). The same test also pins that the generated wrapper does not carry the processed
 * {@code @Loggable} annotation (it belongs to the relocated body), while keeping the method's other
 * annotations and its original access level.
 * <p>
 * The handler is driven through a hand-written {@link Context} backed by <b>real</b> model instances
 * (no mocking of AST / builders, per the project testing contract). The fixtures cache the builder so
 * the edits the handler makes via {@link Context#editClass()} are observable when the test builds it.
 */
class LoggableHandlerTest {

    private static final String LOGGER_TYPE_NAME = KekropLogger.class.getName();

    /**
     * A minimal {@link Context} over a single class, written purely against the public SPI and backed
     * by a real model. {@link #editClass()} hands back the <b>same</b> builder on every call — mirroring
     * the engine's one-builder-per-class contract — so the handler's edits are visible to the assertions.
     */
    private static final class SingleClassContext implements Context {
        @NotNull private final KekropClass<?> currentClass;
        private KekropClassBuilder<?, ?, ?> builder;

        private SingleClassContext(@NotNull KekropClass<?> currentClass) {
            this.currentClass = currentClass;
        }

        @NotNull
        @Override
        public KekropClass<?> currentClass() {
            return currentClass;
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editClass() {
            if (builder == null) {
                builder = currentClass.createBuilder();
            }
            return builder;
        }

        @NotNull
        @Override
        public KekropClass<?> neighbor(@NotNull String qName) {
            throw new UnsupportedOperationException("SingleClassContext resolves no neighbors");
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editNeighbor(@NotNull String qName) {
            throw new UnsupportedOperationException("SingleClassContext resolves no neighbors");
        }

        @NotNull
        @Override
        public KekropPlainClassBuilder createClass(@NotNull String qName) {
            throw new UnsupportedOperationException("SingleClassContext creates no classes");
        }

        @NotNull
        @Override
        public List<MethodTrigger> triggeringMethods() {
            return List.of();
        }

        @Override
        public void relocateBodyToHelper(
                @NotNull KekropPlainMethod method, @NotNull String helperName) {
            throw new UnsupportedOperationException("SingleClassContext relocates no bodies");
        }
    }

    /** Pins LOGGER-HANDLER-FIELD-1. */
    @Test
    @DisplayName("handle() injects a field named 'logger' of type KekropLogger into a plain class")
    void injectsLoggerFieldNamedLoggerOfKekropLoggerTypeIntoPlainClass()
            throws KekropStructureException {
        // Given
        KekropPlainClass target =
                new KekropPlainClassBuilder().withQName("com.example.Service").build();
        SingleClassContext ctx = new SingleClassContext(target);

        // When
        new LoggableHandler().handle(ctx);

        // Then
        KekropField field = injectedLoggerField(ctx);
        assertThat(field).as("injected 'logger' field").isNotNull();
        assertThat(field.getName()).isEqualTo("logger");
        assertThat(field.getType().getName()).isEqualTo(LOGGER_TYPE_NAME);
    }

    /** Pins LOGGER-HANDLER-FIELD-1. */
    @Test
    @DisplayName("handle() marks the injected logger field static and final")
    void injectedLoggerFieldIsStaticAndFinal() throws KekropStructureException {
        // Given
        KekropPlainClass target =
                new KekropPlainClassBuilder().withQName("com.example.Service").build();
        SingleClassContext ctx = new SingleClassContext(target);

        // When
        new LoggableHandler().handle(ctx);

        // Then
        KekropField field = injectedLoggerField(ctx);
        assertThat(field.getModifierList()).contains(KekropModifier.STATIC, KekropModifier.FINAL);
    }

    /** Pins LOGGER-HANDLER-FIELD-2. */
    @Test
    @DisplayName(
            "handle() leaves the injected logger field a BLANK final — no inert field initializer")
    void injectedLoggerFieldIsABlankFinal() throws KekropStructureException {
        // Given
        KekropPlainClass target =
                new KekropPlainClassBuilder().withQName("com.example.Service").build();
        SingleClassContext ctx = new SingleClassContext(target);

        // When
        new LoggableHandler().handle(ctx);

        // Then: the field must NOT carry a field-level initializer. kekrop-bytecode's write side
        // ignores a field's
        // initial value entirely, so one set here would be inert AND would contradict the <clinit>
        // assignment that
        // does the real work (a `static final` with both is a class javac rejects). The builder's
        // default for an
        // unset initial value is the null literal, i.e. the blank-final declaration
        // `private static final KekropLogger logger;`. This is the guard that keeps the two from
        // drifting back
        // into two competing sources of truth.
        KekropField field = injectedLoggerField(ctx);
        assertThat(field).isInstanceOf(KekropClassField.class);
        assertThat(((KekropClassField) field).getInitialValue())
                .as("logger field must be a blank final — the <clinit> is its only initializer")
                .isInstanceOf(NullExpression.class);
    }

    /** Pins LOGGER-HANDLER-FIELD-2. */
    @Test
    @DisplayName("handle() initializes the logger field from a generated PUBLIC+STATIC <clinit>")
    void generatedStaticInitializerAssignsLoggerField() throws KekropStructureException {
        // Given
        String targetQName = "com.example.Service";
        KekropPlainClass target = new KekropPlainClassBuilder().withQName(targetQName).build();
        SingleClassContext ctx = new SingleClassContext(target);

        // When
        new LoggableHandler().handle(ctx);

        // Then: exactly one generated static initializer carries the real initialization. It must
        // satisfy the
        // model's <clinit> contract — PUBLIC access level plus the STATIC modifier
        // (KekropStaticInitializerBuilder
        // rejects anything else) — and its body must assign Owner.logger =
        // KekropLogger.getLogger(Owner.class).
        KekropPlainClass built = (KekropPlainClass) ctx.editClass().build();
        assertThat(built.getStaticInitializerList()).as("generated <clinit>").hasSize(1);
        KekropStaticInitializer clinit = built.getStaticInitializerList().getFirst();
        assertThat(clinit.getModifierList().getAccessLevel())
                .as("<clinit> must be PUBLIC per the model contract")
                .isEqualTo(AccessLevel.PUBLIC);
        assertThat(clinit.getModifierList())
                .as("<clinit> must be STATIC")
                .contains(KekropModifier.STATIC);

        assertThat(clinit.getStatementList()).hasSize(1);
        assertThat(clinit.getStatementList().getFirst())
                .isInstanceOf(VariableAssignmentStatement.class);
        VariableAssignmentStatement assignment =
                (VariableAssignmentStatement) clinit.getStatementList().getFirst();

        // Target: the static field access Owner.logger (a static field access must be qualified by
        // a class
        // reference — an unqualified one is rejected by the write side).
        assertThat(assignment.getTarget()).isInstanceOf(FieldAccessorExpression.class);
        FieldAccessorExpression targetAccess = (FieldAccessorExpression) assignment.getTarget();
        assertThat(targetAccess.getField().getName()).isEqualTo("logger");
        assertThat(targetAccess.getTarget()).isInstanceOf(StaticClassReference.class);
        StaticClassReference staticRef = (StaticClassReference) targetAccess.getTarget();
        assertThat(staticRef).isNotNull();
        assertThat(staticRef.getType().getName()).isEqualTo(targetQName);

        // Value: the external call KekropLogger.getLogger(com.example.Service.class). Asserted by
        // shape (owner,
        // method name, class-literal argument), so the test owns the "logger is really initialized"
        // contract.
        assertThat(assignment.getValue()).isInstanceOf(ExternalMethodInvocationExpression.class);
        ExternalMethodInvocationExpression call =
                (ExternalMethodInvocationExpression) assignment.getValue();
        assertThat(call.getOwnerType().getName()).isEqualTo(LOGGER_TYPE_NAME);
        assertThat(call.getMethodName()).isEqualTo("getLogger");
        assertThat(call.getArguments()).hasSize(1);
        assertThat(call.getArguments().getFirst()).isInstanceOf(ClassLiteralExpression.class);
        ClassLiteralExpression classLiteral =
                (ClassLiteralExpression) call.getArguments().getFirst();
        assertThat(classLiteral.getType().getName()).isEqualTo(targetQName);
    }

    /** Pins LOGGER-HANDLER-FIELD-9. */
    @Test
    @DisplayName("handle() fails fast on a class that already declares a static initializer")
    void rejectsClassThatAlreadyDeclaresAStaticInitializer() throws KekropStructureException {
        // Given: a plain class already carrying a <clinit> (as a class read from bytecode with user
        // static-field inits
        // would). A class may declare only ONE static initializer, and the injected logger field
        // must be assigned
        // from it, so the handler refuses rather than emitting a class with two
        // (LOGGER-HANDLER-FIELD-9).
        KekropPlainClassBuilder targetBuilder =
                new KekropPlainClassBuilder().withQName("com.example.Service");
        KekropPlainClass owner = targetBuilder.build();
        KekropPlainClass target =
                targetBuilder
                        .withStaticInitializer(
                                new KekropStaticInitializerBuilder()
                                        .withOwnClass(owner)
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .build())
                        .build();
        SingleClassContext ctx = new SingleClassContext(target);

        // When / Then: a clear, actionable diagnostic naming the class and the reason.
        assertThatThrownBy(() -> new LoggableHandler().handle(ctx))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("com.example.Service")
                .hasMessageContaining("already declares a static initializer");
    }

    /** Pins LOGGER-HANDLER-FIELD-8. */
    @Test
    @DisplayName("handle() fails fast on a class that already declares a field named 'logger'")
    void rejectsClassThatAlreadyDeclaresALoggerField() throws KekropStructureException {
        // Given: a plain class already owning a field called 'logger' — by far the most likely
        // collision, since
        // `private static final Logger logger` is one of the commonest fields in Java. Left to
        // withField, this
        // surfaces as a bare KekropDuplicateException from inside the model naming neither
        // @Loggable nor the
        // class; the handler must instead fail fast with a diagnostic that names the cause,
        // symmetric with the
        // <clinit> guard.
        KekropType stringType =
                new KekropComplexTypeBuilder().withQName("java.lang.String").build();
        KekropPlainClass target =
                new KekropPlainClassBuilder()
                        .withQName("com.example.Service")
                        .withField(
                                new KekropClassFieldBuilder()
                                        .withName("logger")
                                        .withAccessLevel(AccessLevel.PRIVATE)
                                        .withType(stringType)
                                        .build())
                        .build();
        SingleClassContext ctx = new SingleClassContext(target);

        // When / Then
        assertThatThrownBy(() -> new LoggableHandler().handle(ctx))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("com.example.Service")
                .hasMessageContaining("already declares a field named 'logger'");
    }

    /** Pins LOGGER-HANDLER-FIELD-1. */
    @Test
    @DisplayName("handle() gives the logger field PRIVATE access on a plain class")
    void injectsPrivateLoggerFieldIntoPlainClass() throws KekropStructureException {
        // Given
        KekropPlainClass target =
                new KekropPlainClassBuilder().withQName("com.example.Service").build();
        SingleClassContext ctx = new SingleClassContext(target);

        // When
        new LoggableHandler().handle(ctx);

        // Then
        KekropField field = injectedLoggerField(ctx);
        assertThat(field.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PRIVATE);
    }

    /** Pins LOGGER-HANDLER-FIELD-5. */
    @Test
    @DisplayName("handle() injects NO field into an interface (plain-only contract)")
    void injectsNoFieldIntoInterface() throws KekropStructureException {
        // Given: body-wrap by delegation is plain-class-only, so the handler edits only a
        // plain-class
        // builder; an interface target is left untouched (no logger field).
        KekropClass<?> target =
                new KekropInterfaceBuilder()
                        .withQName("com.example.Service")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();
        SingleClassContext ctx = new SingleClassContext(target);

        // When
        new LoggableHandler().handle(ctx);

        // Then
        KekropField field = injectedLoggerField(ctx);
        assertThat(field)
                .as("no 'logger' field injected into an interface (plain-only contract)")
                .isNull();
    }

    /** Pins LOGGER-HANDLER-FIELD-5. */
    @Test
    @DisplayName("handle() injects NO field into an enum (plain-only contract)")
    void injectsNoFieldIntoEnum() throws KekropStructureException {
        // Given: an enum target is outside the plain-only contract, so no field and no wrap are
        // produced.
        KekropEnum target = new KekropEnumBuilder().withQName("com.example.Color").build();
        SingleClassContext ctx = new SingleClassContext(target);

        // When
        new LoggableHandler().handle(ctx);

        // Then
        KekropField field = injectedLoggerField(ctx);
        assertThat(field)
                .as("no 'logger' field injected into an enum (plain-only contract)")
                .isNull();
    }

    /** Pins LOGGER-HANDLER-WRAPPER-10. */
    @Test
    @DisplayName("wrapper's synthetic locals never collide with a user parameter of the same name")
    void wrapperSyntheticLocalsDoNotCollideWithUserParameters() throws KekropStructureException {
        // Given: a triggering method foo(long startTime, int ret, int t) whose PARAMETER names are
        // exactly
        // the wrapper's would-be synthetic-local names. @Loggable(result=true) plus the default
        // duration=true
        // forces all three synthetic locals to be generated: the duration timer, and the
        // result/caught pair on
        // the try/catch-rethrow path. Before the reserved-prefix fix these were named
        // "startTime"/"ret"/"t",
        // which in kekrop-bytecode's single name->slot map would overwrite the identically named
        // parameter slots.
        KekropType longType =
                new KekropSimpleTypeBuilder()
                        .withType(KekropSimpleType.SimpleTypeEnum.LONG)
                        .build();
        KekropType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        KekropType booleanType =
                new KekropSimpleTypeBuilder()
                        .withType(KekropSimpleType.SimpleTypeEnum.BOOLEAN)
                        .build();

        String qName = "com.example.Service";
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(qName).build();

        KekropComplexType loggableType =
                new KekropComplexTypeBuilder().withQName(Loggable.class.getName()).build();
        KekropComplexType deprecatedType =
                new KekropComplexTypeBuilder().withQName("java.lang.Deprecated").build();
        KekropAnnotation loggable =
                new KekropAnnotationBuilder(loggableType)
                        .withParameter("result", booleanType, Boolean.TRUE)
                        .build();
        KekropAnnotation deprecated = new KekropAnnotationBuilder(deprecatedType).build();

        KekropPlainMethod foo =
                new KekropPlainMethodBuilder("foo", new KekropReturnTypeBuilder(intType).build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(owner)
                        .withParameter(
                                new KekropMethodParameterBuilder("startTime", longType).build())
                        .withParameter(new KekropMethodParameterBuilder("ret", intType).build())
                        .withParameter(new KekropMethodParameterBuilder("t", intType).build())
                        .withAnnotation(loggable)
                        .withAnnotation(deprecated)
                        .build();

        KekropPlainClass target =
                new KekropPlainClassBuilder().withQName(qName).withMethod(foo).build();
        WrappingContext ctx =
                new WrappingContext(target, List.of(new MethodTrigger(foo, loggable)));

        // When
        new LoggableHandler().handle(ctx);

        // Then: the generated wrapper 'foo' must exist alongside the relocated 'foo$original'
        // helper.
        KekropPlainClass built = (KekropPlainClass) ctx.editClass().build();
        KekropPlainMethod wrapper = built.getMethod("foo", foo.getParameterList());
        assertThat(wrapper).as("generated wrapper 'foo'").isNotNull();

        Set<String> declaredLocalNames = new HashSet<>();
        for (KekropStatement statement : wrapper.getStatementList()) {
            collectDeclaredLocalNames(statement, declaredLocalNames);
        }

        // Bucket-A invariant: no synthetic local (nor the catch-clause parameter) shares a name
        // with any
        // wrapper parameter, so kekrop-bytecode's single name->slot map can never overwrite a
        // parameter slot with
        // a synthetic local's slot. This is what guarantees each MethodParameterReferenceExpression
        // the wrapper
        // forwards to foo$original resolves to the real argument, not to a synthetic local.
        assertThat(declaredLocalNames)
                .as(
                        "synthetic-local names must not collide with any user parameter (startTime/ret/t)")
                .doesNotContain("startTime", "ret", "t");
        // ...and they use the reserved, deterministic prefix.
        assertThat(declaredLocalNames)
                .as("synthetic locals use the reserved $kekrop$ prefix")
                .contains("$kekrop$startTime", "$kekrop$ret", "$kekrop$t");

        // Finding 2: the wrapper does not carry the processed @Loggable (it lives on the relocated
        // helper), but
        // keeps the method's other annotations and preserves the original PUBLIC access level.
        assertThat(wrapper.getAnnotationMap().containsKey(loggableType))
                .as("wrapper must not carry the processed @Loggable annotation")
                .isFalse();
        assertThat(wrapper.getAnnotationMap().containsKey(deprecatedType))
                .as("wrapper keeps the method's other annotations")
                .isTrue();
        assertThat(wrapper.getModifierList().getAccessLevel())
                .as("wrapper preserves the original access level")
                .isEqualTo(AccessLevel.PUBLIC);
    }

    /** Pins LOGGER-HANDLER-HELPER-1. */
    @Test
    @DisplayName(
            "the relocated <name>$original helper is narrowed to PRIVATE, keeping the original's static-ness")
    void relocatedHelperIsNarrowedToPrivate() throws KekropStructureException {
        // Given: two triggering methods covering both receiver shapes — a PUBLIC instance
        // greet(String) and a
        // PUBLIC STATIC addStatic(int, int). The engine's relocation carries the original's access
        // level over
        // verbatim (its move must be behavior-preserving), so without the handler's narrowing each
        // annotated
        // method would leave a second PUBLIC, externally callable, reflection-visible method behind
        // — @Loggable
        // silently WIDENING the woven class's published API.
        KekropType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        KekropComplexType stringType =
                new KekropComplexTypeBuilder().withQName("java.lang.String").build();

        String qName = "com.example.Service";
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(qName).build();
        KekropComplexType loggableType =
                new KekropComplexTypeBuilder().withQName(Loggable.class.getName()).build();
        KekropAnnotation loggable = new KekropAnnotationBuilder(loggableType).build();

        KekropPlainMethod greet =
                new KekropPlainMethodBuilder(
                                "greet", new KekropReturnTypeBuilder(stringType).build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(owner)
                        .withParameter(new KekropMethodParameterBuilder("name", stringType).build())
                        .withAnnotation(loggable)
                        .build();
        KekropPlainMethod addStatic =
                new KekropPlainMethodBuilder(
                                "addStatic", new KekropReturnTypeBuilder(intType).build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(owner)
                        .withParameter(new KekropMethodParameterBuilder("a", intType).build())
                        .withParameter(new KekropMethodParameterBuilder("b", intType).build())
                        .withAnnotation(loggable)
                        .build();

        KekropPlainClass target =
                new KekropPlainClassBuilder()
                        .withQName(qName)
                        .withMethod(greet)
                        .withMethod(addStatic)
                        .build();
        WrappingContext ctx =
                new WrappingContext(
                        target,
                        List.of(
                                new MethodTrigger(greet, loggable),
                                new MethodTrigger(addStatic, loggable)));

        // When
        new LoggableHandler().handle(ctx);

        // Then
        KekropPlainClass built = (KekropPlainClass) ctx.editClass().build();

        // Bucket-A invariant: every relocated helper is PRIVATE. This is the model half of
        // the contract; the src/it/logger-body-wrap oracle pins the emitted ACC_PRIVATE on a really
        // woven class.
        KekropPlainMethod greetHelper = built.getMethod("greet$original", greet.getParameterList());
        assertThat(greetHelper).as("relocated helper 'greet$original'").isNotNull();
        assertThat(greetHelper.getModifierList().getAccessLevel())
                .as(
                        "the relocated helper must be PRIVATE — @Loggable may not widen the class's published API")
                .isEqualTo(AccessLevel.PRIVATE);
        assertThat(greetHelper.isStatic())
                .as("an instance original stays an instance helper")
                .isFalse();

        KekropPlainMethod addStaticHelper =
                built.getMethod("addStatic$original", addStatic.getParameterList());
        assertThat(addStaticHelper).as("relocated helper 'addStatic$original'").isNotNull();
        assertThat(addStaticHelper.getModifierList().getAccessLevel())
                .as("the relocated static helper must be PRIVATE too")
                .isEqualTo(AccessLevel.PRIVATE);
        // Load-bearing: narrowing must not disturb the BODY-COUPLED flags (BYTECODE-RELOCATION-5).
        // The write side
        // rejects a model header that disagrees with the passed-through body on
        // ACC_STATIC/ACC_ABSTRACT/ACC_NATIVE,
        // so the helper must keep the original's static-ness across the rebuild.
        assertThat(addStaticHelper.isStatic())
                .as("a static original stays a static helper")
                .isTrue();

        // The narrowing applies to the helper ONLY: each wrapper keeps the original's published
        // access level, so
        // the class's API surface is exactly what it was before weaving.
        KekropPlainMethod greetWrapper = built.getMethod("greet", greet.getParameterList());
        assertThat(greetWrapper).as("the woven 'greet' wrapper").isNotNull();
        assertThat(greetWrapper.getModifierList().getAccessLevel())
                .as("the wrapper keeps the original's PUBLIC access level")
                .isEqualTo(AccessLevel.PUBLIC);
        KekropPlainMethod addStaticWrapper =
                built.getMethod("addStatic", addStatic.getParameterList());
        assertThat(addStaticWrapper).as("the woven 'addStatic' wrapper").isNotNull();
        assertThat(addStaticWrapper.getModifierList().getAccessLevel())
                .as("the static wrapper keeps the original's PUBLIC access level")
                .isEqualTo(AccessLevel.PUBLIC);

        // ...and the wrapper calls the NARROWED helper instance, not the pre-narrow one.
        // kekrop-bytecode derives the
        // invoke opcode from the MODELLED callee (ExpressionEmitter.emitInstanceInvoke →
        // INVOKESPECIAL for a
        // private instance callee), so the callee the wrapper carries must be the private one for
        // the emitted
        // opcode and the emitted header to agree.
        assertThat(
                        helperCall(built.getMethod("greet", greet.getParameterList()))
                                .getModifierList()
                                .getAccessLevel())
                .as("the wrapper's callee is the narrowed, PRIVATE helper (drives INVOKESPECIAL)")
                .isEqualTo(AccessLevel.PRIVATE);
        assertThat(
                        helperCall(built.getMethod("addStatic", addStatic.getParameterList()))
                                .getModifierList()
                                .getAccessLevel())
                .as("the static wrapper's callee is the narrowed, PRIVATE helper")
                .isEqualTo(AccessLevel.PRIVATE);
    }

    /** Pins LOGGER-HANDLER-REJECTION-1. */
    @Test
    @DisplayName("handle() fails fast on an ABSTRACT @Loggable method, BEFORE relocating anything")
    void rejectsAbstractTriggeringMethod() throws KekropStructureException {
        // Given: an abstract @Loggable method. Body-wrap by delegation has no body to relocate.
        // Unguarded, the
        // wrapper would inherit ABSTRACT and then get a body, and the model would reject it with an
        // opaque
        // "Abstract method foo cannot have a body" — AFTER relocateBodyToHelper had already mutated
        // the class.
        KekropType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        String qName = "com.example.Service";
        KekropPlainClass owner =
                new KekropPlainClassBuilder()
                        .withQName(qName)
                        .withModifier(KekropModifier.ABSTRACT)
                        .build();
        KekropComplexType loggableType =
                new KekropComplexTypeBuilder().withQName(Loggable.class.getName()).build();
        KekropAnnotation loggable = new KekropAnnotationBuilder(loggableType).build();

        KekropPlainMethod abstractMethod =
                new KekropPlainMethodBuilder(
                                "compute", new KekropReturnTypeBuilder(intType).build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.ABSTRACT)
                        .withOwnClass(owner)
                        .build();

        KekropPlainClass target =
                new KekropPlainClassBuilder()
                        .withQName(qName)
                        .withModifier(KekropModifier.ABSTRACT)
                        .withMethod(abstractMethod)
                        .build();
        WrappingContext ctx =
                new WrappingContext(target, List.of(new MethodTrigger(abstractMethod, loggable)));

        // When / Then: a clear diagnostic naming the class, the method and why a body-less method
        // cannot be wrapped.
        assertThatThrownBy(() -> new LoggableHandler().handle(ctx))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("com.example.Service.compute")
                .hasMessageContaining("has no body")
                .hasMessageContaining("abstract");

        // ...and the guard ran BEFORE any mutation: the original was never relocated (the engine
        // holds the same
        // "guard before mutate" invariant, and the handler must not leave a half-woven class
        // behind).
        assertThat(ctx.relocated).as("no relocation may happen on the reject path").isEmpty();
    }

    /** Pins LOGGER-HANDLER-REJECTION-2. */
    @Test
    @DisplayName("handle() fails fast on a NATIVE @Loggable method, BEFORE relocating anything")
    void rejectsNativeTriggeringMethod() throws KekropStructureException {
        // Given: a native @Loggable method — the silently-wrong case. Unguarded there is no failure
        // at all:
        // ClassEmitter.isBodyLess() writes no Code attribute for a native method, so the generated
        // logging body
        // is DISCARDED, @Loggable logs nothing, and a stray `native compute$original` with no JNI
        // symbol is left
        // in the class.
        KekropType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        String qName = "com.example.Service";
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(qName).build();
        KekropComplexType loggableType =
                new KekropComplexTypeBuilder().withQName(Loggable.class.getName()).build();
        KekropAnnotation loggable = new KekropAnnotationBuilder(loggableType).build();

        KekropPlainMethod nativeMethod =
                new KekropPlainMethodBuilder(
                                "compute", new KekropReturnTypeBuilder(intType).build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.NATIVE)
                        .withOwnClass(owner)
                        .build();

        KekropPlainClass target =
                new KekropPlainClassBuilder().withQName(qName).withMethod(nativeMethod).build();
        WrappingContext ctx =
                new WrappingContext(target, List.of(new MethodTrigger(nativeMethod, loggable)));

        // When / Then
        assertThatThrownBy(() -> new LoggableHandler().handle(ctx))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("com.example.Service.compute")
                .hasMessageContaining("has no body")
                .hasMessageContaining("native");

        assertThat(ctx.relocated).as("no relocation may happen on the reject path").isEmpty();
    }

    /** Pins LOGGER-HANDLER-CALLS-1, LOGGER-HANDLER-CALLS-3, LOGGER-HANDLER-ARGUMENTS-1. */
    @Test
    @DisplayName(
            "wrapper emits structured logEntry/logExit calls with boxed Object[] args and NO String concatenation")
    void wrapperEmitsStructuredCallsWithNoConcat() throws KekropStructureException {
        // Given: a static, non-void addStatic(int a, int b) with @Loggable(args=true). The default
        // duration=true
        // keeps the timer, so the exit call carries the numeric elapsed subtraction; result stays
        // default (false).
        KekropType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        KekropType booleanType =
                new KekropSimpleTypeBuilder()
                        .withType(KekropSimpleType.SimpleTypeEnum.BOOLEAN)
                        .build();

        String qName = "com.example.Service";
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(qName).build();
        KekropComplexType loggableType =
                new KekropComplexTypeBuilder().withQName(Loggable.class.getName()).build();
        KekropAnnotation loggable =
                new KekropAnnotationBuilder(loggableType)
                        .withParameter("args", booleanType, Boolean.TRUE)
                        .build();

        KekropPlainMethod addStatic =
                new KekropPlainMethodBuilder(
                                "addStatic", new KekropReturnTypeBuilder(intType).build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(owner)
                        .withParameter(new KekropMethodParameterBuilder("a", intType).build())
                        .withParameter(new KekropMethodParameterBuilder("b", intType).build())
                        .withAnnotation(loggable)
                        .build();

        KekropPlainClass target =
                new KekropPlainClassBuilder().withQName(qName).withMethod(addStatic).build();
        WrappingContext ctx =
                new WrappingContext(target, List.of(new MethodTrigger(addStatic, loggable)));

        // When
        new LoggableHandler().handle(ctx);

        // Then
        KekropPlainClass built = (KekropPlainClass) ctx.editClass().build();
        KekropPlainMethod wrapper = built.getMethod("addStatic", addStatic.getParameterList());
        assertThat(wrapper).as("generated wrapper 'addStatic'").isNotNull();

        List<KekropExpression> all = flattenBody(wrapper);

        // The entry event is a single structured logEntry(LogLevel, String, String[], Object[])
        // call, its receiver
        // the injected static logger field (Owner.logger).
        ExternalMethodInvocationExpression entry = singleExternalCall(all, "logEntry");
        assertThat(entry.getArguments()).hasSize(4);
        assertThat(entry.getTarget()).isInstanceOf(FieldAccessorExpression.class);
        assertThat(entry.getArguments().get(0)).isInstanceOf(EnumLiteralExpression.class);
        assertThat(entry.getArguments().get(1)).isInstanceOf(StringLiteralExpression.class);
        assertThat(((StringLiteralExpression) entry.getArguments().get(1)).getValue())
                .isEqualTo("Service.addStatic()");

        // argNames: a String[] initializer of the parameter-name literals, in declaration order.
        assertThat(entry.getArguments().get(2)).isInstanceOf(NewArrayExpression.class);
        NewArrayExpression names = (NewArrayExpression) entry.getArguments().get(2);
        List<String> nameValues = new ArrayList<>();
        for (KekropExpression element : names.getInitializers()) {
            nameValues.add(((StringLiteralExpression) element).getValue());
        }
        assertThat(nameValues).containsExactly("a", "b");

        // argValues: an Object[] initializer in which every primitive (int) parameter is boxed via
        // an (Object) cast.
        assertThat(entry.getArguments().get(3)).isInstanceOf(NewArrayExpression.class);
        NewArrayExpression values = (NewArrayExpression) entry.getArguments().get(3);
        assertThat(values.getInitializers()).hasSize(2);
        for (KekropExpression element : values.getInitializers()) {
            assertThat(element).isInstanceOf(CastExpression.class);
            assertThat(((CastExpression) element).getType().getName())
                    .isEqualTo("java.lang.Object");
        }

        // The exit event is a structured logExit(...) with the 6-arg shape; the elapsed argument is
        // a NUMERIC
        // subtraction (a long MINUS), never a String concatenation.
        ExternalMethodInvocationExpression exit = singleExternalCall(all, "logExit");
        assertThat(exit.getArguments()).hasSize(6);
        assertThat(exit.getArguments().get(3)).isInstanceOf(BinaryOperationExpression.class);
        assertThat(((BinaryOperationExpression) exit.getArguments().get(3)).getOperator())
                .isEqualTo(BinaryOperator.MINUS);

        // Bucket-A: the wrapper contains NO String-concatenation node (BinaryOperator.PLUS)
        // anywhere — all message
        // assembly moved into KekropLogger, so the handler emits zero String '+'. This is the guard
        // that keeps
        // emission past kekrop-bytecode's "Step 8.5" String-operand rejection.
        for (KekropExpression expression : all) {
            if (expression instanceof BinaryOperationExpression binary) {
                assertThat(binary.getOperator())
                        .as("wrapper must emit no String concatenation")
                        .isNotEqualTo(BinaryOperator.PLUS);
            }
        }
    }

    /** Pins LOGGER-HANDLER-ARGUMENTS-2. */
    @Test
    @DisplayName(
            "with args() off the logEntry call passes null for both the names and values arrays")
    void entryCallPassesNullArraysWhenArgsOff() throws KekropStructureException {
        // Given: a void touch(int value) with a default @Loggable (args=false).
        KekropType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        KekropType voidType =
                new KekropSimpleTypeBuilder()
                        .withType(KekropSimpleType.SimpleTypeEnum.VOID)
                        .build();

        String qName = "com.example.Service";
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(qName).build();
        KekropComplexType loggableType =
                new KekropComplexTypeBuilder().withQName(Loggable.class.getName()).build();
        KekropAnnotation loggable = new KekropAnnotationBuilder(loggableType).build();

        KekropPlainMethod touch =
                new KekropPlainMethodBuilder("touch", new KekropReturnTypeBuilder(voidType).build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(owner)
                        .withParameter(new KekropMethodParameterBuilder("value", intType).build())
                        .withAnnotation(loggable)
                        .build();

        KekropPlainClass target =
                new KekropPlainClassBuilder().withQName(qName).withMethod(touch).build();
        WrappingContext ctx =
                new WrappingContext(target, List.of(new MethodTrigger(touch, loggable)));

        // When
        new LoggableHandler().handle(ctx);

        // Then
        KekropPlainClass built = (KekropPlainClass) ctx.editClass().build();
        KekropPlainMethod wrapper = built.getMethod("touch", touch.getParameterList());
        assertThat(wrapper).as("generated wrapper 'touch'").isNotNull();

        ExternalMethodInvocationExpression entry =
                singleExternalCall(flattenBody(wrapper), "logEntry");
        assertThat(entry.getArguments()).hasSize(4);
        assertThat(entry.getArguments().get(2))
                .as("argNames is the null literal when args() is off")
                .isInstanceOf(NullExpression.class);
        assertThat(entry.getArguments().get(3))
                .as("argValues is the null literal when args() is off")
                .isInstanceOf(NullExpression.class);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Fact-pinning tests (docs/kekrop-logger-handler). Each carries the ID(s) of the fact it pins.
    // ---------------------------------------------------------------------------------------------------------

    /** Pins LOGGER-HANDLER-FIELD-1: the field carries no modifier beyond private static final. */
    @Test
    @DisplayName(
            "the injected logger field carries exactly static and final besides its private access")
    void injectedLoggerFieldCarriesNoModifierBeyondStaticAndFinal()
            throws KekropStructureException {
        KekropPlainClass target = new KekropPlainClassBuilder().withQName(SERVICE).build();
        SingleClassContext ctx = new SingleClassContext(target);

        new LoggableHandler().handle(ctx);

        KekropField field = injectedLoggerField(ctx);
        assertThat(field.getModifierList())
                .containsOnly(KekropModifier.STATIC, KekropModifier.FINAL);
        assertThat(field.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PRIVATE);
    }

    /** Pins LOGGER-HANDLER-FIELD-5: a record is left untouched, like an interface or an enum. */
    @Test
    @DisplayName("handle() injects NO field into a record (plain-only contract)")
    void injectsNoFieldIntoRecord() throws KekropStructureException {
        KekropClass<?> target = new KekropRecordBuilder().withQName("com.example.Point").build();
        SingleClassContext ctx = new SingleClassContext(target);

        new LoggableHandler().handle(ctx);

        assertThat(injectedLoggerField(ctx))
                .as("no 'logger' field injected into a record")
                .isNull();
        KekropClass<?> built = ctx.editClass().build();
        assertThat(built.getDeclaredMethods()).as("no method added to a record").isEmpty();
    }

    /** Pins LOGGER-HANDLER-REJECTION-6: overloads of one name get distinct helpers (the clash is src/it). */
    @Test
    @DisplayName("overloaded @Loggable methods each get their own <name>$original helper")
    void overloadedTriggeringMethodsGetDistinctHelpers() throws KekropStructureException {
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropAnnotation loggable = loggableBuilder().build();
        KekropPlainMethod byInt =
                method(
                        owner,
                        "work",
                        prim(KekropSimpleType.SimpleTypeEnum.INT),
                        loggable,
                        null,
                        param("n", prim(KekropSimpleType.SimpleTypeEnum.INT)));
        KekropPlainMethod byString =
                method(
                        owner,
                        "work",
                        prim(KekropSimpleType.SimpleTypeEnum.INT),
                        loggable,
                        null,
                        param("s", ref("java.lang.String")));

        WrappingContext ctx = weave(SERVICE, loggable, byInt, byString);

        KekropPlainClass built = builtClass(ctx);
        assertThat(ctx.relocated).containsExactly("work$original", "work$original");
        KekropPlainMethod intHelper = built.getMethod("work$original", byInt.getParameterList());
        KekropPlainMethod stringHelper =
                built.getMethod("work$original", byString.getParameterList());
        assertThat(intHelper).as("helper for work(int)").isNotNull();
        assertThat(stringHelper).as("helper for work(String)").isNotNull();
        assertThat(intHelper).isNotSameAs(stringHelper);
        assertThat(built.getMethod("work", byInt.getParameterList()))
                .as("wrapper work(int)")
                .isNotNull();
        assertThat(built.getMethod("work", byString.getParameterList()))
                .as("wrapper work(String)")
                .isNotNull();
    }

    /** Pins LOGGER-HANDLER-FIELD-7: two triggering methods give one field and one static initializer. */
    @Test
    @DisplayName("two @Loggable methods on one class inject the logger field and the <clinit> once")
    void twoTriggeringMethodsInjectOneFieldAndOneStaticInitializer()
            throws KekropStructureException {
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropAnnotation loggable = loggableBuilder().build();
        KekropPlainMethod first =
                method(owner, "first", prim(KekropSimpleType.SimpleTypeEnum.INT), loggable, null);
        KekropPlainMethod second =
                method(owner, "second", prim(KekropSimpleType.SimpleTypeEnum.INT), loggable, null);

        WrappingContext ctx = weave(SERVICE, loggable, first, second);

        KekropPlainClass built = builtClass(ctx);
        assertThat(built.getDeclaredFields())
                .extracting(KekropField::getName)
                .containsExactly("logger");
        assertThat(built.getStaticInitializerList()).hasSize(1);
        assertThat(built.getMethod("first", first.getParameterList())).isNotNull();
        assertThat(built.getMethod("second$original", second.getParameterList())).isNotNull();
    }

    /** Pins LOGGER-HANDLER-FIELD-8: the collision is reported with its cause and before any mutation. */
    @Test
    @DisplayName(
            "a pre-existing 'logger' field is rejected naming the collision, leaving the class unmutated")
    void loggerFieldCollisionIsRejectedBeforeAnyMutation() throws KekropStructureException {
        KekropPlainClass target =
                new KekropPlainClassBuilder()
                        .withQName(SERVICE)
                        .withField(
                                new KekropClassFieldBuilder()
                                        .withName("logger")
                                        .withAccessLevel(AccessLevel.PRIVATE)
                                        .withType(ref("java.lang.String"))
                                        .build())
                        .build();
        SingleClassContext ctx = new SingleClassContext(target);

        assertThatThrownBy(() -> new LoggableHandler().handle(ctx))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(SERVICE)
                .hasMessageContaining("'logger'")
                .hasMessageContaining("collides with the static logger field @Loggable injects");

        KekropPlainClass after = (KekropPlainClass) ctx.editClass().build();
        assertThat(Objects.requireNonNull(after.getFieldMap().get("logger")).getType().getName())
                .isEqualTo("java.lang.String");
        assertThat(after.getStaticInitializerList()).as("no <clinit> was added").isEmpty();
    }

    /** Pins LOGGER-HANDLER-FIELD-9: the static-initializer rejection runs before any method is relocated. */
    @Test
    @DisplayName(
            "a pre-existing static initializer is rejected as unsupported before any method is relocated")
    void staticInitializerRejectionHappensBeforeAnyRelocation() throws KekropStructureException {
        KekropPlainClassBuilder targetBuilder = new KekropPlainClassBuilder().withQName(SERVICE);
        KekropPlainClass owner = targetBuilder.build();
        KekropAnnotation loggable = loggableBuilder().build();
        KekropPlainMethod foo =
                method(owner, "foo", prim(KekropSimpleType.SimpleTypeEnum.INT), loggable, null);
        KekropPlainClass target =
                targetBuilder
                        .withMethod(foo)
                        .withStaticInitializer(
                                new KekropStaticInitializerBuilder()
                                        .withOwnClass(owner)
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .build())
                        .build();
        WrappingContext ctx =
                new WrappingContext(target, List.of(new MethodTrigger(foo, loggable)));

        assertThatThrownBy(() -> new LoggableHandler().handle(ctx))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(SERVICE)
                .hasMessageContaining("not yet supported");

        assertThat(ctx.relocated).as("no relocation may happen on the reject path").isEmpty();
    }

    /** Pins LOGGER-HANDLER-DISCOVERY-1: the handler owns Loggable and declares no ordering constraint. */
    @Test
    @DisplayName("handles() returns Loggable.class and after() is empty")
    void handlesLoggableAndDeclaresNoOrdering() {
        LoggableHandler handler = new LoggableHandler();

        assertThat(handler.handles()).isEqualTo(Loggable.class);
        assertThat(handler.after()).isEmpty();
    }

    /** Pins LOGGER-HANDLER-DISCOVERY-2: ServiceLoader finds the handler through the generated service file. */
    @Test
    @DisplayName("ServiceLoader.load(Handler.class) lists exactly one LoggableHandler")
    void serviceLoaderFindsTheHandler() {
        List<Handler> handlers = new ArrayList<>();
        ServiceLoader.load(Handler.class).forEach(handlers::add);

        assertThat(handlers).filteredOn(handler -> handler instanceof LoggableHandler).hasSize(1);
    }

    /** Pins LOGGER-HANDLER-CALLS-1: receiver, level literal, label literal and the order of the calls. */
    @Test
    @DisplayName(
            "entry and exit calls go to Owner.logger with a LogLevel literal and the label; entry comes first")
    void entryAndExitCallsUseOwnerLoggerAndAreOrdered() throws KekropStructureException {
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropAnnotation loggable = loggableBuilder().build();
        KekropPlainMethod foo = method(owner, "foo", ref("java.lang.String"), loggable, null);

        WrappingContext ctx = weave(SERVICE, loggable, foo);

        KekropPlainMethod wrapper = builtMethod(builtClass(ctx), "foo", foo.getParameterList());
        List<KekropStatement> statements = statementsOf(wrapper);
        // entry, then the timer, then the try holding the helper call and the exit in its finally.
        assertThat(statements).hasSize(3);
        ExternalMethodInvocationExpression entry = externalCall(statements.get(0), "logEntry");
        assertThat(statements.get(1)).isInstanceOf(VariableDefinitionStatement.class);
        TryStatement tryStatement = (TryStatement) statements.get(2);
        List<KekropStatement> finallyStatements = blockOf(tryStatement.getFinallyBlock());
        ExternalMethodInvocationExpression exit =
                externalCall(finallyStatements.getFirst(), "logExit");

        for (ExternalMethodInvocationExpression call : List.of(entry, exit)) {
            assertThat(call.getOwnerType().getName()).isEqualTo(LOGGER_TYPE_NAME);
            assertThat(call.getTarget()).isInstanceOf(FieldAccessorExpression.class);
            FieldAccessorExpression receiver =
                    (FieldAccessorExpression) Objects.requireNonNull(call.getTarget());
            assertThat(receiver.getField().getName()).isEqualTo("logger");
            assertThat(receiver.getTarget()).isInstanceOf(StaticClassReference.class);
            assertThat(
                            ((StaticClassReference) Objects.requireNonNull(receiver.getTarget()))
                                    .getType()
                                    .getName())
                    .isEqualTo(SERVICE);
            assertThat(levelOf(call.getArguments().get(0))).isEqualTo("INFO");
            assertThat(((EnumLiteralExpression) call.getArguments().get(0)).getEnumType().getName())
                    .isEqualTo(LogLevel.class.getName());
            assertThat(((StringLiteralExpression) call.getArguments().get(1)).getValue())
                    .isEqualTo("Service.foo()");
        }
    }

    /** Pins LOGGER-HANDLER-CALLS-4: the label uses the simple name after the last '.' or '$', no parameter types. */
    @Test
    @DisplayName(
            "the label is the simple owner name, including for a nested owner, with no parameter types")
    void labelUsesTheSimpleOwnerNameIncludingNestedOwners() throws KekropStructureException {
        String[][] ownersAndLabels = {
            {"com.example.Service", "Service.foo()"},
            {"com.example.Outer$Inner", "Inner.foo()"},
            {"com.example.Outer$Mid$Deep", "Deep.foo()"},
        };

        for (String[] ownerAndLabel : ownersAndLabels) {
            KekropPlainClass owner =
                    new KekropPlainClassBuilder().withQName(ownerAndLabel[0]).build();
            KekropAnnotation loggable = loggableBuilder().build();
            KekropPlainMethod foo =
                    method(
                            owner,
                            "foo",
                            prim(KekropSimpleType.SimpleTypeEnum.INT),
                            loggable,
                            null,
                            param("s", ref("java.lang.String")));

            WrappingContext ctx = weave(ownerAndLabel[0], loggable, foo);

            KekropPlainMethod wrapper = builtMethod(builtClass(ctx), "foo", foo.getParameterList());
            ExternalMethodInvocationExpression entry =
                    singleExternalCall(flattenBody(wrapper), "logEntry");
            assertThat(((StringLiteralExpression) entry.getArguments().get(1)).getValue())
                    .as("label for owner %s", ownerAndLabel[0])
                    .isEqualTo(ownerAndLabel[1]);
        }
    }

    /** Pins LOGGER-HANDLER-CALLS-5: absent annotation values take the defaults. */
    @Test
    @DisplayName(
            "an annotation with an empty value map yields level INFO, duration on, args off, result off")
    void emptyAnnotationValueMapTakesTheDefaults() throws KekropStructureException {
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropAnnotation loggable = loggableBuilder().build();
        KekropPlainMethod foo =
                method(
                        owner,
                        "foo",
                        ref("java.lang.String"),
                        loggable,
                        null,
                        param("s", ref("java.lang.String")));

        WrappingContext ctx = weave(SERVICE, loggable, foo);

        KekropPlainMethod wrapper = builtMethod(builtClass(ctx), "foo", foo.getParameterList());
        List<KekropExpression> all = flattenBody(wrapper);
        ExternalMethodInvocationExpression entry = singleExternalCall(all, "logEntry");
        ExternalMethodInvocationExpression exit = singleExternalCall(all, "logExit");
        assertThat(levelOf(entry.getArguments().get(0))).isEqualTo("INFO");
        assertThat(entry.getArguments().get(2)).as("args off").isInstanceOf(NullExpression.class);
        assertThat(levelOf(exit.getArguments().get(0))).isEqualTo("INFO");
        assertThat(booleanOf(exit.getArguments().get(2))).as("duration on").isTrue();
        assertThat(booleanOf(exit.getArguments().get(4))).as("result off").isFalse();
    }

    /** Pins LOGGER-HANDLER-CALLS-5: every stored value is read from the annotation. */
    @Test
    @DisplayName(
            "stored args, duration, result and level values are read and used by the generated calls")
    void storedAnnotationValuesAreUsed() throws KekropStructureException {
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropType booleanType = prim(KekropSimpleType.SimpleTypeEnum.BOOLEAN);
        KekropComplexType logLevelType = ref(LogLevel.class.getName());
        KekropAnnotation loggable =
                loggableBuilder()
                        .withParameter("args", booleanType, Boolean.TRUE)
                        .withParameter("duration", booleanType, Boolean.FALSE)
                        .withParameter("result", booleanType, Boolean.TRUE)
                        .withParameter(
                                "level",
                                logLevelType,
                                new KekropEnumConstantRefBuilder()
                                        .withEnumType(logLevelType)
                                        .withConstantName("FINE")
                                        .build())
                        .build();
        KekropPlainMethod foo = method(owner, "foo", ref("java.lang.String"), loggable, null);

        WrappingContext ctx = weave(SERVICE, loggable, foo);

        KekropPlainMethod wrapper = builtMethod(builtClass(ctx), "foo", foo.getParameterList());
        List<KekropExpression> all = flattenBody(wrapper);
        ExternalMethodInvocationExpression entry = singleExternalCall(all, "logEntry");
        assertThat(levelOf(entry.getArguments().get(0))).isEqualTo("FINE");
        assertThat(entry.getArguments().get(2))
                .as("args on")
                .isInstanceOf(NewArrayExpression.class);
        List<ExternalMethodInvocationExpression> exits = externalCalls(all, "logExit");
        assertThat(exits).as("exceptional and normal exit").hasSize(2);
        for (ExternalMethodInvocationExpression exit : exits) {
            assertThat(levelOf(exit.getArguments().get(0))).isEqualTo("FINE");
            assertThat(booleanOf(exit.getArguments().get(2))).as("duration off").isFalse();
            assertThat(exit.getArguments().get(3))
                    .as("no timer: elapsed is 0L")
                    .isInstanceOf(LongLiteralExpression.class);
            assertThat(((LongLiteralExpression) exit.getArguments().get(3)).getValue()).isZero();
        }
        assertThat(booleanOf(exits.get(0).getArguments().get(4)))
                .as("catch path: no result")
                .isFalse();
        assertThat(booleanOf(exits.get(1).getArguments().get(4)))
                .as("normal path: result")
                .isTrue();
    }

    /** Pins LOGGER-HANDLER-ARGUMENTS-1: a reference parameter is forwarded as is, a primitive is boxed. */
    @Test
    @DisplayName(
            "with args on, names and values are in declaration order; primitives boxed, references as is")
    void argsOnForwardsReferencesAsIsAndBoxesPrimitives() throws KekropStructureException {
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropAnnotation loggable =
                loggableBuilder()
                        .withParameter(
                                "args", prim(KekropSimpleType.SimpleTypeEnum.BOOLEAN), Boolean.TRUE)
                        .build();
        KekropPlainMethod foo =
                method(
                        owner,
                        "foo",
                        prim(KekropSimpleType.SimpleTypeEnum.INT),
                        loggable,
                        null,
                        param("s", ref("java.lang.String")),
                        param("n", prim(KekropSimpleType.SimpleTypeEnum.INT)));

        WrappingContext ctx = weave(SERVICE, loggable, foo);

        KekropPlainMethod wrapper = builtMethod(builtClass(ctx), "foo", foo.getParameterList());
        ExternalMethodInvocationExpression entry =
                singleExternalCall(flattenBody(wrapper), "logEntry");
        NewArrayExpression names = (NewArrayExpression) entry.getArguments().get(2);
        NewArrayExpression values = (NewArrayExpression) entry.getArguments().get(3);
        assertThat(names.getInitializers()).hasSize(2);
        assertThat(values.getInitializers()).hasSize(2);
        assertThat(((StringLiteralExpression) names.getInitializers().get(0)).getValue())
                .isEqualTo("s");
        assertThat(((StringLiteralExpression) names.getInitializers().get(1)).getValue())
                .isEqualTo("n");
        assertThat(values.getInitializers().get(0))
                .as("reference parameter forwarded as is")
                .isInstanceOf(MethodParameterReferenceExpression.class);
        assertThat(values.getInitializers().get(1))
                .as("primitive parameter boxed")
                .isInstanceOf(CastExpression.class);
        CastExpression cast = (CastExpression) values.getInitializers().get(1);
        assertThat(cast.getType().getName()).isEqualTo("java.lang.Object");
        assertThat(cast.getExpression()).isInstanceOf(MethodParameterReferenceExpression.class);
    }

    /** Pins LOGGER-HANDLER-ARGUMENTS-3: a no-argument method gets the sized empty arrays. */
    @Test
    @DisplayName("args on with no parameters yields new String[0] and new Object[0]")
    void argsOnWithNoParametersYieldsSizedEmptyArrays() throws KekropStructureException {
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropAnnotation loggable =
                loggableBuilder()
                        .withParameter(
                                "args", prim(KekropSimpleType.SimpleTypeEnum.BOOLEAN), Boolean.TRUE)
                        .build();
        KekropPlainMethod foo =
                method(owner, "foo", prim(KekropSimpleType.SimpleTypeEnum.INT), loggable, null);

        WrappingContext ctx = weave(SERVICE, loggable, foo);

        KekropPlainMethod wrapper = builtMethod(builtClass(ctx), "foo", foo.getParameterList());
        ExternalMethodInvocationExpression entry =
                singleExternalCall(flattenBody(wrapper), "logEntry");
        String[] elementTypes = {"java.lang.String", "java.lang.Object"};
        for (int i = 0; i < elementTypes.length; i++) {
            assertThat(entry.getArguments().get(2 + i)).isInstanceOf(NewArrayExpression.class);
            NewArrayExpression array = (NewArrayExpression) entry.getArguments().get(2 + i);
            assertThat(array.getType().getName()).isEqualTo(elementTypes[i]);
            assertThat(array.getInitializers()).as("no initializers").isEmpty();
            assertThat(array.getDimensions()).as("one dimension").hasSize(1);
            assertThat(array.getDimensions().getFirst()).isInstanceOf(IntLiteralExpression.class);
            assertThat(((IntLiteralExpression) array.getDimensions().getFirst()).getValue())
                    .isZero();
        }
    }

    /** Pins LOGGER-HANDLER-WRAPPER-1: the wrapper keeps the public shape and delegates to the helper. */
    @Test
    @DisplayName(
            "an instance and a static wrapper keep the original's shape and call the helper on this / no target")
    void wrapperKeepsThePublicShapeAndDelegatesToTheHelper() throws KekropStructureException {
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropAnnotation loggable = loggableBuilder().build();
        KekropPlainMethod instanceMethod =
                new KekropPlainMethodBuilder(
                                "describe",
                                new KekropReturnTypeBuilder(ref("java.lang.String")).build())
                        .withAccessLevel(AccessLevel.PROTECTED)
                        .withModifier(KekropModifier.FINAL)
                        .withOwnClass(owner)
                        .withParameter(param("s", ref("java.lang.String")))
                        .withTypeParameter(new KekropTypeParameterBuilder("T").build())
                        .withThrowable(
                                new KekropThrowableBuilder(ref("java.io.IOException")).build())
                        .withAnnotation(loggable)
                        .build();
        KekropPlainMethod staticMethod =
                new KekropPlainMethodBuilder(
                                "count",
                                new KekropReturnTypeBuilder(
                                                prim(KekropSimpleType.SimpleTypeEnum.LONG))
                                        .build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(owner)
                        .withParameter(param("a", prim(KekropSimpleType.SimpleTypeEnum.INT)))
                        .withParameter(param("b", ref("java.lang.String")))
                        .withAnnotation(loggable)
                        .build();

        WrappingContext ctx = weave(SERVICE, loggable, instanceMethod, staticMethod);

        KekropPlainClass built = builtClass(ctx);
        for (KekropPlainMethod original : List.of(instanceMethod, staticMethod)) {
            KekropPlainMethod wrapper =
                    built.getMethod(original.getName(), original.getParameterList());
            assertThat(wrapper).as("wrapper %s", original.getName()).isNotNull();
            assertThat(wrapper.getReturnType()).isEqualTo(original.getReturnType());
            assertThat(wrapper.getModifierList().getAccessLevel())
                    .isEqualTo(original.getModifierList().getAccessLevel());
            assertThat(wrapper.getModifierList())
                    .containsExactlyInAnyOrderElementsOf(original.getModifierList());
            assertThat(wrapper.getParameterList()).hasSameSizeAs(original.getParameterList());
            for (int i = 0; i < original.getParameterList().size(); i++) {
                assertThat(wrapper.getParameterList().get(i).getName())
                        .isEqualTo(original.getParameterList().get(i).getName());
                assertThat(wrapper.getParameterList().get(i).getType())
                        .isEqualTo(original.getParameterList().get(i).getType());
            }
            assertThat(wrapper.getTypeParameterList())
                    .hasSameSizeAs(original.getTypeParameterList());
            assertThat(wrapper.getThrowableList()).hasSameSizeAs(original.getThrowableList());

            MethodInvocationExpression call = singleHelperInvocation(wrapper);
            assertThat(((KekropPlainMethod) call.getMethod()).getName())
                    .isEqualTo(original.getName() + "$original");
            assertThat(call.getArguments()).hasSameSizeAs(original.getParameterList());
            for (KekropExpression argument : call.getArguments()) {
                assertThat(argument).isInstanceOf(MethodParameterReferenceExpression.class);
            }
            if (original.isStatic()) {
                assertThat(call.getTarget()).as("static helper called with no target").isNull();
            } else {
                assertThat(call.getTarget())
                        .as("instance helper called on this")
                        .isInstanceOf(ThisExpression.class);
            }
        }
        KekropPlainMethod instanceWrapper =
                builtMethod(built, "describe", instanceMethod.getParameterList());
        assertThat(instanceWrapper.getTypeParameterList().get(0).getName()).isEqualTo("T");
        assertThat(instanceWrapper.getThrowableList().get(0).getType().getName())
                .isEqualTo("java.io.IOException");
    }

    /** Pins LOGGER-HANDLER-WRAPPER-2: the wrapper drops @Loggable and keeps the other annotations. */
    @Test
    @DisplayName("the wrapper carries the method's other annotations but not @Loggable")
    void wrapperDropsLoggableAndKeepsOtherAnnotations() throws KekropStructureException {
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropComplexType loggableType = ref(Loggable.class.getName());
        KekropComplexType deprecatedType = ref("java.lang.Deprecated");
        KekropComplexType suppressType = ref("java.lang.SuppressWarnings");
        KekropAnnotation loggable = loggableBuilder().build();
        KekropPlainMethod foo =
                new KekropPlainMethodBuilder(
                                "foo",
                                new KekropReturnTypeBuilder(
                                                prim(KekropSimpleType.SimpleTypeEnum.INT))
                                        .build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(owner)
                        .withAnnotation(loggable)
                        .withAnnotation(new KekropAnnotationBuilder(deprecatedType).build())
                        .withAnnotation(new KekropAnnotationBuilder(suppressType).build())
                        .build();

        WrappingContext ctx = weave(SERVICE, loggable, foo);

        KekropPlainMethod wrapper = builtMethod(builtClass(ctx), "foo", foo.getParameterList());
        assertThat(wrapper.getAnnotationMap().containsKey(loggableType)).isFalse();
        assertThat(wrapper.getAnnotationMap().containsKey(deprecatedType)).isTrue();
        assertThat(wrapper.getAnnotationMap().containsKey(suppressType)).isTrue();
    }

    /** Pins LOGGER-HANDLER-WRAPPER-3: entry, timer, then try { helper } finally { exit }, void and non-void. */
    @Test
    @DisplayName(
            "without result logging the wrapper is entry, timer, try { helper } finally { exit } for void and non-void")
    void wrapperWithoutResultIsEntryTimerTryFinally() throws KekropStructureException {
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropAnnotation plain = loggableBuilder().build();
        KekropAnnotation resultOnVoid =
                loggableBuilder()
                        .withParameter(
                                "result",
                                prim(KekropSimpleType.SimpleTypeEnum.BOOLEAN),
                                Boolean.TRUE)
                        .build();
        KekropPlainMethod nonVoid =
                method(owner, "value", prim(KekropSimpleType.SimpleTypeEnum.INT), plain, null);
        KekropPlainMethod voidMethod =
                method(owner, "touch", prim(KekropSimpleType.SimpleTypeEnum.VOID), plain, null);
        KekropPlainMethod voidWithResult =
                method(
                        owner,
                        "touchResult",
                        prim(KekropSimpleType.SimpleTypeEnum.VOID),
                        resultOnVoid,
                        null);

        KekropPlainClassBuilder classBuilder =
                new KekropPlainClassBuilder()
                        .withQName(SERVICE)
                        .withMethod(nonVoid)
                        .withMethod(voidMethod)
                        .withMethod(voidWithResult);
        WrappingContext ctx =
                new WrappingContext(
                        classBuilder.build(),
                        List.of(
                                new MethodTrigger(nonVoid, plain),
                                new MethodTrigger(voidMethod, plain),
                                new MethodTrigger(voidWithResult, resultOnVoid)));
        new LoggableHandler().handle(ctx);

        KekropPlainClass built = builtClass(ctx);
        for (KekropPlainMethod original : List.of(nonVoid, voidMethod, voidWithResult)) {
            boolean isVoid = !original.getName().equals("value");
            List<KekropStatement> statements =
                    statementsOf(
                            builtMethod(built, original.getName(), original.getParameterList()));
            assertThat(statements).as("%s statements", original.getName()).hasSize(isVoid ? 4 : 3);
            externalCall(statements.get(0), "logEntry");
            assertThat(statements.get(1)).isInstanceOf(VariableDefinitionStatement.class);
            assertThat(statements.get(2)).isInstanceOf(TryStatement.class);
            TryStatement tryStatement = (TryStatement) statements.get(2);
            assertThat(tryStatement.getCatchClauses()).as("no catch clause").isEmpty();

            List<KekropStatement> tryBody = blockOf(tryStatement.getTryBlock());
            assertThat(tryBody).hasSize(1);
            if (isVoid) {
                assertThat(tryBody.getFirst())
                        .as("bare helper call")
                        .isInstanceOf(MethodInvocationExpression.class);
                assertThat(statements.get(3)).isInstanceOf(ReturnStatement.class);
                assertThat(((ReturnStatement) statements.get(3)).getExpression())
                        .as("explicit bare return")
                        .isNull();
            } else {
                assertThat(tryBody.getFirst()).isInstanceOf(ReturnStatement.class);
                assertThat(((ReturnStatement) tryBody.getFirst()).getExpression())
                        .isInstanceOf(MethodInvocationExpression.class);
            }

            List<KekropStatement> finallyBody = blockOf(tryStatement.getFinallyBlock());
            assertThat(finallyBody).hasSize(1);
            ExternalMethodInvocationExpression exit =
                    externalCall(finallyBody.getFirst(), "logExit");
            assertThat(booleanOf(exit.getArguments().get(2)))
                    .as("duration logged on both exits")
                    .isTrue();
            assertThat(booleanOf(exit.getArguments().get(4)))
                    .as("never claims a returned value")
                    .isFalse();
            assertThat(exit.getArguments().get(5)).isInstanceOf(NullExpression.class);
        }
    }

    /** Pins LOGGER-HANDLER-WRAPPER-5: the result layout, with the normal-exit log outside the protected range. */
    @Test
    @DisplayName(
            "result on a non-void method: ret declared, try { ret = helper } catch rethrow, then exit log and return")
    void resultLayoutLogsAndReturnsOutsideTheProtectedRange() throws KekropStructureException {
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropAnnotation loggable =
                loggableBuilder()
                        .withParameter(
                                "result",
                                prim(KekropSimpleType.SimpleTypeEnum.BOOLEAN),
                                Boolean.TRUE)
                        .build();
        KekropPlainMethod foo =
                method(owner, "foo", prim(KekropSimpleType.SimpleTypeEnum.INT), loggable, null);

        WrappingContext ctx = weave(SERVICE, loggable, foo);

        KekropPlainMethod wrapper = builtMethod(builtClass(ctx), "foo", foo.getParameterList());
        List<KekropStatement> statements = statementsOf(wrapper);
        // entry, timer, ret declaration, try/catch, normal exit log, return
        assertThat(statements).hasSize(6);
        externalCall(statements.get(0), "logEntry");
        assertThat(((VariableDefinitionStatement) statements.get(1)).getLocalVariable().getName())
                .isEqualTo("$kekrop$startTime");
        VariableDefinitionStatement retDefinition = (VariableDefinitionStatement) statements.get(2);
        assertThat(retDefinition.getLocalVariable().getName()).isEqualTo("$kekrop$ret");

        TryStatement tryStatement = (TryStatement) statements.get(3);
        assertThat(tryStatement.getFinallyBlock()).as("try/catch-rethrow, no finally").isNull();
        List<KekropStatement> tryBody = blockOf(tryStatement.getTryBlock());
        assertThat(tryBody).as("the protected range holds only the helper call").hasSize(1);
        VariableAssignmentStatement assignment = (VariableAssignmentStatement) tryBody.getFirst();
        assertThat(
                        ((LocalVariableReferenceExpression) assignment.getTarget())
                                .getLocalVariable()
                                .getName())
                .isEqualTo("$kekrop$ret");
        assertThat(assignment.getValue()).isInstanceOf(MethodInvocationExpression.class);

        assertThat(tryStatement.getCatchClauses()).hasSize(1);
        CatchClause clause = tryStatement.getCatchClauses().getFirst();
        assertThat(clause.getTypes()).hasSize(1);
        assertThat(clause.getTypes().getFirst().getName()).isEqualTo("java.lang.Throwable");
        assertThat(clause.getParameterName()).isEqualTo("$kekrop$t");
        List<KekropStatement> catchBody = blockOf(clause.getBody());
        assertThat(catchBody).hasSize(2);
        ExternalMethodInvocationExpression exceptionalExit =
                externalCall(catchBody.get(0), "logExit");
        assertThat(booleanOf(exceptionalExit.getArguments().get(4)))
                .as("catch path: no result")
                .isFalse();
        assertThat(catchBody.get(1)).isInstanceOf(ThrowStatement.class);
        KekropExpression rethrown = ((ThrowStatement) catchBody.get(1)).getExpression();
        assertThat(((LocalVariableReferenceExpression) rethrown).getLocalVariable().getName())
                .as("the same throwable is rethrown")
                .isEqualTo("$kekrop$t");

        // The normal-exit log (which renders the result and so may call a throwing toString()) is a
        // top-level
        // statement AFTER the try/catch, not part of it; so a throwing toString() can never reach
        // the catch.
        ExternalMethodInvocationExpression normalExit = externalCall(statements.get(4), "logExit");
        assertThat(booleanOf(normalExit.getArguments().get(4))).as("normal path: result").isTrue();
        assertThat(normalExit.getArguments().get(5)).isInstanceOf(CastExpression.class);
        CastExpression boxed = (CastExpression) normalExit.getArguments().get(5);
        assertThat(
                        ((LocalVariableReferenceExpression) boxed.getExpression())
                                .getLocalVariable()
                                .getName())
                .isEqualTo("$kekrop$ret");
        assertThat(statements.get(5)).isInstanceOf(ReturnStatement.class);
        assertThat(
                        ((LocalVariableReferenceExpression)
                                        Objects.requireNonNull(
                                                ((ReturnStatement) statements.get(5))
                                                        .getExpression()))
                                .getLocalVariable()
                                .getName())
                .isEqualTo("$kekrop$ret");

        List<KekropExpression> protectedRange = new ArrayList<>();
        collectStatementExpressions(tryStatement.getTryBlock(), protectedRange);
        for (KekropExpression expression : protectedRange) {
            assertThat(expression)
                    .as("no log call inside the protected range")
                    .isNotInstanceOf(ExternalMethodInvocationExpression.class);
        }
    }

    /** Pins LOGGER-HANDLER-WRAPPER-6: the result local is seeded with the type's default value. */
    @Test
    @DisplayName(
            "the $kekrop$ret seed is the default value of each primitive type and null for a reference")
    void resultLocalIsSeededWithTheDefaultOfItsType() throws KekropStructureException {
        record Case(KekropType type, Consumer<KekropExpression> check) {}
        List<Case> cases =
                List.of(
                        new Case(
                                prim(KekropSimpleType.SimpleTypeEnum.INT),
                                e -> assertThat(((IntLiteralExpression) e).getValue()).isZero()),
                        new Case(
                                prim(KekropSimpleType.SimpleTypeEnum.BYTE),
                                e -> assertThat(((IntLiteralExpression) e).getValue()).isZero()),
                        new Case(
                                prim(KekropSimpleType.SimpleTypeEnum.SHORT),
                                e -> assertThat(((IntLiteralExpression) e).getValue()).isZero()),
                        new Case(
                                prim(KekropSimpleType.SimpleTypeEnum.LONG),
                                e -> assertThat(((LongLiteralExpression) e).getValue()).isZero()),
                        new Case(
                                prim(KekropSimpleType.SimpleTypeEnum.FLOAT),
                                e ->
                                        assertThat(((FloatLiteralExpression) e).getValue())
                                                .isEqualTo(0.0f)),
                        new Case(
                                prim(KekropSimpleType.SimpleTypeEnum.DOUBLE),
                                e ->
                                        assertThat(((DoubleLiteralExpression) e).getValue())
                                                .isEqualTo(0.0d)),
                        new Case(
                                prim(KekropSimpleType.SimpleTypeEnum.BOOLEAN),
                                e ->
                                        assertThat(((BooleanLiteralExpression) e).getValue())
                                                .isFalse()),
                        new Case(
                                prim(KekropSimpleType.SimpleTypeEnum.CHAR),
                                e ->
                                        assertThat(((CharLiteralExpression) e).getValue())
                                                .isEqualTo('\0')),
                        new Case(
                                ref("java.lang.String"),
                                e -> assertThat(e).isInstanceOf(NullExpression.class)));
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropAnnotation loggable =
                loggableBuilder()
                        .withParameter(
                                "result",
                                prim(KekropSimpleType.SimpleTypeEnum.BOOLEAN),
                                Boolean.TRUE)
                        .build();
        KekropPlainMethod[] methods = new KekropPlainMethod[cases.size()];
        for (int i = 0; i < methods.length; i++) {
            methods[i] = method(owner, "m" + i, cases.get(i).type(), loggable, null);
        }

        WrappingContext ctx = weave(SERVICE, loggable, methods);

        KekropPlainClass built = builtClass(ctx);
        for (int i = 0; i < methods.length; i++) {
            KekropPlainMethod wrapper = builtMethod(built, "m" + i, methods[i].getParameterList());
            VariableDefinitionStatement seed = null;
            for (KekropStatement statement : statementsOf(wrapper)) {
                if (statement instanceof VariableDefinitionStatement definition
                        && definition.getLocalVariable().getName().equals("$kekrop$ret")) {
                    seed = definition;
                }
            }
            assertThat(seed).as("seed of m%d", i).isNotNull();
            cases.get(i).check().accept(seed.getInitializer());
        }
    }

    /** Pins LOGGER-HANDLER-WRAPPER-8: the timer is read after the entry log, immediately before the try. */
    @Test
    @DisplayName(
            "with duration the timer is read after the entry call and feeds the exit call; without it there is none")
    void timerIsReadAfterTheEntryLogAndFeedsTheExitCall() throws KekropStructureException {
        KekropPlainClass owner = new KekropPlainClassBuilder().withQName(SERVICE).build();
        KekropAnnotation timed = loggableBuilder().build();
        KekropAnnotation untimed =
                loggableBuilder()
                        .withParameter(
                                "duration",
                                prim(KekropSimpleType.SimpleTypeEnum.BOOLEAN),
                                Boolean.FALSE)
                        .build();
        KekropPlainMethod timedMethod =
                method(
                        owner,
                        "timed",
                        prim(KekropSimpleType.SimpleTypeEnum.INT),
                        timed,
                        null,
                        param("s", ref("java.lang.String")));
        KekropPlainMethod untimedMethod =
                method(owner, "untimed", prim(KekropSimpleType.SimpleTypeEnum.INT), untimed, null);
        KekropPlainClassBuilder classBuilder =
                new KekropPlainClassBuilder()
                        .withQName(SERVICE)
                        .withMethod(timedMethod)
                        .withMethod(untimedMethod);
        WrappingContext ctx =
                new WrappingContext(
                        classBuilder.build(),
                        List.of(
                                new MethodTrigger(timedMethod, timed),
                                new MethodTrigger(untimedMethod, untimed)));
        new LoggableHandler().handle(ctx);

        KekropPlainClass built = builtClass(ctx);

        List<KekropStatement> timedStatements =
                statementsOf(builtMethod(built, "timed", timedMethod.getParameterList()));
        externalCall(timedStatements.get(0), "logEntry");
        assertThat(timedStatements.get(1)).isInstanceOf(VariableDefinitionStatement.class);
        VariableDefinitionStatement timer = (VariableDefinitionStatement) timedStatements.get(1);
        assertThat(timer.getLocalVariable().getName()).isEqualTo("$kekrop$startTime");
        ExternalMethodInvocationExpression nanoTime =
                (ExternalMethodInvocationExpression) timer.getInitializer();
        assertThat(nanoTime.getOwnerType().getName()).isEqualTo("java.lang.System");
        assertThat(nanoTime.getMethodName()).isEqualTo("nanoTime");
        assertThat(timedStatements.get(2))
                .as("the try follows the timer immediately")
                .isInstanceOf(TryStatement.class);

        TryStatement timedTry = (TryStatement) timedStatements.get(2);
        ExternalMethodInvocationExpression exit =
                externalCall(blockOf(timedTry.getFinallyBlock()).getFirst(), "logExit");
        assertThat(booleanOf(exit.getArguments().get(2))).isTrue();
        BinaryOperationExpression elapsed = (BinaryOperationExpression) exit.getArguments().get(3);
        assertThat(elapsed.getOperator()).isEqualTo(BinaryOperator.MINUS);
        assertThat(((ExternalMethodInvocationExpression) elapsed.getLeft()).getMethodName())
                .isEqualTo("nanoTime");
        assertThat(
                        ((LocalVariableReferenceExpression) elapsed.getRight())
                                .getLocalVariable()
                                .getName())
                .isEqualTo("$kekrop$startTime");

        List<KekropStatement> untimedStatements =
                statementsOf(builtMethod(built, "untimed", untimedMethod.getParameterList()));
        assertThat(untimedStatements).as("entry and try only: no timer local").hasSize(2);
        externalCall(untimedStatements.get(0), "logEntry");
        TryStatement untimedTry = (TryStatement) untimedStatements.get(1);
        ExternalMethodInvocationExpression untimedExit =
                externalCall(blockOf(untimedTry.getFinallyBlock()).getFirst(), "logExit");
        assertThat(booleanOf(untimedExit.getArguments().get(2))).isFalse();
        assertThat(((LongLiteralExpression) untimedExit.getArguments().get(3)).getValue()).isZero();
    }

    // --- fixture helpers for the fact-pinning tests
    // ---------------------------------------------------------

    private static final String SERVICE = "com.example.Service";

    private static KekropType prim(KekropSimpleType.SimpleTypeEnum type) {
        return new KekropSimpleTypeBuilder().withType(type).build();
    }

    private static KekropComplexType ref(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropAnnotationBuilder loggableBuilder() {
        return new KekropAnnotationBuilder(ref(Loggable.class.getName()));
    }

    private static KekropMethodParameter param(String name, KekropType type)
            throws KekropStructureException {
        return new KekropMethodParameterBuilder(name, type).build();
    }

    /** Builds a public method on {@code owner}, optionally static, carrying {@code annotation}. */
    private static KekropPlainMethod method(
            KekropPlainClass owner,
            String name,
            KekropType returnType,
            KekropAnnotation annotation,
            KekropModifier modifier,
            KekropMethodParameter... parameters)
            throws KekropStructureException {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name, new KekropReturnTypeBuilder(returnType).build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(owner)
                        .withAnnotation(annotation);
        if (modifier != null) {
            builder.withModifier(modifier);
        }
        for (KekropMethodParameter parameter : parameters) {
            builder.withParameter(parameter);
        }
        return builder.build();
    }

    /** Puts {@code methods} on a class named {@code qName}, triggers each with {@code annotation} and runs the handler. */
    private static WrappingContext weave(
            String qName, KekropAnnotation annotation, KekropPlainMethod... methods)
            throws KekropStructureException {
        KekropPlainClassBuilder classBuilder = new KekropPlainClassBuilder().withQName(qName);
        List<MethodTrigger> triggers = new ArrayList<>();
        for (KekropPlainMethod method : methods) {
            classBuilder.withMethod(method);
            triggers.add(new MethodTrigger(method, annotation));
        }
        WrappingContext ctx = new WrappingContext(classBuilder.build(), triggers);
        new LoggableHandler().handle(ctx);
        return ctx;
    }

    private static KekropPlainClass builtClass(Context ctx) throws KekropStructureException {
        return (KekropPlainClass) ctx.editClass().build();
    }

    /** The method the handler is expected to have built; a missing one fails the test right here. */
    private static KekropPlainMethod builtMethod(
            KekropPlainClass built,
            String name,
            ReadOnlyKekropFieldList<KekropMethodParameter> parameters) {
        return Objects.requireNonNull(
                built.getMethod(name, parameters), () -> "no method '" + name + "' was built");
    }

    private static List<KekropStatement> statementsOf(KekropPlainMethod method) {
        List<KekropStatement> statements = new ArrayList<>();
        for (KekropStatement statement : method.getStatementList()) {
            statements.add(statement);
        }
        return statements;
    }

    private static List<KekropStatement> blockOf(KekropStatement statement) {
        assertThat(statement).isInstanceOf(BlockStatement.class);
        List<KekropStatement> statements = new ArrayList<>();
        for (KekropStatement child : ((BlockStatement) statement).getStatements()) {
            statements.add(child);
        }
        return statements;
    }

    private static ExternalMethodInvocationExpression externalCall(
            KekropStatement statement, String methodName) {
        assertThat(statement).isInstanceOf(ExternalMethodInvocationExpression.class);
        ExternalMethodInvocationExpression call = (ExternalMethodInvocationExpression) statement;
        assertThat(call.getMethodName()).isEqualTo(methodName);
        return call;
    }

    private static List<ExternalMethodInvocationExpression> externalCalls(
            List<KekropExpression> expressions, String methodName) {
        List<ExternalMethodInvocationExpression> matches = new ArrayList<>();
        for (KekropExpression expression : expressions) {
            if (expression instanceof ExternalMethodInvocationExpression external
                    && external.getMethodName().equals(methodName)) {
                matches.add(external);
            }
        }
        return matches;
    }

    private static String levelOf(KekropExpression expression) {
        assertThat(expression).isInstanceOf(EnumLiteralExpression.class);
        return ((EnumLiteralExpression) expression).getEnumConstantName();
    }

    private static boolean booleanOf(KekropExpression expression) {
        assertThat(expression).isInstanceOf(BooleanLiteralExpression.class);
        return ((BooleanLiteralExpression) expression).getValue();
    }

    /** Returns the wrapper's single in-model invocation, the call of the relocated helper. */
    private static MethodInvocationExpression singleHelperInvocation(KekropPlainMethod wrapper) {
        List<MethodInvocationExpression> invocations = new ArrayList<>();
        for (KekropExpression expression : flattenBody(wrapper)) {
            if (expression instanceof MethodInvocationExpression invocation) {
                invocations.add(invocation);
            }
        }
        assertThat(invocations).as("in-model invocations in the wrapper's body").hasSize(1);
        return invocations.getFirst();
    }

    /** Flattens every expression reachable from a wrapper's body (statement roots plus their nested subtrees). */
    private static List<KekropExpression> flattenBody(KekropPlainMethod wrapper) {
        List<KekropExpression> roots = new ArrayList<>();
        for (KekropStatement statement : wrapper.getStatementList()) {
            collectStatementExpressions(statement, roots);
        }
        List<KekropExpression> all = new ArrayList<>();
        for (KekropExpression root : roots) {
            flattenExpression(root, all);
        }
        return all;
    }

    /** Collects the top-level expression roots carried by a statement, descending blocks and {@code try}. */
    private static void collectStatementExpressions(
            KekropStatement statement, List<KekropExpression> roots) {
        if (statement instanceof BlockStatement block) {
            for (KekropStatement child : block.getStatements()) {
                collectStatementExpressions(child, roots);
            }
        } else if (statement instanceof TryStatement tryStatement) {
            collectStatementExpressions(tryStatement.getTryBlock(), roots);
            for (CatchClause clause : tryStatement.getCatchClauses()) {
                collectStatementExpressions(clause.getBody(), roots);
            }
            KekropStatement finallyBlock = tryStatement.getFinallyBlock();
            if (finallyBlock != null) {
                collectStatementExpressions(finallyBlock, roots);
            }
        } else if (statement instanceof VariableDefinitionStatement definition) {
            // getInitializer() is @NotNull in the model: a variable definition always carries an
            // initializer.
            roots.add(definition.getInitializer());
        } else if (statement instanceof VariableAssignmentStatement assignment) {
            // The result() path assigns the helper call into the pre-declared $kekrop$ret local.
            roots.add(assignment.getValue());
        } else if (statement instanceof ReturnStatement returnStatement) {
            if (returnStatement.getExpression() != null) {
                roots.add(returnStatement.getExpression());
            }
        } else if (statement instanceof KekropExpression expression) {
            // A bare expression used as a statement (e.g. the logEntry / logExit calls).
            roots.add(expression);
        }
    }

    /** Recursively flattens an expression and its operand/argument subtrees into {@code out}. */
    private static void flattenExpression(KekropExpression expression, List<KekropExpression> out) {
        out.add(expression);
        if (expression instanceof ExternalMethodInvocationExpression external) {
            if (external.getTarget() != null) {
                flattenExpression(external.getTarget(), out);
            }
            for (KekropExpression argument : external.getArguments()) {
                flattenExpression(argument, out);
            }
        } else if (expression instanceof NewArrayExpression newArray) {
            for (KekropExpression element : newArray.getInitializers()) {
                flattenExpression(element, out);
            }
            for (KekropExpression dimension : newArray.getDimensions()) {
                flattenExpression(dimension, out);
            }
        } else if (expression instanceof CastExpression cast) {
            flattenExpression(cast.getExpression(), out);
        } else if (expression instanceof BinaryOperationExpression binary) {
            flattenExpression(binary.getLeft(), out);
            flattenExpression(binary.getRight(), out);
        } else if (expression instanceof FieldAccessorExpression fieldAccess) {
            if (fieldAccess.getTarget() != null) {
                flattenExpression(fieldAccess.getTarget(), out);
            }
        }
    }

    /**
     * Returns the callee of the wrapper's single in-model invocation — the relocated {@code <name>$original}
     * helper. The log events are {@link ExternalMethodInvocationExpression}s (no model for {@code KekropLogger}),
     * so the one {@link MethodInvocationExpression} in a wrapper's body is always the helper call.
     */
    private static KekropPlainMethod helperCall(KekropPlainMethod wrapper) {
        List<KekropPlainMethod> callees = new ArrayList<>();
        for (KekropExpression expression : flattenBody(wrapper)) {
            if (expression instanceof MethodInvocationExpression invocation) {
                callees.add((KekropPlainMethod) invocation.getMethod());
            }
        }
        assertThat(callees).as("in-model invocations in the wrapper's body").hasSize(1);
        return callees.getFirst();
    }

    /** Returns the single external call to {@code methodName} among {@code expressions}, failing otherwise. */
    private static ExternalMethodInvocationExpression singleExternalCall(
            List<KekropExpression> expressions, String methodName) {
        List<ExternalMethodInvocationExpression> matches = new ArrayList<>();
        for (KekropExpression expression : expressions) {
            if (expression instanceof ExternalMethodInvocationExpression external
                    && external.getMethodName().equals(methodName)) {
                matches.add(external);
            }
        }
        assertThat(matches).as("external calls named '%s'", methodName).hasSize(1);
        return matches.getFirst();
    }

    /**
     * Recursively collects the names of every local declared in {@code statement} — {@code var}-definition
     * locals and {@code catch}-clause parameters — descending through blocks and {@code try} statements. Used
     * to assert the wrapper's synthetic locals never reuse a user parameter's name.
     */
    private static void collectDeclaredLocalNames(KekropStatement statement, Set<String> names) {
        if (statement instanceof VariableDefinitionStatement definition) {
            names.add(definition.getLocalVariable().getName());
        } else if (statement instanceof BlockStatement block) {
            for (KekropStatement child : block.getStatements()) {
                collectDeclaredLocalNames(child, names);
            }
        } else if (statement instanceof TryStatement tryStatement) {
            collectDeclaredLocalNames(tryStatement.getTryBlock(), names);
            for (CatchClause clause : tryStatement.getCatchClauses()) {
                names.add(clause.getParameterName());
                collectDeclaredLocalNames(clause.getBody(), names);
            }
            KekropStatement finallyBlock = tryStatement.getFinallyBlock();
            if (finallyBlock != null) {
                collectDeclaredLocalNames(finallyBlock, names);
            }
        }
    }

    /**
     * Builds the class the handler edited and returns its injected {@code logger} field.
     *
     * @param ctx the context whose cached builder carries the handler's edits
     * @return the field named {@code logger}, or {@code null} when the handler injected none
     */
    private static KekropField injectedLoggerField(SingleClassContext ctx)
            throws KekropStructureException {
        KekropClass<?> built = ctx.editClass().build();
        return built.getFieldMap().get("logger");
    }

    /**
     * A {@link Context} over a single plain class that also exercises the body-wrap path: it serves a list of
     * {@link MethodTrigger}s and implements {@link #relocateBodyToHelper} against the <b>real</b> model, mirroring
     * the engine's accumulated-model semantics (the moved helper is visible through {@link #currentClass()} so the
     * handler can fetch it). The builder is cached, so both the relocation and the wrapper the handler adds via
     * {@link #editClass()} are observable when the test finally builds the class.
     */
    private static final class WrappingContext implements Context {
        @NotNull private KekropClass<?> currentClass;
        @NotNull private final List<MethodTrigger> triggers;

        /** Helper names this context was asked to relocate into — lets a test pin "guard before mutate". */
        @NotNull private final List<String> relocated = new ArrayList<>();

        private KekropPlainClassBuilder builder;

        private WrappingContext(
                @NotNull KekropPlainClass currentClass, @NotNull List<MethodTrigger> triggers) {
            this.currentClass = currentClass;
            this.triggers = triggers;
        }

        @NotNull
        @Override
        public KekropClass<?> currentClass() {
            return currentClass;
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editClass() {
            if (builder == null) {
                builder = (KekropPlainClassBuilder) currentClass.createBuilder();
            }
            return builder;
        }

        @NotNull
        @Override
        public KekropClass<?> neighbor(@NotNull String qName) {
            throw new UnsupportedOperationException("WrappingContext resolves no neighbors");
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editNeighbor(@NotNull String qName) {
            throw new UnsupportedOperationException("WrappingContext resolves no neighbors");
        }

        @NotNull
        @Override
        public KekropPlainClassBuilder createClass(@NotNull String qName) {
            throw new UnsupportedOperationException("WrappingContext creates no classes");
        }

        @NotNull
        @Override
        public List<MethodTrigger> triggeringMethods() {
            return triggers;
        }

        @Override
        public void relocateBodyToHelper(
                @NotNull KekropPlainMethod method, @NotNull String helperName) {
            relocated.add(helperName);
            // Mirror ClassWorld.relocateBodyToHelper on the real model: move the method verbatim
            // under a new
            // name (copy constructor carries params/modifiers/annotations/body; only name + return
            // type are
            // re-seeded), then refresh the read-side snapshot so
            // currentClass().getMethod(helperName, ...) hits.
            KekropPlainMethod helper =
                    new KekropPlainMethodBuilder(method)
                            .withName(helperName)
                            .withReturnType(method.getReturnType())
                            .build();
            KekropPlainClassBuilder plainBuilder = (KekropPlainClassBuilder) editClass();
            plainBuilder.withoutMethod(method);
            plainBuilder.withMethod(helper);
            currentClass = plainBuilder.build();
        }
    }
}
