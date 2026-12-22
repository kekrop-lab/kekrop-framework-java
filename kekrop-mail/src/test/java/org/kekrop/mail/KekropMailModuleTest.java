package org.kekrop.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.HashMap;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.database.core.KekropDatabaseModule;
import org.kekrop.lifecycle.KekropLifecycleException;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.mail.config.KekropMailSettings;

/**
 * The lifecycle module without a database: identity, ordering, discovery, the failure paths of {@code init}
 * and {@code ready()} before a successful {@code init}. The success path against a real database is in the
 * integration suite.
 */
class KekropMailModuleTest {

    @AfterEach
    void stopModule() {
        KekropMailState.stop();
    }

    // Pins: MAIL-MODULE-1
    @Test
    void hasTheIdKekropMailAndComesUpAfterTheDatabaseModule() {
        KekropMailModule module = new KekropMailModule();

        assertThat(module.id()).isEqualTo("kekrop-mail");
        assertThat(module.after()).containsExactly(KekropDatabaseModule.class);
        assertThat(KekropDatabaseModule.ID).isEqualTo("kekrop-database");
    }

    // Pins: MAIL-STRUCTURE-3
    @Test
    void theServiceLoaderFileRegistersTheModuleSoTheLoaderFindsItWithNoApplicationCode() {
        boolean found =
                StreamSupport.stream(ServiceLoader.load(KekropModule.class).spliterator(), false)
                        .anyMatch(KekropMailModule.class::isInstance);

        assertThat(found).isTrue();
    }

    // Pins: MAIL-MODULE-3
    @Test
    void settingsResolutionFailsNamingEachMissingRequiredKey() throws Exception {
        KekropModuleRegistry empty = KekropModuleRegistry.builder().build();
        Map<String, String> environment = new HashMap<>();
        environment.put("MAIL_SMTP_HOST", "smtp.example.org");
        environment.put("MAIL_SMTP_PASSWORD", "super-secret-key");

        try (URLClassLoader noProperties = new URLClassLoader(new URL[0], null)) {
            assertThatThrownBy(() ->
                            KekropMailModule.resolveSettings(empty, noProperties, environment))
                    .isInstanceOf(KekropLifecycleException.class)
                    .hasMessageContaining("mail.smtp.port")
                    .hasMessageContaining("mail.smtp.security")
                    .hasMessageContaining("mail.from")
                    .hasMessageNotContaining("super-secret-key");
        }
    }

    @Test
    void aSettingsEntryInTheRegistryWinsOverTheConfigSource() throws Exception {
        KekropMailSettings settings = MailTestSettings.of();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder().put(KekropMailSettings.class, settings).build();

        try (URLClassLoader noProperties = new URLClassLoader(new URL[0], null)) {
            assertThat(KekropMailModule.resolveSettings(registry, noProperties, Map.of()))
                    .isSameAs(settings);
        }
    }

    // Pins: MAIL-MODULE-4
    @Test
    void initFailsNamingTheKeyAndTheDatabaseNameWhenNoSuchDatabaseIsOpen() {
        KekropMailSettings settings = MailTestSettings.of("no-such-database", 1000);
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder().put(KekropMailSettings.class, settings).build();

        assertThatThrownBy(() -> new KekropMailModule().init(registry))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("mail.database")
                .hasMessageContaining("no-such-database");
        assertThat(KekropMailState.isStarted())
                .as("a failed init leaves the module not started")
                .isFalse();
    }

    // Pins: MAIL-MODULE-6
    @Test
    void readyIsFalseBeforeInitHasSucceededAndNeverThrows() {
        KekropMailModule module = new KekropMailModule();

        assertThat(module.ready()).isFalse();
    }
}
