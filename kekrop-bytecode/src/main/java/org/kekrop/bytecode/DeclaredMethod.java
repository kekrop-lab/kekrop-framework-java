package org.kekrop.bytecode;

import org.jetbrains.annotations.NotNull;

/**
 * One method as the compiler declared it in a {@code .class} file: name, raw (erased) descriptor, and
 * access flags, taken verbatim from each {@code MethodModel} of the parsed class
 * (the raw class-file flags, no pseudo-flags) — nothing decoded, transformed, or re-derived.
 * <p>
 * {@link #descriptor()} is deliberately the erased descriptor the classfile actually holds, never a
 * signature rebuilt from a generic {@code signature} attribute — that rebuild is exactly what
 * {@link DeclaredMethodProbe} exists to avoid. See {@link DeclaredMethodProbe} for what this omits
 * ({@code <init>}/{@code <clinit>}) and why.
 *
 * @param name       the method's declared name (e.g. {@code "get"}), never {@code <init>}/{@code <clinit>}
 * @param descriptor the raw, erased JVM method descriptor (e.g. {@code "(I)Ljava/lang/String;"})
 * @param access     the raw access-flag bitset of the method's {@code MethodModel}, unmodified
 */
public record DeclaredMethod(@NotNull String name, @NotNull String descriptor, int access) {}
