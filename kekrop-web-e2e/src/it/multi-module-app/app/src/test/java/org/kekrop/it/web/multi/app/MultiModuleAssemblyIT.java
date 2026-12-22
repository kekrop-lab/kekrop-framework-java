package org.kekrop.it.web.multi.app;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The -shape regression oracle for the boxed web feature: starts a real {@link
 * KekropWeb} server on the COMBINED classpath of two wholly independent, separately-compiled controller
 * modules ({@code controller-a}'s {@code AlphaController}, {@code controller-b}'s {@code
 * BetaController}) and asserts BOTH routes are reachable — the exact defect shape reports:
 * before that fix, every entity/controller-declaring module's codegen emitted the identical fixed name,
 * resolved via a single once-per-JVM lookup, so only whichever module the classloader found first would
 * ever be discovered. Neither controller module's own build (it has none of its own — no test source)
 * proves anything about this combined case; this is the only place in this sandbox that does.
 */
class MultiModuleAssemblyIT {

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void startServer() {
        KekropWebConfig config = KekropWebConfig.builder().port(0).build();
        web = KekropWeb.start(config);
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull URI uri(@NotNull String path) {
        return URI.create("http://localhost:" + web.port() + path);
    }

    // Pins WEB-E2E-MULTIMODULE-1.
    @Test
    void bothIndependentlyCompiledControllerModulesAreDiscoveredOnTheCombinedClasspath() throws Exception {
        HttpResponse<String> alpha = client.send(HttpRequest.newBuilder(uri("/alpha")).build(),
                HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> beta = client.send(HttpRequest.newBuilder(uri("/beta")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(alpha.statusCode()).isEqualTo(200);
        assertThat(alpha.body()).isEqualTo("\"alpha\"");
        assertThat(beta.statusCode()).isEqualTo(200);
        assertThat(beta.body()).isEqualTo("\"beta\"");
    }
}
