package org.kekrop.reference.handler;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.class_.ClassLiteralExpressionBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.reference.ReferenceRegistration;

/**
 * Builds the body of one generated {@link ReferenceRegistration}: the tiny brand-new class that names one
 * {@code @ReferenceData} enum for {@code References} to discover (REFERENCE-HANDLER-GENERATION-2,
 * REFERENCE-HANDLER-GENERATION-8). Package-private static utility.
 */
final class ReferenceRegistrationGenerator {

    /** Simple-name suffix of the generated class, appended to the enum's own binary name. */
    static final String REGISTRATION_SUFFIX = "$KekropReferenceRegistration";

    private static final KekropComplexType REGISTRATION_TYPE =
            complexType(ReferenceRegistration.class.getName());
    private static final KekropComplexType CLASS_TYPE = complexType(Class.class.getName());

    private ReferenceRegistrationGenerator() {
        // Static utility: no state to hold.
        throw new AssertionError("ReferenceRegistrationGenerator is not instantiable");
    }

    /**
     * Returns the binary name of the registration generated for {@code enumQName}.
     *
     * <p>The name is collision-free by construction and lands in the enum's own package
     * (REFERENCE-HANDLER-GENERATION-1, REFERENCE-HANDLER-GENERATION-6).
     *
     * @param enumQName the annotated enum's canonical binary name, never {@code null}
     * @return the generated class's binary name, never {@code null}
     */
    @NotNull
    static String registrationQName(@NotNull String enumQName) {
        return enumQName + REGISTRATION_SUFFIX;
    }

    /**
     * Fills a freshly created class builder with the registration for {@code enumQName}.
     *
     * <p>Mutates {@code builder} only; the annotated enum is referenced by a class literal and never
     * touched.
     *
     * @param builder   the builder {@code Context#createClass} returned for {@link #registrationQName}
     * @param enumQName the annotated enum's canonical binary name, never {@code null}
     */
    static void generate(@NotNull KekropPlainClassBuilder builder, @NotNull String enumQName) {
        builder.withAccessLevel(AccessLevel.PUBLIC);
        builder.withModifier(KekropModifier.FINAL);
        // Implemented DIRECTLY: ServiceLoader instantiates the class, so it must be public,
        // non-abstract
        // and carry a public no-argument constructor.
        builder.withInterface(REGISTRATION_TYPE);
        KekropPlainClass snapshot = builder.build();

        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());

        builder.withMethod(
                new KekropPlainMethodBuilder("enumClass")
                        .withReturnType(new KekropReturnTypeBuilder(CLASS_TYPE).build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(snapshot)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new ClassLiteralExpressionBuilder()
                                                        .withType(complexType(enumQName))
                                                        .build())
                                        .build())
                        .build());
    }

    @NotNull
    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }
}
