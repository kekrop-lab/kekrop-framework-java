package org.kekrop.bytecode.write;

/**
 * A write-side {@code finally} body: the block the finally-duplication machinery
 * ({@link StatementEmitter} {@code emitTryFinally}/{@code emitAbruptExitThroughFinally}) inlines on the
 * normal-completion path and at every abrupt exit that crosses it. It has exactly two shapes:
 * <ul>
 * <li>{@link ModelFinally} — a real user {@code finally} block, carried as a model
 * {@link org.kekrop.model.ast.statement.KekropStatement} and lowered by the ordinary statement path;</li>
 * <li>{@link ResourceCloseStatement} — the synthetic normal-path close of one try-with-resources resource, which never enters the model and is lowered by {@code emitPlainResourceClose}.</li>
 * </ul>
 * This write-side-only seam exists so the resource close can ride the same finally-inlining machinery as a
 * user {@code finally} <strong>without</strong> being a {@code KekropStatement}: a synthetic node must not
 * implement a model interface (it never reaches the model), so the two are unified here instead.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
sealed interface FinallyBody permits ModelFinally, ResourceCloseStatement {}
