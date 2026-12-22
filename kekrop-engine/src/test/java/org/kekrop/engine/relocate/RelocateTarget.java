package org.kekrop.engine.relocate;

/**
 * The handled target for the relocate-body-to-helper end-to-end oracle. Its method
 * {@code m()} carries a real (opaque) body returning {@link #ORIGINAL_VALUE}; when the class is read
 * from bytecode that body maps to a single {@code UnparsedStatement} — the write-side opaque trigger,
 * carried verbatim, never decompiled (BYTECODE-OPACITY-1).
 * <p>
 * {@link RelocateBodyToHelperHandler} relocates that opaque body into a renamed helper
 * ({@code m$original}) and adds a freshly generated {@code m} wrapper that delegates to the helper and
 * adds {@link RelocateBodyToHelperHandler#WRAPPER_DELTA}. The oracle then asserts {@code m()} returns
 * {@code ORIGINAL_VALUE + WRAPPER_DELTA} — proving the original behaviour survived the relocation and
 * the wrapper's addition took effect.
 * <p>
 * Top-level public with a public no-arg constructor (the implicit default), so its compiled
 * {@code .class} carries a real opaque constructor body (exercising the opaque-copy write path) and the
 * reload oracle can instantiate it reflectively. It extends {@code Object} and returns {@code int}, so
 * the reloaded class links with no external dependency.
 */
@RelocateFeature
public class RelocateTarget {

    /** The value the original {@code m()} body returns; the oracle folds it into the expected result. */
    public static final int ORIGINAL_VALUE = 42;

    public int m() {
        return ORIGINAL_VALUE;
    }
}
