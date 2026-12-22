package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.scheduler.JobBuilderAccess;
import org.kekrop.scheduler.KekropJobBuilder;

/**
 * The JDK lets a thread's context class loader be {@code null}. Registration must not fail on that,
 * because a failure there stops the jobs of every other module from starting.
 */
// Pins WEB-IDEMPOTENCY-CLEANUP-2
@DisplayName("KekropIdempotencyJobRegistrar with no context class loader")
class KekropIdempotencyJobRegistrarClassLoaderTest {

    private ClassLoader savedLoader;

    @BeforeEach
    void rememberContextLoader() {
        savedLoader = Thread.currentThread().getContextClassLoader();
    }

    @AfterEach
    void restoreContextLoader() {
        Thread.currentThread().setContextClassLoader(savedLoader);
    }

    @Test
    @DisplayName(
            "a null context class loader falls back to the module's own loader: the job is registered hourly")
    void nullContextClassLoaderFallsBack() {
        Thread.currentThread().setContextClassLoader(null);
        KekropJobBuilder builder = JobBuilderAccess.newBuilder();

        new KekropIdempotencyJobRegistrar().register(builder);

        List<JobBuilderAccess.Job> jobs = JobBuilderAccess.jobs(builder);
        assertThat(jobs).hasSize(1);
        assertThat(jobs.getFirst().periodMinutes()).isEqualTo(60L);
    }

    @Test
    @DisplayName("a present context class loader is the one used")
    void presentContextClassLoaderIsUsed() {
        ClassLoader context = new ClassLoader(getClass().getClassLoader()) {};
        Thread.currentThread().setContextClassLoader(context);

        assertThat(KekropIdempotencyJobRegistrar.configClassLoader()).isSameAs(context);
    }
}
