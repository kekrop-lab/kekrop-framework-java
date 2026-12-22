package org.kekrop.bytecode.write;

/**
 * A synthetic, write-side-only statement standing for the <em>normal-path</em> close of a single
 * try-with-resources resource: {@code if (r != null) r.close();}. It is never part of a model a
 * handler builds — it exists only so the resource close can ride the existing finally-duplication machinery
 * ({@link StatementEmitter} {@code emitTryFinally}/{@code emitAbruptExitThroughFinally}) as a {@link FinallyBody}:
 * a {@code TryStatement}
 * carrying resources is desugared per JLS §14.20.3 into a basic {@code try} whose {@code finally} is this
 * close, so a {@code return}/{@code break}/{@code continue} in the body inlines the close before leaving,
 * exactly as a user {@code finally} does.
 * <p>
 * Only the <strong>plain</strong> close lives here. The exceptional path — where the close must additionally
 * route its own exception through {@code Throwable.addSuppressed} on the primary exception (JLS §14.20.3) — is
 * emitted separately by {@code StatementEmitter} in the synthetic catch-any handler, so this node stays a
 * uniform block usable on the normal-completion path and at every abrupt exit that crosses it.
 * <p>
 * The node carries the resource's <strong>resolved local slot</strong>, not the model node it came from: the
 * three accepted resource forms (a variable definition {@code Type r = init}, and the JLS 9+ existing-variable
 * forms — a local-variable reference or a method-parameter reference) differ only in how that slot is
 * obtained, and every consumer needs nothing but the slot. Binding the slot once at desugar time is sound
 * because the resource lives in the outer scope for the whole construct, so the slot is stable across every
 * inlined copy of the close.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline; it never reaches the
 * model.
 */
final class ResourceCloseStatement implements FinallyBody {

    private final int resourceSlot;

    ResourceCloseStatement(int resourceSlot) {
        this.resourceSlot = resourceSlot;
    }

    /** The local slot holding the resource this node closes ({@code if (r != null) r.close();}). */
    int getResourceSlot() {
        return resourceSlot;
    }
}
