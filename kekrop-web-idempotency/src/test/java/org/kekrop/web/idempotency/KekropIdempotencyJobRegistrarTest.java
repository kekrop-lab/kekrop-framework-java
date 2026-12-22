package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Properties;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropConfigSource;
import org.kekrop.scheduler.JobBuilderAccess;
import org.kekrop.scheduler.KekropJobBuilder;
import org.kekrop.scheduler.KekropJobRegistrar;

/**
 * The cleanup job's registration, with no database: the module contributes its job through the
 * {@code KekropJobRegistrar} ServiceLoader SPI, at a fixed rate that is the configured
 * {@code cleanup-interval-minutes} (hourly by default). What a run does to the table is the job of
 * {@code IdempotencyCleanupIT}.
 */
// Pins WEB-IDEMPOTENCY-CLEANUP-1
// Pins WEB-IDEMPOTENCY-CLEANUP-2
@DisplayName("KekropIdempotencyJobRegistrar")
class KekropIdempotencyJobRegistrarTest {

    private ClassLoader savedLoader;

    @BeforeEach
    void rememberContextLoader() {
        savedLoader = Thread.currentThread().getContextClassLoader();
    }

    @AfterEach
    void restoreContextLoader() {
        Thread.currentThread().setContextClassLoader(savedLoader);
    }

    /** A context class loader whose only {@code kekrop.properties} is the one given. */
    private static @NotNull ClassLoader classLoaderServing(@NotNull Properties properties) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            properties.store(bytes, null);
        } catch (IOException e) {
            throw new AssertionError("Failed to serialize test-fixture properties.", e);
        }
        byte[] content = bytes.toByteArray();
        return new ClassLoader(KekropIdempotencyJobRegistrarTest.class.getClassLoader()) {
            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                if (KekropConfigSource.RESOURCE_NAME.equals(name)) {
                    return Collections.enumeration(
                            List.of(
                                    URL.of(
                                            URI.create(
                                                    "test:/kekrop-web-idempotency/"
                                                            + KekropConfigSource.RESOURCE_NAME),
                                            new URLStreamHandler() {
                                                @Override
                                                protected URLConnection openConnection(URL url) {
                                                    return new URLConnection(url) {
                                                        @Override
                                                        public void connect() {
                                                            // The content is served directly below.
                                                        }

                                                        @Override
                                                        public InputStream getInputStream() {
                                                            return new ByteArrayInputStream(
                                                                    content);
                                                        }
                                                    };
                                                }
                                            })));
                }
                return super.getResources(name);
            }

            @Override
            public InputStream getResourceAsStream(String name) {
                if (KekropConfigSource.RESOURCE_NAME.equals(name)) {
                    return new ByteArrayInputStream(content);
                }
                return super.getResourceAsStream(name);
            }
        };
    }

    private static @NotNull List<JobBuilderAccess.Job> registeredJobs() {
        KekropJobBuilder builder = JobBuilderAccess.newBuilder();
        new KekropIdempotencyJobRegistrar().register(builder);
        return JobBuilderAccess.jobs(builder);
    }

    @Test
    @DisplayName(
            "the module's registrar is discoverable through the KekropJobRegistrar ServiceLoader SPI")
    void registrarIsDiscoveredThroughTheServiceLoader() {
        List<Class<?>> providers =
                ServiceLoader.load(KekropJobRegistrar.class).stream()
                        .<Class<?>>map(ServiceLoader.Provider::type)
                        .toList();

        assertThat(providers).contains(KekropIdempotencyJobRegistrar.class);
    }

    @Test
    @DisplayName(
            "it contributes exactly one job with a non-blank id, a Runnable and a fixed rate, not a "
                    + "time-of-day anchor")
    void contributesOneFixedRateJob() {
        List<JobBuilderAccess.Job> jobs = registeredJobs();

        assertThat(jobs).hasSize(1);
        JobBuilderAccess.Job job = jobs.getFirst();
        assertThat(job.id()).isNotBlank();
        assertThat(job.run()).isNotNull();
        assertThat(job.atHour()).as("a fixed rate, not anchored to an hour").isEqualTo(-1);
        assertThat(job.atMinute()).isEqualTo(-1);
    }

    @Test
    @DisplayName("without configuration the job runs every 60 minutes")
    void jobRunsHourlyByDefault() {
        Thread.currentThread().setContextClassLoader(classLoaderServing(new Properties()));

        List<JobBuilderAccess.Job> jobs = registeredJobs();

        assertThat(jobs.getFirst().periodMinutes()).isEqualTo(60L);
    }

    @Test
    @DisplayName("the job runs at the configured cleanup-interval-minutes")
    void jobRunsAtTheConfiguredInterval() {
        Properties properties = new Properties();
        properties.setProperty("web-idempotency.cleanup-interval-minutes", "15");
        Thread.currentThread().setContextClassLoader(classLoaderServing(properties));

        List<JobBuilderAccess.Job> jobs = registeredJobs();

        assertThat(jobs.getFirst().periodMinutes()).isEqualTo(15L);
    }
}
