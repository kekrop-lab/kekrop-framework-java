package org.kekrop.engine.ext;

/**
 * The superclass half of the walk-up fixture pair for the resolver oracle. It declares an
 * inherited instance method and an inherited static method (both {@code (I)I}); the resolver, asked
 * about these methods on the subclass {@link ExternalCalleeSub} that declares neither, must walk up
 * the superclass chain to find them and read their access flags to derive {@code VIRTUAL} / {@code STATIC}.
 */
public class ExternalCalleeBase {

    public ExternalCalleeBase() {}

    public int inheritedVirtualOp(int value) {
        return value;
    }

    public static int inheritedStaticOp(int value) {
        return value;
    }
}
