package org.kekrop.it.prometheus;

// Copied verbatim from kekrop-database-e2e's test sources (org.kekrop.it.prometheus) into
// this sandbox's own test sources, per the user's reuse decision for (slice)
// — see PrometheusTextFormatParser's own Javadoc "Reusable by design" note for why this package is
// meant to be ported verbatim rather than shared via a compile dependency.

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.jetbrains.annotations.NotNull;

/**
 * The full result of parsing one Prometheus text exposition format 0.0.4 document with {@link
 * PrometheusTextFormatParser}: every data-line sample, in source order, plus the {@code #
 * HELP}/{@code # TYPE}-declared families they were attributed to.
 *
 * @param samples  every sample line in the document, in source order; never {@code null}
 * @param families every family, keyed by its declared (or, absent a declaration, its bare sample) name,
 *                  in first-seen order; never {@code null}
 */
public record PrometheusExposition(@NotNull List<@NotNull PrometheusSample> samples,
                                    @NotNull Map<@NotNull String, @NotNull PrometheusMetricFamily> families) {

    public PrometheusExposition {
        Objects.requireNonNull(samples, "samples");
        Objects.requireNonNull(families, "families");
    }

    /**
     * @param name a metric name (the exact text on the sample line — for a summary/histogram this is
     *             the suffixed name, e.g. {@code "db_client_operations_seconds_count"}, never the bare
     *             family name)
     * @return every sample carrying exactly that name, in source order; empty if none
     */
    public @NotNull List<@NotNull PrometheusSample> samplesNamed(@NotNull String name) {
        Objects.requireNonNull(name, "name");
        List<PrometheusSample> result = new ArrayList<>();
        for (PrometheusSample sample : samples) {
            if (sample.name().equals(name)) {
                result.add(sample);
            }
        }
        return List.copyOf(result);
    }

    /**
     * @param name   a metric name, exactly as {@link #samplesNamed(String)}
     * @param labels the exact label set the wanted sample must carry — not a subset; an extra or
     *               missing label means no match
     * @return the one sample named {@code name} carrying exactly {@code labels}, if any
     */
    public @NotNull Optional<@NotNull PrometheusSample> sample(@NotNull String name,
                                                                @NotNull Map<@NotNull String, @NotNull String> labels) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(labels, "labels");
        for (PrometheusSample candidate : samplesNamed(name)) {
            if (candidate.labels().equals(labels)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }
}
