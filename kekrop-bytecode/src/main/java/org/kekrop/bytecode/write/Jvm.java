package org.kekrop.bytecode.write;

import java.lang.classfile.TypeKind;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import org.jetbrains.annotations.NotNull;

/**
 * Shared write-side conversions from the descriptor and internal-name strings the model layer produces to the
 * typed Class-File API descriptors ({@link TypeKind}, {@link ClassDesc}, {@link MethodTypeDesc}) the emitters
 * hand to the builders. Pure and stateless.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
final class Jvm {

    private Jvm() {
        // Pure utility: no instances.
    }

    /**
     * The {@link TypeKind} of a value of the given erased JVM descriptor: a primitive keeps its own kind
     * ({@code boolean}, {@code byte}, {@code char} and {@code short} load and store as {@code int}), an object or
     * array is {@link TypeKind#REFERENCE}, and {@code V} is {@link TypeKind#VOID}.
     */
    @NotNull
    static TypeKind kind(@NotNull String descriptor) {
        return TypeKind.fromDescriptor(descriptor);
    }

    /** The class descriptor of an erased type descriptor (an object type or an array type). */
    @NotNull
    static ClassDesc classDesc(@NotNull String descriptor) {
        return ClassDesc.ofDescriptor(descriptor);
    }

    /** The class descriptor of a class given by its internal (slash-separated) name. */
    @NotNull
    static ClassDesc ofInternalName(@NotNull String internalName) {
        return ClassDesc.ofInternalName(internalName);
    }

    /** The method type of a JVM method descriptor {@code (params)return}. */
    @NotNull
    static MethodTypeDesc methodType(@NotNull String descriptor) {
        return MethodTypeDesc.ofDescriptor(descriptor);
    }

    /** The operand-stack (and local-slot) width of a value of the given descriptor: 0 for {@code V}, 2 for {@code J}/{@code D}, else 1. */
    static int slots(@NotNull String descriptor) {
        return kind(descriptor).slotSize();
    }
}
