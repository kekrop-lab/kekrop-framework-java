package org.kekrop.mail;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.KekropDatabaseModule;
import org.kekrop.lifecycle.KekropLifecycleException;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.logger.KekropLogger;
import org.kekrop.mail.config.KekropMailSettings;
import org.kekrop.mail.config.KekropMailSettingsLoader;
import org.kekrop.mail.smtp.SmtpConnector;

/**
 * The lifecycle module of {@code kekrop-mail} (MAIL-MODULE-1): id {@value #ID}, ordered after the database
 * module so the database it queues into is open when {@link #init} runs, discovered through the
 * {@code ServiceLoader} file (MAIL-STRUCTURE-3).
 *
 * <p>{@link #init} resolves and validates the settings, checks that {@code mail.database} names an open
 * database, and only then marks the module started (MAIL-MODULE-2, MAIL-MODULE-3, MAIL-MODULE-4).
 * {@link #started()} starts and {@link #stopping()} stops the background sender (MAIL-MODULE-5);
 * {@link #ready()} reports whether the sender runs and never probes SMTP (MAIL-MODULE-6).
 */
public final class KekropMailModule implements KekropModule {

    /** This module's own identity. */
    public static final @NotNull String ID = "kekrop-mail";

    private static final KekropLogger LOG = KekropLogger.getLogger(KekropMailModule.class);

    private final @NotNull BiFunction<KekropMailSettings, KekropDatabase, MailSender> senderFactory;

    private volatile @Nullable MailSender sender;

    /** Used by the {@code ServiceLoader}: the sender sends through SMTP. */
    public KekropMailModule() {
        this((settings, database) ->
                new MailSender(settings, database, new SmtpConnector(settings)));
    }

    /** Test seam: the sender is built by {@code senderFactory}, so a test sends through a fake connector. */
    KekropMailModule(
            @NotNull BiFunction<KekropMailSettings, KekropDatabase, MailSender> senderFactory) {
        this.senderFactory = Objects.requireNonNull(senderFactory, "senderFactory");
    }

    @Override
    public @NotNull String id() {
        return ID;
    }

    @Override
    public @NotNull Set<Class<? extends KekropModule>> after() {
        return Set.of(KekropDatabaseModule.class);
    }

    /**
     * Resolves the settings (a {@link KekropMailSettings} put into {@code registry} wins, otherwise the
     * {@code mail.*} keys are loaded, MAIL-CONFIG-1), checks that {@code mail.database} names an open
     * database and marks the module started. Starts no thread: the sender starts in {@link #started()}.
     *
     * @param registry the read-only registry the application filled, never {@code null}
     * @throws NullPointerException     if {@code registry} is {@code null}
     * @throws KekropLifecycleException if a required key is missing or a value is invalid (naming the key,
     *                                  MAIL-MODULE-3), or no database is open under {@code mail.database}
     *                                  (MAIL-MODULE-4); the module is then not started
     */
    @Override
    public void init(@NotNull KekropModuleRegistry registry) {
        KekropMailSettings settings = resolveSettings(registry, getClass().getClassLoader());
        requireOpenDatabase(settings);
        KekropMailState.start(settings);
        LOG.info("Mail module started; the outbox is in database '" + settings.database() + "'.");
    }

    /**
     * Starts the background sender on its own virtual thread, after every module's init (MAIL-SENDER-1,
     * MAIL-MODULE-5). The sender belongs to this module instance, not to {@link KekropMailState}, so a test
     * that starts and stops modules never shares a sender between runs.
     */
    @Override
    public void started() {
        KekropMailSettings settings = KekropMailState.requireStarted();
        MailSender started = senderFactory.apply(settings, KekropDatabase.get(settings.database()));
        started.start();
        sender = started;
    }

    /**
     * Ends the sender while every database is still open, because no module's {@code shutdown()} has begun
     * (MAIL-MODULE-5, MAIL-SENDER-12): no new batch, the batch in flight finishes, claimed rows without an
     * outcome return to {@code PENDING}. The call never returns while the sender thread is alive: an
     * overlapping or repeated call waits for the same stop, an interrupt does not cut the wait short, and a
     * call after the thread ended returns at once (MAIL-MODULE-8). {@link #ready()} is false from the start of
     * the first call because the sender reports not running as soon as its stop begins. Enqueueing stays
     * possible until {@link #shutdown()} (MAIL-ENQUEUE-3).
     */
    @Override
    public void stopping() {
        MailSender toStop = sender;
        if (toStop != null) {
            // The field is kept until the stop has returned, so a concurrent call joins this stop,
            // not skips it.
            toStop.stop();
            sender = null;
        }
    }

    /**
     * Ends the started state. Stops no thread and writes no row: the sender was ended by {@link #stopping()},
     * and when that never ran (rollback after a failed {@code init}) there is no sender (MAIL-MODULE-8).
     */
    @Override
    public void shutdown() {
        KekropMailState.stop();
    }

    /** True while the sender runs; no SMTP probe, no database read, never throws (MAIL-MODULE-6). */
    @Override
    public boolean ready() {
        MailSender current = sender;
        return current != null && current.isRunning();
    }

    /**
     * The settings: a registry entry wins when present, otherwise they are loaded from the shared config
     * source. Package-private with an explicit class loader so the fallback is testable against a synthetic
     * classpath.
     */
    static @NotNull KekropMailSettings resolveSettings(
            @NotNull KekropModuleRegistry registry, @NotNull ClassLoader classLoader) {
        return resolveSettings(registry, () -> KekropMailSettingsLoader.load(classLoader));
    }

    /** Test seam: like {@link #resolveSettings(KekropModuleRegistry, ClassLoader)} against a given environment. */
    static @NotNull KekropMailSettings resolveSettings(
            @NotNull KekropModuleRegistry registry,
            @NotNull ClassLoader classLoader,
            @NotNull Map<String, String> environment) {
        return resolveSettings(
                registry, () -> KekropMailSettingsLoader.load(classLoader, environment));
    }

    private static @NotNull KekropMailSettings resolveSettings(
            @NotNull KekropModuleRegistry registry, @NotNull Supplier<KekropMailSettings> loader) {
        Objects.requireNonNull(registry, "registry");
        return registry.tryGet(KekropMailSettings.class).orElseGet(loader);
    }

    private static void requireOpenDatabase(@NotNull KekropMailSettings settings) {
        try {
            KekropDatabase.get(settings.database());
        } catch (KekropDatabaseException e) {
            throw new KekropLifecycleException(
                    "Mail configuration key 'mail.database' names the database '"
                            + settings.database()
                            + "', but no database is open under that name.",
                    e);
        }
    }
}
