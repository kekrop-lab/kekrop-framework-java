package org.kekrop.bytecode.write;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.block.BlockStatement;
import org.kekrop.model.ast.statement.break_.BreakStatement;
import org.kekrop.model.ast.statement.continue_.ContinueStatement;
import org.kekrop.model.ast.statement.if_.IfStatement;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;
import org.kekrop.model.ast.statement.return_.ReturnStatement;
import org.kekrop.model.ast.statement.throw_.ThrowStatement;
import org.kekrop.model.ast.statement.try_.CatchClause;
import org.kekrop.model.ast.statement.try_.TryStatement;

/**
 * Write-side control-flow reachability helper: whether a statement (or a statement list) can
 * <em>complete normally</em> — i.e. fall through to the instruction that follows it (JLS §14.22). The body
 * back-end uses this to decide whether a trailing {@code return} or a {@code goto} to a merge label is needed
 * <em>and reachable</em>, so it never emits dead code after an unconditional control transfer (which would
 * leave a frameless instruction the JVM verifier rejects).
 * <p>
 * Conservative and scenario-driven: a {@code return}/{@code throw}, and a {@code break}/{@code continue}
 * (an unconditional jump out of / back into a loop), never falls through; an {@code if} without an
 * {@code else} always can (the condition may be false); an {@code if}/{@code else} falls through iff either
 * branch does; a block falls through iff its last statement does (an empty block falls through); a
 * {@code try}/{@code catch}/{@code finally} falls through per JLS §14.21 — a {@code finally} that itself cannot
 * complete normally makes the whole {@code try} statement not fall through, no matter what the try block or
 * catch bodies do; otherwise it falls through iff the try block or some catch body does; every other
 * statement kind (including a loop, whose exit label is reachable) is assumed to fall through.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
final class Flow {

    private Flow() {
        // Pure utility: no instances.
    }

    /** Whether {@code statement} can complete normally (fall through to the next instruction). */
    static boolean fallsThrough(@NotNull KekropStatement statement) {
        return switch (statement) {
            case ReturnStatement ignored -> false;
            case ThrowStatement ignored -> false;
            case BreakStatement ignored -> false;
            case ContinueStatement ignored -> false;
            case BlockStatement block -> fallsThrough(block.getStatements());
            case IfStatement ifStatement -> {
                // An if without an else can always fall through (a false condition skips the
                // then-branch).
                if (ifStatement.getElseStatement() == null) {
                    yield true;
                }
                yield fallsThrough(ifStatement.getThenStatement())
                        || fallsThrough(ifStatement.getElseStatement());
            }
            case TryStatement tryStatement -> {
                // JLS §14.21: a try statement whose finally block cannot complete normally does not
                // complete
                // normally either, regardless of the try block or any catch body — the finally
                // always runs last
                // and, ending in a return/throw/break/continue, overrides whatever the try/catch
                // path would
                // otherwise have done.
                KekropStatement finallyBlock = tryStatement.getFinallyBlock();
                if (finallyBlock != null && !fallsThrough(finallyBlock)) {
                    yield false;
                }
                // Otherwise (no finally, or a finally that itself falls through): falls through if
                // the try block
                // or any catch body can — the exit is reached from whichever completes normally.
                if (fallsThrough(tryStatement.getTryBlock())) {
                    yield true;
                }
                for (CatchClause clause : tryStatement.getCatchClauses()) {
                    if (fallsThrough(clause.getBody())) {
                        yield true;
                    }
                }
                yield false;
            }
            // Conservatively, every other statement kind completes normally.
            default -> true;
        };
    }

    /** Whether {@code statements} can complete normally — governed by its last statement (empty: yes). */
    static boolean fallsThrough(@NotNull ReadOnlyKekropStatementList statements) {
        // Only the last statement governs normal completion; an earlier non-falling-through
        // statement would
        // make the rest dead code, which generated bodies do not produce.
        return statements.isEmpty() || fallsThrough(statements.get(statements.size() - 1));
    }

    /**
     * Whether a {@code finally} body — inlined by the write-side finally-duplication machinery
     * ({@code StatementEmitter} {@code emitTryFinally}/{@code emitAbruptExitThroughFinally}) — itself completes
     * <em>abruptly</em> (JLS §14.1/§14.21), i.e. cannot complete normally: a real user {@code finally} block
     * ({@link ModelFinally}) follows the ordinary statement rule above (negated); the synthetic
     * try-with-resources close ({@link ResourceCloseStatement}, {@code if (r != null) r.close();} with no
     * {@code else}) never completes abruptly, per the {@code if}-without-{@code else} rule — it is never
     * user-authored, so it can never end in a return/throw/break/continue.
     */
    static boolean completesAbruptly(@NotNull FinallyBody finallyBody) {
        return switch (finallyBody) {
            case ModelFinally modelFinally -> !fallsThrough(modelFinally.statement());
            case ResourceCloseStatement ignored -> false;
        };
    }
}
