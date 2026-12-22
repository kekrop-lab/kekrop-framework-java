package org.kekrop.database.testkit;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The second candidate of {@link TestDatabaseProviderSelector}'s order — the <b>self-started</b>
 * database: when no database was named and Testcontainers is on the test classpath, the testkit starts
 * a PostgreSQL container itself and connects to that.
 *
 * <h2>Testcontainers is optional, and "absent" is a normal state</h2>
 *
 * <p>Testcontainers is <b>not</b> a dependency a consumer inherits. It is declared
 * {@code provided} here — non-transitive — so a project that does not want it simply does not have it,
 * and this mode is then unavailable rather than broken. Availability is therefore decided by a
 * <b>classpath probe</b> ({@link #PROBE_CLASS}), never by a hard dependency.
 *
 * <p>That constraint shapes the class: <b>nothing in this file names a Testcontainers type.</b> Every
 * direct call into the Testcontainers API lives behind {@link ContainerHandle}, in {@code
 * TestcontainersPostgres} — and it is that seam, keeping Testcontainers out of every signature this
 * class can see, which lets constructing this provider, asking it {@link #isAvailable} and printing
 * its {@link #remedy} all work with Testcontainers completely absent (see {@link
 * #startContainer(String)} for what was measured about the indirection, and what it does and does not
 * buy). That is exactly what the selector does to this provider on every run of a consumer that never
 * wanted it.
 * The {@code without-testcontainers} surefire execution in this module's own {@code pom.xml} runs that
 * case for real, with the artifact excluded from the test classpath, rather than leaving it argued.
 *
 * <h2>Availability is classpath presence, not a docker probe</h2>
 *
 * <p>{@link #isAvailable} answers "is Testcontainers on the classpath" and deliberately does not try to
 * reach a Docker daemon: {@code DATABASE-TESTKIT-CONTAINERS-2}.
 *
 * <h2>The image is pinned, and an override is allowed</h2>
 *
 * <p>The default is {@link #DEFAULT_IMAGE}, the <b>exact</b> tag and never a floating one:
 * {@code DATABASE-TESTKIT-CONTAINERS-8}.
 *
 * <p>Overriding the image: {@code DATABASE-TESTKIT-CONTAINERS-10}, {@code DATABASE-TESTKIT-CONTAINERS-14}.
 *
 * <h2>What this provider owns</h2>
 *
 * <p>Unlike {@link EnvironmentDatabaseProvider}, this one is backed by infrastructure: {@link #acquire}
 * is served the container of its image from the JVM-wide share ({@link SharedContainers}), starting it
 * when it is the first, and {@link #close} only releases this provider's hold on it.
 */
public final class TestcontainersDatabaseProvider implements TestDatabaseProvider {

    /** This provider's {@link #id()} — also the token naming it in the selector's fail-fast message. */
    public static final @NotNull String ID = "testcontainers";

    /**
     * The exact image the testkit starts unless the consumer names another one. Identical to the CI
     * {@code postgres} service pin and to {@code kekrop-database-it}'s own local default (which reads
     * this very constant) — never a floating tag. Exposed so a consumer that wants "the framework's own
     * pin, but explicitly" can say so.
     */
    public static final @NotNull String DEFAULT_IMAGE = "postgres:18.4-alpine";

    /**
     * The class whose presence means "Testcontainers can serve here". Deliberately the PostgreSQL
     * container rather than a core Testcontainers type: a project can have {@code
     * org.testcontainers:testcontainers} without {@code org.testcontainers:postgresql}, and it is the
     * latter this provider actually needs.
     */
    static final @NotNull String PROBE_CLASS = "org.testcontainers.containers.PostgreSQLContainer";

    /**
     * Whether a named class is on the classpath. A seam rather than a bare {@code Class.forName} call for
     * the same reason {@link EnvironmentDatabaseProvider.EnvironmentLookup} is one: the fact it reports
     * is not settable from inside a test, so the selection rule could otherwise only be exercised in
     * whichever state this module's own build happens to be in.
     *
     * <p>Package-private, unlike its environment counterpart: that one has a real consumer use (the
     * programmatic override reads settings from wherever the consumer keeps them), this one has none —
     * it exists for this module's own tests, and a test-only seam stays package-private rather than
     * becoming public API on a published artifact.
     */
    @FunctionalInterface
    interface ClasspathProbe {

        /**
         * @param className the binary name to look for
         * @return {@code true} if the class can be loaded here
         */
        boolean isPresent(@NotNull String className);
    }

    /**
     * A started container, reduced to the two things this provider needs from it. The indirection is what
     * keeps every Testcontainers type out of {@link TestcontainersDatabaseProvider} itself (see the class
     * Javadoc), and it doubles as the seam this module's own tests drive {@link #acquire()} and
     * {@link #close()} through without a Docker daemon.
     */
    interface ContainerHandle extends AutoCloseable {

        /**
         * @return how to connect to the started container
         */
        @NotNull
        ConnectionSettings settings();

        /** Stops the container. Narrowed from {@link AutoCloseable#close()} to throw nothing checked. */
        @Override
        void close();
    }

    /**
     * Starts a container for a named image. The default implementation is {@code
     * TestcontainersPostgres#start(String)}, reached through a lambda so that class — the only one that
     * names a Testcontainers type — is loaded when a container is actually started, and never merely
     * because a provider was constructed.
     */
    @FunctionalInterface
    interface ContainerStarter {

        /**
         * @param image the docker image to start, e.g. {@link #DEFAULT_IMAGE}
         * @return the started container
         */
        @NotNull
        ContainerHandle start(@NotNull String image);
    }

    private final @NotNull String image;
    private final @NotNull ClasspathProbe probe;
    private final @NotNull ContainerStarter starter;
    private final @NotNull SharedContainers share;

    /**
     * Whether this instance currently holds the shared container of its image: set by a successful
     * {@link #acquire()}, cleared by {@link #close()}. It is bookkeeping for the double-acquire guard only;
     * the container's own lifetime is the share's.
     */
    private boolean held;

    /**
     * @param image the docker image to start; {@link #DEFAULT_IMAGE} unless the consumer named another
     * @throws NullPointerException   if {@code image} is {@code null}
     * @throws KekropTestkitException if {@code image} is blank — a blank image reaches docker as a
     *                                parse failure that names neither the setting nor its remedy — or
     *                                names no tag and no digest, which docker would resolve as the
     *                                floating {@code :latest}
     */
    public TestcontainersDatabaseProvider(@NotNull String image) {
        this(
                image,
                TestcontainersDatabaseProvider::isOnClasspath,
                TestcontainersDatabaseProvider::startContainer);
    }

    /**
     * The seam constructor this module's own tests use: it swaps the classpath probe and the container
     * starter, so the selection rule and the acquire/release path are exercised with no Testcontainers
     * state and no Docker daemon involved. Package-private on purpose — see {@link ClasspathProbe}. The
     * container still comes from {@link SharedContainers#JVM}; a test that must not touch it uses the
     * four-argument constructor.
     *
     * @param image   the docker image to start
     * @param probe   how to decide whether Testcontainers is present
     * @param starter how to start a container once this provider is selected
     * @throws NullPointerException   if any argument is {@code null}
     * @throws KekropTestkitException if {@code image} is blank or names no tag and no digest
     */
    TestcontainersDatabaseProvider(
            @NotNull String image,
            @NotNull ClasspathProbe probe,
            @NotNull ContainerStarter starter) {
        this(image, probe, starter, SharedContainers.JVM);
    }

    /**
     * Like the seam constructor above, and additionally takes the share the container is obtained from,
     * so a test hands each provider a private {@link SharedContainers} and no test leaves an entry in
     * the JVM-wide share or registers its shutdown hook. The public constructor and the three-argument
     * one use {@link SharedContainers#JVM}.
     *
     * @param image   the docker image to start
     * @param probe   how to decide whether Testcontainers is present
     * @param starter how to start a container when {@code share} holds none for the image
     * @param share   where started containers are kept, one per image
     * @throws NullPointerException   if any argument is {@code null}
     * @throws KekropTestkitException if {@code image} is blank or names no tag and no digest
     */
    TestcontainersDatabaseProvider(
            @NotNull String image,
            @NotNull ClasspathProbe probe,
            @NotNull ContainerStarter starter,
            @NotNull SharedContainers share) {
        Objects.requireNonNull(image, "image");
        if (image.isBlank()) {
            throw new KekropTestkitException(
                    "The Testcontainers mode needs a docker image to start; it must not be blank. Leave "
                            + "containerImage(...) unset to get the testkit's own pin ("
                            + DEFAULT_IMAGE
                            + "), or name a real image tag.");
        }
        if (isUnpinnedImage(image)) {
            throw new KekropTestkitException(
                    "The Testcontainers mode needs a pinned image; '"
                            + image
                            + "' names no tag and no "
                            + "digest: a bare name is resolved by docker as the floating ':latest', and "
                            + "a delimiter with nothing after it names no image at all. Name a tag "
                            + "('postgres:18.4-alpine') or a digest ('postgres@sha256:<digest>'), or "
                            + "leave containerImage(...) unset to get the testkit's own pin ("
                            + DEFAULT_IMAGE
                            + ").");
        }
        this.image = image;
        this.probe = Objects.requireNonNull(probe, "probe");
        this.starter = Objects.requireNonNull(starter, "starter");
        this.share = Objects.requireNonNull(share, "share");
    }

    @Override
    public @NotNull String id() {
        return ID;
    }

    /**
     * Whether Testcontainers is on the classpath — nothing more; see the class Javadoc for why a Docker
     * daemon is deliberately not probed here.
     */
    @Override
    public boolean isAvailable() {
        return probe.isPresent(PROBE_CLASS);
    }

    @Override
    public @NotNull String remedy() {
        return "add org.testcontainers:postgresql at test scope (the testkit declares it 'provided', so "
                + "it is deliberately not inherited) and have a Docker daemon reachable, and the testkit "
                + "will start "
                + image
                + " itself";
    }

    /**
     * Obtains the container of this provider's image from the share and reports how to reach it: the
     * first acquisition of the image in the JVM starts the container, every later one is served the same
     * container without a start. Not thread-safe on its own (the {@code held} flag is plain state; confine
     * a provider to one thread), while the share it draws from is.
     *
     * <p>A failed start is remembered by the share, so a later provider for the same image fails here at
     * once with the same cause instead of trying again.
     *
     * @return the container's JDBC URL and credentials, never {@code null}
     * @throws KekropTestkitException if Testcontainers is not actually on the classpath; if this provider
     *                                already holds the container (a second {@code acquire()} before
     *                                {@link #close()}); or if the container could not be started or its
     *                                start had failed before — the original failure is the cause and the
     *                                message names the image and the two things that commonly explain it
     *                                (no reachable Docker daemon, or an image that cannot be pulled)
     */
    @Override
    public @NotNull ConnectionSettings acquire() {
        if (!isAvailable()) {
            // Reachable only by calling acquire() without heeding isAvailable(); the selector never
            // does,
            // but a direct caller of this class might, and an addressed message beats a
            // NoClassDefFoundError
            // thrown from three frames deeper.
            throw new KekropTestkitException(
                    "Testcontainers is not on the classpath: " + remedy() + ".");
        }
        if (held) {
            // The seam contract already says acquire() is called at most once per instance until
            // close(),
            // and the fixture honours it. Guarded anyway so that a misuse fails at the call that
            // commits it
            // instead of being silently served.
            throw new KekropTestkitException(
                    "This provider has already started a container; acquire() is called at most once per "
                            + "provider instance. Close it before acquiring again.");
        }
        ConnectionSettings settings;
        try {
            settings = share.acquire(image, starter);
        } catch (RuntimeException failure) {
            throw new KekropTestkitException(
                    "The testkit could not start the '"
                            + image
                            + "' container: "
                            + failure
                            + ". Two "
                            + "things explain almost every occurrence of this: no Docker daemon is "
                            + "reachable from this run, or that image cannot be pulled here. If this run "
                            + "is meant to reach an already-running database instead, name it and it "
                            + "wins - or pin mode(TestDatabaseMode.ENVIRONMENT) to keep this mode out of "
                            + "the way entirely.",
                    failure);
        }
        held = true;
        return settings;
    }

    /**
     * Ends this provider's hold on the shared container; never stops it, because other fixtures of the
     * JVM are still using it and it ends with the JVM ({@code DATABASE-TESTKIT-CONTAINERS-23}). A no-op
     * when {@link #acquire()} never ran or failed, and idempotent; throws nothing. Afterwards this
     * provider may {@link #acquire()} again and is served the same container.
     */
    @Override
    public void close() {
        held = false;
    }

    /**
     * The default {@link ContainerStarter}, as a method of <b>this</b> class rather than a direct method
     * reference to {@code TestcontainersPostgres::start}.
     *
     * <p>Optional-dependency boundary: {@code DATABASE-TESTKIT-CONTAINERS-4}.
     *
     * <p>The indirection is kept as defence in depth, worth one method and nothing else: it also keeps
     * {@code TestcontainersPostgres} itself unloaded until a container is genuinely started, so a future
     * change putting a Testcontainers type into <i>that class's own</i> supertype or interface list
     * cannot be reached by merely constructing a provider. That is a narrow margin, and it is recorded
     * as a margin rather than as the mechanism.
     */
    private static @NotNull ContainerHandle startContainer(@NotNull String image) {
        return TestcontainersPostgres.start(image);
    }

    /**
     * Whether an image reference does NOT name a concrete image — a tag or a digest — leaving docker to
     * resolve it as the floating {@code :latest} instead. Named for the negative (rather than
     * {@code isPinnedImage}) because every call site checks for the absence of a pin in order to refuse
     * it.
     *
     * <p>Tag detection: {@code DATABASE-TESTKIT-CONTAINERS-12}, {@code DATABASE-TESTKIT-CONTAINERS-13}.
     *
     * <p>A digest is {@code algorithm:encoded} by definition (OCI), so an empty half on either side of
     * that colon names no image either — {@code postgres@sha256:} and {@code postgres@:} are refused for
     * the same reason as {@code postgres@}. That is the definition of a digest, not an extra opinion
     * about which digests are acceptable: which image is right stays the consumer's call throughout.
     *
     * @param image the image reference as the caller wrote it, never blank
     * @return {@code true} if it carries no tag and no well-formed digest
     */
    static boolean isUnpinnedImage(@NotNull String image) {
        String lastSegment = image.substring(image.lastIndexOf('/') + 1);
        int digestStart = lastSegment.indexOf('@');
        if (digestStart >= 0) {
            return !namesADigest(lastSegment.substring(digestStart + 1));
        }
        int tagStart = lastSegment.indexOf(':');
        return tagStart < 0 || lastSegment.substring(tagStart + 1).isBlank();
    }

    /**
     * @param digest everything after the {@code '@'}, which OCI defines as {@code algorithm ":" encoded}
     * @return {@code true} if both halves are present and non-blank
     */
    private static boolean namesADigest(@NotNull String digest) {
        int algorithmEnd = digest.indexOf(':');
        return algorithmEnd >= 0
                && !digest.substring(0, algorithmEnd).isBlank()
                && !digest.substring(algorithmEnd + 1).isBlank();
    }

    /**
     * The real probe: can this classloader see the class at all. {@code initialize = false} on purpose —
     * the question is presence, and running a class initializer is precisely the side effect
     * {@link #isAvailable()} promises not to have.
     */
    private static boolean isOnClasspath(@NotNull String className) {
        try {
            Class.forName(className, false, TestcontainersDatabaseProvider.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError absent) {
            // LinkageError too, not only ClassNotFoundException: a half-present Testcontainers (its
            // own
            // dependency missing, a version clash) is "unavailable" for this provider's purposes
            // exactly
            // as a wholly absent one is, and must not take the whole run down from an availability
            // check.
            return false;
        }
    }
}
