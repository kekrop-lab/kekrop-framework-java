package org.kekrop.scheduler.handler;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.scheduler.KekropJobBuilder;
import org.kekrop.scheduler.KekropJobRegistrar;

/**
 * Generates the job registrar of one class holding {@code @Every} methods (SCHEDULER-HANDLER-REGISTRAR-1 to -5).
 *
 * <p>Two kinds of class come out, all in the declaring class's own package so that a package-private
 * method is reachable (SCHEDULER-HANDLER-VALIDATION-5) and all named from the declaring class's binary name,
 * {@code $} separator included, so two declaring classes never collide (SCHEDULER-HANDLER-REGISTRAR-2):
 * <ul>
 *   <li>{@code <Declaring>$KekropJobRegistrar}: the one public registrar. It implements
 *       {@link KekropJobRegistrar} <b>directly</b>, because the build plugin's scan reads only a class's own
 *       declared interfaces, and its {@code register} calls
 *       {@code KekropJobBuilder#job(id, days, hours, minutes, atHour, atMinute, runnable)} once per method;</li>
 *   <li>{@code <Declaring>$KekropJobRegistrar$Job<N>}: one tiny package-private {@link Runnable} per method
 *       whose {@code run} is a direct static call. The model has no lambda or method-reference lowering, and a
 *       class per job keeps the registrar free of per-instance state.</li>
 * </ul>
 * The declaring class itself is never touched or instantiated.
 */
final class JobRegistrarGenerator {

    /** Simple-name suffix of the registrar, appended to the declaring class's binary name. */
    static final String REGISTRAR_SUFFIX = "$KekropJobRegistrar";

    /** Simple-name infix of a job's Runnable, appended to the registrar's name with the job's index. */
    static final String JOB_INFIX = "$Job";

    private static final KekropComplexType REGISTRAR_TYPE =
            complexType(KekropJobRegistrar.class.getName());
    private static final KekropComplexType JOB_BUILDER_TYPE =
            complexType(KekropJobBuilder.class.getName());
    private static final KekropComplexType RUNNABLE_TYPE = complexType(Runnable.class.getName());
    private static final KekropComplexType STRING_TYPE = complexType(String.class.getName());
    private static final KekropType INT_TYPE =
            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    private static final KekropType VOID_TYPE =
            new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build();

    private JobRegistrarGenerator() {
        // Static utility: no state to hold.
        throw new AssertionError("JobRegistrarGenerator is not instantiable");
    }

    /**
     * Returns the binary name of the registrar generated for {@code declaringQName}.
     *
     * @param declaringQName the declaring class's binary name, never {@code null}
     * @return the registrar's binary name, never {@code null}
     */
    @NotNull
    static String registrarQName(@NotNull String declaringQName) {
        return declaringQName + REGISTRAR_SUFFIX;
    }

    /**
     * Creates the registrar and its job classes through {@code ctx}.
     *
     * @param ctx            the run's mediator, never {@code null}
     * @param declaringQName the declaring class's binary name, never {@code null}
     * @param jobs           the validated jobs, in declaration order, at least one
     * @throws org.kekrop.engine.EngineException if a class with one of the generated names already exists
     */
    static void generate(
            @NotNull Context ctx, @NotNull String declaringQName, @NotNull List<JobSpec> jobs) {
        String registrarQName = registrarQName(declaringQName);
        for (int index = 0; index < jobs.size(); index++) {
            buildJobClass(
                    ctx.createClass(jobQName(registrarQName, index)),
                    declaringQName,
                    jobs.get(index));
        }
        buildRegistrarClass(ctx.createClass(registrarQName), registrarQName, jobs);
    }

    @NotNull
    private static String jobQName(@NotNull String registrarQName, int index) {
        return registrarQName + JOB_INFIX + index;
    }

    private static void buildRegistrarClass(
            @NotNull KekropPlainClassBuilder builder,
            @NotNull String registrarQName,
            @NotNull List<JobSpec> jobs) {
        builder.withAccessLevel(AccessLevel.PUBLIC);
        builder.withModifier(KekropModifier.FINAL);
        // Implemented DIRECTLY: the plugin's scan sees only a class's own declared interfaces, and
        // ServiceLoader needs a public non-abstract class with a public no-argument constructor.
        builder.withInterface(REGISTRAR_TYPE);
        KekropPlainClass snapshot = builder.build();

        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());

        KekropMethodParameter jobsParam =
                new KekropMethodParameterBuilder("jobs", JOB_BUILDER_TYPE).build();
        KekropPlainMethodBuilder register =
                new KekropPlainMethodBuilder("register")
                        .withReturnType(VOID_TYPE)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot)
                        .withParameter(jobsParam);
        for (int index = 0; index < jobs.size(); index++) {
            JobSpec job = jobs.get(index);
            // jobs.job(id, days, hours, minutes, atHour, atMinute, new Job<N>()); the returned
            // builder is
            // dropped, each call stands alone.
            register.withStatement(
                    new ExternalMethodInvocationExpressionBuilder()
                            .withTarget(
                                    new MethodParameterReferenceExpressionBuilder()
                                            .withMethodParameter(jobsParam)
                                            .build())
                            .withOwnerType(JOB_BUILDER_TYPE)
                            .withMethodName("job")
                            .withReturnType(new KekropReturnTypeBuilder(JOB_BUILDER_TYPE).build())
                            .withParameterType(STRING_TYPE)
                            .withParameterType(INT_TYPE)
                            .withParameterType(INT_TYPE)
                            .withParameterType(INT_TYPE)
                            .withParameterType(INT_TYPE)
                            .withParameterType(INT_TYPE)
                            .withParameterType(RUNNABLE_TYPE)
                            .withArgument(
                                    new StringLiteralExpressionBuilder()
                                            .withValue(job.jobId())
                                            .build())
                            .withArgument(intLiteral(job.days()))
                            .withArgument(intLiteral(job.hours()))
                            .withArgument(intLiteral(job.minutes()))
                            .withArgument(intLiteral(job.atHour()))
                            .withArgument(intLiteral(job.atMinute()))
                            .withArgument(
                                    new NewExpressionBuilder()
                                            .withType(complexType(jobQName(registrarQName, index)))
                                            .build())
                            .build());
        }
        builder.withMethod(register.build());
    }

    private static void buildJobClass(
            @NotNull KekropPlainClassBuilder builder,
            @NotNull String declaringQName,
            @NotNull JobSpec job) {
        // Package-private: only the registrar next to it instantiates it, so it adds nothing to the
        // application's public surface.
        builder.withAccessLevel(AccessLevel.PACKAGE_PRIVATE);
        builder.withModifier(KekropModifier.FINAL);
        builder.withInterface(RUNNABLE_TYPE);
        KekropPlainClass snapshot = builder.build();

        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PACKAGE_PRIVATE)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());

        // Declaring.method(): a direct static call, no reflection and no instance (REGISTRAR-5).
        KekropExpression call =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(complexType(declaringQName))
                        .withMethodName(job.methodName())
                        .withReturnType(new KekropReturnTypeBuilder(VOID_TYPE).build())
                        .build();
        builder.withMethod(
                new KekropPlainMethodBuilder("run")
                        .withReturnType(VOID_TYPE)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot)
                        .withStatement(call)
                        .build());
    }

    @NotNull
    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    @NotNull
    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }
}
