package org.kekrop.it;

import org.kekrop.logger.Loggable;

/**
 * Acceptance-sandbox subject for the kekrop-logger-handler end-to-end proof.
 * <p>
 * {@code @Loggable} sits on a <b>method</b>, not the class — this is deliberate: {@code @Loggable} is
 * declared {@code @Target(METHOD)}, and a member-level trigger only reaches the handler via the
 * member dispatch. Once dispatched, {@code LoggableHandler} injects a static {@code logger} field into
 * this class; {@code verify.groovy} inspects the compiled {@code Target.class} to assert it is present.
 */
public class Target {

    @Loggable
    public String greet() {
        return "hi";
    }
}
