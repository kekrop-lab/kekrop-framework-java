package org.kekrop.it.prometheus;

// Copied verbatim from kekrop-database-e2e's test sources (org.kekrop.it.prometheus) into
// this sandbox's own test sources, per the user's reuse decision for (slice).

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One {@code # HELP}/{@code # TYPE}-declared family and every data-line sample {@link
 * PrometheusTextFormatParser} attributed to it (the contiguous block of lines following that
 * declaration, per the exposition format's own grammar) — or, for a sample carrying no preceding
 * declaration at all (legal per the format), a single-sample family keyed by that sample's own name,
 * with {@link #help()}/{@link #type()} both {@code null}.
 *
 * @param name    the family name — the {@code metric_name} argument of the {@code # HELP}/{@code # TYPE}
 *                line, or the bare sample's own name when no declaration preceded it
 * @param help    the (unescaped) {@code # HELP} text, or {@code null} if this family carried none
 * @param type    the (lowercase) {@code # TYPE} token ({@code counter}/{@code gauge}/{@code summary}/
 *                {@code histogram}/{@code untyped}), or {@code null} if this family carried none
 * @param samples every sample line attributed to this family, in source order; never {@code null}
 */
public record PrometheusMetricFamily(@NotNull String name, @Nullable String help, @Nullable String type,
                                      @NotNull List<@NotNull PrometheusSample> samples) {

    public PrometheusMetricFamily {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(samples, "samples");
    }

    /**
     * Mutable accumulator {@link PrometheusTextFormatParser} builds one family up with while scanning —
     * never exposed outside this package.
     */
    static final class Builder {

        private final @NotNull String name;
        private @Nullable String help;
        private @Nullable String type;
        private final @NotNull List<@NotNull PrometheusSample> samples = new ArrayList<>();

        Builder(@NotNull String name) {
            this.name = Objects.requireNonNull(name, "name");
        }

        @NotNull Builder help(@NotNull String help) {
            this.help = help;
            return this;
        }

        @NotNull Builder type(@NotNull String type) {
            this.type = type;
            return this;
        }

        @NotNull Builder addSample(@NotNull PrometheusSample sample) {
            samples.add(sample);
            return this;
        }

        @NotNull PrometheusMetricFamily build() {
            return new PrometheusMetricFamily(name, help, type, List.copyOf(samples));
        }
    }
}
