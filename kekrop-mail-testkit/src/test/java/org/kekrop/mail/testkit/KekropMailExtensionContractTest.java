package org.kekrop.mail.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Proxy;
import java.lang.reflect.RecordComponent;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.database.testkit.KekropTestkitException;
import org.kekrop.mail.KekropMailModule;
import org.kekrop.mail.config.KekropMailSettings;
import org.kekrop.mail.config.SmtpSecurity;

/**
 * The extension's contract at the points that need no database: the settings of a test, the JUnit-facing
 * parameter rules and the guarantee that the capturing connector is not part of {@code kekrop-mail}. The live
 * half is {@link KekropMailExtensionIT}.
 */
class KekropMailExtensionContractTest {

    /** A class loader that sees no kekrop.properties, so the environment map is the whole configuration. */
    private static @NotNull ClassLoader emptyClasspath() {
        return new URLClassLoader(new URL[0], null);
    }

    // Pins: MAIL-TESTKIT-EXTENSION-4
    @Test
    void thePlaceholdersFillOnlyTheFourRequiredKeysThatAreUnset() {
        KekropMailSettings settings =
                KekropMailExtension.settingsFor(emptyClasspath(), Map.of(), "fixture-db");

        assertThat(settings.smtpHost()).isEqualTo(KekropMailExtension.PLACEHOLDER_HOST);
        assertThat(settings.smtpPort())
                .isEqualTo(Integer.parseInt(KekropMailExtension.PLACEHOLDER_PORT));
        assertThat(settings.smtpSecurity()).isEqualTo(SmtpSecurity.NONE);
        assertThat(settings.from()).isEqualTo(KekropMailExtension.PLACEHOLDER_FROM);
        assertThat(settings.database()).isEqualTo("fixture-db");
        assertThat(settings.maxBodySize()).isEqualTo(KekropMailSettings.DEFAULT_MAX_BODY_SIZE);
    }

    // Pins: MAIL-TESTKIT-EXTENSION-4
    @Test
    void aValueTheConsumerSetIsNeverReplacedExceptTheDatabase() {
        Map<String, String> environment = new HashMap<>();
        environment.put("MAIL_SMTP_HOST", "relay.example.org");
        environment.put("MAIL_FROM", "app@example.org");
        environment.put("MAIL_MAX_BODY_SIZE", "2048");
        environment.put("MAIL_OUTBOX_KEEP_BODY", "true");
        environment.put("MAIL_DATABASE", "somewhere-else");

        KekropMailSettings settings =
                KekropMailExtension.settingsFor(emptyClasspath(), environment, "fixture-db");

        assertThat(settings.smtpHost()).isEqualTo("relay.example.org");
        assertThat(settings.from()).isEqualTo("app@example.org");
        assertThat(settings.smtpPort())
                .isEqualTo(Integer.parseInt(KekropMailExtension.PLACEHOLDER_PORT));
        assertThat(settings.maxBodySize()).isEqualTo(2048);
        assertThat(settings.outboxKeepBody()).isTrue();
        assertThat(settings.database()).isEqualTo("fixture-db");
    }

    // Pins: MAIL-TESTKIT-EXTENSION-6
    @Test
    void aNonStaticFieldFailsWithTheInstructionToDeclareItStatic() {
        KekropMailExtension extension = extension();

        assertThatThrownBy(() -> extension.beforeEach(new RecordingContext().context()))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("Declare the field as 'static'");
    }

    // Pins: MAIL-TESTKIT-EXTENSION-5
    @Test
    void aTestMailboxParameterWhereNoModuleIsStartedNamesBothUnsupportedPoints()
            throws NoSuchMethodException {
        KekropMailExtension extension = extension();

        assertThat(extension.supportsParameter(parameter(0), new RecordingContext().context()))
                .isTrue();
        assertThat(extension.supportsParameter(parameter(1), new RecordingContext().context()))
                .isFalse();
        assertThatThrownBy(() ->
                        extension.resolveParameter(parameter(0), new RecordingContext().context()))
                .isInstanceOf(ParameterResolutionException.class)
                .hasMessageContaining("test-class constructor")
                .hasMessageContaining("@BeforeAll");
    }

    @Test
    void buildingWithoutTheDatabaseFixtureFailsFast() {
        KekropMailExtension.Builder builder = KekropMailExtension.builder();

        assertThatThrownBy(builder::build)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("database(KekropDatabaseExtension)");
    }

    // Pins: MAIL-TESTKIT-CONNECTOR-2
    @Test
    void noProductionSettingNamesAConnectorOrATransport() throws IOException {
        for (RecordComponent component : KekropMailSettings.class.getRecordComponents()) {
            assertThat(component.getName().toLowerCase()).doesNotContain("connector", "transport");
        }
        Properties descriptor = new Properties();
        try (InputStream in =
                KekropMailModule.class.getResourceAsStream(
                        "/META-INF/kekrop/config-descriptor.properties")) {
            assertThat(in).isNotNull();
            descriptor.load(in);
        }
        assertThat(descriptor.stringPropertyNames())
                .noneMatch(key -> key.contains("connector") || key.contains("transport"));
    }

    // Pins: MAIL-TESTKIT-CONNECTOR-2
    @Test
    void theCapturingConnectorIsNotInTheKekropMailJar() {
        assertThat(CapturingConnector.class.getProtectionDomain().getCodeSource().getLocation())
                .isNotEqualTo(
                        KekropMailModule.class.getProtectionDomain().getCodeSource().getLocation());
        assertThatThrownBy(() ->
                        Class.forName(
                                "org.kekrop.mail.testkit.CapturingConnector",
                                false,
                                new URLClassLoader(
                                        new URL[] {
                                            KekropMailModule.class
                                                    .getProtectionDomain()
                                                    .getCodeSource()
                                                    .getLocation()
                                        },
                                        null)))
                .isInstanceOf(ClassNotFoundException.class);
    }

    private static @NotNull KekropMailExtension extension() {
        return KekropMailExtension.builder()
                .database(
                        KekropDatabaseExtension.builder()
                                .jdbcUrlVariable("MAIL_TESTKIT_UNSET_URL")
                                .environment(Map.<String, String>of()::get)
                                .build())
                .build();
    }

    /** Sample signatures whose parameters stand in for what JUnit would hand the extension. */
    @SuppressWarnings("unused") // read reflectively by parameter(...)
    private void sample(TestMailbox mailbox, KekropDatabase database) {
        throw new UnsupportedOperationException("a signature carrier, never invoked");
    }

    private static @NotNull ParameterContext parameter(int index) throws NoSuchMethodException {
        Method sample =
                KekropMailExtensionContractTest.class.getDeclaredMethod(
                        "sample", TestMailbox.class, KekropDatabase.class);
        Parameter chosen = sample.getParameters()[index];
        return (ParameterContext)
                Proxy.newProxyInstance(
                        KekropMailExtensionContractTest.class.getClassLoader(),
                        new Class<?>[] {ParameterContext.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getParameter" -> chosen;
                                    case "toString" -> "ParameterContext[" + index + "]";
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "equals" -> proxy == args[0];
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    "the extension must not call ParameterContext."
                                                            + method.getName()
                                                            + "()");
                                });
    }

    /** A strict {@link ExtensionContext} stand-in that answers only {@code getStore(Namespace)} with an empty store. */
    private static final class RecordingContext {

        private final @NotNull Map<Object, Object> content = new HashMap<>();

        private @NotNull ExtensionContext context() {
            return (ExtensionContext)
                    Proxy.newProxyInstance(
                            KekropMailExtensionContractTest.class.getClassLoader(),
                            new Class<?>[] {ExtensionContext.class},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "getStore" -> store();
                                        case "toString" -> "RecordingContext";
                                        case "hashCode" -> System.identityHashCode(proxy);
                                        case "equals" -> proxy == args[0];
                                        default ->
                                                throw new UnsupportedOperationException(
                                                        "the extension must not call ExtensionContext."
                                                                + method.getName()
                                                                + "()");
                                    });
        }

        private @NotNull ExtensionContext.Store store() {
            return (ExtensionContext.Store)
                    Proxy.newProxyInstance(
                            KekropMailExtensionContractTest.class.getClassLoader(),
                            new Class<?>[] {ExtensionContext.Store.class},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "get" -> content.get(args[0]);
                                        case "remove" -> content.remove(args[0]);
                                        case "put" -> content.put(args[0], args[1]);
                                        case "toString" -> "RecordingStore";
                                        case "hashCode" -> System.identityHashCode(proxy);
                                        case "equals" -> proxy == args[0];
                                        default ->
                                                throw new UnsupportedOperationException(
                                                        "the extension must not call ExtensionContext.Store."
                                                                + method.getName()
                                                                + "()");
                                    });
        }
    }
}
