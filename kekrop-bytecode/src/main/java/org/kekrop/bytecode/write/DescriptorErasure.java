package org.kekrop.bytecode.write;

import java.lang.classfile.attribute.DeprecatedAttribute;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.type.TypeErasure;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpression;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReference;
import org.kekrop.model.ast.expression.super_.SuperExpression;
import org.kekrop.model.ast.expression.this_.ThisExpression;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.throwable.KekropThrowable;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;

/**
 * The write side's erased descriptors (BYTECODE-GENERICS-1, -13): {@link TypeErasure} over the type parameters in
 * scope of the class and the method being emitted, which {@link ClassEmitter} and {@link MethodEmitter} bind for
 * the duration of the write.
 * <p>
 * A member of the written class, and every access to it, never takes its descriptor from a guess: where its type
 * needs a variable that neither the member nor the class declares, the descriptor is the original member's, and the
 * write fails where there is none. A member of another class never takes a bound of the written one through a field
 * access (BYTECODE-ACCESS-1).
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
final class DescriptorErasure {

    /** The class being emitted. */
    static final ScopedValue<WrittenClass> WRITTEN = ScopedValue.newInstance();

    /** The type parameters of the method whose body is being emitted. */
    static final ScopedValue<Iterable<KekropTypeParameter>> METHOD_SCOPE =
            ScopedValue.newInstance();

    private DescriptorErasure() {
        // Pure utility: no instances.
    }

    /**
     * The JVM descriptor of a type a method body uses where the current method and class are in scope: a cast, a
     * local, an array element, the types of an external call. Not the type of a member.
     *
     * @param type the (possibly generic) type to erase
     * @return the erased descriptor
     */
    @NotNull
    static String erasedDescriptor(@NotNull KekropType type) {
        return TypeMapper.toDescriptor(
                TypeErasure.erase(
                        type, List.of(METHOD_SCOPE.orElse(List.of()), classParameters())));
    }

    /**
     * The JVM descriptor of a field or record component the written class declares. Only the class's declarations
     * are in its scope, never those of the method that reads or writes it.
     *
     * @param name the field's name
     * @param type the field's type
     * @return the erased descriptor, or the original field's where the erasure is unknown
     * @throws BytecodeException if the erasure is unknown and there is no original field
     */
    @NotNull
    static String fieldDescriptor(@NotNull String name, @NotNull KekropType type) {
        KekropType erased = TypeErasure.eraseDeclared(type, List.of(classParameters()));
        if (erased != null) {
            return TypeMapper.toDescriptor(erased);
        }
        WrittenClass.Original original =
                WRITTEN.isBound() ? WRITTEN.get().originalField(name, type) : null;
        return originalOrFail(original, "field '" + name + "'");
    }

    /**
     * The {@code Signature} of a field or record component: the original one where its type is as read,
     * otherwise one built from the model (BYTECODE-GENERICS-1).
     *
     * @param name the field's name
     * @param type the field's type
     * @return the signature, or {@code null} for none
     */
    @Nullable
    static String fieldSignature(@NotNull String name, @NotNull KekropType type) {
        WrittenClass.Original original =
                WRITTEN.isBound() ? WRITTEN.get().originalField(name, type) : null;
        return original != null
                ? original.signature()
                : new SignatureEmitter().fieldSignature(type);
    }

    /** {@link WrittenClass#methodMarks} of the class being written, {@code NONE} outside a write. */
    @NotNull
    static WrittenClass.Marks methodMarks(@NotNull String name, @NotNull String descriptor) {
        return WRITTEN.isBound()
                ? WRITTEN.get().methodMarks(name, descriptor)
                : WrittenClass.Marks.NONE;
    }

    /** {@link WrittenClass#fieldDeprecation} of the class being written, {@code null} outside a write. */
    @Nullable
    static DeprecatedAttribute fieldDeprecation(@NotNull String name, @NotNull String descriptor) {
        return WRITTEN.isBound() ? WRITTEN.get().fieldDeprecation(name, descriptor) : null;
    }

    /** {@link #methodSignature(String, Iterable, List, KekropType, List)} of a plain method. */
    @Nullable
    static String methodSignature(@NotNull KekropPlainMethod method) {
        List<String> thrown = new ArrayList<>();
        for (KekropThrowable throwable : method.getThrowableList()) {
            thrown.add(TypeMapper.toInternalName(throwable.getType()));
        }
        return methodSignature(
                method.getName(),
                method.getTypeParameterList(),
                parameterTypes(method),
                method.getReturnType().getType(),
                thrown);
    }

    /**
     * The {@code Signature} of a method: the original one where its types are as read, otherwise one built
     * from the model (BYTECODE-GENERICS-1).
     *
     * @param name           the method's name
     * @param own            the method's type parameters
     * @param parameterTypes the parameter types
     * @param returnType     the return type
     * @param thrown         the internal names of the thrown classes
     * @return the signature, or {@code null} for none
     */
    @Nullable
    static String methodSignature(
            @NotNull String name,
            @NotNull Iterable<KekropTypeParameter> own,
            @NotNull List<KekropType> parameterTypes,
            @NotNull KekropType returnType,
            @NotNull List<String> thrown) {
        WrittenClass.Original original =
                WRITTEN.isBound()
                        ? WRITTEN.get().originalMethod(name, own, parameterTypes, returnType)
                        : null;
        // A kept throws clause must still name what the Exceptions attribute names.
        if (original != null && original.throwsAs(thrown)) {
            return original.signature();
        }
        return new SignatureEmitter().methodSignature(own, parameterTypes, returnType);
    }

    /**
     * The class {@code Signature}: the original one where the class's generic types are as read, otherwise
     * one built from the model (BYTECODE-GENERICS-1).
     *
     * @param typeParameters the class's type parameters
     * @param superClass     the superclass, {@code java.lang.Object} when absent
     * @param interfaces     the superinterfaces
     * @return the signature, or {@code null} for none
     */
    @Nullable
    static String classSignature(
            @NotNull Iterable<KekropTypeParameter> typeParameters,
            @NotNull KekropComplexType superClass,
            @NotNull Iterable<KekropComplexType> interfaces) {
        String original =
                WRITTEN.isBound()
                        ? WRITTEN.get()
                                .originalClassSignature(typeParameters, superClass, interfaces)
                        : null;
        return original != null
                ? original
                : new SignatureEmitter().classSignature(typeParameters, superClass, interfaces);
    }

    /** The original {@code Signature} of an enum whose interfaces are as read, or {@code null} for none. */
    @Nullable
    static String enumSignature(@NotNull Iterable<KekropComplexType> interfaces) {
        return WRITTEN.isBound() ? WRITTEN.get().originalEnumSignature(interfaces) : null;
    }

    /**
     * The JVM descriptor of the field an access names: that of the declaration for a field the written class
     * declares, otherwise the erasure by the bounds its own type variable carries (BYTECODE-ACCESS-1).
     *
     * @param access the field access
     * @return the field descriptor
     * @throws BytecodeException if a declared field's erasure is unknown and there is no original field
     */
    @NotNull
    static String accessDescriptor(@NotNull FieldAccessorExpression access) {
        KekropField field = access.getField();
        KekropType declared = WRITTEN.isBound() ? declaredType(WRITTEN.get().model(), field) : null;
        if (declared != null && isOfWrittenClass(access)) {
            return fieldDescriptor(field.getName(), declared);
        }
        return TypeMapper.toDescriptor(TypeErasure.erase(field.getType(), List.of()));
    }

    /**
     * The JVM method descriptor {@code (params)return} of a method the written class declares
     * (BYTECODE-METHODS-1).
     *
     * @param method the method
     * @return the erased descriptor, or the original method's where an erasure is unknown
     * @throws BytecodeException if an erasure is unknown and there is no original method
     */
    @NotNull
    static String declaredDescriptor(@NotNull KekropPlainMethod method) {
        Iterable<KekropTypeParameter> own = method.getTypeParameterList();
        List<Iterable<KekropTypeParameter>> scopes =
                List.of(own, ownerParameters(method.getOwnClass()));
        List<KekropType> parameterTypes = parameterTypes(method);
        KekropType returnType = method.getReturnType().getType();
        StringBuilder descriptor = new StringBuilder("(");
        boolean known = true;
        for (KekropType type : parameterTypes) {
            known &= append(descriptor, TypeErasure.eraseDeclared(type, scopes));
        }
        descriptor.append(')');
        known &= append(descriptor, TypeErasure.eraseDeclared(returnType, scopes));
        if (known) {
            return descriptor.toString();
        }
        WrittenClass.Original original =
                WRITTEN.isBound()
                        ? WRITTEN.get()
                                .originalMethod(method.getName(), own, parameterTypes, returnType)
                        : null;
        return originalOrFail(original, "method '" + method.getName() + "'");
    }

    /**
     * The JVM descriptor {@code (params)V} of a constructor the written class declares. A read constructor keeps
     * the erased type for a parameter that names a variable of an enclosing declaration
     * (BYTECODE-GENERICS-12), so an unknown erasure here has no original to take.
     *
     * @param constructor the constructor
     * @return the erased descriptor
     * @throws BytecodeException if an erasure is unknown
     */
    @NotNull
    static String declaredDescriptor(@NotNull KekropConstructor constructor) {
        StringBuilder descriptor = new StringBuilder("(");
        for (KekropMethodParameter parameter : constructor.getParameterList()) {
            if (!append(
                    descriptor,
                    TypeErasure.eraseDeclared(parameter.getType(), List.of(classParameters())))) {
                throw noDescriptor("constructor '<init>'");
            }
        }
        return descriptor.append(")V").toString();
    }

    /**
     * The JVM method descriptor an invocation of {@code method} names: the declared one for a method of the written
     * class. Another class's method is erased by its own declarations only, never by the written class's
     * (BYTECODE-CALLS-1).
     *
     * @param method the invoked method
     * @return the erased descriptor
     * @throws BytecodeException as {@link #declaredDescriptor(KekropPlainMethod)} for a method of the written class
     */
    @NotNull
    static String invocationDescriptor(@NotNull KekropPlainMethod method) {
        if (isWrittenClass(method.getOwnClass().getQName())) {
            return declaredDescriptor(method);
        }
        List<Iterable<KekropTypeParameter>> scopes =
                List.of(
                        method.getTypeParameterList(),
                        TypeErasure.typeParametersOf(method.getOwnClass()));
        StringBuilder descriptor = new StringBuilder("(");
        for (KekropType type : parameterTypes(method)) {
            append(descriptor, TypeErasure.erase(type, scopes));
        }
        descriptor.append(')');
        append(descriptor, TypeErasure.erase(method.getReturnType().getType(), scopes));
        return descriptor.toString();
    }

    /**
     * The JVM method descriptor an external invocation names: a variable takes the bounds it carries itself,
     * unless the callee is the written class (BYTECODE-CALLS-1).
     *
     * @param invocation the external invocation
     * @return the erased descriptor
     */
    @NotNull
    static String externalDescriptor(@NotNull ExternalMethodInvocationExpression invocation) {
        StringBuilder descriptor = new StringBuilder("(");
        for (KekropType type : invocation.getParameterTypes()) {
            descriptor.append(externalType(invocation, type));
        }
        return descriptor.append(')').append(externalReturnDescriptor(invocation)).toString();
    }

    /** The return descriptor of {@link #externalDescriptor}. */
    @NotNull
    static String externalReturnDescriptor(@NotNull ExternalMethodInvocationExpression invocation) {
        return externalType(invocation, invocation.getReturnType().getType());
    }

    @NotNull
    private static String externalType(
            @NotNull ExternalMethodInvocationExpression invocation, @NotNull KekropType type) {
        return isWrittenClass(invocation.getOwnerType().getName())
                ? erasedDescriptor(type)
                : TypeMapper.toDescriptor(TypeErasure.erase(type, List.of()));
    }

    private static boolean isWrittenClass(@NotNull String qName) {
        return WRITTEN.isBound() && WRITTEN.get().model().getQName().equals(qName);
    }

    @NotNull
    private static List<KekropType> parameterTypes(@NotNull KekropPlainMethod method) {
        List<KekropType> types = new ArrayList<>();
        for (KekropMethodParameter parameter : method.getParameterList()) {
            types.add(parameter.getType());
        }
        return types;
    }

    /** The return descriptor of {@link #invocationDescriptor}. */
    @NotNull
    static String returnDescriptor(@NotNull KekropPlainMethod method) {
        String descriptor = invocationDescriptor(method);
        return descriptor.substring(descriptor.indexOf(')') + 1);
    }

    private static boolean append(@NotNull StringBuilder descriptor, @Nullable KekropType erased) {
        if (erased == null) {
            return false;
        }
        descriptor.append(TypeMapper.toDescriptor(erased));
        return true;
    }

    @NotNull
    private static String originalOrFail(
            @Nullable WrittenClass.Original original, @NotNull String member) {
        if (original != null) {
            return original.descriptor();
        }
        throw noDescriptor(member);
    }

    @NotNull
    private static BytecodeException noDescriptor(@NotNull String member) {
        return new BytecodeException(
                "Cannot emit class '"
                        + (WRITTEN.isBound() ? WRITTEN.get().model().getQName() : "?")
                        + "': its "
                        + member
                        + " names a type variable that no type-parameter list of the class or of the member"
                        + " declares, and there is no such member in the original bytes to take the descriptor"
                        + " from (BYTECODE-GENERICS-13)");
    }

    @NotNull
    private static Iterable<KekropTypeParameter> classParameters() {
        return WRITTEN.isBound() ? TypeErasure.typeParametersOf(WRITTEN.get().model()) : List.of();
    }

    /**
     * The type parameters of a member's class. An owner that declares none (the read model's stand-in owner) takes
     * those of the class being emitted.
     */
    @NotNull
    private static Iterable<KekropTypeParameter> ownerParameters(@NotNull KekropClass<?> owner) {
        Iterable<KekropTypeParameter> declared = TypeErasure.typeParametersOf(owner);
        return declared.iterator().hasNext() ? declared : classParameters();
    }

    /** The type of the field of that name and staticness which {@code model} declares, or {@code null}. */
    @Nullable
    private static KekropType declaredType(
            @NotNull KekropClass<?> model, @NotNull KekropField field) {
        KekropField declared =
                switch (model) {
                    case KekropPlainClass plain -> plain.getFieldMap().get(field.getName());
                    case KekropRecord record -> {
                        KekropClassField ofClass = record.getStaticFieldMap().get(field.getName());
                        KekropRecordComponent component = record.getFieldMap().get(field.getName());
                        yield ofClass != null ? ofClass : component;
                    }
                    default -> null;
                };
        return declared == null ? null : declared.getType();
    }

    /**
     * Whether the access's receiver is the written class itself. A {@code super} receiver names a field of the
     * superclass, even one the class hides.
     */
    private static boolean isOfWrittenClass(@NotNull FieldAccessorExpression access) {
        KekropClass<?> model = WRITTEN.get().model();
        KekropExpression target = access.getTarget();
        return switch (target) {
            case null -> false;
            case ThisExpression ignored -> true;
            case SuperExpression ignored -> false;
            case StaticClassReference reference ->
                    reference.getType().getName().equals(model.getQName());
            default ->
                    ExpressionTypes.descriptorOf(target)
                            .equals("L" + TypeMapper.toInternalName(model.getType()) + ";");
        };
    }
}
