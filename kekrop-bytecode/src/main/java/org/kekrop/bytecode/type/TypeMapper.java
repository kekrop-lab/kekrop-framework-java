package org.kekrop.bytecode.type;

import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Pure, stateless, bidirectional converter between {@link KekropType} and the JVM textual forms used
 * by the class-file layer: type descriptors and internal names. Scenario-independent, so its contract is stable and
 * may be pinned (and tested) ahead of the stateful node mappers.
 * <p>
 * <strong>:</strong> primitive types ({@code KekropSimpleType}), reference types
 * ({@link KekropComplexType} without arguments), and arrays ({@code KekropArrayType}). Generic
 * signatures (type arguments, wildcards, type variables) are a later step and are handled separately
 * via the {@code Signature} attribute, not here.
 * <p>
 * <strong>Not part of the published API</strong> — an internal building block of the translator.
 */
public final class TypeMapper {

    private TypeMapper() {
        // Pure utility: no instances.
    }

    /**
     * Converts a model type to its JVM type descriptor (e.g. {@code int} → {@code "I"},
     * {@code java.lang.String} → {@code "Ljava/lang/String;"}, {@code int[]} → {@code "[I"}).
     *
     * @param type the model type; only a primitive/void, an argument-free reference or an array of those maps
     * @return the JVM type descriptor, never {@code null}
     * @throws BytecodeException if {@code type} is a type variable or wildcard (generic-signature nodes have no
     *                           descriptor form), or an unmapped primitive kind
     */
    @NotNull
    public static String toDescriptor(@NotNull KekropType type) {
        return switch (type) {
            case KekropSimpleType simpleType -> primitiveDescriptor(simpleType);
            // One '[' per dimension; recurse so nested arrays prepend a bracket each.
            case KekropArrayType arrayType -> "[" + toDescriptor(arrayType.getType());
            // Argument-free reference: generics live in the Signature attribute, never the
            // descriptor.
            case KekropComplexType complexType -> "L" + toInternalName(complexType) + ";";
            // Type variables / wildcards are generic-signature nodes, out of the descriptor scope.
            default ->
                    throw new BytecodeException(
                            "Cannot map type to a JVM descriptor: unsupported KekropType subtype "
                                    + type.getClass().getName()
                                    + " (name '"
                                    + type.getName()
                                    + "')");
        };
    }

    /**
     * Parses a JVM type descriptor back into the model type (inverse of {@link #toDescriptor}).
     *
     * @param descriptor the JVM type descriptor (a primitive/void character, {@code L...;} or {@code [...})
     * @return the model type, never {@code null}
     * @throws BytecodeException if the descriptor is empty, a reference descriptor lacks its trailing
     *                           {@code ;}, a primitive descriptor is longer than one character or unknown, or the
     *                           embedded internal name is not a valid qualified name
     */
    @NotNull
    public static KekropType fromDescriptor(@NotNull String descriptor) {
        if (descriptor.isEmpty()) {
            throw new BytecodeException("Cannot parse an empty type descriptor");
        }
        char prefix = descriptor.charAt(0);
        return switch (prefix) {
            case '[' ->
                    // Array: the component is the remainder of the descriptor. A trailing '[' with
                    // no
                    // component (descriptor "[") recurses into the empty-descriptor guard above.
                    new KekropArrayTypeBuilder()
                            .withType(fromDescriptor(descriptor.substring(1)))
                            .build();
            case 'L' -> {
                // Reference: must be 'L' + internal name + ';'. A missing terminator is malformed.
                if (descriptor.charAt(descriptor.length() - 1) != ';') {
                    throw new BytecodeException(
                            "Malformed reference descriptor (missing trailing ';'): " + descriptor);
                }
                yield fromInternalName(descriptor.substring(1, descriptor.length() - 1));
            }
            default -> {
                // Anything else must be a single-character primitive/void descriptor.
                if (descriptor.length() != 1) {
                    throw new BytecodeException("Malformed type descriptor: " + descriptor);
                }
                yield new KekropSimpleTypeBuilder().withType(primitiveType(prefix)).build();
            }
        };
    }

    /**
     * Converts a reference type to its JVM internal name (e.g. {@code java.lang.String} →
     * {@code "java/lang/String"}). Used for class-header positions (own name, superclass, interfaces)
     * where the bytecode carries internal names rather than descriptors.
     *
     * @param type the reference type
     * @return the JVM internal name
     */
    @NotNull
    public static String toInternalName(@NotNull KekropComplexType type) {
        return type.getName().replace('.', '/');
    }

    /**
     * Builds a reference type from a JVM internal name (inverse of {@link #toInternalName}). The
     * result carries no type arguments — generics live in the {@code Signature} attribute, not in
     * internal names.
     *
     * @param internalName the JVM internal name, e.g. {@code java/util/Map}
     * @return the reference type, never {@code null}
     * @throws BytecodeException if the name is blank or not a valid qualified name once {@code /} is read as
     *                           {@code .} (the model's {@code KekropStructureException} is retained as the cause)
     */
    @NotNull
    public static KekropComplexType fromInternalName(@NotNull String internalName) {
        // Guard blank/empty up front so the failure surfaces as the module's single
        // BytecodeException
        // rather than a downstream model-validation error on an obviously empty name.
        if (internalName.isBlank()) {
            throw new BytecodeException("Cannot parse a blank internal name");
        }
        String qName = internalName.replace('/', '.');
        try {
            return new KekropComplexTypeBuilder().withQName(qName).build();
        } catch (KekropStructureException e) {
            // The model rejects names that are not valid qualified identifiers; re-wrap so the
            // facade
            // exposes one failure type for malformed bytecode input.
            throw new BytecodeException("Malformed internal name: " + internalName, e);
        }
    }

    /** Maps a model primitive/void kind to its single-character JVM descriptor. */
    @NotNull
    private static String primitiveDescriptor(@NotNull KekropSimpleType type) {
        for (SimpleTypeEnum kind : SimpleTypeEnum.values()) {
            if (type.is(kind)) {
                return String.valueOf(primitiveChar(kind));
            }
        }
        // Unreachable: the loop above is exhaustive over SimpleTypeEnum. Kept as a fail-fast guard
        // in case a new primitive kind is added without updating this mapper.
        throw new BytecodeException("Unmapped primitive kind for type '" + type.getName() + "'");
    }

    /** The JVM descriptor character for a primitive/void kind (JVMS Table 4.3-A). */
    private static char primitiveChar(@NotNull SimpleTypeEnum kind) {
        return switch (kind) {
            case BOOLEAN -> 'Z';
            case BYTE -> 'B';
            case CHAR -> 'C';
            case DOUBLE -> 'D';
            case FLOAT -> 'F';
            case INT -> 'I';
            case LONG -> 'J';
            case SHORT -> 'S';
            case VOID -> 'V';
        };
    }

    /** Inverse of {@link #primitiveChar}: the primitive/void kind for a descriptor character. */
    @NotNull
    private static SimpleTypeEnum primitiveType(char descriptorChar) {
        return switch (descriptorChar) {
            case 'Z' -> SimpleTypeEnum.BOOLEAN;
            case 'B' -> SimpleTypeEnum.BYTE;
            case 'C' -> SimpleTypeEnum.CHAR;
            case 'D' -> SimpleTypeEnum.DOUBLE;
            case 'F' -> SimpleTypeEnum.FLOAT;
            case 'I' -> SimpleTypeEnum.INT;
            case 'J' -> SimpleTypeEnum.LONG;
            case 'S' -> SimpleTypeEnum.SHORT;
            case 'V' -> SimpleTypeEnum.VOID;
            default ->
                    throw new BytecodeException(
                            "Unknown primitive descriptor character: '" + descriptorChar + "'");
        };
    }
}
