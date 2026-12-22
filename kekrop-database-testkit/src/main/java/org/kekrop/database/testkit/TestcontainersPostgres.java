package org.kekrop.database.testkit;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * The one class in this module that names a Testcontainers type.
 *
 * <p>Why a class of its own: {@code DATABASE-TESTKIT-CONTAINERS-4}.
 *
 * <p>Package-private, and referenced from exactly one place — {@code
 * TestcontainersDatabaseProvider#startContainer}. Anything added here inherits that responsibility: this
 * file may name Testcontainers types freely, and no other file in the module may.
 */
final class TestcontainersPostgres implements TestcontainersDatabaseProvider.ContainerHandle {

    private static final @NotNull Duration PROBE_DEADLINE = Duration.ofSeconds(60);

    private final @NotNull PostgreSQLContainer<?> container;

    TestcontainersPostgres(@NotNull PostgreSQLContainer<?> container) {
        this.container = container;
    }

    /**
     * Starts a PostgreSQL container for {@code image} and waits until it accepts connections.
     *
     * <p>Compatible substitute: {@code DATABASE-TESTKIT-CONTAINERS-21}.
     *
     * <p>No JDBC driver is needed: {@code DATABASE-TESTKIT-CONTAINERS-16}.
     *
     * @param image the docker image to start
     * @return the started container, owned by the caller, who must close it
     * @throws NullPointerException if {@code image} is {@code null}
     * @throws RuntimeException     whatever Testcontainers raises when the daemon is unreachable or the
     *                              image cannot be pulled or started — propagated unchanged for {@link
     *                              TestcontainersDatabaseProvider#acquire()} to wrap with the image name
     */
    static @NotNull TestcontainersDatabaseProvider.ContainerHandle start(@NotNull String image) {
        Objects.requireNonNull(image, "image");
        return ContainerStart.start(
                () -> launch(image),
                handle ->
                        // The container's own wait strategy can answer before the port proxy lets a
                        // client through (DATABASE-TESTKIT-CONTAINERS-30): probe with the URL
                        // handed out.
                        () -> handle.settings().openConnection().close(),
                PROBE_DEADLINE,
                System::nanoTime,
                Thread::sleep);
    }

    private static TestcontainersDatabaseProvider.@NotNull ContainerHandle launch(
            @NotNull String image) {
        PostgreSQLContainer<?> container =
                new PostgreSQLContainer<>(
                        DockerImageName.parse(image).asCompatibleSubstituteFor("postgres"));
        container.start();
        return new TestcontainersPostgres(container);
    }

    @Override
    public @NotNull ConnectionSettings settings() {
        return new ConnectionSettings(
                withExplicitConnectionBehaviour(container.getJdbcUrl()),
                container.getUsername(),
                container.getPassword());
    }

    /**
     * Turns off SSL and GSS negotiation, which a throwaway local container never needs and which can
     * stall a connect, and bounds connect and socket waits: {@code DATABASE-TESTKIT-CONTAINERS-29}.
     */
    private static @NotNull String withExplicitConnectionBehaviour(@NotNull String url) {
        String separator =
                url.indexOf('?') < 0 ? "?" : (url.endsWith("?") || url.endsWith("&") ? "" : "&");
        return url
                + separator
                + "sslmode=disable&gssEncMode=disable&connectTimeout=60&socketTimeout=300";
    }

    @Override
    public void close() {
        container.stop();
    }
}
