package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * The JDBC URL the container mode hands out, with no Docker: a never-started {@link PostgreSQLContainer}
 * subclass answers {@code getJdbcUrl()} with a fixed URL, and {@code TestcontainersPostgres} (whose
 * constructor is package-private, because the only production path to it starts a real container) is built
 * directly around it. What is under test is the string {@code settings()} makes of that URL, not
 * the container.
 */
class TestcontainersPostgresUrlTest {

    private static final @NotNull String CONTAINER_URL =
            "jdbc:postgresql://localhost:49321/test?loggerLevel=OFF";

    // Pins DATABASE-TESTKIT-CONTAINERS-29
    @Test
    @DisplayName(
            "the container mode's URL carries sslmode=disable, gssEncMode=disable, connectTimeout=60 and "
                    + "socketTimeout=300 and keeps what the container's own URL had")
    void containerUrlTurnsNegotiationOffAndSetsExplicitTimeouts()
            throws ReflectiveOperationException {
        TestcontainersDatabaseProvider.ContainerHandle handle = handleOver(new FixedUrlContainer());

        String url = handle.settings().jdbcUrl();

        assertThat(url).startsWith("jdbc:postgresql://localhost:49321/test?");
        assertThat(url.indexOf('?'))
                .as("exactly one query separator")
                .isEqualTo(url.lastIndexOf('?'));
        List<String> parameters = List.of(url.substring(url.indexOf('?') + 1).split("&"));
        assertThat(parameters)
                .contains(
                        "loggerLevel=OFF",
                        "sslmode=disable",
                        "gssEncMode=disable",
                        "connectTimeout=60",
                        "socketTimeout=300");
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-29
    @Test
    @DisplayName("the environment mode's user-supplied URL is returned exactly as given")
    void environmentUrlIsNeverTouched() {
        String given = "jdbc:postgresql://db:5432/ci?sslmode=require";
        try (EnvironmentDatabaseProvider provider =
                new EnvironmentDatabaseProvider(
                        new EnvironmentDatabaseProvider.Binding("QA_URL", null),
                        null,
                        null,
                        Map.of("QA_URL", given)::get)) {
            assertThat(provider.acquire().jdbcUrl()).isEqualTo(given);
        }
    }

    private static TestcontainersDatabaseProvider.@NotNull ContainerHandle handleOver(
            @NotNull PostgreSQLContainer<?> container) throws ReflectiveOperationException {
        return new TestcontainersPostgres(container);
    }

    /** Never started: only {@code getJdbcUrl()} is answered, and nothing here reaches a Docker daemon. */
    private static final class FixedUrlContainer extends PostgreSQLContainer<FixedUrlContainer> {

        private FixedUrlContainer() {
            super(DockerImageName.parse("postgres:18.4-alpine"));
        }

        @Override
        public @NotNull String getJdbcUrl() {
            return CONTAINER_URL;
        }
    }
}
