package org.kekrop.it.prometheus;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The oracle for {@link PrometheusTextFormatParser} itself — a
 * plain JUnit 5 unit suite, run under this sandbox's own {@code test} phase (no database, no real HTTP),
 * proving the grammar this hand-written parser claims to cover before {@code MetricsEndpointIT} ever
 * trusts it against a real scrape.
 */
@DisplayName("PrometheusTextFormatParser")
class PrometheusTextFormatParserTest {

    @Test
    @DisplayName("empty input parses to an empty exposition")
    void emptyInputParsesEmpty() {
        PrometheusExposition exposition = PrometheusTextFormatParser.parse("");
        assertThat(exposition.samples()).isEmpty();
        assertThat(exposition.families()).isEmpty();
    }

    @Test
    @DisplayName("a HELP/TYPE-declared counter with no labels")
    void declaredCounterNoLabels() {
        String text = """
                # HELP http_requests_total Total requests served
                # TYPE http_requests_total counter
                http_requests_total 42.0
                """;

        PrometheusExposition exposition = PrometheusTextFormatParser.parse(text);

        PrometheusMetricFamily family = exposition.families().get("http_requests_total");
        assertThat(family).isNotNull();
        assertThat(family.help()).isEqualTo("Total requests served");
        assertThat(family.type()).isEqualTo("counter");
        assertThat(family.samples()).hasSize(1);

        PrometheusSample sample = exposition.samplesNamed("http_requests_total").get(0);
        assertThat(sample.labels()).isEmpty();
        assertThat(sample.value()).isEqualTo(42.0);
        assertThat(sample.timestampMillis()).isNull();
    }

    @Test
    @DisplayName("multiple labelled samples under one gauge family, values read back exactly")
    void labelledGaugeSamples() {
        String text = """
                # HELP db_pool_connections_active Active pooled connections
                # TYPE db_pool_connections_active gauge
                db_pool_connections_active{pool="default"} 3.0
                db_pool_connections_active{pool="other"} 1.0
                """;

        PrometheusExposition exposition = PrometheusTextFormatParser.parse(text);

        List<PrometheusSample> samples = exposition.samplesNamed("db_pool_connections_active");
        assertThat(samples).hasSize(2);
        assertThat(exposition.sample("db_pool_connections_active", Map.of("pool", "default")))
                .isPresent().get().extracting(PrometheusSample::value).isEqualTo(3.0);
        assertThat(exposition.sample("db_pool_connections_active", Map.of("pool", "other")))
                .isPresent().get().extracting(PrometheusSample::value).isEqualTo(1.0);
    }

    @Test
    @DisplayName("a summary family's _count/_sum suffixed lines share the declared family, sorted labels included")
    void summaryFamilyGrouping() {
        String text = """
                # HELP db_client_operations_seconds
                # TYPE db_client_operations_seconds summary
                db_client_operations_seconds_count{operation="insert",outcome="success",table="metrics_probe"} 1.0
                db_client_operations_seconds_sum{operation="insert",outcome="success",table="metrics_probe"} 0.0012
                """;

        PrometheusExposition exposition = PrometheusTextFormatParser.parse(text);

        PrometheusMetricFamily family = exposition.families().get("db_client_operations_seconds");
        assertThat(family).isNotNull();
        assertThat(family.type()).isEqualTo("summary");
        assertThat(family.samples()).hasSize(2);

        Map<String, String> tags = Map.of("operation", "insert", "outcome", "success", "table", "metrics_probe");
        assertThat(exposition.sample("db_client_operations_seconds_count", tags))
                .isPresent().get().extracting(PrometheusSample::value).isEqualTo(1.0);
        assertThat(exposition.sample("db_client_operations_seconds_sum", tags))
                .isPresent().get().extracting(PrometheusSample::value).isEqualTo(0.0012);
    }

    @Test
    @DisplayName("a trailing comma before the closing brace is legal")
    void trailingCommaBeforeClosingBrace() {
        String text = "metric_name{a=\"1\",b=\"2\",} 5\n";
        PrometheusExposition exposition = PrometheusTextFormatParser.parse(text);
        assertThat(exposition.sample("metric_name", Map.of("a", "1", "b", "2"))).isPresent();
    }

    @Test
    @DisplayName("label value escapes: backslash, quote, newline")
    void labelValueEscapes() {
        String text = "metric_name{k=\"a\\\\b\\\"c\\nd\"} 1\n";
        PrometheusExposition exposition = PrometheusTextFormatParser.parse(text);
        PrometheusSample sample = exposition.samplesNamed("metric_name").get(0);
        assertThat(sample.label("k")).isEqualTo("a\\b\"c\nd");
    }

    @Test
    @DisplayName("HELP text escapes: backslash and newline")
    void helpTextEscapes() {
        String text = "# HELP metric_name a\\\\b\\nc\n# TYPE metric_name untyped\nmetric_name 1\n";
        PrometheusExposition exposition = PrometheusTextFormatParser.parse(text);
        assertThat(exposition.families().get("metric_name").help()).isEqualTo("a\\b\nc");
    }

    @Test
    @DisplayName("special values: +Inf, -Inf, NaN")
    void specialValues() {
        String text = """
                metric_a +Inf
                metric_b -Inf
                metric_c NaN
                """;
        PrometheusExposition exposition = PrometheusTextFormatParser.parse(text);
        assertThat(exposition.samplesNamed("metric_a").get(0).value()).isEqualTo(Double.POSITIVE_INFINITY);
        assertThat(exposition.samplesNamed("metric_b").get(0).value()).isEqualTo(Double.NEGATIVE_INFINITY);
        assertThat(exposition.samplesNamed("metric_c").get(0).value()).isNaN();
    }

    @Test
    @DisplayName("an optional trailing timestamp is parsed")
    void trailingTimestamp() {
        PrometheusExposition exposition = PrometheusTextFormatParser.parse("metric_name 1.0 1633024800000\n");
        assertThat(exposition.samplesNamed("metric_name").get(0).timestampMillis()).isEqualTo(1633024800000L);
    }

    @Test
    @DisplayName("a bare comment line (not HELP/TYPE) is ignored")
    void bareCommentIgnored() {
        PrometheusExposition exposition = PrometheusTextFormatParser.parse("# just a comment\nmetric_name 1\n");
        assertThat(exposition.samplesNamed("metric_name")).hasSize(1);
    }

    @Test
    @DisplayName("a sample with no preceding HELP/TYPE opens its own single-sample family")
    void undeclaredSampleOpensOwnFamily() {
        PrometheusExposition exposition = PrometheusTextFormatParser.parse("undeclared_metric 7\n");
        PrometheusMetricFamily family = exposition.families().get("undeclared_metric");
        assertThat(family).isNotNull();
        assertThat(family.help()).isNull();
        assertThat(family.type()).isNull();
        assertThat(family.samples()).hasSize(1);
    }

    @Test
    @DisplayName("a missing value fails loudly, never silently")
    void missingValueThrows() {
        assertThatThrownBy(() -> PrometheusTextFormatParser.parse("metric_name\n"))
                .isInstanceOf(PrometheusTextFormatParseException.class)
                .hasMessageContaining("Line 1");
    }

    @Test
    @DisplayName("an unterminated label set fails loudly")
    void unterminatedLabelSetThrows() {
        assertThatThrownBy(() -> PrometheusTextFormatParser.parse("metric_name{a=\"1\" 1\n"))
                .isInstanceOf(PrometheusTextFormatParseException.class);
    }

    @Test
    @DisplayName("an unterminated label value fails loudly")
    void unterminatedLabelValueThrows() {
        assertThatThrownBy(() -> PrometheusTextFormatParser.parse("metric_name{a=\"1} 1\n"))
                .isInstanceOf(PrometheusTextFormatParseException.class);
    }

    @Test
    @DisplayName("an invalid label escape fails loudly")
    void invalidEscapeThrows() {
        assertThatThrownBy(() -> PrometheusTextFormatParser.parse("metric_name{a=\"\\x\"} 1\n"))
                .isInstanceOf(PrometheusTextFormatParseException.class);
    }

    @Test
    @DisplayName("an invalid sample value fails loudly")
    void invalidValueThrows() {
        assertThatThrownBy(() -> PrometheusTextFormatParser.parse("metric_name not-a-number\n"))
                .isInstanceOf(PrometheusTextFormatParseException.class);
    }

    @Test
    @DisplayName("a duplicate label name on the same sample line fails loudly")
    void duplicateLabelThrows() {
        assertThatThrownBy(() -> PrometheusTextFormatParser.parse("metric_name{a=\"1\",a=\"2\"} 1\n"))
                .isInstanceOf(PrometheusTextFormatParseException.class)
                .hasMessageContaining("duplicate label");
    }

    @Test
    @DisplayName("a HELP line with no metric name fails loudly")
    void malformedHelpLineNoNameThrows() {
        assertThatThrownBy(() -> PrometheusTextFormatParser.parse("# HELP \nmetric_name 1\n"))
                .isInstanceOf(PrometheusTextFormatParseException.class)
                .hasMessageContaining("HELP");
    }

    @Test
    @DisplayName("a TYPE line with no type token fails loudly")
    void malformedTypeLineNoTypeThrows() {
        assertThatThrownBy(() -> PrometheusTextFormatParser.parse("# TYPE metric_name\nmetric_name 1\n"))
                .isInstanceOf(PrometheusTextFormatParseException.class)
                .hasMessageContaining("TYPE");
    }

    @Test
    @DisplayName("trailing content after a parsed timestamp fails loudly")
    void trailingContentAfterTimestampThrows() {
        assertThatThrownBy(() -> PrometheusTextFormatParser.parse("metric_name 1.0 1633024800000 garbage\n"))
                .isInstanceOf(PrometheusTextFormatParseException.class)
                .hasMessageContaining("trailing content");
    }

    @Test
    @DisplayName("a non-ASCII letter in a metric name fails loudly (the published grammar is ASCII-only)")
    void nonAsciiLetterInNameThrows() {
        assertThatThrownBy(() -> PrometheusTextFormatParser.parse("metricс_name 1\n"))
                .isInstanceOf(PrometheusTextFormatParseException.class);
    }

    @Test
    @DisplayName("a non-ASCII letter in a label name fails loudly (the published grammar is ASCII-only)")
    void nonAsciiLetterInLabelNameThrows() {
        assertThatThrownBy(() -> PrometheusTextFormatParser.parse("metric_name{с=\"1\"} 1\n"))
                .isInstanceOf(PrometheusTextFormatParseException.class);
    }
}
