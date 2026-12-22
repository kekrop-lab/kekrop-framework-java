package org.kekrop.engine.relocate;

/**
 * The handled target for the non-generic-only v1 caveat test: its method
 * {@code identity} carries a type variable in both its parameter and return position. When the class is
 * read from bytecode, the generic {@code Signature} attribute makes the model's parameter/return types
 * {@code KekropTypeVariable} nodes (via the read-side signature resolution).
 * <p>
 * {@link RelocateGenericHandler} then tries to relocate {@code identity}. To record the per-class remap
 * the engine derives the method's {@code name + descriptor} key via the public
 * {@code org.kekrop.bytecode.type.TypeMapper.toDescriptor}, which throws on a {@code KekropTypeVariable}
 * (type variables live in the {@code Signature} attribute, not the erased descriptor). Per the
 * user-approved v1 decision (2026-07-12), the operation must therefore REJECT this method fail-fast with
 * a clear diagnostic — never silently produce a wrong key.
 */
@RelocateFeature
public class RelocateGenericTarget {

    public <T> T identity(T value) {
        return value;
    }
}
