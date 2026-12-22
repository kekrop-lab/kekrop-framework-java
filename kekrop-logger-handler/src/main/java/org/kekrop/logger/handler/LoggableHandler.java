package org.kekrop.logger.handler;

import com.google.auto.service.AutoService;
import java.lang.annotation.Annotation;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.logger.KekropLogger;
import org.kekrop.logger.LogLevel;
import org.kekrop.logger.Loggable;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.annotation.parameter.map.ReadOnlyKekropAnnotationParameterMap;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.cast.CastExpressionBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.char_.CharLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.class_.ClassLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.enum_.EnumLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.float_.FloatLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.newarr.NewArrayExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReferenceBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializerBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder;
import org.kekrop.model.ast.statement.try_.TryStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.throwable.KekropThrowable;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.list.KekropTypeList;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;

@AutoService(Handler.class)
public class LoggableHandler implements Handler {

    private static final KekropComplexType loggerType =
            new KekropComplexTypeBuilder().withQName(KekropLogger.class.getName()).build();

    // Shared, immutable helper types for the woven wrapper's synthetic references.
    private static final KekropComplexType systemType =
            new KekropComplexTypeBuilder().withQName("java.lang.System").build();
    private static final KekropComplexType stringType =
            new KekropComplexTypeBuilder().withQName("java.lang.String").build();
    private static final KekropComplexType objectType =
            new KekropComplexTypeBuilder().withQName("java.lang.Object").build();
    private static final KekropComplexType throwableType =
            new KekropComplexTypeBuilder().withQName("java.lang.Throwable").build();
    private static final KekropComplexType logLevelType =
            new KekropComplexTypeBuilder().withQName(LogLevel.class.getName()).build();
    private static final KekropType longType =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.LONG).build();
    private static final KekropType voidType =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.VOID).build();
    // String[] and Object[] are the declared parameter types of KekropLogger.logEntry(...); the
    // write side
    // builds the call's descriptor from these declared types, so a null argument (args() off) still
    // lands
    // on the correct array-typed slot.
    private static final KekropType stringArrayType =
            new KekropArrayTypeBuilder().withType(stringType).build();
    private static final KekropType objectArrayType =
            new KekropArrayTypeBuilder().withType(objectType).build();
    private static final KekropType booleanType =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.BOOLEAN).build();
    private static final KekropReturnType longReturnType =
            new KekropReturnTypeBuilder(longType).build();
    private static final KekropReturnType voidReturnType =
            new KekropReturnTypeBuilder(voidType).build();

    // Names of the synthetic locals the woven wrapper declares, under a reserved "$kekrop$" prefix
    // (LOGGER-HANDLER-WRAPPER-10, LOGGER-HANDLER-WRAPPER-11).
    private static final String DURATION_START_LOCAL = "$kekrop$startTime";
    private static final String RESULT_LOCAL = "$kekrop$ret";
    private static final String CAUGHT_LOCAL = "$kekrop$t";

    /**
     * Returns the annotation type this handler owns: {@link Loggable} (LOGGER-HANDLER-DISCOVERY-1).
     *
     * @return the owned annotation type, never {@code null}
     */
    @Override
    public @NotNull Class<? extends Annotation> handles() {
        return Loggable.class;
    }

    /**
     * Returns the annotation types whose handlers must run before this one: none
     * (LOGGER-HANDLER-DISCOVERY-1).
     *
     * @return the relative-order targets, never {@code null}; empty here
     */
    // Intentional SPI override carrying only Javadoc for the Handler contract.
    @SuppressWarnings("EmptyMethod")
    @Override
    public @NotNull Set<Class<? extends Annotation>> after() {
        return Handler.super.after();
    }

    /**
     * Injects the {@code logger} field and its static initializer into a plain class and wraps every
     * {@code @Loggable} method (LOGGER-HANDLER-FIELD-1, LOGGER-HANDLER-WRAPPER-1).
     *
     * @param ctx the mediator giving access to the class model and its builder, never {@code null}
     * @throws IllegalStateException for a class that already declares a field named {@code logger} or a
     *                               static initializer, and for an abstract or native {@code @Loggable}
     *                               method (LOGGER-HANDLER-FIELD-8, LOGGER-HANDLER-FIELD-9,
     *                               LOGGER-HANDLER-REJECTION-1)
     */
    @Override
    public void handle(@NotNull Context ctx) {
        KekropClassBuilder<?, ?, ?> builder = ctx.editClass();
        if (!(builder instanceof KekropPlainClassBuilder plainBuilder)) {
            // skip non-plain methods
            return;
        }
        // The class currently being woven. It owns the injected static `logger` field, so every
        // static
        // access of that field (Owner.logger) must be qualified by a StaticClassReference to this
        // type;
        // it also names the Foo.class literal passed to getLogger(...).
        KekropComplexType ownerType =
                new KekropComplexTypeBuilder().withQName(ctx.currentClass().getQName()).build();
        // KekropLogger.getLogger(Foo.class) — the value the injected field is initialized with. It
        // is built
        // once here and consumed by exactly ONE owner: the generated <clinit> below (see the field
        // comment).
        KekropExpression loggerInitExpression =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(loggerType)
                        .withMethodName("getLogger")
                        .withReturnType(new KekropReturnTypeBuilder(loggerType).build())
                        .withParameterType(
                                new KekropComplexTypeBuilder().withQName("java.lang.Class").build())
                        .withArgument(
                                new ClassLiteralExpressionBuilder().withType(ownerType).build())
                        .build();
        // private static final KekropLogger logger;   declared without an initial value: the
        // generated
        // <clinit> below is its only initializer (LOGGER-HANDLER-FIELD-2, LOGGER-HANDLER-FIELD-3).
        KekropClassField loggerField =
                new KekropClassFieldBuilder()
                        .withName("logger")
                        .withModifier(KekropModifier.STATIC)
                        .withModifier(KekropModifier.FINAL)
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(loggerType)
                        .build();

        // A pre-existing field named "logger" is rejected before any mutation, with a diagnostic
        // naming
        // @Loggable and the class (LOGGER-HANDLER-FIELD-8).
        if (plainBuilder.getFieldMap().containsKey("logger")) {
            throw new IllegalStateException(
                    "@Loggable cannot weave class "
                            + ctx.currentClass().getQName()
                            + ": it already declares a field named 'logger', which collides with the static "
                            + "logger field @Loggable injects. Rename the existing field.");
        }

        // Inject the static logger field into the plain-class builder.
        plainBuilder.withField(loggerField);

        // Initialize the field through a generated static initializer: `logger =
        // KekropLogger.getLogger(Owner.class);`
        // (LOGGER-HANDLER-FIELD-2). A static-field assignment lowers to putstatic, legal against a
        // final field
        // because it is emitted from <clinit>. A class that already has a static initializer is
        // rejected
        // (LOGGER-HANDLER-FIELD-9).
        if (!plainBuilder.getStaticInitializerList().isEmpty()) {
            throw new IllegalStateException(
                    "@Loggable cannot weave class "
                            + ctx.currentClass().getQName()
                            + ": it already declares a static initializer, but the injected 'logger' field must be "
                            + "initialized from <clinit> and a class may hold only one. Weaving a class that already "
                            + "declares a static initializer is not yet supported.");
        }
        // The model's <clinit> contract demands exactly PUBLIC plus STATIC; kekrop-bytecode emits
        // it as ACC_STATIC only.
        KekropStaticInitializer loggerStaticInitializer =
                new KekropStaticInitializerBuilder()
                        .withOwnClass(ctx.currentClass())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new VariableAssignmentStatementBuilder()
                                        .withTarget(loggerReceiver(ownerType, loggerField))
                                        .withValue(loggerInitExpression)
                                        .build())
                        .build();
        plainBuilder.withStaticInitializer(loggerStaticInitializer);

        /*
         * foo(args){body} --> private foo$original(args){body}, plus a wrapper foo(args){ entry log; timer;
         * try { helper } finally { exit log } } (LOGGER-HANDLER-WRAPPER-3), or, for result() on a non-void
         * method, try/catch-rethrow with the normal-exit log and the return after the try
         * (LOGGER-HANDLER-WRAPPER-5).
         */
        for (MethodTrigger methodTrigger : ctx.triggeringMethods()) {
            KekropPlainMethod target = methodTrigger.method();
            ReadOnlyKekropModifierList targetModifiers = target.getModifierList();

            // Fail-fast before any mutation: a body-less (abstract or native) method has no body to
            // relocate
            // (LOGGER-HANDLER-REJECTION-1, LOGGER-HANDLER-REJECTION-2, LOGGER-HANDLER-REJECTION-4).
            if (targetModifiers.contains(KekropModifier.ABSTRACT)
                    || targetModifiers.contains(KekropModifier.NATIVE)) {
                throw new IllegalStateException(
                        "@Loggable cannot wrap "
                                + ctx.currentClass().getQName()
                                + "."
                                + target.getName()
                                + ": the method has no body (it is declared "
                                + (targetModifiers.contains(KekropModifier.ABSTRACT)
                                        ? "abstract"
                                        : "native")
                                + "), and body-wrap by delegation requires a body to relocate into '"
                                + target.getName()
                                + "$original'. Remove @Loggable from it.");
            }

            // Read the @Loggable configuration off the triggering annotation (defaults per the
            // contract).
            ReadOnlyKekropAnnotationParameterMap annotationValues =
                    methodTrigger.annotation().getValues();
            boolean logArgs = readBoolean(annotationValues, "args", false);
            boolean logDuration = readBoolean(annotationValues, "duration", true);
            boolean logResult = readBoolean(annotationValues, "result", false);
            String levelConstant = readLevel(annotationValues);

            // Move foo(args){body} verbatim into foo$original(args){body}, freeing the original
            // name.
            String helperName = target.getName() + "$original";
            ctx.relocateBodyToHelper(target, helperName);

            // Fetch the relocated helper from the (now edited) model so the wrapper can call it
            // directly.
            KekropMethod relocated =
                    ctx.currentClass().getMethod(helperName, target.getParameterList());
            if (!(relocated instanceof KekropPlainMethod relocatedHelper)) {
                // Unreachable by construction: relocateBodyToHelper has just added this exact plain
                // helper.
                throw new IllegalStateException("Relocated helper method not found: " + helperName);
            }

            // Narrow the helper to PRIVATE so that @Loggable does not widen the woven class's
            // published API
            // (LOGGER-HANDLER-HELPER-1). The model has no in-place mutator for a built method, so
            // the helper is
            // rebuilt through the copy constructor and swapped in by equality (name + parameters);
            // the access
            // level is not part of the descriptor, so the engine's recorded remap key stays valid.
            KekropPlainMethod helper =
                    new KekropPlainMethodBuilder(relocatedHelper)
                            .withName(helperName)
                            .withReturnType(relocatedHelper.getReturnType())
                            .withAccessLevel(AccessLevel.PRIVATE)
                            .build();
            plainBuilder.withoutMethod(relocatedHelper);
            plainBuilder.withMethod(helper);

            KekropType returnType = target.getReturnType().getType();
            boolean isVoid =
                    returnType instanceof KekropSimpleType simpleType
                            && simpleType.is(KekropSimpleType.SimpleTypeEnum.VOID);
            boolean logReturn = logResult && !isVoid;

            // Owner.foo() — compile-time label: current class simple name + "." + method name +
            // "()".
            String qName = ctx.currentClass().getQName();
            int lastSeparator = Math.max(qName.lastIndexOf('.'), qName.lastIndexOf('$'));
            String label =
                    (lastSeparator >= 0 ? qName.substring(lastSeparator + 1) : qName)
                            + "."
                            + target.getName()
                            + "()";

            // Build the delegating wrapper with the original method's public shape but not its
            // opaque body and
            // not @Loggable, which belongs to the user body now in the helper
            // (LOGGER-HANDLER-WRAPPER-1,
            // LOGGER-HANDLER-WRAPPER-2). The copy constructor would carry @Loggable across, so the
            // wrapper is
            // built field by field.
            KekropPlainMethodBuilder newMethodBuilder =
                    new KekropPlainMethodBuilder()
                            .withName(target.getName())
                            .withReturnType(target.getReturnType())
                            .withAccessLevel(targetModifiers.getAccessLevel())
                            .withModifiers(targetModifiers)
                            .withOwnClass(target.getOwnClass());
            for (KekropMethodParameter parameter : target.getParameterList()) {
                newMethodBuilder.withParameter(parameter);
            }
            for (KekropTypeParameter typeParameter : target.getTypeParameterList()) {
                newMethodBuilder.withTypeParameter(typeParameter);
            }
            for (KekropThrowable throwable : target.getThrowableList()) {
                newMethodBuilder.withThrowable(throwable);
            }
            for (KekropAnnotation annotation : target.getAnnotationMap().values()) {
                if (!annotation.getType().getName().equals(Loggable.class.getName())) {
                    newMethodBuilder.withAnnotation(annotation);
                }
            }
            KekropStatementList body = KekropStatementList.of();

            // logger.logEntry(LEVEL, "Owner.foo()", <argNames|null>, <argValues|null>);   (entry —
            // always logged).
            // Message assembly happens at runtime inside KekropLogger (LOGGER-HANDLER-CALLS-2).
            body.add(logEntryCall(ownerType, loggerField, levelConstant, label, logArgs, target));

            // long startTime = System.nanoTime();   (only if duration()). Emitted after the entry
            // log, so it
            // times the call and not the logging (LOGGER-HANDLER-WRAPPER-8,
            // LOGGER-HANDLER-WRAPPER-9).
            KekropLocalVariable startTime = null;
            if (logDuration) {
                startTime = new KekropLocalVariableBuilder(DURATION_START_LOCAL, longType).build();
                body.add(
                        new VariableDefinitionStatementBuilder()
                                .withLocalVariable(startTime)
                                .withInitializer(nanoTimeCall())
                                .build());
            }

            // this.foo$original(p1, p2)   (instance) / Owner.foo$original(p1, p2)   (static)
            MethodInvocationExpressionBuilder helperCallBuilder =
                    new MethodInvocationExpressionBuilder()
                            .withMethod(helper)
                            .withTarget(
                                    target.isStatic() ? null : new ThisExpressionBuilder().build());
            for (KekropMethodParameter parameter : target.getParameterList()) {
                helperCallBuilder.withArgument(
                        new MethodParameterReferenceExpressionBuilder()
                                .withMethodParameter(parameter)
                                .build());
            }
            KekropExpression helperCall = helperCallBuilder.build();

            if (logReturn) {
                // result() on a non-void method: try/catch-rethrow, with the result local declared
                // before the
                // try and the normal-exit log and the return after it, outside the protected range
                // (LOGGER-HANDLER-WRAPPER-5, LOGGER-HANDLER-WRAPPER-7).
                KekropLocalVariable resultVar =
                        new KekropLocalVariableBuilder(RESULT_LOCAL, returnType).build();
                KekropLocalVariable caught =
                        new KekropLocalVariableBuilder(CAUGHT_LOCAL, throwableType).build();

                // <returnType> ret = <type default>;   (declared outside the try so the exit log
                // can read it)
                body.add(
                        new VariableDefinitionStatementBuilder()
                                .withLocalVariable(resultVar)
                                .withInitializer(defaultValue(returnType))
                                .build());

                BlockStatementBuilder tryBlock = new BlockStatementBuilder();
                // ret = foo$original(p1, p2);   (the ONLY statement in the protected range)
                tryBlock.withStatement(
                        new VariableAssignmentStatementBuilder()
                                .withTarget(
                                        new LocalVariableReferenceExpressionBuilder()
                                                .withLocalVariable(resultVar)
                                                .build())
                                .withValue(helperCall)
                                .build());

                BlockStatementBuilder catchBlock = new BlockStatementBuilder();
                // logger.logExit(LEVEL, "Owner.foo()", <logDuration>, <elapsedNanos|0L>, false,
                // null);   (exceptional exit — NO Returned)
                catchBlock.withStatement(
                        logExitCall(
                                ownerType,
                                loggerField,
                                levelConstant,
                                label,
                                startTime,
                                null,
                                returnType));
                // throw t;   (rethrow the caught Throwable unchanged)
                catchBlock.withStatement(
                        new ThrowStatementBuilder()
                                .withExpression(
                                        new LocalVariableReferenceExpressionBuilder()
                                                .withLocalVariable(caught)
                                                .build())
                                .build());

                // try { ret = <invoke>; } catch (Throwable t) { <exceptional exit log>; throw t; }
                body.add(
                        new TryStatementBuilder()
                                .withTryBlock(tryBlock.build())
                                .withCatchClause(
                                        KekropTypeList.of(throwableType),
                                        CAUGHT_LOCAL,
                                        catchBlock.build())
                                .build());

                // logger.logExit(LEVEL, "Owner.foo()", <logDuration>, <elapsedNanos|0L>, true,
                // box(ret));
                // (normal exit — outside the protected range)
                body.add(
                        logExitCall(
                                ownerType,
                                loggerField,
                                levelConstant,
                                label,
                                startTime,
                                new LocalVariableReferenceExpressionBuilder()
                                        .withLocalVariable(resultVar)
                                        .build(),
                                returnType));
                // return ret;
                body.add(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        new LocalVariableReferenceExpressionBuilder()
                                                .withLocalVariable(resultVar)
                                                .build())
                                .build());
            } else {
                // void, or non-void without result(): try/finally is sufficient — the finally fires
                // on both
                // the normal and the exception exit, logging the duration on both, and never claims
                // a return value.
                BlockStatementBuilder tryBlock = new BlockStatementBuilder();
                if (isVoid) {
                    // foo$original(p1, p2);   (void: bare invocation, no return value)
                    tryBlock.withStatement(helperCall);
                } else {
                    // return foo$original(p1, p2);   (non-void: return the result directly)
                    tryBlock.withStatement(
                            new ReturnStatementBuilder().withExpression(helperCall).build());
                }

                // finally { logger.logExit(LEVEL, "Owner.foo()", <logDuration>, <elapsedNanos|0L>,
                // false, null); }
                BlockStatementBuilder finallyBlock = new BlockStatementBuilder();
                finallyBlock.withStatement(
                        logExitCall(
                                ownerType,
                                loggerField,
                                levelConstant,
                                label,
                                startTime,
                                null,
                                returnType));

                // try { <invoke> } finally { <exit log> }
                body.add(
                        new TryStatementBuilder()
                                .withTryBlock(tryBlock.build())
                                .withFinallyBlock(finallyBlock.build())
                                .build());

                // return;   (a void wrapper falls through the try/finally and needs an explicit
                // return)
                if (isVoid) {
                    body.add(new ReturnStatementBuilder().build());
                }
            }

            newMethodBuilder.withBody(body);
            plainBuilder.withMethod(newMethodBuilder.build());
        }
    }

    /**
     * Builds the always-logged entry call {@code Owner.logger.logEntry(LEVEL, "Owner.foo()", argNames, argValues)}
     * (LOGGER-HANDLER-CALLS-1, LOGGER-HANDLER-ARGUMENTS-1, LOGGER-HANDLER-ARGUMENTS-2).
     */
    @NotNull
    private static KekropExpression logEntryCall(
            @NotNull KekropComplexType ownerType,
            @NotNull KekropClassField loggerField,
            @NotNull String levelConstant,
            @NotNull String label,
            boolean logArgs,
            @NotNull KekropPlainMethod target) {
        KekropExpression argNames;
        KekropExpression argValues;
        if (logArgs) {
            argNames = nameArray(target);
            argValues = valueArray(target);
        } else {
            // args() off: pass null, null — logEntry then omits the " Args: [...]" suffix.
            argNames = new NullExpressionBuilder().build();
            argValues = new NullExpressionBuilder().build();
        }
        // Owner.logger.logEntry(LEVEL, "Owner.foo()", <argNames>, <argValues>)
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(loggerReceiver(ownerType, loggerField))
                .withOwnerType(loggerType)
                .withMethodName("logEntry")
                .withReturnType(voidReturnType)
                .withParameterType(logLevelType)
                .withParameterType(stringType)
                .withParameterType(stringArrayType)
                .withParameterType(objectArrayType)
                .withArgument(level(levelConstant))
                .withArgument(str(label))
                .withArgument(argNames)
                .withArgument(argValues)
                .build();
    }

    /**
     * Builds the always-logged exit call
     * {@code Owner.logger.logExit(LEVEL, "Owner.foo()", logDuration, elapsedNanos, hasResult, result)}
     * (LOGGER-HANDLER-CALLS-1, LOGGER-HANDLER-CALLS-3).
     *
     * @param startTime  the duration-timer local, or {@code null} when {@code duration()} is off
     * @param result     the (already-built) return-value reference to log, or {@code null} for no result
     * @param returnType the wrapped method's return type — decides whether {@code result} must be boxed to {@code Object}
     */
    @NotNull
    private static KekropExpression logExitCall(
            @NotNull KekropComplexType ownerType,
            @NotNull KekropClassField loggerField,
            @NotNull String levelConstant,
            @NotNull String label,
            @Nullable KekropLocalVariable startTime,
            @Nullable KekropExpression result,
            @NotNull KekropType returnType) {
        boolean logDuration = startTime != null;
        boolean hasResult = result != null;
        // System.nanoTime() - startTime   (only when duration()); else the literal 0L.
        KekropExpression elapsed =
                logDuration
                        ? new BinaryOperationExpressionBuilder()
                                .withLeft(nanoTimeCall())
                                .withOperator(BinaryOperator.MINUS)
                                .withRight(
                                        new LocalVariableReferenceExpressionBuilder()
                                                .withLocalVariable(startTime)
                                                .build())
                                .build()
                        : new LongLiteralExpressionBuilder().withValue(0L).build();
        KekropExpression resultArgument =
                hasResult
                        ? boxIfPrimitive(result, returnType)
                        : new NullExpressionBuilder().build();
        // Owner.logger.logExit(LEVEL, "Owner.foo()", <logDuration>, <elapsed>, <hasResult>,
        // <result>)
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(loggerReceiver(ownerType, loggerField))
                .withOwnerType(loggerType)
                .withMethodName("logExit")
                .withReturnType(voidReturnType)
                .withParameterType(logLevelType)
                .withParameterType(stringType)
                .withParameterType(booleanType)
                .withParameterType(longType)
                .withParameterType(booleanType)
                .withParameterType(objectType)
                .withArgument(level(levelConstant))
                .withArgument(str(label))
                .withArgument(new BooleanLiteralExpressionBuilder().withValue(logDuration).build())
                .withArgument(elapsed)
                .withArgument(new BooleanLiteralExpressionBuilder().withValue(hasResult).build())
                .withArgument(resultArgument)
                .build();
    }

    /**
     * Builds the {@code String[]} of the wrapped method's parameter names, in declaration order
     * (LOGGER-HANDLER-ARGUMENTS-1, LOGGER-HANDLER-ARGUMENTS-3).
     */
    @NotNull
    private static KekropExpression nameArray(@NotNull KekropPlainMethod target) {
        NewArrayExpressionBuilder builder = new NewArrayExpressionBuilder().withType(stringType);
        if (target.getParameterList().isEmpty()) {
            return builder.withDimension(intZero()).build();
        }
        for (KekropMethodParameter parameter : target.getParameterList()) {
            builder.withInitializer(str(parameter.getName()));
        }
        return builder.build();
    }

    /**
     * Builds the {@code Object[]} of the wrapped method's parameter values, in declaration order, each
     * primitive boxed to {@code Object} (LOGGER-HANDLER-ARGUMENTS-1, LOGGER-HANDLER-ARGUMENTS-3).
     */
    @NotNull
    private static KekropExpression valueArray(@NotNull KekropPlainMethod target) {
        NewArrayExpressionBuilder builder = new NewArrayExpressionBuilder().withType(objectType);
        if (target.getParameterList().isEmpty()) {
            return builder.withDimension(intZero()).build();
        }
        for (KekropMethodParameter parameter : target.getParameterList()) {
            KekropExpression reference =
                    new MethodParameterReferenceExpressionBuilder()
                            .withMethodParameter(parameter)
                            .build();
            builder.withInitializer(boxIfPrimitive(reference, parameter.getType()));
        }
        return builder.build();
    }

    /**
     * Wraps {@code value} in an {@code (Object)} cast when its {@code type} is a primitive, so kekrop-bytecode boxes
     * it ({@code Wrapper.valueOf}) before it lands in an {@code Object}-typed slot; a reference value is returned
     * unchanged. This is required because kekrop-bytecode emits invocation/array-store arguments verbatim (no implicit
     * boxing), so a raw primitive in an {@code Object} slot would be invalid bytecode.
     */
    @NotNull
    private static KekropExpression boxIfPrimitive(
            @NotNull KekropExpression value, @NotNull KekropType type) {
        if (type instanceof KekropSimpleType) {
            return new CastExpressionBuilder().withType(objectType).withExpression(value).build();
        }
        return value;
    }

    /**
     * Builds the field-access receiver {@code Owner.logger} for a call on the injected static {@code logger}
     * field. Because {@code logger} is a {@code static} field the access MUST be qualified by a
     * {@link StaticClassReferenceBuilder} to its owner class ({@code ownerType}); the write side rejects a
     * static field access with no class reference.
     */
    @NotNull
    private static KekropExpression loggerReceiver(
            @NotNull KekropComplexType ownerType, @NotNull KekropClassField loggerField) {
        return new FieldAccessorExpressionBuilder()
                .withTarget(new StaticClassReferenceBuilder().withType(ownerType).build())
                .withField(loggerField)
                .build();
    }

    /**
     * Builds the {@code LogLevel.<constant>} enum-literal argument shared by the entry and exit calls.
     */
    @NotNull
    private static KekropExpression level(@NotNull String levelConstant) {
        return new EnumLiteralExpressionBuilder()
                .withEnumType(logLevelType)
                .withEnumConstantName(levelConstant)
                .build();
    }

    /**
     * Builds the {@code int} literal {@code 0}, used as the single dimension of an empty parameter array.
     */
    @NotNull
    private static KekropExpression intZero() {
        return new IntLiteralExpressionBuilder().withValue(0).build();
    }

    /**
     * Builds the JLS default value for {@code type} — {@code 0}/{@code 0L}/{@code 0.0f}/{@code 0.0d}/
     * {@code false}/{@code '\0'} for a primitive, {@code null} for a reference.
     * <p>
     * Seed of the {@code result()} path's {@code $kekrop$ret} local, which keeps it definitely assigned
     * (LOGGER-HANDLER-WRAPPER-6, LOGGER-HANDLER-WRAPPER-7).
     * <p>
     * {@code void} is unreachable here: the caller emits this path only for a non-void return type.
     */
    @NotNull
    private static KekropExpression defaultValue(@NotNull KekropType type) {
        if (!(type instanceof KekropSimpleType simpleType)) {
            return new NullExpressionBuilder().build();
        }
        if (simpleType.is(KekropSimpleType.SimpleTypeEnum.LONG)) {
            return new LongLiteralExpressionBuilder().withValue(0L).build();
        }
        if (simpleType.is(KekropSimpleType.SimpleTypeEnum.FLOAT)) {
            return new FloatLiteralExpressionBuilder().withValue(0.0f).build();
        }
        if (simpleType.is(KekropSimpleType.SimpleTypeEnum.DOUBLE)) {
            return new DoubleLiteralExpressionBuilder().withValue(0.0d).build();
        }
        if (simpleType.is(KekropSimpleType.SimpleTypeEnum.BOOLEAN)) {
            return new BooleanLiteralExpressionBuilder().withValue(false).build();
        }
        if (simpleType.is(KekropSimpleType.SimpleTypeEnum.CHAR)) {
            return new CharLiteralExpressionBuilder().withValue('\0').build();
        }
        // int / byte / short — all int-category, sharing the int literal 0 as their default.
        return new IntLiteralExpressionBuilder().withValue(0).build();
    }

    /**
     * Builds {@code System.nanoTime()} — a static, no-argument external call returning {@code long}.
     */
    @NotNull
    private static KekropExpression nanoTimeCall() {
        // System.nanoTime()
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(systemType)
                .withMethodName("nanoTime")
                .withReturnType(longReturnType)
                .build();
    }

    /**
     * Builds a {@link org.kekrop.model.ast.expression.literal.string_.StringLiteralExpression}.
     */
    @NotNull
    private static KekropExpression str(@NotNull String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
    }

    /**
     * Reads a boolean annotation parameter by name, falling back to {@code defaultValue} when the
     * parameter was left at its default (absent from the stored value map).
     */
    private static boolean readBoolean(
            @NotNull ReadOnlyKekropAnnotationParameterMap values,
            @NotNull String key,
            boolean defaultValue) {
        KekropAnnotationParameter parameter = values.get(key);
        return parameter == null ? defaultValue : parameter.getBooleanValue();
    }

    /**
     * Reads the {@code level} enum-constant name, falling back to {@link LogLevel#INFO} when the
     * parameter was left at its default (absent from the stored value map).
     */
    @NotNull
    private static String readLevel(@NotNull ReadOnlyKekropAnnotationParameterMap values) {
        KekropAnnotationParameter parameter = values.get("level");
        return parameter == null
                ? LogLevel.INFO.name()
                : parameter.getEnumConstant().getConstantName();
    }
}
