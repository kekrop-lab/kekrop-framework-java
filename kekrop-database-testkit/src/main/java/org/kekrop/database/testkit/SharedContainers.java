package org.kekrop.database.testkit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The share of started containers: one container per distinct image reference, for the whole test JVM.
 *
 * <p>One container per image: {@code DATABASE-TESTKIT-CONTAINERS-22}. Stopped by a JVM shutdown hook:
 * {@code DATABASE-TESTKIT-CONTAINERS-23}. A failed start is remembered: {@code
 * DATABASE-TESTKIT-CONTAINERS-25}. Thread-safe: {@code DATABASE-TESTKIT-CONTAINERS-27}.
 *
 * <p>Names no Testcontainers type: it sees containers only as {@link
 * TestcontainersDatabaseProvider.ContainerHandle}, so it is safe on a classpath without Testcontainers
 * ({@code DATABASE-TESTKIT-CONTAINERS-3}, {@code DATABASE-TESTKIT-CONTAINERS-4}).
 *
 * <p>The JVM-wide instance is {@link #JVM}; the constructor is package-private so this module's tests
 * build a private share and never leak state into one another.
 */
final class SharedContainers {

    /** The share every {@link TestcontainersDatabaseProvider} of the JVM uses; registers the exit hook. */
    static final @NotNull SharedContainers JVM = new SharedContainers(true);

    /**
     * What is known about one image: nothing yet, a started container, or a remembered failure. Both
     * fields are guarded by the entry's own monitor, which is the per-image lock {@link #acquire} and
     * {@link #stopAll} take; at most one of them is non-{@code null} at a time.
     */
    private static final class Entry {
        private TestcontainersDatabaseProvider.@Nullable ContainerHandle handle;
        private @Nullable RuntimeException failure;
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final boolean registerShutdownHook;
    private final AtomicBoolean hookRegistered = new AtomicBoolean();

    /**
     * A private, empty share that never registers a shutdown hook: a test that builds one owns it and
     * ends it with {@link #stopAll()}, so it leaves nothing in {@link #JVM}.
     */
    SharedContainers() {
        this(false);
    }

    private SharedContainers(boolean registerShutdownHook) {
        this.registerShutdownHook = registerShutdownHook;
    }

    /**
     * Returns the settings of the container for {@code image}, starting it through {@code starter} when
     * this is the first acquisition of that image.
     *
     * <p>The lock is per image, so concurrent callers of one image wait for its single start and then
     * read its outcome, while a start of another image is not held up. The outcome is remembered either
     * way: a started container is served again without calling {@code starter}, and a failed start is
     * rethrown as the very same exception object, so a later caller fails at once instead of waiting
     * out another start timeout. The first successful start registers the JVM shutdown hook (once, and
     * only on {@link #JVM}).
     *
     * @param image   the image reference, the exact key of the share; never {@code null}
     * @param starter starts the container when this image has none yet; never {@code null}
     * @return how to reach the image's container, never {@code null}
     * @throws NullPointerException if {@code image} or {@code starter} is {@code null}
     * @throws RuntimeException     the {@code RuntimeException} that {@code starter} threw for this image,
     *                              the same instance on this and on every later call for this image
     */
    @NotNull
    ConnectionSettings acquire(
            @NotNull String image,
            TestcontainersDatabaseProvider.@NotNull ContainerStarter starter) {
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(starter, "starter");
        Entry entry = entries.computeIfAbsent(image, key -> new Entry());
        // Locked per image: concurrent fixtures of one image wait for the single start and then
        // read its
        // outcome, while a start of another image is not held up.
        synchronized (entry) {
            RuntimeException remembered = entry.failure;
            if (remembered != null) {
                throw remembered;
            }
            TestcontainersDatabaseProvider.ContainerHandle started = entry.handle;
            if (started == null) {
                try {
                    started = starter.start(image);
                } catch (RuntimeException failure) {
                    entry.failure = failure;
                    throw failure;
                }
                entry.handle = started;
                registerHookOnce();
            }
            return started.settings();
        }
    }

    /**
     * Stops every container this share started, once, and empties the share (remembered failures
     * included). Idempotent: a second call finds nothing to stop. Run by the shutdown hook on {@link #JVM};
     * called directly only by tests on a private share.
     *
     * <p>Each entry is taken under its own per-image lock, so a start still in flight for that image
     * finishes first and its container is stopped rather than leaked. One container's failing stop does
     * not keep the others from being stopped; the failures are raised together afterwards, the first as
     * the cause and the rest as suppressed.
     *
     * @throws KekropTestkitException if at least one container failed to stop; the message names the
     *                                count and that Testcontainers' reaper removes what is left
     */
    void stopAll() {
        List<RuntimeException> failures = new ArrayList<>();
        for (String image : List.copyOf(entries.keySet())) {
            Entry entry = entries.remove(image);
            if (entry == null) {
                continue;
            }
            synchronized (entry) {
                TestcontainersDatabaseProvider.ContainerHandle started = entry.handle;
                entry.handle = null;
                if (started != null) {
                    try {
                        started.close();
                    } catch (RuntimeException failure) {
                        failures.add(failure);
                    }
                }
            }
        }
        if (!failures.isEmpty()) {
            KekropTestkitException raised =
                    new KekropTestkitException(
                            failures.size()
                                    + " shared container(s) failed to stop at JVM exit; "
                                    + "Testcontainers' reaper removes what is left.",
                            failures.getFirst());
            failures.stream().skip(1).forEach(raised::addSuppressed);
            throw raised;
        }
    }

    /**
     * Registers the stop-all shutdown hook on the first call of the {@link #JVM} share, never on a private
     * one. Called after a start succeeded, so a JVM that never started a container registers no hook.
     */
    private void registerHookOnce() {
        if (registerShutdownHook && hookRegistered.compareAndSet(false, true)) {
            Runtime.getRuntime()
                    .addShutdownHook(new Thread(this::stopAll, "kekrop-testkit-stop-containers"));
        }
    }
}
