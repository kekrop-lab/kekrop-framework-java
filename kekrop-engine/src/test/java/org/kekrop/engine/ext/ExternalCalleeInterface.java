package org.kekrop.engine.ext;

/**
 * A real compiled interface fixture for the resolver oracle: an external call whose owner type is
 * an interface must resolve to {@code INTERFACE}. Its single abstract method has descriptor
 * {@code (I)I}, matching the node the test builds.
 */
public interface ExternalCalleeInterface {

    int interfaceOp(int value);
}
