package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;
import org.kekrop.web.Route;

/**
 * A dedicated, minimal controller for the metrics oracle ({@code MetricsEndpointIT}):
 * exactly one route whose handler unconditionally lets a plain, unmapped {@link RuntimeException}
 * escape — the {@code 5xx} half of the {@code http.server.requests} route/status-class scope point
 * ({@code ItemController}'s own {@code KekropNotFoundException} is a MAPPED exception, {@code 404} via
 * its {@code @StatusCode}, so it cannot prove the unmapped-{@code 500} path). Kept in its own
 * controller, separate from {@code ItemController}/{@code FileController}, so this Task's addition
 * touches no route another {@code *IT} in this sandbox already exercises.
 */
@Route("/metrics-probe")
public final class MetricsProbeController {

    private MetricsProbeController() {
    }

    /**
     * {@code GET /metrics-probe/boom}: always throws a plain, unmapped {@link RuntimeException} —
     * {@code RequestDispatchHandler}'s own generic {@code 500} fallback, never a declared
     * {@code @StatusCode}. The declared {@link Item} return type is never reached; it is only here so
     * this method matches the same JSON-serializable-return shape every other route in this sandbox
     * uses.
     */
    @Get("/boom")
    public static @NotNull Item boom() {
        throw new IllegalStateException("The deliberate unmapped failure for the metrics 5xx scope point.");
    }
}
