package org.kekrop.bytecode.write;

import java.lang.classfile.ClassSignature;
import java.lang.classfile.MethodSignature;
import java.lang.classfile.Signature;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;

/**
 * Write-side encoder of a class's generic shape into a {@code Signature} attribute string: formal type
 * parameters, the generic superclass and generic superinterfaces. The mirror of
 * {@link org.kekrop.bytecode.read.SignatureModelReader} and the reusable write half of the signature
 * pair (BYTECODE-GENERICS-1). The string is built from the Class-File API signature nodes
 * ({@link Signature}, {@link ClassSignature}, {@link MethodSignature}).
 * <p>
 * <strong>Emits a signature only when the class is generic.</strong> {@link #classSignature} returns
 * {@code null} when the class has no formal type parameters and neither its superclass nor any interface
 * carries type arguments — the erased path, where the descriptor alone is faithful.
 * <p>
 * <strong>Class- vs interface-bound is not modeled.</strong> The model keeps a flat {@code bounds} list,
 * so this emitter writes the first bound as the (mandatory) class bound and the rest as interface bounds.
 * That round-trips by model equality even though javac would place an interface bound after an empty
 * class bound (the byte-level colon placement is not part of the oracle). An unbounded parameter still
 * gets the implicit {@code java.lang.Object} class bound, since a bare {@code <T>} is malformed.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
public final class SignatureEmitter {

    /** The implicit class bound / superclass written for an unbounded parameter or absent superclass. */
    private static final KekropComplexType OBJECT_TYPE =
            new KekropComplexTypeBuilder().withQName("java.lang.Object").build();

    /**
     * Builds the class {@code Signature} string, or {@code null} when the class is not generic.
     *
     * @param typeParameters the formal type parameters (empty for a non-parameterized class)
     * @param superClass     the (resolved) superclass to encode — {@code java.lang.Object} when absent;
     *                       for an interface this is always {@code java.lang.Object}
     * @param interfaces     the superinterfaces to encode
     * @return the signature string, or {@code null} if nothing generic needs encoding
     */
    @Nullable
    public String classSignature(
            @NotNull Iterable<KekropTypeParameter> typeParameters,
            @NotNull KekropComplexType superClass,
            @NotNull Iterable<KekropComplexType> interfaces) {
        if (!isGeneric(typeParameters, superClass, interfaces)) {
            return null;
        }
        List<Signature.ClassTypeSig> superInterfaces = new ArrayList<>();
        for (KekropComplexType interfaceType : interfaces) {
            superInterfaces.add(classType(interfaceType));
        }
        return ClassSignature.of(
                        typeParams(typeParameters),
                        classType(superClass),
                        superInterfaces.toArray(Signature.ClassTypeSig[]::new))
                .signatureString();
    }

    /**
     * Builds a field's generic {@code Signature} string (a single {@code FieldTypeSignature}), or
     * {@code null} when the type is not generic — i.e. when the erased descriptor is already faithful
     * (BYTECODE-GENERICS-1). Reused for any single-type signature position.
     *
     * @param type the field type to encode
     * @return the type signature string, or {@code null} if the type carries no generics
     */
    @Nullable
    public String fieldSignature(@NotNull KekropType type) {
        if (!isGenericType(type)) {
            return null;
        }
        return type(type).signatureString();
    }

    /**
     * Builds a method's generic {@code Signature} string ({@code [<formals>] (params) Result}), or
     * {@code null} when the method is not generic — i.e. it declares no formal type parameters and neither
     * its return nor any parameter type carries generics, so the erased descriptor is already faithful
     * (BYTECODE-GENERICS-1). The {@code throws} section is never written: the only generic
     * {@code throws} form is a type variable, which the model cannot represent (model gap BYTECODE-GENERICS-8); a concrete
     * exception stays in {@code exceptions[]}, erased, off the signature.
     *
     * @param typeParameters the method's own formal type parameters (empty for a non-generic method)
     * @param parameterTypes the method parameter types, in order
     * @param returnType the method return type
     * @return the method signature string, or {@code null} if nothing generic needs encoding
     */
    @Nullable
    public String methodSignature(
            @NotNull Iterable<KekropTypeParameter> typeParameters,
            @NotNull Iterable<KekropType> parameterTypes,
            @NotNull KekropType returnType) {
        if (!isGenericMethod(typeParameters, parameterTypes, returnType)) {
            return null;
        }
        List<Signature> arguments = new ArrayList<>();
        for (KekropType parameterType : parameterTypes) {
            arguments.add(type(parameterType));
        }
        return MethodSignature.of(
                        typeParams(typeParameters),
                        List.of(),
                        type(returnType),
                        arguments.toArray(Signature[]::new))
                .signatureString();
    }

    /**
     * Whether a type needs a {@code Signature} attribute: a type variable, a parameterized type, or an
     * array of either. A raw class type or a primitive is fully described by its descriptor alone.
     */
    private boolean isGenericType(@NotNull KekropType type) {
        return switch (type) {
            case KekropTypeVariable ignored -> true;
            case KekropArrayType arrayType -> isGenericType(arrayType.getType());
            case KekropComplexType complexType -> !complexType.getArgumentList().isEmpty();
            default -> false;
        };
    }

    /** A class needs a signature iff it declares type parameters or has a generic super/interface type. */
    private boolean isGeneric(
            @NotNull Iterable<KekropTypeParameter> typeParameters,
            @NotNull KekropComplexType superClass,
            @NotNull Iterable<KekropComplexType> interfaces) {
        if (typeParameters.iterator().hasNext()) {
            return true;
        }
        if (hasArguments(superClass)) {
            return true;
        }
        for (KekropComplexType interfaceType : interfaces) {
            if (hasArguments(interfaceType)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A method needs a signature iff it declares formal type parameters or its return or any parameter
     * type is generic.
     */
    private boolean isGenericMethod(
            @NotNull Iterable<KekropTypeParameter> typeParameters,
            @NotNull Iterable<KekropType> parameterTypes,
            @NotNull KekropType returnType) {
        if (typeParameters.iterator().hasNext()) {
            return true;
        }
        if (isGenericType(returnType)) {
            return true;
        }
        for (KekropType parameterType : parameterTypes) {
            if (isGenericType(parameterType)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasArguments(@NotNull KekropComplexType type) {
        return !type.getArgumentList().isEmpty();
    }

    /**
     * The formal type parameters of a class or method as signature nodes. The first bound is the class bound
     * and the rest are interface bounds (see the class documentation); an unbounded parameter gets the
     * implicit {@code java.lang.Object} class bound.
     */
    @NotNull
    private List<Signature.TypeParam> typeParams(
            @NotNull Iterable<KekropTypeParameter> typeParameters) {
        List<Signature.TypeParam> result = new ArrayList<>();
        for (KekropTypeParameter typeParameter : typeParameters) {
            List<Signature.RefTypeSig> bounds = new ArrayList<>();
            if (typeParameter.getBounds().isEmpty()) {
                // A bare <T> is malformed; javac writes <T:Ljava/lang/Object;>, so emit the
                // implicit bound.
                bounds.add(classType(OBJECT_TYPE));
            } else {
                for (KekropTypeArgument bound : typeParameter.getBounds()) {
                    bounds.add(refType(bound.getType()));
                }
            }
            result.add(
                    Signature.TypeParam.of(
                            typeParameter.getName(),
                            bounds.getFirst(),
                            bounds.subList(1, bounds.size()).toArray(Signature.RefTypeSig[]::new)));
        }
        return result;
    }

    /** One {@link KekropType} as a signature node at the current position. */
    @NotNull
    private Signature type(@NotNull KekropType type) {
        return switch (type) {
            // Primitive: only reachable as an array component inside a type argument, or as a
            // method return.
            case KekropSimpleType ignored ->
                    Signature.BaseTypeSig.of(ClassDesc.ofDescriptor(TypeMapper.toDescriptor(type)));
            case KekropTypeVariable typeVariable -> Signature.TypeVarSig.of(typeVariable.getName());
            case KekropArrayType arrayType -> Signature.ArrayTypeSig.of(type(arrayType.getType()));
            case KekropComplexType complexType -> classType(complexType);
            default ->
                    throw new BytecodeException(
                            "Cannot emit type into a signature: unsupported KekropType subtype "
                                    + type.getClass().getName());
        };
    }

    /** A signature node for a reference type (class, type variable or array); a primitive here is a contract violation. */
    @NotNull
    private Signature.RefTypeSig refType(@NotNull KekropType type) {
        if (type(type) instanceof Signature.RefTypeSig refType) {
            return refType;
        }
        throw new BytecodeException(
                "A signature bound or argument must be a reference type, got "
                        + type.getClass().getName());
    }

    /** A class type with its (possibly wildcard) arguments. */
    @NotNull
    private Signature.ClassTypeSig classType(@NotNull KekropComplexType complexType) {
        List<Signature.TypeArg> arguments = new ArrayList<>();
        for (KekropTypeArgument argument : complexType.getArgumentList()) {
            arguments.add(typeArgument(argument));
        }
        return Signature.ClassTypeSig.of(
                ClassDesc.ofInternalName(TypeMapper.toInternalName(complexType)),
                arguments.toArray(Signature.TypeArg[]::new));
    }

    /** One type argument, with a wildcard indicator when the argument is a wildcard. */
    @NotNull
    private Signature.TypeArg typeArgument(@NotNull KekropTypeArgument argument) {
        KekropType type = argument.getType();
        if (type instanceof KekropWildcardType wildcard) {
            return switch (wildcard.getBoundType()) {
                case UNBOUNDED -> Signature.TypeArg.unbounded();
                case EXTENDS -> Signature.TypeArg.extendsOf(refType(wildcard.getBound().getType()));
                case SUPER -> Signature.TypeArg.superOf(refType(wildcard.getBound().getType()));
            };
        }
        // An invariant argument.
        return Signature.TypeArg.of(refType(type));
    }
}
