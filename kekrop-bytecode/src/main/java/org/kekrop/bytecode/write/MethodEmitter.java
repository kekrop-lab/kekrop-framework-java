package org.kekrop.bytecode.write;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodBuilder;
import java.lang.classfile.attribute.AnnotationDefaultAttribute;
import java.lang.classfile.attribute.ExceptionsAttribute;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeInvisibleParameterAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleParameterAnnotationsAttribute;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.modifier.ModifierMapper;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethod;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.throwable.KekropThrowable;
import org.kekrop.model.ast.throwable.list.ReadOnlyKekropThrowableList;
import org.kekrop.model.ast.type.KekropType;

/**
 * Write-side walker for a single method: emits a plain method, an annotation element, a constructor or a static
 * initializer into a Class-File API {@link ClassBuilder} via {@code withMethod(...)}, together with the member's
 * own annotations and its parameter annotations. The mirror of {@code MethodModelVisitor}.
 * <p>
 * <strong>Two paths.</strong> The body-less entries ({@link #emit(ClassBuilder, KekropPlainMethod)} for an
 * abstract or native method, and the annotation-element entry) write the header only: descriptor
 * (parameters + return via {@code TypeMapper.toDescriptor}), {@code throws} ({@code Exceptions} attribute),
 * modifiers ({@code access} via {@code ModifierMapper.toAccessFlags}), method and parameter annotations
 * (BYTECODE-METHODS-1 / BYTECODE-METHODS-3), and no {@code Code} attribute (JVMS §4.7.3). The body entries
 * ({@link #emitWithBody}, the constructor and static-initializer entries) also lower the member's statement list
 * to a {@code Code} attribute through {@link MethodBodyEmitter}; an opaque body is never routed here but copied
 * by {@link OpaqueBodyCopier}.
 * <p>
 * <strong>Annotations reuse the annotation pair.</strong> The annotations are built by
 * {@code AnnotationEmitter} — the same standalone walker the class and field levels use.
 * <p>
 * <strong>Out of scope here:</strong> type annotations.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
public final class MethodEmitter {

    private final ExternalCallResolver externalResolver;
    private final ConstructorResolver constructorResolver;

    /**
     * Creates an emitter whose body paths lower external calls and constructions through the given resolvers.
     *
     * @param externalResolver    the resolver supplying the invoke opcode for an external method invocation
     *                            lowered in a generated body (BYTECODE-CALLS-1); threaded into
     *                            {@link MethodBodyEmitter}. Body-less emit paths (abstract/native methods,
     *                            annotation elements) never consult it.
     * @param constructorResolver the resolver answering whether a {@code new} expression's synthesised
     *                            constructor descriptor actually exists on the target type
     *                            (BYTECODE-CREATION-5); threaded into {@link MethodBodyEmitter} the same way.
     *                            Body-less emit paths never consult it either.
     */
    public MethodEmitter(
            @NotNull ExternalCallResolver externalResolver,
            @NotNull ConstructorResolver constructorResolver) {
        this.externalResolver = externalResolver;
        this.constructorResolver = constructorResolver;
    }

    /**
     * Emits {@code method} into {@code classBuilder}: a method with the descriptor, the access bitset, the generic
     * {@code Signature} when the method is generic, the {@code Exceptions}, and the method and parameter
     * annotations; no {@code Code}.
     *
     * @param classBuilder the class builder to emit the method into
     * @param method       the abstract method whose signature and annotations are emitted
     */
    public void emit(@NotNull ClassBuilder classBuilder, @NotNull KekropPlainMethod method) {
        int access = ModifierMapper.toAccessFlags(method.getModifierList());
        String descriptor = DescriptorErasure.declaredDescriptor(method);
        WrittenClass.Marks marks = DescriptorErasure.methodMarks(method.getName(), descriptor);
        classBuilder.withMethod(
                method.getName(),
                Jvm.methodType(descriptor),
                access | marks.flags(),
                methodBuilder -> {
                    emitHeader(classBuilder, methodBuilder, method);
                    marks.attributes().forEach(methodBuilder::with);
                    // Abstract/native methods carry no body: no Code attribute
                    // (BYTECODE-METHODS-3).
                });
    }

    /**
     * Emits an annotation-type member (element) {@code method} into {@code classBuilder} (BYTECODE-METHODS-4 /
     * BYTECODE-GENERICS-1): a parameterless, throws-free method with no {@code Code}, its own annotations, then its
     * {@code default} value if present.
     * <p>
     * <strong>Generic return.</strong> An annotation element's only generic shape is a
     * {@code Class<...>} return (with a wildcard bound) or an array thereof; that shape is carried in the
     * {@code Signature} attribute while the descriptor stays erased. The attribute is a
     * {@code MethodTypeSignature} ({@code ()Result}), so it is built through the shared method-signature
     * emitter (no formals, no parameters) — not the bare field-type emitter. There is no signature
     * when the return is non-generic, leaving the BYTECODE-METHODS-4 erased path untouched.
     *
     * @param classBuilder the class builder to emit the element into
     * @param method       the annotation element whose signature, annotations and default value are emitted
     */
    public void emit(@NotNull ClassBuilder classBuilder, @NotNull KekropAnnotationMethod method) {
        int access = ModifierMapper.toAccessFlags(method.getModifierList());
        KekropType returnType = method.getReturnType().getType();
        // An annotation element is parameterless and throws-free; its descriptor is just the erased
        // return
        // type (a parameterized Class<...> drops its arguments — the full shape travels in the
        // Signature).
        String descriptor = "()" + DescriptorErasure.erasedDescriptor(returnType);
        // (BYTECODE-GENERICS-1): a generic return is carried as a method Signature '()Result' —
        // built
        // with no formals and no parameters; null when the return is non-generic.
        String signature =
                DescriptorErasure.methodSignature(
                        method.getName(), List.of(), List.of(), returnType, List.of());
        WrittenClass.Marks marks = DescriptorErasure.methodMarks(method.getName(), descriptor);
        classBuilder.withMethod(
                method.getName(),
                Jvm.methodType(descriptor),
                access | marks.flags(),
                methodBuilder -> {
                    marks.attributes().forEach(methodBuilder::with);
                    emitSignature(classBuilder, methodBuilder, signature);
                    emitMethodAnnotations(methodBuilder, method.getAnnotationMap());
                    KekropAnnotationParameter defaultValue = method.getDefaultValue();
                    if (defaultValue != null) {
                        methodBuilder.with(
                                AnnotationDefaultAttribute.of(
                                        new AnnotationEmitter().toDefaultValue(defaultValue)));
                    }
                    // No Code attribute: an annotation element is abstract (BYTECODE-METHODS-4).
                });
    }

    /**
     * Emits a concrete plain method whose body is generated from its statement list: the method header
     * (descriptor/signature/throws/annotations as in BYTECODE-METHODS-3/BYTECODE-ANNOTATIONS-1) and a
     * {@code Code} attribute lowered from {@code getStatementList()} via {@link MethodBodyEmitter}. The
     * complementary path to the body-less {@link #emit(ClassBuilder, KekropPlainMethod)} (abstract/native,
     * BYTECODE-METHODS-3); the caller routes here only for a non-{@code ABSTRACT}/non-{@code NATIVE} method.
     * <p>
     * <strong>Body lowering is delegated to {@link MethodBodyEmitter}</strong>, which emits
     * the {@code Code} attribute — statements via {@code StatementEmitter}/{@code ExpressionEmitter},
     * sizes and stack-map frames produced by the Class-File API — see that class's
     * own Javadoc for the full mechanism.
     *
     * @param classBuilder the class builder to emit the method into
     * @param owner        the class that owns the method (threaded into the body back-end)
     * @param method       the concrete method whose signature and generated body are emitted
     */
    public void emitWithBody(
            @NotNull ClassBuilder classBuilder,
            @NotNull KekropClass<?> owner,
            @NotNull KekropPlainMethod method) {
        int access = ModifierMapper.toAccessFlags(method.getModifierList());
        String descriptor = DescriptorErasure.declaredDescriptor(method);
        boolean isStatic = method.getModifierList().contains(KekropModifier.STATIC);
        // A void method whose body does not already end in a return needs a trailing RETURN (a
        // non-void
        // method's body must end in an explicit return, which carries its own value-return
        // instruction).
        boolean voidReturn = descriptor.endsWith(")V");
        WrittenClass.Marks marks = DescriptorErasure.methodMarks(method.getName(), descriptor);
        classBuilder.withMethod(
                method.getName(),
                Jvm.methodType(descriptor),
                access | marks.flags(),
                methodBuilder -> {
                    emitHeader(classBuilder, methodBuilder, method);
                    marks.attributes().forEach(methodBuilder::with);
                    ScopedValue.where(DescriptorErasure.METHOD_SCOPE, method.getTypeParameterList())
                            .run(() ->
                                    new MethodBodyEmitter(externalResolver, constructorResolver)
                                            .emit(
                                                    methodBuilder,
                                                    owner,
                                                    method.getStatementList(),
                                                    parameters(method.getParameterList()),
                                                    voidReturn,
                                                    EnclosingMember.method(
                                                            method.getName(), isStatic)));
                });
    }

    /**
     * Emits a constructor ({@code <init>}) whose body is generated from its statement list:
     * the header and a {@code Code} attribute lowered from {@code getStatementList()} via
     * {@link MethodBodyEmitter}. A default constructor is the body
     * {@code [SuperConstructorInvocation([])]} (BYTECODE-CONSTRUCTORS-1). Opaque constructors are passed through
     * and never routed here.
     * <p>
     * <strong>Body lowering is delegated to {@link MethodBodyEmitter}</strong>, which also
     * guards the pre-{@code super()}/{@code this()} window against a stack-map frame it cannot describe
     * — see that class's own Javadoc for the full mechanism.
     *
     * @param classBuilder the class builder to emit the constructor into
     * @param owner        the class that owns the constructor (the {@code super}/{@code this} target source)
     * @param constructor  the constructor whose signature and generated body are emitted
     */
    public void emit(
            @NotNull ClassBuilder classBuilder,
            @NotNull KekropClass<?> owner,
            @NotNull KekropConstructor constructor) {
        int access = ModifierMapper.toAccessFlags(constructor.getModifierList());
        String descriptor = DescriptorErasure.declaredDescriptor(constructor);
        WrittenClass.Marks marks =
                DescriptorErasure.methodMarks(ConstantDescs.INIT_NAME, descriptor);
        classBuilder.withMethod(
                ConstantDescs.INIT_NAME,
                Jvm.methodType(descriptor),
                access | marks.flags(),
                methodBuilder -> {
                    marks.attributes().forEach(methodBuilder::with);
                    emitExceptions(methodBuilder, constructor.getThrowableList());
                    // A constructor is always an instance member, so slot 0 is `this`; it is void,
                    // so a body that does
                    // not end in a return (e.g. a default constructor's lone super()) gets a
                    // trailing RETURN. A
                    // constructor is never static, so a `this`/`super` in its body is always legal.
                    new MethodBodyEmitter(externalResolver, constructorResolver)
                            .emit(
                                    methodBuilder,
                                    owner,
                                    constructor.getStatementList(),
                                    parameters(constructor.getParameterList()),
                                    true,
                                    EnclosingMember.constructor());
                });
    }

    /**
     * Emits a static initializer ({@code <clinit>}) whose body is generated from its statement list:
     * a static {@code <clinit>()V} with a {@code Code} attribute lowered from {@code getStatementList()} via
     * {@link MethodBodyEmitter}. Opaque static initializers are passed through and never routed here.
     * <p>
     * <strong>Body lowering is delegated to {@link MethodBodyEmitter}</strong> — see that
     * class's own Javadoc for the full mechanism.
     *
     * @param classBuilder      the class builder to emit the static initializer into
     * @param owner             the class that owns the static initializer
     * @param staticInitializer the static initializer whose generated body is emitted
     */
    public void emit(
            @NotNull ClassBuilder classBuilder,
            @NotNull KekropClass<?> owner,
            @NotNull KekropStaticInitializer staticInitializer) {
        classBuilder.withMethod(
                ConstantDescs.CLASS_INIT_NAME,
                Jvm.methodType("()V"),
                ClassFile.ACC_STATIC,
                methodBuilder -> {
                    // A static initializer is always static <clinit>()V — no receiver, no
                    // parameters; void, so its
                    // body gets a trailing RETURN when it does not end in one. A <clinit> is static
                    // by definition —
                    // it has no receiver at all, so a `this`/`super` in its body is rejected
                    // fail-fast for the same
                    // reason as in a static method.
                    new MethodBodyEmitter(externalResolver, constructorResolver)
                            .emit(
                                    methodBuilder,
                                    owner,
                                    staticInitializer.getStatementList(),
                                    List.of(),
                                    true,
                                    EnclosingMember.staticInitializer());
                });
    }

    /**
     * The parts every method with a signature shares: the generic {@code Signature}, the {@code Exceptions} and
     * the method and parameter annotations.
     */
    private void emitHeader(
            @NotNull ClassBuilder classBuilder,
            @NotNull MethodBuilder methodBuilder,
            @NotNull KekropPlainMethod method) {
        // (BYTECODE-GENERICS-1): a generic method carries its formal type parameters and generic
        // parameter/return types in the Signature attribute; none when the method is non-generic
        // (the
        // erased descriptor already suffices).
        emitSignature(classBuilder, methodBuilder, DescriptorErasure.methodSignature(method));
        emitExceptions(methodBuilder, method.getThrowableList());
        emitMethodAnnotations(methodBuilder, method.getAnnotationMap());
        emitParameterAnnotations(methodBuilder, method);
    }

    private static void emitSignature(
            @NotNull ClassBuilder classBuilder,
            @NotNull MethodBuilder methodBuilder,
            @Nullable String signature) {
        if (signature != null) {
            methodBuilder.with(
                    SignatureAttribute.of(classBuilder.constantPool().utf8Entry(signature)));
        }
    }

    /**
     * Writes a {@code throws} list as the {@code Exceptions} attribute, or nothing when empty (no checked
     * exceptions). Shared by the body-less method path (BYTECODE-METHODS-3) and the generated-body
     * method/constructor paths.
     */
    private static void emitExceptions(
            @NotNull MethodBuilder methodBuilder, @NotNull ReadOnlyKekropThrowableList throwables) {
        if (throwables.isEmpty()) {
            return;
        }
        List<ClassDesc> exceptions = new ArrayList<>();
        for (KekropThrowable throwable : throwables) {
            exceptions.add(Jvm.ofInternalName(TypeMapper.toInternalName(throwable.getType())));
        }
        methodBuilder.with(ExceptionsAttribute.ofSymbols(exceptions));
    }

    /** The parameters of a method in declaration order, as a list the body back-end can index. */
    @NotNull
    private static List<KekropMethodParameter> parameters(
            @NotNull Iterable<KekropMethodParameter> parameters) {
        List<KekropMethodParameter> result = new ArrayList<>();
        for (KekropMethodParameter parameter : parameters) {
            result.add(parameter);
        }
        return result;
    }

    /**
     * Emits a method/element's own annotations as the runtime-visible and class-retention attributes, built by
     * the shared {@link AnnotationEmitter} (BYTECODE-ANNOTATIONS-1). Shared by the plain-method
     * (BYTECODE-METHODS-3) and annotation-element (BYTECODE-METHODS-4) emit paths.
     */
    private void emitMethodAnnotations(
            @NotNull MethodBuilder methodBuilder,
            @NotNull ReadOnlyKekropAnnotationMap annotations) {
        AnnotationEmitter annotationEmitter = new AnnotationEmitter();
        RuntimeVisibleAnnotationsAttribute visible =
                annotationEmitter.visibleAttribute(annotations);
        if (visible != null) {
            methodBuilder.with(visible);
        }
        RuntimeInvisibleAnnotationsAttribute invisible =
                annotationEmitter.invisibleAttribute(annotations);
        if (invisible != null) {
            methodBuilder.with(invisible);
        }
    }

    /**
     * Emits the parameter annotations as the per-parameter runtime-visible and class-retention attributes, one entry
     * per parameter in position order (BYTECODE-METHODS-3), built by the shared {@link AnnotationEmitter}.
     */
    private void emitParameterAnnotations(
            @NotNull MethodBuilder methodBuilder, @NotNull KekropPlainMethod method) {
        AnnotationEmitter annotationEmitter = new AnnotationEmitter();
        List<ReadOnlyKekropAnnotationMap> perParameter = new ArrayList<>();
        for (KekropMethodParameter parameter : method.getParameterList()) {
            perParameter.add(parameter.getAnnotationMap());
        }
        RuntimeVisibleParameterAnnotationsAttribute visible =
                annotationEmitter.visibleParameterAttribute(perParameter);
        if (visible != null) {
            methodBuilder.with(visible);
        }
        RuntimeInvisibleParameterAnnotationsAttribute invisible =
                annotationEmitter.invisibleParameterAttribute(perParameter);
        if (invisible != null) {
            methodBuilder.with(invisible);
        }
    }
}
