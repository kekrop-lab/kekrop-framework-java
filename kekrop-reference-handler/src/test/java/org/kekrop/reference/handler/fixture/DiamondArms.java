package org.kekrop.reference.handler.fixture;

/** The two arms of the diamond {@link DiamondPermission} closes over {@link Permission}. */
public final class DiamondArms {

    private DiamondArms() {}

    /** One arm of the diamond. */
    public interface Left extends Permission {}

    /** The other arm of the diamond. */
    public interface Right extends Permission {}
}
