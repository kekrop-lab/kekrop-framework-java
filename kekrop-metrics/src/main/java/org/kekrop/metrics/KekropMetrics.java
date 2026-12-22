package org.kekrop.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.binder.jvm.ClassLoaderMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmGcMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmMemoryMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmThreadMetrics;
import io.micrometer.core.instrument.binder.system.ProcessorMetrics;
import io.micrometer.core.instrument.binder.system.UptimeMetrics;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;

/**
 * The framework's metrics entry point: a static-shaped facade over one process-wide registry
 * (METRICS-API-1).
 *
 * <p>No method here, nor on {@link KekropCounter} or {@link KekropTimer}, accepts or returns a type of
 * the {@code io.micrometer.*} package tree (METRICS-ISOLATION-1). A metric name uses dot notation (for
 * example {@code http.server.requests}); the Prometheus naming is produced by the registry
 * (METRICS-SCRAPE-1).
 *
 * <p>Every {@code tags} varargs parameter is a flat key/value list (METRICS-TAGS-1,
 * METRICS-TAGS-2). Tag hygiene is the caller's own responsibility (METRICS-TAGS-3). The JVM and process
 * metrics are registered once at class initialization with no opt-out (METRICS-SCRAPE-7), and every
 * gauge supplier is held strongly (METRICS-API-13).
 */
public final class KekropMetrics {

    /**
     * The fixed Prometheus text exposition content type of the scrape (METRICS-SCRAPE-3).
     */
    private static final @NotNull String PROMETHEUS_CONTENT_TYPE =
            "text/plain; version=0.0.4; charset=utf-8";

    /**
     * Held for the whole process and never closed: closing it would stop the very metrics it reports
     * (METRICS-API-1). Declared before {@link #REGISTRY} so that it is initialized when
     * {@link #createRegistry()} runs.
     */
    private static final @NotNull JvmGcMetrics GC_METRICS = new JvmGcMetrics();

    private static final @NotNull PrometheusMeterRegistry REGISTRY = createRegistry();

    /**
     * Strong references to every registered gauge's own value {@link Supplier} (METRICS-API-13), keyed by
     * name and rendered tags, so that re-registering the identical gauge never grows this map unbounded.
     */
    @SuppressWarnings("MismatchedQueryAndUpdateOfCollection") // the IntelliJ suppression id, which
    // differs from Qodana's SARIF rule id MismatchedCollectionQueryUpdate — deliberately
    // write-only: it
    // exists to hold a strong reference to each gauge's Supplier, never to be read back
    private static final @NotNull ConcurrentHashMap<
                    @NotNull String, @NotNull Supplier<@NotNull Number>>
            GAUGE_SUPPLIERS = new ConcurrentHashMap<>();

    private KekropMetrics() {}

    private static @NotNull PrometheusMeterRegistry createRegistry() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        new ClassLoaderMetrics().bindTo(registry);
        new JvmMemoryMetrics().bindTo(registry);
        GC_METRICS.bindTo(registry);
        new JvmThreadMetrics().bindTo(registry);
        new ProcessorMetrics().bindTo(registry);
        new UptimeMetrics().bindTo(registry);
        return registry;
    }

    /**
     * Obtains (creating it on first use) the counter named {@code name}, tagged with {@code tags}; the same
     * name and tags give the same counter (METRICS-API-3).
     *
     * @param name the metric name, dot notation (e.g. {@code "app.logins.failed"})
     * @param tags a flat key/value list (e.g. {@code "reason", "bad-password"}); may be empty
     * @return the (possibly newly created) counter
     * @throws KekropMetricsException if {@code tags} does not carry an even number of elements
     * @throws NullPointerException   if {@code name}, {@code tags} or an element of {@code tags} is
     *                                {@code null}, before anything is registered
     */
    public static @NotNull KekropCounter counter(
            @NotNull String name, @NotNull String @NotNull ... tags) {
        Objects.requireNonNull(name, "name");
        Counter delegate = Counter.builder(name).tags(tagsOf(tags)).register(REGISTRY);
        return new MicrometerCounter(delegate);
    }

    /**
     * Obtains (creating it on first use) the timer named {@code name}, tagged with {@code tags}; the same
     * name and tags give the same timer (METRICS-API-10).
     *
     * @param name the metric name, dot notation (e.g. {@code "http.server.requests"})
     * @param tags a flat key/value list (e.g. {@code "method", "GET", "route", "/orders/{id}"}); may
     *             be empty
     * @return the (possibly newly created) timer
     * @throws KekropMetricsException if {@code tags} does not carry an even number of elements
     * @throws NullPointerException   if {@code name}, {@code tags} or an element of {@code tags} is
     *                                {@code null}, before anything is registered
     */
    public static @NotNull KekropTimer timer(
            @NotNull String name, @NotNull String @NotNull ... tags) {
        Objects.requireNonNull(name, "name");
        Timer delegate = Timer.builder(name).tags(tagsOf(tags)).register(REGISTRY);
        return new MicrometerTimer(delegate);
    }

    /**
     * Registers a gauge named {@code name}, tagged with {@code tags}, whose value is read from
     * {@code valueSupplier} at every scrape, never pushed by the caller (METRICS-API-7). Registering the
     * same {@code name}/{@code tags} pair again is ignored and the first supplier keeps reporting
     * (METRICS-API-8, METRICS-API-9).
     *
     * @param name          the metric name, dot notation (e.g. {@code "app.queue.size"})
     * @param valueSupplier read at every scrape to produce the current value; never invoked by this
     *                      method itself; ignored if this exact {@code name}/{@code tags} identity was
     *                      already registered by an earlier call
     * @param tags          a flat key/value list; may be empty
     * @throws KekropMetricsException if {@code tags} does not carry an even number of elements
     * @throws NullPointerException   if {@code name}, {@code valueSupplier}, {@code tags} or an element
     *                                of {@code tags} is {@code null}, before anything is registered
     */
    public static void gauge(
            @NotNull String name,
            @NotNull Supplier<@NotNull Number> valueSupplier,
            @NotNull String @NotNull ... tags) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(valueSupplier, "valueSupplier");
        List<Tag> tagList = tagsOf(tags);
        GAUGE_SUPPLIERS.putIfAbsent(gaugeKey(name, tagList), valueSupplier);
        Gauge.builder(name, valueSupplier, supplier -> supplier.get().doubleValue())
                .tags(tagList)
                .register(REGISTRY);
    }

    /**
     * The current exposition text — every registered counter/timer/gauge plus the built-in
     * JVM/process metrics, in the Prometheus text format.
     *
     * @return the current scrape text
     */
    public static @NotNull String scrape() {
        return REGISTRY.scrape();
    }

    /**
     * The content type {@link #scrape()}'s own text is served under.
     *
     * @return the fixed Prometheus text exposition content type
     */
    public static @NotNull String contentType() {
        return PROMETHEUS_CONTENT_TYPE;
    }

    /**
     * Builds the lookup key of {@link #GAUGE_SUPPLIERS} for {@code name}/{@code tags}, sorted by tag key and
     * then value, so that the order of the tags never makes a second gauge (METRICS-API-9).
     */
    private static @NotNull String gaugeKey(
            @NotNull String name, @NotNull List<@NotNull Tag> tags) {
        List<Tag> sorted = new ArrayList<>(tags);
        sorted.sort(Comparator.comparing(Tag::getKey).thenComparing(Tag::getValue));
        StringBuilder key = new StringBuilder(name);
        for (Tag tag : sorted) {
            key.append('|').append(tag.getKey()).append('=').append(tag.getValue());
        }
        return key.toString();
    }

    private static @NotNull List<@NotNull Tag> tagsOf(@NotNull String @NotNull ... tags) {
        Objects.requireNonNull(tags, "tags");
        if (tags.length % 2 != 0) {
            throw new KekropMetricsException(
                    "tags must be an even-length key/value list (name, value, name, value, ...); got "
                            + tags.length
                            + " element(s): "
                            + List.of(tags));
        }
        List<Tag> result = new ArrayList<>(tags.length / 2);
        for (int i = 0; i < tags.length; i += 2) {
            result.add(Tag.of(tags[i], tags[i + 1]));
        }
        return result;
    }
}
