package org.kekrop.bytecode;

import java.util.ArrayList;
import java.util.List;

/**
 * Test-only observation harness for the try-with-resources execution oracle.
 * <p>
 * The generated bodies under test cannot record their own side effects in a way JUnit can read, so this
 * public top-level class is the shared sink the generated code and the JVM-invoked {@code close()} both
 * reach. It is a <strong>top-level public</strong> class (not a nested one) precisely so the generated
 * classes — emitted into the {@code org.kekrop.bytecode.generated} package — can reference its nested resource
 * types across package boundaries with no accessibility doubt.
 * <ul>
 *     <li>{@link #EVENTS} records, in call order, the tag of every resource whose {@code close()} ran — the
 *     oracle for "close called once" (single entry), "close ran on the exceptional path" (entry present) and
 *     "closed in reverse declaration order" (entry order).</li>
 *     <li>{@link #finallyStamp} is written by a <em>generated</em> explicit {@code finally} block (a plain
 *     {@code putstatic} of the int constant {@code 1}); {@link #finallyStampSeenByClose} snapshots it at the
 *     moment a resource closes. Together they prove the explicit {@code finally} runs <em>after</em> the
 *     resource close: after the run {@code finallyStamp == 1} (the finally ran) while
 *     {@code finallyStampSeenByClose == 0} (the close observed the stamp still unset, i.e. it ran first).</li>
 * </ul>
 */
public final class TryWithResourcesProbe {

    /** Close-order log: each closed resource appends its tag here, in the order {@code close()} is invoked. */
    public static final List<String> EVENTS = new ArrayList<>();

    /** Set to {@code 1} by a generated explicit {@code finally}; {@code 0} until that finally runs. */
    public static int finallyStamp;

    /** The value of {@link #finallyStamp} snapshotted the instant a resource's {@code close()} ran. */
    public static int finallyStampSeenByClose;

    private TryWithResourcesProbe() {
        // Pure static observation harness: no instances.
    }

    /** Resets all shared observation state; call before every scenario so tests stay independent. */
    public static void reset() {
        EVENTS.clear();
        finallyStamp = 0;
        finallyStampSeenByClose = 0;
    }

    /**
     * A well-behaved {@link AutoCloseable} resource: {@code close()} records its tag and snapshots the current
     * {@link #finallyStamp}, then returns normally.
     */
    public static final class Recorder implements AutoCloseable {
        private final String tag;

        public Recorder(String tag) {
            this.tag = tag;
        }

        @Override
        public void close() {
            EVENTS.add(tag);
            finallyStampSeenByClose = finallyStamp;
        }
    }

    /**
     * A resource whose {@code close()} records its tag and then <strong>throws</strong>
     * {@link IllegalArgumentException}: the oracle for suppressed-exception plumbing (a body exception must
     * propagate with this close exception as its {@code getSuppressed()[0]}).
     */
    public static final class Exploding implements AutoCloseable {
        private final String tag;

        public Exploding(String tag) {
            this.tag = tag;
        }

        @Override
        public void close() {
            EVENTS.add(tag);
            throw new IllegalArgumentException("close-boom:" + tag);
        }
    }
}
