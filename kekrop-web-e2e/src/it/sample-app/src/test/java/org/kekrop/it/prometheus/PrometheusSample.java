package org.kekrop.it.prometheus;

// Copied verbatim from kekrop-database-e2e's test sources (org.kekrop.it.prometheus) into
// this sandbox's own test sources, per the user's reuse decision for (slice).

import java.util.Map;
import java.util.Objects;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One parsed data line of the Prometheus text exposition format 0.0.4 — {@code metric_name
 * ["{" label_list "}"] value [timestamp]} — produced by {@link PrometheusTextFormatParser}.
 *
 * @param name            the metric name exactly as written on the line (never the {@code #
 *                         TYPE}/{@code # HELP} family name when the two differ, e.g. a summary's own
 *                         {@code _count}/{@code _sum} suffixed lines)
 * @param labels           the label set, possibly empty, in source order; never {@code null} — an
 *                          unlabelled sample carries an empty map, never a {@code null} one
 * @param value             the sample's numeric value; {@code +Inf}/{@code -Inf}/{@code NaN} tokens are
 *                           parsed to their {@link Double} equivalents
 * @param timestampMillis    the optional trailing Unix-epoch-milliseconds timestamp, or {@code null}
 *                           when the line carries none (the ordinary case for a scrape taken as-is)
 */
public record PrometheusSample(@NotNull String name, @NotNull Map<@NotNull String, @NotNull String> labels,
                                double value, @Nullable Long timestampMillis) {

    public PrometheusSample {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(labels, "labels");
    }

    /**
     * @param key a label name
     * @return the label's value, or {@code null} if {@code key} is not present on this sample
     */
    public @Nullable String label(@NotNull String key) {
        Objects.requireNonNull(key, "key");
        return labels.get(key);
    }
}
