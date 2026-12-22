package org.kekrop.bytecode.write;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * A {@link FinallyBody} wrapping a real user {@code finally} block — a model {@link KekropStatement} lowered by
 * the ordinary statement path ({@link StatementEmitter#emit}). It is the non-synthetic counterpart of
 * {@link ResourceCloseStatement} under the write-side {@link FinallyBody} seam.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 *
 * @param statement the model {@code finally} block this body inlines
 */
record ModelFinally(@NotNull KekropStatement statement) implements FinallyBody {}
