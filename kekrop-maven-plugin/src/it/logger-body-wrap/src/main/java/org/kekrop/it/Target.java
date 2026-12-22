package org.kekrop.it;

import org.kekrop.logger.LogLevel;
import org.kekrop.logger.Loggable;

/**
 * Acceptance-sandbox subject for the kekrop-logger-handler body-wrap end-to-end proof.
 * <p>
 * Every method carries {@code @Loggable} and, together, they cover the wrapper shapes the handler must
 * produce: void vs non-void, instance vs static receiver, a body that throws (exception propagation
 * through the generated {@code finally}), and the {@code args} / {@code duration} / {@code result} /
 * {@code level} annotation parameters. At build time {@code LoggableHandler} moves each original body into
 * a {@code <name>$original} helper and installs a generated logging wrapper under the original name;
 * {@code verify.groovy} inspects and then loads + invokes the woven {@code Target.class} to assert it logs
 * and returns/propagates identically to this un-woven behavior.
 */
public class Target {

    /** Written by the void, instance {@link #touch(int)} method — proves the relocated body actually runs. */
    public int lastTouched = 0;

    /**
     * Non-void, instance receiver, with {@code args} and {@code result} logging (and the default duration).
     * Exercises argument forwarding into the helper, the return-value capture path, and the args/result logs.
     */
    @Loggable(args = true, result = true)
    public String greet(String name) {
        return "Hello, " + name;
    }

    /**
     * Void, instance receiver, default configuration (duration on). The generated {@code finally} must fire
     * on the normal exit, and the relocated body's side effect ({@code lastTouched}) must still happen.
     */
    @Loggable
    public void touch(int value) {
        this.lastTouched = value;
    }

    /**
     * Static, non-void receiver, with {@code args} logging. The wrapper must call
     * {@code Target.addStatic$original(a, b)} with no {@code this} and forward both arguments.
     */
    @Loggable(args = true)
    public static int addStatic(int a, int b) {
        return a + b;
    }

    /**
     * A body that throws. The exception must propagate through the generated {@code finally} unchanged while
     * the entry and exit logs both still fire.
     */
    @Loggable
    public int boom() {
        throw new IllegalStateException("boom");
    }

    /** Varargs: callers compiled against the woven class still pass several arguments. */
    @Loggable
    public String join(String... parts) {
        return String.join("+", parts);
    }

    /**
     * Non-void with a non-default {@code level} ({@code SEVERE}) and {@code duration} off — proves the level
     * from the annotation is honored on the emitted log calls.
     */
    @Loggable(level = LogLevel.SEVERE, duration = false)
    public String severe() {
        return "sev";
    }
}
