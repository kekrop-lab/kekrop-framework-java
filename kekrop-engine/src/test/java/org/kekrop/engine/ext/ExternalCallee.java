package org.kekrop.engine.ext;

/**
 * A real compiled fixture callee for the classpath-backed resolver oracle: it carries a
 * {@code static}, a {@code virtual} (instance) and a {@code private} method, all with descriptor
 * {@code (I)I}, so the resolver — reading this class's bytecode off the test classpath, never
 * classloading it — can derive {@code STATIC} / {@code VIRTUAL} and fail-fast on the {@code private}
 * one. {@code virtualOp} delegates to {@code privateOp} only so the private method is genuinely used
 * in source (no unused-method warning) while remaining {@code ACC_PRIVATE} in the bytecode.
 */
public class ExternalCallee {

    public ExternalCallee() {}

    public static int staticOp(int value) {
        return value;
    }

    public int virtualOp(int value) {
        return privateOp(value);
    }

    private int privateOp(int value) {
        return value;
    }
}
