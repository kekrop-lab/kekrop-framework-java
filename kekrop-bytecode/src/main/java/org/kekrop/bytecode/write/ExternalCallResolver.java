package org.kekrop.bytecode.write;

import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression;

/**
 * Write-side SPI seam (BYTECODE-CALLS-1) that supplies the JVM
 * invoke opcode for an {@link ExternalMethodInvocationExpression}.
 * <p>
 * The model node deliberately carries <strong>no {@code static} flag and no "owner is an interface"
 * mark</strong> — the model "cannot lie" about a foreign method it does not own — so the opcode
 * ({@code invokestatic} / {@code invokevirtual} / {@code invokeinterface}) cannot be derived from the
 * model alone. The truth lives in the external {@code .class}; resolving it requires the build classpath,
 * which only the engine layer owns. {@code kekrop-bytecode} therefore takes the answer through this seam and the
 * engine fills it in by inspecting the real external class (BYTECODE-CALLS-1).
 * <p>
 * A pure decision function: given the very invocation node being lowered, it returns its
 * {@link ExternalCallKind}. {@link ExpressionEmitter} lowers the receiver (for the instance kinds) and the
 * arguments, then selects the opcode from the resolved kind — <strong>except</strong> when the node's target is
 * a {@link org.kekrop.model.ast.expression.super_.SuperExpression}, which lowers to {@code invokespecial} on the
 * owner named by the node regardless of the kind (super-ness is carried by the receiver, BYTECODE-CALLS-1).
 * The constant-pool interface flag is {@code isInterface = (kind == INTERFACE)} in every case, the super case
 * included.
 * <p>
 * <strong>Not part of the published facade</strong> — it is an input to
 * {@link org.kekrop.bytecode.BytecodeMapper#write(org.kekrop.model.ast.class_.KekropClass, org.kekrop.bytecode.WriteOptions)}.
 */
@FunctionalInterface
public interface ExternalCallResolver {

    /**
     * The JVM invoke kind of an external call, selecting the opcode: {@code STATIC} → {@code invokestatic},
     * {@code VIRTUAL} → {@code invokevirtual}, {@code INTERFACE} → {@code invokeinterface} (the latter
     * setting the constant-pool reference's interface flag).
     * <p>
     * Only {@code STATIC}/{@code VIRTUAL}/{@code INTERFACE} are modeled: {@code invokespecial} is selected by the
     * receiver rather than by a fourth kind (see {@link #resolve}). The remaining {@code invokespecial}-style
     * external calls — an external {@code private} method and an external {@code <init>}/{@code <clinit>} — are
     * out of scope and rejected fail-fast.
     */
    enum ExternalCallKind {
        STATIC,
        VIRTUAL,
        INTERFACE
    }

    /**
     * The default fail-fast resolver: it invents no opcode and instead fails the write. The plain
     * {@code write} paths thread this so an external invocation reached without an explicit resolver fails
     * fast rather than guessing a dispatch (BYTECODE-CALLS-1).
     */
    ExternalCallResolver FAIL_FAST =
            invocation -> {
                throw new BytecodeException(
                        "Cannot lower external method invocation '"
                                + invocation.getOwnerType().getName()
                                + "."
                                + invocation.getMethodName()
                                + "': no ExternalCallResolver was supplied. Supply one via WriteOptions.withExternalCallResolver(...) and write(model, WriteOptions).");
            };

    /**
     * Resolves the invoke kind for {@code invocation} — the node currently being lowered, so an
     * implementation may inspect the external class it names.
     * <p>
     * <strong>Obligation for a {@code super} receiver (binding on every implementation, BYTECODE-CALLS-6).</strong>
     * When the node's target is a {@link org.kekrop.model.ast.expression.super_.SuperExpression} the emitted
     * opcode is {@code invokespecial}, chosen from the receiver, and the returned kind carries only the
     * constant-pool interface flag: an implementation MUST return {@code INTERFACE} when the owner named by the
     * node is an interface and {@code VIRTUAL} otherwise. Returning {@code STATIC} is a contract violation,
     * rejected fail-fast by the emitter with a {@link BytecodeException}.
     *
     * @param invocation the external method invocation being lowered
     * @return the JVM invoke kind to emit; for a {@code super} receiver, {@code INTERFACE} iff the named owner is
     *         an interface, otherwise {@code VIRTUAL}
     */
    @NotNull
    ExternalCallKind resolve(@NotNull ExternalMethodInvocationExpression invocation);
}
