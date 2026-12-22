package org.kekrop.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.lang.reflect.Method;
import java.net.URL;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import org.junit.jupiter.api.Test;

/**
 * Happy-path coverage for {@link KekropMetrics}: each meter kind appears in
 * the scrape text under its expected Prometheus name and tags, a counter only grows, a gauge is read
 * at scrape time, and the built-in JVM metrics are present.
 */
class KekropMetricsTest {

    // Pins: METRICS-API-2, METRICS-SCRAPE-1
    @Test
    void counterAppearsInScrapeTextUnderPrometheusTotalSuffixAndOnlyGrows() {
        String uniqueName = "kekrop.metrics.test.counter." + System.nanoTime();
        KekropCounter counter = KekropMetrics.counter(uniqueName, "outcome", "ok");
        counter.increment();
        counter.increment(2.0);

        String prometheusName = uniqueName.replace('.', '_') + "_total";
        String scrape = KekropMetrics.scrape();

        assertThat(scrape).contains(prometheusName);
        assertThat(scrape).contains("outcome=\"ok\"");
        assertThat(scrape).contains(prometheusName + "{outcome=\"ok\"} 3.0");
    }

    // Pins: METRICS-API-4, METRICS-SCRAPE-1
    @Test
    void timerAppearsInScrapeTextUnderPrometheusSecondsSuffixAndRecordsABlock() {
        String uniqueName = "kekrop.metrics.test.timer." + System.nanoTime();
        KekropTimer timer = KekropMetrics.timer(uniqueName, "route", "/orders");
        timer.record(Duration.ofMillis(5));
        String result = timer.record(() -> "done");

        assertThat(result).isEqualTo("done");

        String prometheusCountName = uniqueName.replace('.', '_') + "_seconds_count";
        String scrape = KekropMetrics.scrape();

        assertThat(scrape).contains(prometheusCountName);
        assertThat(scrape).contains("route=\"/orders\"");
        assertThat(scrape).contains(prometheusCountName + "{route=\"/orders\"} 2");
    }

    // Pins: METRICS-API-7
    @Test
    void gaugeIsReadAtScrapeTime() {
        String uniqueName = "kekrop.metrics.test.gauge." + System.nanoTime();
        int[] currentValue = {7};
        KekropMetrics.gauge(uniqueName, () -> currentValue[0]);

        String prometheusName = uniqueName.replace('.', '_');
        assertThat(KekropMetrics.scrape()).contains(prometheusName + " 7.0");

        currentValue[0] = 42;
        assertThat(KekropMetrics.scrape()).contains(prometheusName + " 42.0");
    }

    // Pins: METRICS-SCRAPE-2
    @Test
    void builtInJvmAndProcessMetricsArePresent() {
        String scrape = KekropMetrics.scrape();

        assertThat(scrape).contains("jvm_memory_used_bytes");
        assertThat(scrape).contains("jvm_threads_live_threads");
        assertThat(scrape).contains("jvm_classes_loaded_classes");
        assertThat(scrape).contains("process_uptime_seconds");
    }

    // Pins: METRICS-SCRAPE-3
    @Test
    void contentTypeIsTheFixedPrometheusTextFormat() {
        assertThat(KekropMetrics.contentType())
                .isEqualTo("text/plain; version=0.0.4; charset=utf-8");
    }

    // Pins: METRICS-TAGS-1
    @Test
    void oddNumberOfTagsIsRejected() {
        assertThatThrownBy(() -> KekropMetrics.counter("kekrop.metrics.test.bad.tags", "onlyKey"))
                .isInstanceOf(KekropMetricsException.class);
    }

    // Pins: METRICS-API-3
    @Test
    void repeatedLookupOfTheSameNameAndTagsReturnsTheSameUnderlyingMeter() {
        String uniqueName = "kekrop.metrics.test.samemeter." + System.nanoTime();
        KekropCounter first = KekropMetrics.counter(uniqueName, "k", "v");
        KekropCounter second = KekropMetrics.counter(uniqueName, "k", "v");

        first.increment();
        second.increment();

        String prometheusName = uniqueName.replace('.', '_') + "_total";
        assertThat(KekropMetrics.scrape()).contains(prometheusName + "{k=\"v\"} 2.0");
    }

    /**
     * Re-registering the same name/tags identity with a fresh supplier must not evict the first supplier,
     * which is the one held strongly by {@link KekropMetrics} (METRICS-API-8). The first supplier is created and
     * passed in a helper method so that it is not reachable from this test method's own locals; only the
     * facade's own strong reference can keep it alive, and {@code System.gc()} is invoked before the assertion
     * to give a genuine eviction every chance to surface.
     */
    // Pins: METRICS-API-8
    @Test
    void secondRegistrationWithAFreshSupplierNeverEvictsTheFirstSuppliersStrongReference() {
        String uniqueName = "kekrop.metrics.test.gauge.reregister." + System.nanoTime();
        registerGaugeWithASupplierLocalToThisMethod(uniqueName, 5);

        // Re-registering the identical name/tags identity with a DIFFERENT supplier must be
        // ignored:
        // Micrometer itself keeps sampling through the first supplier, so KekropMetrics must too.
        KekropMetrics.gauge(uniqueName, () -> 999);

        System.gc();

        String prometheusName = uniqueName.replace('.', '_');
        assertThat(KekropMetrics.scrape()).contains(prometheusName + " 5.0");
    }

    /**
     * Registers a gauge whose {@code Supplier} is created and captured entirely inside this method —
     * once it returns, nothing in the calling test method holds a reference to that supplier, so only
     * {@link KekropMetrics}'s own internal strong reference (or Micrometer's weak one) can keep it
     * alive.
     */
    private static void registerGaugeWithASupplierLocalToThisMethod(String name, int value) {
        KekropMetrics.gauge(name, () -> value);
    }

    // Pins: METRICS-API-5
    @Test
    void recordingARunnableCountsOneOccurrenceAndRunsTheBlock() {
        String uniqueName = "kekrop.metrics.test.timer.runnable." + System.nanoTime();
        KekropTimer timer = KekropMetrics.timer(uniqueName, "k", "v");
        boolean[] ran = {false};

        timer.record(() -> ran[0] = true);

        assertThat(ran[0]).isTrue();
        assertThat(KekropMetrics.scrape())
                .contains(uniqueName.replace('.', '_') + "_seconds_count{k=\"v\"} 1");
    }

    // Pins: METRICS-API-10
    @Test
    void twoTimerHandlesWithTheSameNameAndTagsAccumulateIntoOneCount() {
        String uniqueName = "kekrop.metrics.test.timer.same." + System.nanoTime();
        KekropTimer first = KekropMetrics.timer(uniqueName, "k", "v");
        KekropTimer second = KekropMetrics.timer(uniqueName, "k", "v");

        first.record(Duration.ofMillis(1));
        second.record(Duration.ofMillis(1));

        assertThat(KekropMetrics.scrape())
                .contains(uniqueName.replace('.', '_') + "_seconds_count{k=\"v\"} 2");
    }

    // Pins: METRICS-API-6
    @Test
    void counterDeclaresNoDecrementOrReset() {
        assertThat(Arrays.stream(KekropCounter.class.getDeclaredMethods()).map(Method::getName))
                .containsOnly("increment");
        assertThat(
                        Arrays.stream(KekropCounter.class.getDeclaredMethods())
                                .map(method -> Arrays.toString(method.getParameterTypes())))
                .containsExactlyInAnyOrder("[]", "[double]");
    }

    // Pins: METRICS-API-6
    @Test
    void incrementRejectsNegativeAmount() {
        assertRejectedAndCounterUnchanged(-1.0);
    }

    // Pins: METRICS-API-6
    @Test
    void incrementRejectsNaN() {
        assertRejectedAndCounterUnchanged(Double.NaN);
    }

    // Pins: METRICS-API-6
    @Test
    void incrementRejectsPositiveInfinity() {
        assertRejectedAndCounterUnchanged(Double.POSITIVE_INFINITY);
    }

    // Pins: METRICS-API-6
    @Test
    void incrementRejectsNegativeInfinity() {
        assertRejectedAndCounterUnchanged(Double.NEGATIVE_INFINITY);
    }

    private static void assertRejectedAndCounterUnchanged(double amount) {
        String uniqueName = "kekrop.metrics.test.counter.rejected." + System.nanoTime();
        KekropCounter counter = KekropMetrics.counter(uniqueName);
        counter.increment(2.0);

        assertThatThrownBy(() -> counter.increment(amount))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(KekropMetrics.scrape()).contains(uniqueName.replace('.', '_') + "_total 2.0");
    }

    // Pins: METRICS-API-6
    @Test
    void incrementAcceptsZeroAndAddsNothing() {
        String uniqueName = "kekrop.metrics.test.counter.zero." + System.nanoTime();
        KekropCounter counter = KekropMetrics.counter(uniqueName);
        counter.increment(1.0);

        assertThatCode(() -> counter.increment(0.0)).doesNotThrowAnyException();

        assertThat(KekropMetrics.scrape()).contains(uniqueName.replace('.', '_') + "_total 1.0");
    }

    // Pins: METRICS-API-9
    @Test
    void secondGaugeRegistrationWithReorderedTagsKeepsReportingTheFirstSupplier() {
        String uniqueName = "kekrop.metrics.test.gauge.reordered." + System.nanoTime();
        registerGaugeWithTagsAndASupplierLocalToThisMethod(uniqueName, 5);

        KekropMetrics.gauge(uniqueName, () -> 999, "b", "2", "a", "1");

        System.gc();

        String prometheusName = uniqueName.replace('.', '_');
        String scrape = KekropMetrics.scrape();
        assertThat(scrape).contains(prometheusName + "{a=\"1\",b=\"2\"} 5.0");
        assertThat(scrape.lines().filter(line -> line.startsWith(prometheusName)))
                .isNotEmpty()
                .allSatisfy(line -> assertThat(line).doesNotContain("999.0"));
    }

    private static void registerGaugeWithTagsAndASupplierLocalToThisMethod(String name, int value) {
        KekropMetrics.gauge(name, () -> value, "a", "1", "b", "2");
    }

    // Pins: METRICS-SCRAPE-5
    @Test
    void timerAlsoAppearsAsSecondsSumWithTheSameLabels() {
        String uniqueName = "kekrop.metrics.test.timer.sum." + System.nanoTime();
        KekropMetrics.timer(uniqueName, "k", "v").record(Duration.ofMillis(500));

        String prefix = uniqueName.replace('.', '_') + "_seconds_sum{k=\"v\"} ";
        String line =
                KekropMetrics.scrape()
                        .lines()
                        .filter(candidate -> candidate.startsWith(prefix))
                        .findFirst()
                        .orElseThrow(
                                () -> new AssertionError("no " + prefix + " line in the scrape"));

        assertThat(Double.parseDouble(line.substring(prefix.length()).trim()))
                .isEqualTo(0.5, within(0.001));
    }

    // Pins: METRICS-TAGS-2
    @Test
    void oddNumberOfTagsOnTimerAndGaugeIsRejectedAndRegistersNothing() {
        String timerName = "kekrop.metrics.test.odd.timer." + System.nanoTime();
        String gaugeName = "kekrop.metrics.test.odd.gauge." + System.nanoTime();

        assertThatThrownBy(() -> KekropMetrics.timer(timerName, "onlyKey"))
                .isInstanceOf(KekropMetricsException.class)
                .hasMessageContaining("1 element(s)");
        assertThatThrownBy(() -> KekropMetrics.gauge(gaugeName, () -> 1, "a", "b", "c"))
                .isInstanceOf(KekropMetricsException.class)
                .hasMessageContaining("3 element(s)");

        String scrape = KekropMetrics.scrape();
        assertThat(scrape).doesNotContain(timerName.replace('.', '_'));
        assertThat(scrape).doesNotContain(gaugeName.replace('.', '_'));
    }

    // Pins: METRICS-TAGS-4
    @Test
    void nullArgumentsThrowNullPointerExceptionAndEmptyTagsAreValid() {
        String name = "kekrop.metrics.test.null.args." + System.nanoTime();

        assertThatThrownBy(() -> KekropMetrics.counter(nothing()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KekropMetrics.timer(nothing()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KekropMetrics.gauge(nothing(), () -> 1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KekropMetrics.counter(name, nothing()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KekropMetrics.timer(name, nothing()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KekropMetrics.gauge(name, () -> 1, nothing()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KekropMetrics.gauge(name, nothing()))
                .isInstanceOf(NullPointerException.class);

        String emptyTagsName = "kekrop.metrics.test.empty.tags." + System.nanoTime();
        KekropMetrics.counter(emptyTagsName).increment();
        assertThat(KekropMetrics.scrape()).contains(emptyTagsName.replace('.', '_') + "_total 1.0");
    }

    @Test
    void aNullTagKeyOrValueInsideTheTagsArrayThrowsNullPointerException() {
        String name = "kekrop.metrics.test.null.tag." + System.nanoTime();
        String nullValue = nothing();

        assertThatThrownBy(() -> KekropMetrics.counter(name, nullValue, "v"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KekropMetrics.counter(name, "k", nullValue))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KekropMetrics.timer(name, nullValue, "v"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KekropMetrics.timer(name, "k", nullValue))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KekropMetrics.gauge(name, () -> 1, nullValue, "v"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KekropMetrics.gauge(name, () -> 1, "k", nullValue))
                .isInstanceOf(NullPointerException.class);
    }

    // Pins: METRICS-API-14
    @Test
    void aTimedBlockThatThrowsStillCountsOneOccurrenceAndTheExceptionReachesTheCaller() {
        String runnableName = "kekrop.metrics.test.timer.throwing.runnable." + System.nanoTime();
        String supplierName = "kekrop.metrics.test.timer.throwing.supplier." + System.nanoTime();
        IllegalStateException failure = new IllegalStateException("block failed");

        assertThatThrownBy(() ->
                        KekropMetrics.timer(runnableName)
                                .record(
                                        (Runnable)
                                                () -> {
                                                    throw failure;
                                                }))
                .isSameAs(failure);
        assertThatThrownBy(() ->
                        KekropMetrics.timer(supplierName)
                                .record(
                                        (java.util.function.Supplier<String>)
                                                () -> {
                                                    throw failure;
                                                }))
                .isSameAs(failure);

        String scrape = KekropMetrics.scrape();
        assertThat(scrape).contains(runnableName.replace('.', '_') + "_seconds_count 1");
        assertThat(scrape).contains(supplierName.replace('.', '_') + "_seconds_count 1");
    }

    // Pins: METRICS-API-15
    @Test
    void aGaugeSupplierReturningNullOrThrowingReadsNaNAndNeverFailsTheScrape() {
        String nullName = "kekrop.metrics.test.gauge.null." + System.nanoTime();
        String throwingName = "kekrop.metrics.test.gauge.throwing." + System.nanoTime();
        String healthyName = "kekrop.metrics.test.gauge.healthy." + System.nanoTime();
        KekropMetrics.gauge(nullName, KekropMetricsTest::nothing);
        KekropMetrics.gauge(
                throwingName,
                () -> {
                    throw new IllegalStateException("supplier failed");
                });
        KekropMetrics.gauge(healthyName, () -> 5);

        String scrape = KekropMetrics.scrape();

        assertThat(scrape).contains(nullName.replace('.', '_') + " NaN");
        assertThat(scrape).contains(throwingName.replace('.', '_') + " NaN");
        assertThat(scrape).contains(healthyName.replace('.', '_') + " 5.0");
    }

    // Pins: METRICS-CONFIG-1
    @Test
    void theModuleShipsNoConfigKeyDescriptorResource() throws Exception {
        Enumeration<URL> found =
                KekropMetrics.class
                        .getClassLoader()
                        .getResources("META-INF/kekrop/config-descriptor.properties");

        assertThat(Collections.list(found)).isEmpty();
    }

    // Pins: METRICS-EXCEPTION-1
    @Test
    void metricsExceptionIsAnUncheckedExceptionKeepingItsMessage() {
        KekropMetricsException exception = new KekropMetricsException("boom");

        assertThat(exception).isInstanceOf(RuntimeException.class);
        assertThat(exception.getMessage()).isEqualTo("boom");
    }

    /**
     * A null the data-flow inspection cannot see through: the fail-fast tests pass it on purpose, and a literal
     * {@code null} would be reported as a violated parameter contract.
     */
    private static <T> T nothing() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }
}
