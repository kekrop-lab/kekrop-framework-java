package org.kekrop.bytecode;

import java.lang.classfile.ClassFile;
import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.read.ClassModelVisitor;
import org.kekrop.bytecode.read.ModuleModelVisitor;
import org.kekrop.bytecode.write.ClassEmitter;
import org.kekrop.bytecode.write.ModuleEmitter;
import org.kekrop.bytecode.write.NestingAttributes;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.module.module.KekropModule;

/**
 * Public facade of the {@code kekrop-bytecode} translator: turns one class file into the Kekrop model and
 * back, through the JDK Class-File API.
 * <p>
 * <strong>Stateless and per-class.</strong> One call handles exactly one class and calls never
 * influence each other, so an instance may be freely reused or recreated.
 * <p>
 * <strong>The consumer is the engine, not handlers.</strong> {@link #read(byte[])} runs during the
 * scan/load phase and {@link #write(KekropClass, WriteOptions)} at the very end of a build. Handlers never see the class-file layer;
 * they only ever touch the {@link KekropClass} model.
 * <p>
 * The dotted-qualified-name (model) ↔ internal-name/descriptor (bytecode) boundary is handled here,
 * never by the caller. On failure every method throws {@link BytecodeException} and yields nothing —
 * no half-built model and no half-written byte array.
 * <p>
 * Full contract and the model↔bytecode correspondence: the facts under {@code docs/kekrop-bytecode/}
 * (start at BYTECODE-FACADE-1).
 */
public final class BytecodeMapper {

    /**
     * Reads a single well-formed class file into the Kekrop model, choosing the concrete
     * {@link KekropClass} subtype (plain / interface / enum / annotation / record) from the access
     * flags. Populates the structural model (header, modifiers, fields, method signatures, throws,
     * annotations, generic signatures, permitted subclasses) per the current implementation step.
     * <p>
     * Nested classes are shallow at this level (name + access); deep nested models are stitched by
     * the engine on demand, not by a single {@code read}.
     *
     * @param classBytes the raw bytes of one {@code .class} file
     * @return the class model
     * @throws BytecodeException if the input is malformed or unsupported
     */
    @NotNull
    public KekropClass<?> read(byte @NotNull [] classBytes) {
        try {
            // Read is a plain traversal of the parsed ClassModel; the reader accumulates the model.
            return new ClassModelVisitor(ClassFile.of().parse(classBytes)).getResult();
        } catch (BytecodeException e) {
            // Already the facade's single failure type (e.g. wrapped by getResult()); never
            // double-wrap.
            throw e;
        } catch (RuntimeException e) {
            // The Class-File API rejects malformed/unsupported input with unchecked JDK exceptions
            // (IllegalArgumentException, IndexOutOfBoundsException, ...). The facade owes one
            // failure type, so re-wrap any such parse failure as
            // BytecodeException — mirroring the symmetric guard in ClassEmitter.emit(). Nothing
            // partial escapes: the model is returned only once, fully built.
            throw new BytecodeException("Cannot read class bytes: " + e.getMessage(), e);
        }
    }

    /**
     * Regenerates a complete, JVM-valid class file for a <strong>fully generated</strong> class: no original
     * bytes and no resolvers (BYTECODE-FACADE-7). Whole-class regeneration, not an in-place patch. The produced
     * bytes are guaranteed to pass {@code ClassFile.verify} before any classloading. Attributes the model
     * does not capture are not reconstructed; this is accepted by design, which is why the engine re-emits only
     * changed classes. A class written without original bytes is written at class-file major version 69
     * (BYTECODE-VERSION-1).
     * <p>
     * A body read from bytecode is opaque, and this overload has no original bytes to copy it from, so it
     * throws {@link BytecodeException} (BYTECODE-OPACITY-6). A generated body whose stack-map generation needs the
     * class hierarchy cannot be written here either, because this overload carries no
     * {@code ClassHierarchyResolver}: it throws {@link BytecodeException} (BYTECODE-LOWERING-3).
     * <p>
     * <strong>Never use this overload for a model that was {@link #read(byte[])} from bytecode.</strong> A
     * bridge method (BYTECODE-MODIFIERS-7) is skipped on read and never enters the model at all, so with no
     * original bytes to reconstruct one from, this overload silently drops it, with no exception
     * (BYTECODE-BRIDGES-9). Write such a model through {@link #write(KekropClass, WriteOptions)} with the exact
     * bytes it was read from.
     *
     * @param model the class model to emit
     * @return the bytes of the regenerated {@code .class} file
     * @throws BytecodeException if the model cannot be emitted to valid bytecode
     */
    public byte @NotNull [] write(@NotNull KekropClass<?> model) {
        // Write is pull-based: walk the model and build the class (whole-class regeneration).
        return new ClassEmitter().emit(model);
    }

    /**
     * Regenerates a complete, JVM-valid class file from the model with every optional input in
     * {@code options} (BYTECODE-FACADE-7): the original bytes that opaque bodies are passed through from
     * without re-encoding (BYTECODE-OPACITY-5), the relocation remap (BYTECODE-RELOCATION-1), the external-call
     * resolver (BYTECODE-CALLS-1), the constructor resolver (BYTECODE-CREATION-5) and the class-hierarchy resolver.
     * <p>
     * The structural parts (header, fields, method signatures, ...) are regenerated from the model, so a
     * handler's structural edits take effect while untouched opaque bodies survive unchanged. Without original
     * bytes in the options, an opaque body (or a relocation remap) throws {@link BytecodeException}
     * (BYTECODE-OPACITY-6), and a bridge method of a model read from bytecode is silently dropped
     * (BYTECODE-BRIDGES-9). The class keeps the class-file version of the original bytes, or is written at
     * major version 69 when there are none (BYTECODE-VERSION-1).
     * <p>
     * The class-hierarchy resolver in the options is what the stack-map generation of a generated body merges
     * types through. There is no default: a generated body that needs the hierarchy while the options carry no
     * resolver is rejected with {@link BytecodeException} (BYTECODE-LOWERING-3).
     *
     * <p>
     * An interface, enum or annotation type whose concrete members or fields the read skipped is not written
     * over its original bytes: the write fails instead of dropping them (BYTECODE-OPACITY-12).
     *
     * @param model   the class model to emit
     * @param options the optional inputs of the write
     * @return the bytes of the regenerated {@code .class} file
     * @throws BytecodeException if the model cannot be emitted to valid bytecode
     */
    public byte @NotNull [] write(@NotNull KekropClass<?> model, @NotNull WriteOptions options) {
        return new ClassEmitter()
                .emit(
                        model,
                        options.originalBytes(),
                        options.opaqueSourceRemap(),
                        options.externalCallResolver(),
                        options.constructorResolver(),
                        options.hierarchyResolver());
    }

    /**
     * Applies the nesting facts only the whole build knows to an already written class file: nothing but the
     * attributes the patch names changes (BYTECODE-NESTING-5, BYTECODE-NESTING-6).
     *
     * @param classBytes the bytes of one {@code .class} file
     * @param patch      what the class must say
     * @return {@code classBytes} itself when the class already says it, else the patched bytes
     * @throws BytecodeException if the input is malformed or unsupported
     */
    public byte @NotNull [] patchNesting(byte @NotNull [] classBytes, @NotNull NestingPatch patch) {
        try {
            return NestingAttributes.patch(classBytes, patch);
        } catch (RuntimeException e) {
            throw new BytecodeException("Cannot patch class bytes: " + e.getMessage(), e);
        }
    }

    /**
     * Reads a {@code module-info.class} into the {@link KekropModule} model. This is a SEPARATE path
     * from {@link #read(byte[])}: a module descriptor is not a {@link KekropClass} — its name
     * {@code module-info} is not a valid qualified name and {@code ACC_MODULE} has no class subtype —
     * so the module is translated through its own facade entry (BYTECODE-MODULES-1).
     *
     * @param moduleBytes the raw bytes of one {@code module-info.class} file
     * @return the module model
     * @throws BytecodeException if the input is malformed or unsupported
     */
    @NotNull
    public KekropModule readModule(byte @NotNull [] moduleBytes) {
        try {
            // Read is a plain traversal of the parsed ClassModel's Module attribute.
            return new ModuleModelVisitor(ClassFile.of().parse(moduleBytes)).getResult();
        } catch (BytecodeException e) {
            // Already the facade's single failure type (e.g. wrapped by getResult()); never
            // double-wrap.
            throw e;
        } catch (RuntimeException e) {
            // The Class-File API rejects malformed/unsupported input with unchecked JDK exceptions;
            // the
            // facade owes one failure type, so re-wrap, mirroring read(byte[]). Nothing partial
            // escapes.
            throw new BytecodeException("Cannot read module bytes: " + e.getMessage(), e);
        }
    }

    /**
     * Regenerates a {@code module-info.class} from the {@link KekropModule} model — the write
     * counterpart of {@link #readModule(byte[])} and, like it, a separate facade path from
     * {@link #write(KekropClass)} (BYTECODE-MODULES-1).
     *
     * @param module the module model to emit
     * @return the bytes of the regenerated {@code module-info.class} file
     * @throws BytecodeException if the model cannot be emitted to valid bytecode
     */
    public byte @NotNull [] writeModule(@NotNull KekropModule module) {
        // Write is pull-based: walk the module model and build the module descriptor (whole-module
        // regeneration).
        return new ModuleEmitter().emit(module);
    }
}
