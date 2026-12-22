package org.kekrop.mail.testkit;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.lifecycle.KekropConfigSource;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.mail.KekropMailModule;
import org.kekrop.mail.config.KekropMailSettings;
import org.kekrop.mail.config.KekropMailSettingsLoader;

/**
 * The JUnit 5 extension of the mail test kit: it drives a {@link KekropDatabaseExtension} itself, starts the
 * mail module against that test's fresh database before each test, and hands the test a {@link TestMailbox}.
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * class WelcomeMailTest {
 *
 *     @RegisterExtension
 *     static final KekropMailExtension MAIL = KekropMailExtension.builder()
 *             .database(KekropDatabaseExtension.builder()
 *                     .jdbcUrlVariable("MYAPP_IT_JDBC_URL")
 *                     .databaseName("app")
 *                     .tableNamePrefix("app_")
 *                     .build())
 *             .build();
 *
 *     @Test
 *     void sendsAWelcomeMail(TestMailbox mailbox) {
 *         // ... run the application code that calls KekropMail.enqueue(...)
 *         assertThat(mailbox.queued()).hasSize(1);
 *         mailbox.deliverAll();
 *         assertThat(mailbox.delivered()).hasSize(1);
 *     }
 * }
 * }</pre>
 *
 * <p>Rules: MAIL-TESTKIT-EXTENSION-1 to MAIL-TESTKIT-EXTENSION-7.
 */
public final class KekropMailExtension
        implements BeforeAllCallback,
                AfterAllCallback,
                BeforeEachCallback,
                AfterEachCallback,
                ParameterResolver {

    static final @NotNull String PLACEHOLDER_HOST = "mail-testkit.invalid";
    static final @NotNull String PLACEHOLDER_PORT = "25";
    static final @NotNull String PLACEHOLDER_SECURITY = "none";
    static final @NotNull String PLACEHOLDER_FROM = "noreply@mail-testkit.invalid";

    private static final @NotNull String MODULE_KEY = "module";
    private static final @NotNull String MAILBOX_KEY = "mailbox";

    private final @NotNull KekropDatabaseExtension database;
    private final @NotNull ExtensionContext.Namespace namespace =
            ExtensionContext.Namespace.create(KekropMailExtension.class, this);

    private KekropMailExtension(@NotNull KekropDatabaseExtension database) {
        this.database = database;
    }

    /**
     * @return a new builder; {@link Builder#database(KekropDatabaseExtension)} is required
     */
    public static @NotNull Builder builder() {
        return new Builder();
    }

    @Override
    public void beforeAll(@NotNull ExtensionContext context) {
        database.beforeAll(context);
    }

    @Override
    public void afterAll(@NotNull ExtensionContext context) {
        database.afterAll(context);
    }

    /**
     * Opens the test's database through the database fixture, then starts the mail module against it. A
     * non-static registered field never got {@code beforeAll}, so the database fixture fails here with its
     * instruction to declare the field {@code static} (MAIL-TESTKIT-EXTENSION-6).
     *
     * @throws org.kekrop.lifecycle.KekropLifecycleException if the consumer's {@code mail.*} settings are
     *         invalid or the module's {@code init} fails (the failures of MAIL-MODULE-3 and MAIL-MODULE-4)
     */
    @Override
    public void beforeEach(@NotNull ExtensionContext context) {
        database.beforeEach(context);
        KekropDatabase opened = database.database(context);
        KekropMailSettings settings =
                settingsFor(
                        KekropMailExtension.class.getClassLoader(),
                        System.getenv(),
                        opened.config().name());
        KekropMailModule module = new KekropMailModule();
        // Only init, never started(): started() is what starts the background sender
        // (MAIL-TESTKIT-EXTENSION-3).
        module.init(KekropModuleRegistry.builder().put(KekropMailSettings.class, settings).build());
        ExtensionContext.Store store = context.getStore(namespace);
        store.put(MODULE_KEY, module);
        store.put(MAILBOX_KEY, new TestMailbox(opened, settings));
    }

    /** Shuts the mail module down before the database closes (MAIL-TESTKIT-EXTENSION-2). */
    @Override
    public void afterEach(@NotNull ExtensionContext context) {
        ExtensionContext.Store store = context.getStore(namespace);
        store.remove(MAILBOX_KEY);
        try {
            KekropMailModule module = store.remove(MODULE_KEY, KekropMailModule.class);
            if (module != null) {
                module.shutdown();
            }
        } finally {
            database.afterEach(context);
        }
    }

    @Override
    public boolean supportsParameter(
            @NotNull ParameterContext parameterContext, @NotNull ExtensionContext extensionContext)
            throws ParameterResolutionException {
        return parameterContext.getParameter().getType() == TestMailbox.class;
    }

    @Override
    public @NotNull Object resolveParameter(
            @NotNull ParameterContext parameterContext, @NotNull ExtensionContext extensionContext)
            throws ParameterResolutionException {
        TestMailbox mailbox =
                extensionContext.getStore(namespace).get(MAILBOX_KEY, TestMailbox.class);
        if (mailbox == null) {
            throw new ParameterResolutionException(
                    "KekropMailExtension has not started the mail module at this point: a TestMailbox "
                            + "parameter is resolvable only on a @Test/@BeforeEach/@AfterEach parameter - "
                            + "not on a test-class constructor and not on @BeforeAll, because the module is "
                            + "started per test, after the test instance has been constructed.");
        }
        return mailbox;
    }

    /**
     * The settings of a test (MAIL-TESTKIT-EXTENSION-4).
     *
     * <p>Done through the environment half of the config source, which wins over the properties file: a
     * placeholder is added only for a key the source reports unset or blank, so a value the consumer set is
     * never replaced.
     */
    static @NotNull KekropMailSettings settingsFor(
            @NotNull ClassLoader classLoader,
            @NotNull Map<String, String> environment,
            @NotNull String databaseName) {
        KekropConfigSource consumer =
                KekropConfigSource.load(classLoader, KekropMailSettingsLoader.PREFIX, environment);
        Map<String, String> effective = new HashMap<>(environment);
        placeholderIfUnset(consumer, effective, "smtp.host", "MAIL_SMTP_HOST", PLACEHOLDER_HOST);
        placeholderIfUnset(consumer, effective, "smtp.port", "MAIL_SMTP_PORT", PLACEHOLDER_PORT);
        placeholderIfUnset(
                consumer, effective, "smtp.security", "MAIL_SMTP_SECURITY", PLACEHOLDER_SECURITY);
        placeholderIfUnset(consumer, effective, "from", "MAIL_FROM", PLACEHOLDER_FROM);
        effective.put("MAIL_DATABASE", databaseName);
        return KekropMailSettingsLoader.load(classLoader, effective);
    }

    private static void placeholderIfUnset(
            @NotNull KekropConfigSource consumer,
            @NotNull Map<String, String> effective,
            @NotNull String key,
            @NotNull String variable,
            @NotNull String placeholder) {
        if (consumer.get(key).orElse("").isBlank()) {
            effective.put(variable, placeholder);
        }
    }

    /** Collects the extension's parameters. */
    public static final class Builder {

        private @Nullable KekropDatabaseExtension database;

        private Builder() {}

        /**
         * The database fixture this extension drives (MAIL-TESTKIT-EXTENSION-1). Required; do not register it
         * on the test class as well.
         *
         * @param database the fixture, never {@code null}
         * @return this builder
         */
        public @NotNull Builder database(@NotNull KekropDatabaseExtension database) {
            this.database = Objects.requireNonNull(database, "database");
            return this;
        }

        /**
         * @return the extension
         * @throws IllegalStateException if {@link #database(KekropDatabaseExtension)} was not called
         */
        public @NotNull KekropMailExtension build() {
            if (database == null) {
                throw new IllegalStateException(
                        "KekropMailExtension needs the database fixture it drives: "
                                + "call database(KekropDatabaseExtension) before build().");
            }
            return new KekropMailExtension(database);
        }
    }
}
