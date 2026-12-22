package org.kekrop.bytecode.write;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodElement;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.DeprecatedAttribute;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.read.SignatureModelReader;
import org.kekrop.bytecode.type.TypeErasure;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;

/**
 * The class being written and the bytes it was read from. The one place that decides whether types are as read:
 * the original {@code Signature}, read the way the model was, equals what is being written. Such a class or member
 * keeps that {@code Signature} (BYTECODE-GENERICS-1), and its original descriptor serves a member typed by a variable
 * of an enclosing declaration (BYTECODE-GENERICS-13). One instance per write, used by one thread.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
final class WrittenClass {

    /**
     * The original member whose types are those being written.
     *
     * @param descriptor its descriptor
     * @param signature  its {@code Signature}
     * @param thrown     the internal names of its {@code Exceptions}, or {@code null} when the signature has no
     *                   {@code throws} clause
     */
    record Original(
            @NotNull String descriptor, @NotNull String signature, @Nullable List<String> thrown) {

        /** Whether the signature's {@code throws} clause still holds for a method throwing {@code written}. */
        boolean throwsAs(@NotNull List<String> written) {
            return thrown == null || thrown.equals(written);
        }
    }

    /**
     * The {@code Signature} of a copied member whose generic types are not as read.
     *
     * @param signature the built signature, or {@code null} when the new types need none
     */
    record Rebuilt(@Nullable String signature) {}

    /**
     * The marks of an original method or constructor that callers see and the model cannot carry
     * (BYTECODE-GAPS-2).
     *
     * @param flags      {@code ACC_VARARGS}, or {@code 0}
     * @param attributes its {@code Deprecated} and {@code MethodParameters}
     */
    record Marks(int flags, @NotNull List<MethodElement> attributes) {

        static final Marks NONE = new Marks(0, List.of());
    }

    @NotNull private final KekropClass<?> model;
    private final byte @Nullable [] originalBytes;
    @Nullable private ClassModel original;

    WrittenClass(@NotNull KekropClass<?> model, byte @Nullable [] originalBytes) {
        this.model = model;
        this.originalBytes = originalBytes;
    }

    /** The class being written. */
    @NotNull
    KekropClass<?> model() {
        return model;
    }

    /**
     * The marks of the original method or constructor of this name and descriptor; a bridge is never one. A
     * copied body does not ask: its marks are part of the copy.
     *
     * @return the marks, {@link Marks#NONE} when there are no original bytes or no such method
     */
    @NotNull
    Marks methodMarks(@NotNull String name, @NotNull String descriptor) {
        ClassModel parsed = original();
        if (parsed == null) {
            return Marks.NONE;
        }
        for (MethodModel method : parsed.methods()) {
            int access = method.flags().flagsMask();
            if ((access & ClassFile.ACC_BRIDGE) != 0
                    || !method.methodName().equalsString(name)
                    || !method.methodType().equalsString(descriptor)) {
                continue;
            }
            List<MethodElement> attributes = new ArrayList<>();
            method.findAttribute(Attributes.deprecated()).ifPresent(attributes::add);
            method.findAttribute(Attributes.methodParameters()).ifPresent(attributes::add);
            return new Marks(access & ClassFile.ACC_VARARGS, attributes);
        }
        return Marks.NONE;
    }

    /**
     * The {@code Deprecated} attribute of the original field of this name and descriptor.
     *
     * @return the attribute, or {@code null} when there are no original bytes, no such field or none on it
     */
    @Nullable
    DeprecatedAttribute fieldDeprecation(@NotNull String name, @NotNull String descriptor) {
        ClassModel parsed = original();
        if (parsed == null) {
            return null;
        }
        for (FieldModel field : parsed.fields()) {
            if (field.fieldName().equalsString(name)
                    && field.fieldType().equalsString(descriptor)) {
                return field.findAttribute(Attributes.deprecated()).orElse(null);
            }
        }
        return null;
    }

    /**
     * The original field of this name whose type is {@code type}.
     *
     * @return the field, or {@code null} when there are no original bytes or no such field with a signature
     */
    @Nullable
    Original originalField(@NotNull String name, @NotNull KekropType type) {
        ClassModel parsed = original();
        if (parsed == null) {
            return null;
        }
        for (FieldModel field : parsed.fields()) {
            SignatureAttribute attribute = field.findAttribute(Attributes.signature()).orElse(null);
            if (attribute == null || !field.fieldName().equalsString(name)) {
                continue;
            }
            String signature = attribute.signature().stringValue();
            if (type.equals(
                    SignatureModelReader.readTypeSignature(signature, typeVariableNames(), true))) {
                return new Original(field.fieldType().stringValue(), signature, null);
            }
        }
        return null;
    }

    /**
     * The original method of this name and these generic types; a bridge is never one.
     *
     * @return the method, or {@code null} when there are no original bytes or no such method with a signature
     */
    @Nullable
    Original originalMethod(
            @NotNull String name,
            @NotNull Iterable<KekropTypeParameter> own,
            @NotNull List<KekropType> parameterTypes,
            @NotNull KekropType returnType) {
        ClassModel parsed = original();
        if (parsed == null) {
            return null;
        }
        for (MethodModel method : parsed.methods()) {
            SignatureAttribute attribute =
                    method.findAttribute(Attributes.signature()).orElse(null);
            if (attribute == null
                    || (method.flags().flagsMask() & ClassFile.ACC_BRIDGE) != 0
                    || !method.methodName().equalsString(name)) {
                continue;
            }
            String signature = attribute.signature().stringValue();
            SignatureModelReader.MethodSignature read =
                    SignatureModelReader.readMethodSignature(signature, typeVariableNames(), true);
            if (read.typeParameters().equals(list(own))
                    && read.parameterTypes().equals(parameterTypes)
                    && read.returnType().equals(returnType)) {
                return new Original(
                        method.methodType().stringValue(),
                        signature,
                        read.throwsTypes().isEmpty() ? null : thrown(method));
            }
        }
        return null;
    }

    /**
     * The {@code Signature} to write on a copied method or constructor, where the model's generic types differ
     * from those read from it: its attributes are otherwise the source's. The {@code throws} clause is not
     * compared, since the {@code Exceptions} attribute is copied with it.
     *
     * @param source the original method whose body is copied
     * @param types  the types the model holds for it
     * @return the replacement, or {@code null} to keep the source's {@code Signature}
     */
    @Nullable
    Rebuilt rebuiltSignature(@NotNull MethodModel source, @NotNull OpaqueMethodTarget.Types types) {
        String signature =
                source.findAttribute(Attributes.signature())
                        .map(found -> found.signature().stringValue())
                        .orElse(null);
        MethodTypeDesc descriptor = source.methodTypeSymbol();
        List<KekropType> erased =
                descriptor.parameterList().stream()
                        .map(parameter -> TypeMapper.fromDescriptor(parameter.descriptorString()))
                        .toList();
        KekropType returnType =
                TypeMapper.fromDescriptor(descriptor.returnType().descriptorString());
        boolean asRead;
        if (source.methodName().equalsString("<init>")) {
            List<KekropType> read =
                    signature == null
                            ? erased
                            : SignatureModelReader.readConstructorParameterTypes(
                                    signature, typeVariableNames(), erased);
            asRead = types.parameterTypes().equals(read);
        } else if (signature == null) {
            asRead =
                    types.typeParameters().isEmpty()
                            && types.parameterTypes().equals(erased)
                            && types.returnType().equals(returnType);
        } else {
            SignatureModelReader.MethodSignature read =
                    SignatureModelReader.readMethodSignature(signature, typeVariableNames(), true);
            asRead =
                    types.typeParameters().equals(read.typeParameters())
                            && types.parameterTypes().equals(read.parameterTypes())
                            && types.returnType().equals(read.returnType());
        }
        return asRead
                ? null
                : new Rebuilt(
                        new SignatureEmitter()
                                .methodSignature(
                                        types.typeParameters(),
                                        types.parameterTypes(),
                                        types.returnType()));
    }

    /**
     * The original class {@code Signature}, when the class's generic types are those being written.
     *
     * @return the signature, or {@code null} when there is none or the types differ
     */
    @Nullable
    String originalClassSignature(
            @NotNull Iterable<KekropTypeParameter> typeParameters,
            @NotNull KekropComplexType superClass,
            @NotNull Iterable<KekropComplexType> interfaces) {
        String signature = classSignature();
        if (signature == null) {
            return null;
        }
        SignatureModelReader.ClassSignature read =
                SignatureModelReader.readClassSignature(signature, true);
        return read.typeParameters().equals(list(typeParameters))
                        && superClass.equals(read.superClass())
                        && read.interfaces().equals(list(interfaces))
                ? signature
                : null;
    }

    /**
     * The original class {@code Signature} of an enum, which the model reads without its generic types: kept
     * while the interfaces are the original ones.
     *
     * @return the signature, or {@code null} when there is none or the interfaces differ
     */
    @Nullable
    String originalEnumSignature(@NotNull Iterable<KekropComplexType> interfaces) {
        String signature = classSignature();
        if (signature == null) {
            return null;
        }
        List<String> written = new ArrayList<>();
        for (KekropComplexType type : interfaces) {
            if (!type.getArgumentList().isEmpty()) {
                return null;
            }
            written.add(TypeMapper.toInternalName(type));
        }
        List<String> read =
                Objects.requireNonNull(original()).interfaces().stream()
                        .map(ClassEntry::asInternalName)
                        .toList();
        return read.equals(written) ? signature : null;
    }

    @Nullable
    private String classSignature() {
        ClassModel parsed = original();
        if (parsed == null) {
            return null;
        }
        Optional<SignatureAttribute> attribute = parsed.findAttribute(Attributes.signature());
        return attribute.map(found -> found.signature().stringValue()).orElse(null);
    }

    @NotNull
    private static List<String> thrown(@NotNull MethodModel method) {
        return method.findAttribute(Attributes.exceptions())
                .map(attribute ->
                        attribute.exceptions().stream().map(ClassEntry::asInternalName).toList())
                .orElse(List.of());
    }

    @NotNull
    private static <E> List<E> list(@NotNull Iterable<E> elements) {
        List<E> result = new ArrayList<>();
        elements.forEach(result::add);
        return result;
    }

    @NotNull
    private List<String> typeVariableNames() {
        return list(TypeErasure.typeParametersOf(model)).stream()
                .map(KekropTypeParameter::getName)
                .toList();
    }

    @Nullable
    private ClassModel original() {
        if (original == null && originalBytes != null) {
            original = ClassFile.of().parse(originalBytes);
        }
        return original;
    }
}
