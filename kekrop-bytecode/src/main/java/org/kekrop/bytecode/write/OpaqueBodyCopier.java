package org.kekrop.bytecode.write;

import java.lang.classfile.AccessFlags;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.classfile.constantpool.Utf8Entry;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.BytecodeException;

/**
 * Passes opaque method bodies through from the original class into the regenerated class
 * (BYTECODE-OPACITY-5). An existing method body is never decoded into the model
 * (there is no decompiler); on write it is carried over as a single unit, without being re-encoded.
 * <p>
 * <strong>One pass over a shared constant pool.</strong> The class is built over
 * {@code ConstantPoolBuilder.of(original)}, so the constant-pool indices inside a body stay valid in the output.
 * A method is taken from the original {@link MethodModel} element by element, <em>except</em> its access flags,
 * which the header supplies: the {@code Code} attribute — with its {@code StackMapTable}, exception table and debug
 * attributes — is therefore byte-identical to the original's (BYTECODE-OPACITY-5), and so are the method's other
 * attributes ({@code Exceptions}, {@code Deprecated}, annotations, …, and a {@code Signature} whose generic types
 * the model still holds as read; otherwise it is rebuilt, BYTECODE-GENERICS-1). There is no second pass
 * and no decoding of the body.
 * <p>
 * <strong>Rename-on-copy (delegation BYTECODE-RELOCATION-1).</strong> A body may be copied out from under a
 * <em>different</em> source name than the one it is emitted under: the delegation transform
 * ({@code @Loggable} and friends) moves an existing body verbatim into a differently-named synthetic
 * helper. The mapping handed here is keyed by the <em>source</em> {@code name + descriptor} present in the
 * original bytes and valued by the {@link OpaqueMethodTarget} header to write it out under. For a
 * non-relocated body the target name equals the source name, so the ordinary same-name copy is the identity
 * case of the same path. The descriptor is unchanged either way, so the relocated body is the same pass-through
 * under the target name — only the method header differs.
 * <p>
 * <strong>Re-flag-on-copy (delegation BYTECODE-RELOCATION-3).</strong> The header is written with the
 * <em>model's</em> {@code access}, not the bitset of the source class file: the model is
 * authoritative for a method's header, and only its body is opaque (BYTECODE-RELOCATION-3). Without this a relocated helper
 * could not be made {@code private} — the model would say {@code private} and the class file would stay
 * {@code public}, silently widening the woven class's API. Access level is not part of the descriptor, so
 * re-flagging changes nothing about the source-key match or the pass-through.
 * <p>
 * <strong>Except the body-coupled structural flags.</strong> The model owns the header, but
 * three flags are not a free choice over a body that is passed through unchanged: {@code ACC_STATIC},
 * {@code ACC_ABSTRACT} and {@code ACC_NATIVE}. They must agree with the source, and a disagreement is rejected
 * fail-fast here, before the body is passed through — see {@link #BODY_COUPLED_FLAGS}. {@code ACC_SYNCHRONIZED} is deliberately NOT in that set:
 * the JVM performs the monitor enter/exit from the flag itself, so flipping it over a copied body is a
 * legitimate, model-driven change. A {@code <clinit>} is exempt from the check entirely — its access is pinned
 * by JVM rule rather than modelled, so there is no model claim to contradict (see
 * {@link #checkBodyCoupledFlags}).
 * <p>
 * <strong>Unmodelled source flags are preserved.</strong> The model has no home for {@code ACC_SYNTHETIC},
 * {@code ACC_BRIDGE} or {@code ACC_VARARGS} (BYTECODE-MODIFIERS-7) — those bits are
 * dropped on read, so the model cannot state them and taking the whole bitset from the model would
 * <em>erase</em> them from a body it merely passes through. They are therefore OR-ed back from the source, which
 * keeps a non-relocated copy bit-identical to the source. The {@code Deprecated} mark is an attribute of the
 * method and travels with it.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline, driven by
 * {@link ClassEmitter}.
 */
public final class OpaqueBodyCopier {

    /**
     * The source {@code access} bits carried over onto the copied header: the method-level JVM
     * flags {@code KekropModifier}/{@code AccessLevel} deliberately do not model (BYTECODE-MODIFIERS-7), which
     * are consequently dropped on read and cannot be restated by the model on write. {@code ACC_MANDATED}
     * is absent because it is not a {@code method_info} flag (JVMS §4.6), and {@code ACC_SUPER} because at
     * method level that bit is {@code ACC_SYNCHRONIZED} — which the model does carry (BYTECODE-MODIFIERS-2).
     */
    private static final int UNMODELLED_SOURCE_FLAGS =
            ClassFile.ACC_SYNTHETIC | ClassFile.ACC_BRIDGE | ClassFile.ACC_VARARGS;

    /**
     * The {@code access} bits that are <strong>coupled to the body</strong> and therefore may NOT be
     * re-declared by the model over a pass-through — the model must agree with the source or the copy is
     * rejected ({@link #checkBodyCoupledFlags}). Each one contradicts the {@code Code} being carried over:
     * <ul>
     *   <li>{@code ACC_STATIC} — it decides whether local slot 0 is {@code this}, so flipping it shifts every
     *       local slot against the passed-through {@code max_locals}/{@code StackMapTable} → {@code VerifyError} on
     *       load (or silently wrong behaviour);</li>
     *   <li>{@code ACC_ABSTRACT} / {@code ACC_NATIVE} — a method carrying either flag must have NO {@code Code}
     *       attribute (JVMS §4.7.3), yet a pass-through is precisely a {@code Code} attribute.</li>
     * </ul>
     * The set is exactly these three. {@code ACC_SYNCHRONIZED} is deliberately excluded: the monitor
     * enter/exit is performed by the JVM from the flag, not encoded in the body, so the model may flip it.
     * Nothing else in {@code method_info} (JVMS §4.6) constrains the body's shape.
     * <p>
     * The channel is otherwise silent, which is why the check lives here: nothing in the pass-through compares
     * the flags with the body, and {@code ClassFile.verify} is a test-only gate ({@link ClassEmitter}), not a
     * production one. Without this guard an impossible model would leave as an invalid class file rather than as an
     * exception.
     */
    private static final int BODY_COUPLED_FLAGS =
            ClassFile.ACC_STATIC | ClassFile.ACC_ABSTRACT | ClassFile.ACC_NATIVE;

    /**
     * Passes each mapped source method from {@code original} to {@code classBuilder}, writing
     * its header under the mapped target name and access. A method is copied iff its {@code name + descriptor}
     * key is a key of {@code opaqueSources} (the descriptor begins with {@code '('}, so the concatenation is
     * unambiguous); it is written out under the associated {@link OpaqueMethodTarget} — model-derived name and
     * access, plus the source's unmodelled flags — with its descriptor and every attribute taken unchanged from the
     * source. Every non-matching member is skipped — the caller emits the structural parts and any non-opaque
     * method from the model.
     *
     * @param original      the parsed original class; the builder must have been created over a constant pool
     *                      shared with it ({@code ConstantPoolBuilder.of(original)}), otherwise the bodies are
     *                      re-encoded instead of passed through
     * @param classBuilder  the class builder the regenerated class is being emitted into
     * @param opaqueSources source {@code name + descriptor} key → the target header to emit the copy under
     * @throws BytecodeException if a mapped method's modelled header disagrees with the copied body on a
     *                           {@link #BODY_COUPLED_FLAGS body-coupled flag}
     */
    public void copy(
            @NotNull ClassModel original,
            @NotNull ClassBuilder classBuilder,
            @NotNull Map<String, OpaqueMethodTarget> opaqueSources) {
        for (MethodModel method : original.methods()) {
            Utf8Entry sourceName = method.methodName();
            Utf8Entry descriptor = method.methodType();
            OpaqueMethodTarget target =
                    opaqueSources.get(sourceName.stringValue() + descriptor.stringValue());
            if (target == null) {
                continue;
            }
            int sourceAccess = method.flags().flagsMask();
            checkBodyCoupledFlags(
                    original.thisClass().asInternalName(),
                    sourceName.stringValue(),
                    target.name(),
                    descriptor.stringValue(),
                    sourceAccess,
                    target.access());
            // The header is written under the target name and the model's access — both identical
            // to the source's
            // for an unchanged, non-relocated body. Every attribute of the source method (the Code
            // with its StackMapTable among them) is passed through unchanged, except a Signature
            // the model's generic types no longer match: the constant pool is shared with the
            // original, so nothing is re-encoded.
            int targetAccess = target.access() | (sourceAccess & UNMODELLED_SOURCE_FLAGS);
            Utf8Entry targetName =
                    target.name().equals(sourceName.stringValue())
                            ? sourceName
                            : classBuilder.constantPool().utf8Entry(target.name());
            OpaqueMethodTarget.Types types = target.types();
            WrittenClass.Rebuilt rebuilt =
                    types != null && DescriptorErasure.WRITTEN.isBound()
                            ? DescriptorErasure.WRITTEN.get().rebuiltSignature(method, types)
                            : null;
            classBuilder.withMethod(
                    targetName,
                    descriptor,
                    targetAccess,
                    methodBuilder -> {
                        method.forEach(element -> {
                            // The access flags are the header's, not the source's; so is the
                            // Signature of a member whose generic types changed
                            // (BYTECODE-GENERICS-1).
                            if (!(element instanceof AccessFlags)
                                    && !(rebuilt != null
                                            && element instanceof SignatureAttribute)) {
                                methodBuilder.with(element);
                            }
                        });
                        if (rebuilt != null && rebuilt.signature() != null) {
                            methodBuilder.with(
                                    SignatureAttribute.of(
                                            classBuilder
                                                    .constantPool()
                                                    .utf8Entry(rebuilt.signature())));
                        }
                    });
        }
    }

    /**
     * Rejects a modelled header that contradicts the body it is copied onto, comparing the two bitsets masked
     * to {@link #BODY_COUPLED_FLAGS}. This is the only point where the modelled target access and the source's
     * {@code access} meet, so it is where the disagreement can be seen at all.
     * <p>
     * The source's value is deliberately NOT taken silently: the model asked for something the copy channel
     * cannot deliver, and quietly overriding it would make a handler's declared intent vanish without a trace
     * — exactly the "silently widened API" failure this exists to close, in the opposite direction.
     * <p>
     * <strong>{@code <clinit>} is exempt, because the guard's premise does not hold for it.</strong> The check
     * exists to catch "the MODEL declared something impossible over a copied body" — but a static initializer's
     * access is never a model claim: {@code ClassEmitter.collectOpaqueSources} pins it to {@code ACC_STATIC} by
     * JVM rule (JVMS §2.9.2), ignoring the model, and the read side does not even record it (a {@code <clinit>}
     * is captured as a bare "this class has an opaque static initializer" mark). So there is nothing the model
     * could be contradicting, and both halves of the diagnostic below would be category errors: there is no
     * flag for the author to change. The exemption is also unconditionally safe — the {@code ACC_STATIC}
     * rationale is about local slot 0 being {@code this}, and a class initializer never has a receiver
     * regardless of the flag. Without this, a legal source {@code <clinit>} lacking {@code ACC_STATIC} (the
     * flag is only required from major 51.0; JVMS §4.6) would be read as an ordinary opaque static initializer,
     * be pinned to {@code ACC_STATIC} here, and fail a class that emitted fine before the guard existed.
     *
     * @throws BytecodeException if the two bitsets differ on any body-coupled flag
     */
    private static void checkBodyCoupledFlags(
            @NotNull String ownerInternalName,
            @NotNull String sourceName,
            @NotNull String targetName,
            @NotNull String descriptor,
            int sourceAccess,
            int targetAccess) {
        if (targetName.equals("<clinit>")
                || ((sourceAccess ^ targetAccess) & BODY_COUPLED_FLAGS) == 0) {
            return;
        }
        // Name the TARGET member: the culprit is always the model's header, and on the relocation
        // path
        // (m$original ← m) the source name is the pre-existing method, which is not what the author
        // declared.
        String member = ownerInternalName.replace('/', '.') + '.' + targetName + descriptor;
        String copiedFrom =
                targetName.equals(sourceName)
                        ? ""
                        : " (copied from '" + sourceName + descriptor + "')";
        throw new BytecodeException(
                "Cannot copy the opaque body of '"
                        + member
                        + '\''
                        + copiedFrom
                        + ": the model's header contradicts the body being copied — "
                        + describeDisagreements(sourceAccess, targetAccess)
                        + ". The body is carried over as a Code attribute passed through unchanged, so these flags are not "
                        + "the model's to re-declare: flipping ACC_STATIC shifts every local slot against the passed-through "
                        + "max_locals/StackMapTable, and ACC_ABSTRACT/ACC_NATIVE forbid the Code attribute a copy always "
                        + "emits (JVMS §4.7.3). Change the flag on a generated body instead, or relocate the body under a"
                        + " header that matches it.");
    }

    /** Lists each body-coupled flag the two bitsets disagree on, naming the direction of each disagreement. */
    @NotNull
    private static String describeDisagreements(int sourceAccess, int targetAccess) {
        StringBuilder disagreements = new StringBuilder();
        appendDisagreement(
                disagreements, sourceAccess, targetAccess, ClassFile.ACC_STATIC, "ACC_STATIC");
        appendDisagreement(
                disagreements, sourceAccess, targetAccess, ClassFile.ACC_ABSTRACT, "ACC_ABSTRACT");
        appendDisagreement(
                disagreements, sourceAccess, targetAccess, ClassFile.ACC_NATIVE, "ACC_NATIVE");
        return disagreements.toString();
    }

    /** Appends one flag's disagreement to {@code out}, or nothing when the two bitsets agree on it. */
    private static void appendDisagreement(
            @NotNull StringBuilder out,
            int sourceAccess,
            int targetAccess,
            int flag,
            @NotNull String flagName) {
        if (((sourceAccess ^ targetAccess) & flag) == 0) {
            return;
        }
        if (!out.isEmpty()) {
            out.append("; ");
        }
        out.append(flagName)
                .append(": the model ")
                .append((targetAccess & flag) != 0 ? "sets" : "clears")
                .append(" it, the source body ")
                .append((sourceAccess & flag) != 0 ? "sets" : "clears")
                .append(" it");
    }
}
