package org.kekrop.it.loader.app;

import java.net.http.HttpResponse;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.it.loader.consumer.LoaderConsumerModule;
import org.kekrop.it.prometheus.PrometheusExposition;
import org.kekrop.it.prometheus.PrometheusSample;
import org.kekrop.it.prometheus.PrometheusTextFormatParser;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.monitor.config.KekropMonitorConfig;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * own end-to-end oracle: {@code GET /metrics} on the loader-started
 * app's monitor port answers a body that (1) parses as valid Prometheus text exposition format 0.0.4 —
 * proven with {@link PrometheusTextFormatParser}, a real grammar-based parser (see that class's own
 * Javadoc for why it exists at all: no ready-made JVM parser was found, and a hand-rolled regex was
 * explicitly rejected) — and carries (2) {@code db.client.operations} series per operation/table with
 * counts matching real CRUD calls, plus consistent pool gauges, (3) the built-in JVM/process metric set,
 * (4) an application-level counter recorded through {@link KekropMetrics} directly, and (5) nothing
 * beyond the framework's own fixed, bounded tag vocabulary on any {@code db_*} series — never an entity
 * id, raw SQL, or a parameter value as a tag.
 */
class MetricsEndpointIT {

    private static final @NotNull String APP_COUNTER_NAME = "app.probe.recorded";
    private static final @NotNull String APP_COUNTER_SERIES = "app_probe_recorded_total";
    private static final @NotNull String APP_COUNTER_SOURCE = "metrics-endpoint-it";

    @BeforeEach
    void resetConsumerModule() {
        LoaderConsumerModule.reset();
    }

    @AfterEach
    void deregisterAnyStillOpenDatabase() {
        // Belt-and-suspenders, same convention as every other *IT in this rig: an assertion failure
        // mid-test must not leave "default" registered for the next test/class sharing this JVM
        // (forkCount=1, reuseForks=true).
        try {
            KekropDatabase.get().close();
        } catch (KekropDatabaseException noneOpen) {
            // Already closed by the test itself — the expected case.
        }
    }

    // Pins DATABASE-E2E-METRICS-1
    // Pins DATABASE-E2E-METRICS-2
    // Pins DATABASE-E2E-METRICS-3
    // Pins DATABASE-E2E-METRICS-4
    // Pins DATABASE-E2E-METRICS-5
    @Test
    void metricsEndpointServesParsablePrometheusTextWithDatabasePoolJvmAndAppMetrics() throws Exception {
        KekropModuleRegistry registry = KekropModuleRegistry.builder()
                .put(KekropDatabaseConfig.class, LoaderAppDatabaseConfigs.fromEnvironment())
                .put(KekropMonitorConfig.class, LoaderAppMonitorConfigs.ephemeral())
                .build();

        KekropLifecycleHandle handle = KekropLifecycle.start(getClass().getClassLoader(), registry);
        try {
            int port = HealthProbe.boundMonitorPort(handle);

            // Scope point 4: an application-level counter, recorded through KekropMetrics directly (the
            // public API a consumer application would use) — incremented twice, so the scrape's own
            // count can be checked for an exact value, not merely presence.
            KekropMetrics.counter(APP_COUNTER_NAME, "source", APP_COUNTER_SOURCE).increment();
            KekropMetrics.counter(APP_COUNTER_NAME, "source", APP_COUNTER_SOURCE).increment();

            // Scope point 2: a handful of real CRUD calls through the framework's own public API —
            // exactly one insert, one update, two selects (the read-back after update, and the
            // post-delete confirmation that the row is gone — the latter is itself a `select`, per
            // CrudExecutor's own operation vocabulary, not a separate one) and one delete.
            KekropDatabase db = KekropDatabase.get();
            KekropTableController<MetricsProbe> table = db.table(MetricsProbe.class);

            MetricsProbe probe = new MetricsProbe("initial-label");
            probe.save(); // insert
            Long id = probe.id();
            assertThat(id).as("the framework assigns an id on insert").isNotNull();

            probe.setLabel("updated-label");
            probe.save(); // update

            MetricsProbe reloaded = table.get(id).orElseThrow(); // select #1
            assertThat(reloaded.getLabel()).isEqualTo("updated-label");

            reloaded.delete(); // delete
            assertThat(table.get(id)).isEmpty(); // select #2 — confirms the row is actually gone

            HttpResponse<String> response = HealthProbe.get(port, "/metrics");
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Content-Type")).hasValue(KekropMetrics.contentType());

            // Scope point 1: the body parses as valid Prometheus text exposition format 0.0.4. A
            // PrometheusTextFormatParseException here would fail this test loudly — never silently
            // treated as "close enough".
            PrometheusExposition exposition = PrometheusTextFormatParser.parse(response.body());

            // Scope point 2: db.client.operations per operation/table, counts matching the five calls
            // above exactly (one insert, one update, two selects, one delete).
            assertOperationCount(exposition, "insert", "success", 1.0);
            assertOperationCount(exposition, "update", "success", 1.0);
            assertOperationCount(exposition, "select", "success", 2.0);
            assertOperationCount(exposition, "delete", "success", 1.0);

            // Scope point 2: pool gauges present and consistent (active <= max, max == the configured
            // pool size).
            double active = singleGaugeValue(exposition, "db_pool_connections_active", "default");
            double max = singleGaugeValue(exposition, "db_pool_connections_max", "default");
            assertThat(active).isLessThanOrEqualTo(max);
            assertThat(max).isEqualTo(KekropDatabaseConfig.DEFAULT_POOL_SIZE);

            // Scope point 3: the built-in JVM/process metric set is present (own standard
            // binder set — memory, threads, uptime).
            assertThat(exposition.families().keySet())
                    .as("built-in JVM/process families present in the scrape")
                    .anyMatch(name -> name.startsWith("jvm_memory"))
                    .anyMatch(name -> name.startsWith("jvm_threads"))
                    .anyMatch(name -> name.startsWith("process_uptime") || name.startsWith("process_start"));

            // Scope point 4: the application-level counter appears with its own tag, at the exact count
            // this test recorded.
            assertThat(exposition.sample(APP_COUNTER_SERIES, Map.of("source", APP_COUNTER_SOURCE)))
                    .isPresent().get().extracting(PrometheusSample::value).isEqualTo(2.0);

            // Scope point 5: no db_* series carries anything beyond the framework's own fixed, bounded
            // tag vocabulary — never this entity's own id, raw SQL, or any other parameter value.
            assertNoUnboundedDatabaseTags(exposition, String.valueOf(id));
        } finally {
            handle.shutdown();
        }
    }

    private static void assertOperationCount(@NotNull PrometheusExposition exposition, @NotNull String operation,
                                              @NotNull String outcome, double expected) {
        Map<String, String> tags = Map.of("operation", operation, "outcome", outcome, "table", "metrics_probe");
        assertThat(exposition.sample("db_client_operations_seconds_count", tags))
                .as("db_client_operations_seconds_count{operation=%s,outcome=%s,table=metrics_probe}", operation,
                        outcome)
                .isPresent().get().extracting(PrometheusSample::value).isEqualTo(expected);
    }

    private static double singleGaugeValue(@NotNull PrometheusExposition exposition, @NotNull String name,
                                            @NotNull String pool) {
        return exposition.sample(name, Map.of("pool", pool))
                .orElseThrow(() -> new AssertionError(name + "{pool=\"" + pool + "\"} not present in the scrape"))
                .value();
    }

    /**
     * Scope point 5: every {@code db_client_operations_seconds*}/{@code db_pool_*} sample's own label
     * values are drawn only from the framework's fixed, bounded tag vocabulary — never this entity's own
     * numeric id, a raw SQL fragment, or any other unbounded value.
     */
    private static void assertNoUnboundedDatabaseTags(@NotNull PrometheusExposition exposition,
                                                        @NotNull String entityId) {
        Set<String> allowedOperations = Set.of("insert", "update", "delete", "select");
        Set<String> allowedOutcomes = Set.of("success", "error");
        Set<String> allowedTables = Set.of("metrics_probe");
        Set<String> allowedPools = Set.of("default");

        for (PrometheusSample sample : exposition.samples()) {
            if (!sample.name().startsWith("db_")) {
                continue;
            }
            sample.labels().forEach((key, value) -> {
                switch (key) {
                    case "operation" -> assertThat(allowedOperations)
                            .as("tag 'operation' on %s", sample.name()).contains(value);
                    case "outcome" -> assertThat(allowedOutcomes)
                            .as("tag 'outcome' on %s", sample.name()).contains(value);
                    case "table" -> assertThat(allowedTables)
                            .as("tag 'table' on %s", sample.name()).contains(value);
                    case "pool" -> assertThat(allowedPools)
                            .as("tag 'pool' on %s", sample.name()).contains(value);
                    default -> throw new AssertionError(
                            "Unexpected tag '" + key + "' on db series " + sample.name()
                                    + " — the framework's own tag vocabulary for db_* series is "
                                    + "operation/outcome/table/pool only.");
                }
                assertThat(value)
                        .as("tag '%s' on %s must never be the entity's own id", key, sample.name())
                        .isNotEqualTo(entityId);
            });
        }
    }
}
