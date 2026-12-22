package org.kekrop.bytecode;

import java.lang.classfile.ClassHierarchyResolver;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.write.ConstructorResolver;
import org.kekrop.bytecode.write.ExternalCallResolver;

/**
 * Every optional input of {@link BytecodeMapper#write(org.kekrop.model.ast.class_.KekropClass, WriteOptions)}
 * (BYTECODE-FACADE-7). A fully generated class needs none of them and is written through
 * {@link BytecodeMapper#write(org.kekrop.model.ast.class_.KekropClass)} instead.
 * <p>
 * <strong>Original bytes.</strong> {@code originalBytes} is the exact class file the model was read from, the
 * source of every opaque method body (BYTECODE-OPACITY-5); the written class also keeps their class-file version
 * (BYTECODE-VERSION-1). It is {@code null} only where the model carries no opaque body (BYTECODE-OPACITY-3). A
 * model that came from {@link BytecodeMapper#read(byte[])} must be written with its original bytes: without them a
 * bridge method (BYTECODE-BRIDGES-9) is silently dropped.
 * <p>
 * <strong>Hierarchy resolver.</strong> {@code hierarchyResolver} is the Class-File API
 * {@link ClassHierarchyResolver} the writer generates the stack-map frames of a generated body through. When a
 * caller gives none it is simply absent ({@code null}): there is deliberately <em>no</em> default resolver, so the
 * record never invents a guess such as treating an unknown type as {@code Object}. The engine always supplies one
 * (ENGINE-HIERARCHY-5). When a generated body needs a resolver and none is present the writer fails with
 * {@link BytecodeException}, never a silent default (BYTECODE-LOWERING-3).
 *
 * @param originalBytes        the bytes of the class the model was read from, or {@code null} for none
 * @param opaqueSourceRemap    target key to source key for each relocated opaque body; empty for none
 *                             (BYTECODE-RELOCATION-1)
 * @param externalCallResolver supplies the invoke opcode of an external call; defaults to
 *                             {@link ExternalCallResolver#FAIL_FAST} (BYTECODE-CALLS-2)
 * @param constructorResolver  checks a {@code new} expression's synthesised constructor descriptor; defaults to
 *                             {@link ConstructorResolver#PERMISSIVE} (BYTECODE-CREATION-6)
 * @param hierarchyResolver    the class-hierarchy resolver for stack-map generation, or {@code null} for none
 */
public record WriteOptions(
        byte @Nullable [] originalBytes,
        @NotNull Map<String, String> opaqueSourceRemap,
        @NotNull ExternalCallResolver externalCallResolver,
        @NotNull ConstructorResolver constructorResolver,
        @Nullable ClassHierarchyResolver hierarchyResolver) {

    private static final WriteOptions DEFAULTS =
            new WriteOptions(
                    null,
                    Map.of(),
                    ExternalCallResolver.FAIL_FAST,
                    ConstructorResolver.PERMISSIVE,
                    null);

    /**
     * Validates the components and takes an immutable copy of {@code opaqueSourceRemap}, so a later change to the
     * caller's map cannot leak into a write. {@code originalBytes} and {@code hierarchyResolver} may be
     * {@code null}; the byte array is <em>not</em> copied, so the caller must not mutate it while the options are
     * in use.
     *
     * @throws NullPointerException if {@code opaqueSourceRemap}, {@code externalCallResolver} or
     *                              {@code constructorResolver} is {@code null}
     */
    public WriteOptions {
        Objects.requireNonNull(opaqueSourceRemap, "opaqueSourceRemap");
        Objects.requireNonNull(externalCallResolver, "externalCallResolver");
        Objects.requireNonNull(constructorResolver, "constructorResolver");
        // Defensive copy: the record is a value, a later change to the caller's map must not leak
        // into a write.
        opaqueSourceRemap = Map.copyOf(opaqueSourceRemap);
    }

    /**
     * Options with every input at its default: no original bytes, no remap, fail-fast external calls,
     * permissive constructor check, no hierarchy resolver.
     *
     * @return the default options
     */
    @NotNull
    public static WriteOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Default options carrying the given original bytes.
     *
     * @param originalBytes the bytes of the class the model was read from, or {@code null} for none
     * @return options with those bytes and every other input at its default
     */
    @NotNull
    public static WriteOptions ofOriginalBytes(byte @Nullable [] originalBytes) {
        return DEFAULTS.withOriginalBytes(originalBytes);
    }

    /**
     * Copy of these options with other original bytes.
     *
     * @param originalBytes the bytes of the class the model was read from, or {@code null} for none
     * @return the new options; this instance is unchanged
     */
    @NotNull
    public WriteOptions withOriginalBytes(byte @Nullable [] originalBytes) {
        return new WriteOptions(
                originalBytes,
                opaqueSourceRemap,
                externalCallResolver,
                constructorResolver,
                hierarchyResolver);
    }

    /**
     * Copy of these options with another relocation remap.
     *
     * @param opaqueSourceRemap target key to source key for each relocated opaque body; empty for none; copied
     *                          immutably
     * @return the new options; this instance is unchanged
     * @throws NullPointerException if {@code opaqueSourceRemap} is {@code null}
     */
    @NotNull
    public WriteOptions withOpaqueSourceRemap(@NotNull Map<String, String> opaqueSourceRemap) {
        return new WriteOptions(
                originalBytes,
                opaqueSourceRemap,
                externalCallResolver,
                constructorResolver,
                hierarchyResolver);
    }

    /**
     * Copy of these options with another external-call resolver.
     *
     * @param externalCallResolver supplies the invoke opcode of an external call
     * @return the new options; this instance is unchanged
     * @throws NullPointerException if {@code externalCallResolver} is {@code null}
     */
    @NotNull
    public WriteOptions withExternalCallResolver(
            @NotNull ExternalCallResolver externalCallResolver) {
        return new WriteOptions(
                originalBytes,
                opaqueSourceRemap,
                externalCallResolver,
                constructorResolver,
                hierarchyResolver);
    }

    /**
     * Copy of these options with another constructor resolver.
     *
     * @param constructorResolver checks a {@code new} expression's synthesised constructor descriptor
     * @return the new options; this instance is unchanged
     * @throws NullPointerException if {@code constructorResolver} is {@code null}
     */
    @NotNull
    public WriteOptions withConstructorResolver(@NotNull ConstructorResolver constructorResolver) {
        return new WriteOptions(
                originalBytes,
                opaqueSourceRemap,
                externalCallResolver,
                constructorResolver,
                hierarchyResolver);
    }

    /**
     * Copy of these options with a class-hierarchy resolver.
     *
     * @param hierarchyResolver the class-hierarchy resolver for stack-map generation, or {@code null} for none
     * @return the new options; this instance is unchanged
     */
    @NotNull
    public WriteOptions withHierarchyResolver(@Nullable ClassHierarchyResolver hierarchyResolver) {
        return new WriteOptions(
                originalBytes,
                opaqueSourceRemap,
                externalCallResolver,
                constructorResolver,
                hierarchyResolver);
    }
}
