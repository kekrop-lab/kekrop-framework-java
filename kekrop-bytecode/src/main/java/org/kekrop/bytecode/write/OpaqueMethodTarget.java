package org.kekrop.bytecode.write;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;

/**
 * The <strong>header</strong> an opaque method body is emitted under on a verbatim copy
 * (BYTECODE-RELOCATION-3): the target method name, the target {@code access} bitset and the generic types, all
 * taken from the <em>model</em>.
 * <p>
 * <strong>Why a carrier and not a bare name.</strong> The copy pass was taught to
 * <em>rename</em> a relocated body, so the model→copier channel carried a name alone
 * ({@code sourceKey → targetName}). Nothing carried the {@code access} bitset, so the copier had no choice
 * but to re-emit the flags of the <em>source class file</em> — which made a modelled access
 * level inert on an opaque method. The delegation transform needs exactly that knob: the relocated
 * {@code <name>$original} helper must be emitted {@code private}, or weaving silently widens the woven
 * class's public API. Carrying {@code (name, access)} instead of a name closes the channel gap.
 * <p>
 * This is consistent with BYTECODE-RELOCATION-3, not an exception to it: the model is authoritative for a method's
 * <strong>header</strong>; only its <strong>body</strong> is opaque. The header fields the model cannot
 * express are handled separately — see {@link OpaqueBodyCopier} on the unmodelled source flags.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline, produced by
 * {@link ClassEmitter} and consumed by {@link OpaqueBodyCopier}.
 *
 * @param name   the method name to write the copied header under; equal to the source name for a
 *               non-relocated body
 * @param access the JVM {@code access} bitset derived from the model's modifiers
 *               ({@code ModifierMapper.toAccessFlags})
 * @param types  the model's generic types, which decide the copy's {@code Signature} (BYTECODE-GENERICS-1), or
 *               {@code null} to copy the source's
 */
public record OpaqueMethodTarget(@NotNull String name, int access, @Nullable Types types) {

    /** A target whose {@code Signature} is the source's: a member the model holds no generic types for. */
    public OpaqueMethodTarget(@NotNull String name, int access) {
        this(name, access, null);
    }

    /**
     * The generic types the model holds for a copied member.
     *
     * @param typeParameters the member's type parameters, empty for a constructor
     * @param parameterTypes the parameter types
     * @param returnType     the return type, {@code void} for a constructor
     */
    public record Types(
            @NotNull List<KekropTypeParameter> typeParameters,
            @NotNull List<KekropType> parameterTypes,
            @NotNull KekropType returnType) {}
}
