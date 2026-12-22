package org.kekrop.it;

/**
 * Compiled against the woven {@code Target.class}: it compiles only while {@code join} is still varargs.
 * {@code verify.groovy} invokes {@link #call()}.
 */
public final class VarargsCaller {

    private VarargsCaller() {}

    public static String call() {
        return new Target().join("a", "b", "c");
    }
}
