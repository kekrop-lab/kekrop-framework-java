package org.kekrop.bytecode.read;

import java.lang.classfile.AttributedElement;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;

/**
 * Read-side reader for a single method: collects the method's own annotations and its parameter
 * annotations from a parsed {@code MethodModel} into a {@link KekropPlainMethodBuilder} already primed
 * with the method signature, then exposes the built {@link KekropPlainMethod} via
 * {@link #getResult(KekropClass)}.
 * <p>
 * <strong>Signature, with an opaque body when concrete.</strong> A method maps as
 * descriptor (parameters + return, via BYTECODE-TYPES-1), {@code throws} (the {@code Exceptions} attribute),
 * modifiers (via BYTECODE-MODIFIERS-1 under {@code AccessContext.METHOD}), its own annotations and its
 * parameter annotations (BYTECODE-METHODS-1 / BYTECODE-METHODS-3). The host
 * ({@code ClassModelVisitor}) decodes the {@code MethodModel} and primes the builder it hands here with the
 * name, return type, modifiers and {@code throws}; the parameter <em>types</em> are handed in separately
 * because the parameters are built only together with their annotations.
 * <p>
 * <strong>Why parameters are built in {@link #getResult(KekropClass)}.</strong> A
 * {@code KekropMethodParameter} is immutable once built, so each parameter is built only there, combining
 * its declared type with the per-position annotations read from the parameter-annotation attributes.
 * Parameter <em>names</em> are not read (the {@code MethodParameters} attribute is out of scope,
 * BYTECODE-METHODS-7), so synthetic positional names ({@code arg0}, {@code arg1}, …) are assigned; they
 * are never part of the round-trip oracle.
 * <p>
 * <strong>The owning class is supplied at materialization.</strong> The model requires every method to
 * carry an owning {@link KekropClass}, but the class under construction is immutable and is not built
 * until after its methods. The host therefore passes a stand-in owner to {@link #getResult(KekropClass)}.
 * <p>
 * <strong>Generic signature.</strong> A generic method carries its formal type
 * parameters and generic parameter/return types in its {@code Signature} attribute. Like a field's, it
 * cannot be decoded here, because a type variable in it resolves against the enclosing
 * class's type parameters (and the method's own formals), known only once the class header is read. So
 * the host primes the builder with the erased descriptor types and, at build time, decodes the signature
 * and overrides via {@link #resolveSignature} (BYTECODE-GENERICS-1).
 * <p>
 * <strong>Out of scope here:</strong> the {@code Code} attribute (method bodies are opaque), the
 * {@code AnnotationDefault} attribute (annotation-type methods) and type annotations.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the read pipeline.
 */
public final class MethodModelVisitor {

    @NotNull private final KekropPlainMethodBuilder builder;

    /**
     * Declared parameter types, by position; combined with the parameter annotations in getResult(). Holds
     * the erased descriptor types as primed by the host, and is overridden with the generic types decoded
     * from {@link #methodSignature} via {@link #resolveSignature} at build time.
     */
    @NotNull private List<KekropType> parameterTypes;

    /**
     * The method's generic {@code Signature} attribute, or {@code null} for a non-generic method. When
     * present the host decodes it against the enclosing class's type-parameter scope, and overrides the
     * type parameters, parameter types and return type via {@link #resolveSignature} before
     * {@link #getResult(KekropClass)} (BYTECODE-GENERICS-1).
     */
    @Nullable private final String methodSignature;

    /**
     * Whether the method's body is opaque. When {@code true} the method is concrete and its
     * body is carried verbatim by the translator on write, not modeled as statements: a single
     * {@code UnparsedStatement} is added as the body in {@link #getResult(KekropClass)} so the model marks
     * the method opaque without reconstructing any AST (there is no decompiler — BYTECODE-OPACITY-1). When {@code false} the
     * method is body-less (abstract/native), the BYTECODE-METHODS-3 case.
     */
    private final boolean opaque;

    /** Method-level annotations, read at construction and applied to the builder in {@link #getResult(KekropClass)}. */
    @NotNull private final List<AnnotationModelVisitor> methodAnnotations;

    /**
     * Parameter annotations, keyed by the parameter position the attribute carries. Each position's
     * annotations are attached to that parameter when it is built in {@link #getResult(KekropClass)}.
     */
    @NotNull private final Map<Integer, List<AnnotationModelVisitor>> parameterAnnotations;

    /**
     * Creates a reader for a method, collecting its method and parameter annotations. The parameters are
     * materialized later, in {@link #getResult(KekropClass)}.
     *
     * @param builder         the target builder, already primed by the host with the method's name,
     *                        (erased) return type, modifiers and {@code throws}; this reader fills in the
     *                        parameters (with their annotations) and the method annotations
     * @param parameterTypes  the declared parameter types, by position, decoded from the (erased) descriptor
     * @param methodSignature the method's generic signature, or {@code null} if the method is not generic
     * @param opaque          whether the method is a concrete method whose body is opaque: when
     *                        {@code true} a single {@code UnparsedStatement} body is added at materialization
     *                        so the model marks it opaque (the body is re-emitted verbatim by the translator)
     * @param method          the parsed method whose annotations are read
     */
    public MethodModelVisitor(
            @NotNull KekropPlainMethodBuilder builder,
            @NotNull List<KekropType> parameterTypes,
            @Nullable String methodSignature,
            boolean opaque,
            @NotNull AttributedElement method) {
        this.builder = builder;
        this.parameterTypes = parameterTypes;
        this.methodSignature = methodSignature;
        this.opaque = opaque;
        this.methodAnnotations = AnnotationModelVisitor.readAll(method);
        this.parameterAnnotations = AnnotationModelVisitor.readParameterAnnotations(method);
    }

    /**
     * The method's generic {@code Signature} attribute.
     *
     * @return the raw signature, or {@code null} when the method is not generic
     */
    @Nullable
    public String getMethodSignature() {
        return methodSignature;
    }

    /**
     * Overrides the descriptor-derived (erased) generic shape with the one the host decoded from
     * {@link #getMethodSignature()} against the enclosing class scope plus the method's own formal
     * parameters. Adds the method's formal type parameters, replaces the return type and
     * replaces the by-position parameter types (the same count as the descriptor, so the per-position
     * parameter annotations stay aligned). Call before {@link #getResult(KekropClass)}.
     *
     * @param typeParameters the method's formal type parameters decoded from the signature
     * @param parameterTypes the generic parameter types, by position, decoded from the signature
     * @param returnType the generic return type decoded from the signature
     */
    public void resolveSignature(
            @NotNull List<KekropTypeParameter> typeParameters,
            @NotNull List<KekropType> parameterTypes,
            @NotNull KekropType returnType) {
        for (KekropTypeParameter typeParameter : typeParameters) {
            builder.withTypeParameter(typeParameter);
        }
        builder.withReturnType(returnType);
        this.parameterTypes = parameterTypes;
    }

    /**
     * Builds the method from the primed signature, the read annotations and the given owner.
     *
     * @param ownClass the owning class to attach (a stand-in supplied by the host; see the class note)
     * @return the built plain method
     */
    @NotNull
    public KekropPlainMethod getResult(@NotNull KekropClass<?> ownClass) {
        builder.withOwnClass(ownClass);
        for (int position = 0; position < parameterTypes.size(); position++) {
            // Synthetic positional name: parameter names are not read (BYTECODE-METHODS-7),
            // and the name is not part of the round-trip oracle.
            KekropMethodParameterBuilder parameterBuilder =
                    new KekropMethodParameterBuilder(
                            "arg" + position, parameterTypes.get(position));
            List<AnnotationModelVisitor> annotations = parameterAnnotations.get(position);
            if (annotations != null) {
                for (AnnotationModelVisitor annotation : annotations) {
                    parameterBuilder.withAnnotation(annotation.getResult());
                }
            }
            builder.withParameter(parameterBuilder.build());
        }
        for (AnnotationModelVisitor annotation : methodAnnotations) {
            builder.withAnnotation(annotation.getResult());
        }
        if (opaque) {
            // A concrete method body is opaque — mark it with a single UnparsedStatement. The
            // body's instructions are NOT modeled (no decompiler); the translator carries them
            // verbatim on
            // write (BYTECODE-OPACITY-5). A method whose body is one UnparsedStatement is the
            // write-side opaque trigger.
            builder.withStatement(new UnparsedStatementBuilder().build());
        }
        return builder.build();
    }
}
