package org.kekrop.it.logger.wiring;

import org.kekrop.logger.Loggable;

/** The class both modules of the manual-wiring sandbox compile from the same source. */
public class Target {

    @Loggable
    public String greet() {
        return "hi";
    }
}
