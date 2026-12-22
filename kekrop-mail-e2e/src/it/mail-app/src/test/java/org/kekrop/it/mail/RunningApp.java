package org.kekrop.it.mail;

import org.jetbrains.annotations.NotNull;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.mail.config.KekropMailSettings;
import org.kekrop.mail.config.SmtpSecurity;

/**
 * The application under test: the database and mail modules discovered through {@code ServiceLoader} and
 * started by one {@link KekropLifecycle#start} call, exactly as a consumer starts them, against the real
 * PostgreSQL and a relay at the address given. The sender polls every second and retries after one to two
 * seconds, so a scenario never waits for the production defaults.
 */
final class RunningApp implements AutoCloseable {

    /** The application's table-name prefix (MAIL-E2E-DELIVERY-3); the outbox table is {@code e2e_mail_outbox}. */
    static final @NotNull String TABLE_PREFIX = "e2e_";
    static final @NotNull String OUTBOX_TABLE = TABLE_PREFIX + "mail_outbox";
    static final @NotNull String FROM = "noreply@kekrop-e2e.example";
    static final @NotNull String FROM_NAME = "Kekrop E2E";

    private final @NotNull KekropLifecycleHandle handle;

    private RunningApp(@NotNull KekropLifecycleHandle handle) {
        this.handle = handle;
    }

    /** Starts the application with its SMTP relay at {@code smtpHost:smtpPort}. */
    static @NotNull RunningApp start(@NotNull MailE2eEnvironment environment, @NotNull String smtpHost, int smtpPort) {
        KekropDatabaseConfig database = new KekropDatabaseConfig(
                environment.jdbcUrl(),
                environment.dbUser(),
                environment.dbPassword(),
                null,
                KekropDatabaseConfig.DEFAULT_NAME,
                TABLE_PREFIX,
                KekropDatabaseConfig.DEFAULT_POOL_SIZE,
                KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS,
                // A throwaway e2e database, named explicitly rather than left to a silent default.
                SchemaChangesMode.AUTO);
        KekropMailSettings mail = new KekropMailSettings(smtpHost, smtpPort, SmtpSecurity.NONE, "", "",
                KekropMailSettings.DEFAULT_SMTP_TIMEOUT_SECONDS, FROM, FROM_NAME, KekropMailSettings.DEFAULT_DATABASE,
                KekropMailSettings.DEFAULT_MAX_BODY_SIZE, KekropMailSettings.DEFAULT_KEEP_BODY,
                1, KekropMailSettings.DEFAULT_BATCH_SIZE, KekropMailSettings.DEFAULT_LEASE_SECONDS, 1, 2);
        KekropModuleRegistry registry = KekropModuleRegistry.builder()
                .put(KekropDatabaseConfig.class, database)
                .put(KekropMailSettings.class, mail)
                .build();
        return new RunningApp(KekropLifecycle.start(RunningApp.class.getClassLoader(), registry));
    }

    @NotNull KekropDatabase database() {
        return KekropDatabase.get();
    }

    /** Deletes every outbox row, so a scenario starts from a clean table (MAIL-E2E-TESTING-2). */
    void clearOutbox() {
        database().execute("delete from " + OUTBOX_TABLE);
    }

    @Override
    public void close() {
        handle.shutdown();
    }
}
