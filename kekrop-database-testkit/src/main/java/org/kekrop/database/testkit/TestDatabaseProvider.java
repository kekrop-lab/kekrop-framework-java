package org.kekrop.database.testkit;

import org.jetbrains.annotations.NotNull;

/**
 * One way of getting hold of a test database: the seam the testkit's mode
 * selection runs over.
 *
 * <p><b>Why a seam at all.</b> The testkit has two modes — an explicitly named database ({@link
 * EnvironmentDatabaseProvider}) and a Testcontainers-started one ({@link
 * TestcontainersDatabaseProvider}) — chosen automatically, in a fixed order, with a fail-fast when
 * neither is available. Expressing that as "ask each candidate in order whether it can serve" means a
 * further mode is a new implementation of this interface plus one entry in {@link
 * TestDatabaseProviderSelector}'s candidate list, never a rewrite of an existing mode.
 *
 * <p><b>The contract is three-phase and each phase is separately meaningful:</b>
 * <ul>
 *   <li>{@link #isAvailable} — a cheap, side-effect-free question, asked of every candidate in turn.
 *       It MUST NOT provision anything: it is asked of providers that will then be passed over.</li>
 *   <li>{@link #acquire} — called on the <b>one</b> selected provider, and only after
 *       {@link #isAvailable} answered {@code true}. This is where a provider that owns
 *       infrastructure actually starts it.</li>
 *   <li>{@link #close} — releases whatever {@link #acquire} took. Idempotent, and a no-op for a
 *       provider that owns nothing (the environment-provided database is not the testkit's to shut
 *       down).</li>
 * </ul>
 *
 * <p>{@link #remedy} is what keeps the fail-fast message honest as modes are added: the selector
 * builds its "neither mode is available" message out of every candidate's own remedy line, so a new
 * provider contributes its remedy without anyone having to remember to edit a hardcoded message.
 */
public interface TestDatabaseProvider extends AutoCloseable {

    /**
     * A short, stable name for this provider, used in diagnostics ({@code "environment"},
     * {@code "testcontainers"}). Never blank.
     *
     * @return this provider's own identifier
     */
    @NotNull
    String id();

    /**
     * Whether this provider can serve a database in the current environment — asked before
     * {@link #acquire()}, of every candidate, so it MUST be cheap and free of side effects.
     *
     * @return {@code true} if {@link #acquire()} would succeed here
     */
    boolean isAvailable();

    /**
     * One line telling a human what to do to make this provider available, printed as part of the
     * fail-fast message when no provider could serve. Phrased as an instruction ("set {@code X}, or
     * ..."), never as a restatement of the failure.
     *
     * @return the remedy for this provider's unavailability, never blank
     */
    @NotNull
    String remedy();

    /**
     * Produces the settings to connect with, provisioning or reaching whatever this provider serves.
     * Called at most once per provider instance until it is {@link #close() closed} (a closed provider
     * may be acquired again), and only when {@link #isAvailable()} answered {@code true}.
     *
     * @return the resolved connection settings
     * @throws KekropTestkitException if this provider cannot actually serve after all
     */
    @NotNull
    ConnectionSettings acquire();

    /**
     * Releases this provider's hold on what {@link #acquire()} produced. Idempotent, and a no-op for a
     * provider that holds nothing. Whether it also stops infrastructure is the provider's own contract: the
     * container provider never does, since its container is shared across the JVM. Deliberately narrowed from {@link AutoCloseable#close()} to throw no checked exception:
     * this runs from a JUnit {@code afterAll} callback, where a checked exception would only be
     * rethrown unchanged anyway.
     */
    @Override
    void close();
}
