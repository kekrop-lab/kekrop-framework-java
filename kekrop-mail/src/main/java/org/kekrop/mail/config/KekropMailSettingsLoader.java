package org.kekrop.mail.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.lifecycle.KekropConfigSource;
import org.kekrop.lifecycle.KekropLifecycleException;

/**
 * Loads a {@link KekropMailSettings} from the shared, application-wide config source
 * ({@link KekropConfigSource}) at the {@value #PREFIX} prefix (MAIL-CONFIG-1). The four required keys
 * {@code mail.smtp.host}, {@code mail.smtp.port}, {@code mail.smtp.security} and {@code mail.from} declare
 * no default: when any of them is absent or blank the load fails naming every missing key (MAIL-MODULE-3).
 *
 * <p>Not instantiable: every member is static.
 */
public final class KekropMailSettingsLoader {

    /** This module's own {@link KekropConfigSource} prefix. */
    public static final @NotNull String PREFIX = "mail";

    static final String KEY_SMTP_HOST = "smtp.host";
    static final String KEY_SMTP_PORT = "smtp.port";
    static final String KEY_SMTP_SECURITY = "smtp.security";
    static final String KEY_SMTP_USERNAME = "smtp.username";
    static final String KEY_SMTP_PASSWORD = "smtp.password";
    static final String KEY_SMTP_TIMEOUT_SECONDS = "smtp.timeout-seconds";
    static final String KEY_FROM = "from";
    static final String KEY_FROM_NAME = "from-name";
    static final String KEY_DATABASE = "database";
    static final String KEY_MAX_BODY_SIZE = "max-body-size";
    static final String KEY_KEEP_BODY = "outbox.keep-body";
    static final String KEY_POLL_INTERVAL_SECONDS = "outbox.poll-interval-seconds";
    static final String KEY_BATCH_SIZE = "outbox.batch-size";
    static final String KEY_LEASE_SECONDS = "outbox.lease-seconds";
    static final String KEY_RETRY_INITIAL_DELAY_SECONDS = "retry.initial-delay-seconds";
    static final String KEY_RETRY_MAX_DELAY_SECONDS = "retry.max-delay-seconds";

    private KekropMailSettingsLoader() {}

    /**
     * Loads {@value KekropConfigSource#RESOURCE_NAME} from {@code classLoader}'s classpath (through the
     * shared {@link KekropConfigSource}) and builds the resulting settings.
     *
     * @param classLoader the class loader to resolve the properties file from, never {@code null}
     * @return the settings, never {@code null}
     * @throws NullPointerException     if {@code classLoader} is {@code null}
     * @throws KekropLifecycleException if a required key is missing (the message names every missing key), or
     *                                  a present value is not valid (the message names the key)
     */
    public static @NotNull KekropMailSettings load(@NotNull ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        return fromSource(KekropConfigSource.load(classLoader, PREFIX));
    }

    /**
     * Like {@link #load(ClassLoader)}, resolving the override half against {@code environment} instead of
     * {@link System#getenv()}; production code uses {@link #load(ClassLoader)}.
     *
     * @param classLoader the class loader to resolve the properties file from, never {@code null}
     * @param environment the environment to resolve overrides from, never {@code null}
     * @return the settings, never {@code null}
     * @throws NullPointerException     if an argument is {@code null}
     * @throws KekropLifecycleException if a required key is missing (the message names every missing key), or
     *                                  a present value is not valid (the message names the key)
     */
    public static @NotNull KekropMailSettings load(
            @NotNull ClassLoader classLoader, @NotNull Map<String, String> environment) {
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(environment, "environment");
        return fromSource(KekropConfigSource.load(classLoader, PREFIX, environment));
    }

    /**
     * Builds the settings from an already-built source, without touching the classpath.
     *
     * @throws KekropLifecycleException if a required key is missing, or a present value is not valid
     */
    static @NotNull KekropMailSettings fromSource(@NotNull KekropConfigSource source) {
        Objects.requireNonNull(source, "source");

        List<String> missing = new ArrayList<>();
        String host = required(source, KEY_SMTP_HOST, missing);
        String port = required(source, KEY_SMTP_PORT, missing);
        String security = required(source, KEY_SMTP_SECURITY, missing);
        String from = required(source, KEY_FROM, missing);
        if (!missing.isEmpty()) {
            throw new KekropLifecycleException(
                    "Mail configuration is missing the required key(s): "
                            + String.join(", ", missing)
                            + ". Set them in the environment or in kekrop.properties.");
        }

        return new KekropMailSettings(
                host,
                parseInt(PREFIX + "." + KEY_SMTP_PORT, port),
                parseSecurity(security),
                source.get(KEY_SMTP_USERNAME, ""),
                source.get(KEY_SMTP_PASSWORD, ""),
                parseInt(
                        source,
                        KEY_SMTP_TIMEOUT_SECONDS,
                        KekropMailSettings.DEFAULT_SMTP_TIMEOUT_SECONDS),
                from,
                source.get(KEY_FROM_NAME, ""),
                databaseName(source),
                parseInt(source, KEY_MAX_BODY_SIZE, KekropMailSettings.DEFAULT_MAX_BODY_SIZE),
                parseKeepBody(source),
                parseInt(
                        source,
                        KEY_POLL_INTERVAL_SECONDS,
                        KekropMailSettings.DEFAULT_POLL_INTERVAL_SECONDS),
                parseInt(source, KEY_BATCH_SIZE, KekropMailSettings.DEFAULT_BATCH_SIZE),
                parseInt(source, KEY_LEASE_SECONDS, KekropMailSettings.DEFAULT_LEASE_SECONDS),
                parseInt(
                        source,
                        KEY_RETRY_INITIAL_DELAY_SECONDS,
                        KekropMailSettings.DEFAULT_RETRY_INITIAL_DELAY_SECONDS),
                parseInt(
                        source,
                        KEY_RETRY_MAX_DELAY_SECONDS,
                        KekropMailSettings.DEFAULT_RETRY_MAX_DELAY_SECONDS));
    }

    /** A required key's value; an absent or blank key is added to {@code missing} and yields "". */
    private static @NotNull String required(
            @NotNull KekropConfigSource source,
            @NotNull String key,
            @NotNull List<String> missing) {
        String value = source.get(key).orElse("");
        if (value.isBlank()) {
            missing.add(PREFIX + "." + key);
            return "";
        }
        return value.trim();
    }

    private static @NotNull String databaseName(@NotNull KekropConfigSource source) {
        // An empty override in the environment means "not set": the default applies, not an empty
        // name.
        String value = source.get(KEY_DATABASE).orElse("");
        return value.isBlank() ? KekropMailSettings.DEFAULT_DATABASE : value.trim();
    }

    private static @NotNull SmtpSecurity parseSecurity(@NotNull String text) {
        SmtpSecurity security = SmtpSecurity.parse(text);
        if (security == null) {
            throw new KekropLifecycleException(
                    "Mail configuration key '"
                            + PREFIX
                            + "."
                            + KEY_SMTP_SECURITY
                            + "' must be 'none', 'starttls' or 'tls', got '"
                            + text
                            + "'.");
        }
        return security;
    }

    private static int parseInt(
            @NotNull KekropConfigSource source, @NotNull String key, int defaultValue) {
        String value = source.get(key).orElse("");
        return value.isBlank() ? defaultValue : parseInt(PREFIX + "." + key, value);
    }

    private static int parseInt(@NotNull String fullKey, @NotNull String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new KekropLifecycleException(
                    "Mail configuration key '"
                            + fullKey
                            + "' must be an integer, got '"
                            + value
                            + "'.",
                    e);
        }
    }

    private static boolean parseKeepBody(@NotNull KekropConfigSource source) {
        String value = source.get(KEY_KEEP_BODY).orElse("");
        if (value.isBlank()) {
            return KekropMailSettings.DEFAULT_KEEP_BODY;
        }
        String trimmed = value.trim();
        if (trimmed.equalsIgnoreCase("true")) {
            return true;
        }
        if (trimmed.equalsIgnoreCase("false")) {
            return false;
        }
        throw new KekropLifecycleException(
                "Mail configuration key '"
                        + PREFIX
                        + "."
                        + KEY_KEEP_BODY
                        + "' must be 'true' or 'false', got '"
                        + value
                        + "'.");
    }
}
