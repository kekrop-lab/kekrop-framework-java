package org.kekrop.bytecode.write;

import org.jetbrains.annotations.NotNull;

/**
 * Shared write-side array-index guard. The typed array load and store themselves are the builder's
 * {@code arrayLoad}/{@code arrayStore}, keyed by the element's {@code TypeKind}. Used by
 * {@link ExpressionEmitter} (array reads and the {@code ++}/{@code --} read-modify-write) and
 * {@link StatementEmitter} (array element assignment).
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
final class ArrayAccess {

    private ArrayAccess() {
        // Pure utility: no instances.
    }

    /**
     * Guards that an array index value is an {@code int} (JVMS: an array index is an int); a non-int index
     * fails fast rather than emitting invalid bytecode.
     */
    static void requireIntIndex(@NotNull String indexDescriptor) {
        switch (indexDescriptor.charAt(0)) {
            case 'I':
            case 'B':
            case 'C':
            case 'S':
                return;
            default:
                throw new UnsupportedOperationException(
                        "an array index must be an int, got '" + indexDescriptor + "'");
        }
    }
}
