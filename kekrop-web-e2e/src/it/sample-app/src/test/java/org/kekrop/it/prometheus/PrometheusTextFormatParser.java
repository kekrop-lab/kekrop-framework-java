package org.kekrop.it.prometheus;

// Copied verbatim from kekrop-database-e2e's test sources (org.kekrop.it.prometheus) into
// this sandbox's own test sources, per the user's reuse decision for (slice)
// — this class's own Javadoc below already anticipated exactly this port ("Reusable by design").

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jetbrains.annotations.NotNull;

/**
 * A real, grammar-based parser for the Prometheus text exposition format 0.0.4 (the classic format —
 * <a href="https://github.com/prometheus/docs/blob/main/content/docs/instrumenting/exposition_formats.md">
 * the published EBNF</a>: {@code # HELP}/{@code # TYPE} lines, a metric name, an optional {@code
 * "{" label_list "}"}, a value, an optional timestamp) — never a one-line regex or a substring scan.
 *
 * <p><b>Why this exists at all (user-approved 2026-09-25).</b> The
 * framework's own Java dependency tree carries no ready-made parser for this format: {@code
 * io.prometheus:prometheus-metrics-exposition-formats} (pulled in transitively by {@code
 * kekrop-metrics}'s own {@code micrometer-registry-prometheus} dependency) and the classic {@code
 * io.prometheus:simpleclient_common} both ship WRITERS only ({@code PrometheusTextFormatWriter}/{@code
 * TextFormat.write004}) — neither one, nor anything else found across the whole {@code io.prometheus}
 * Maven Central namespace, reads the format back. Rather than substitute a hand-rolled one-line regex
 * (explicitly rejected — see the Task's own stop condition) or leave the format merely eyeballed, this
 * class is a genuine, small, dependency-free parser scoped to exactly the format {@code
 * KekropMetrics#scrape()} emits.
 *
 * <p><b>Reusable by design (slice, {@code kekrop-web-e2e}).</b> This whole package
 * carries no dependency on anything else in this rig (no {@code kekrop-database-e2e}-specific type, no
 * rig-specific fixture) — every {@code kekrop-*-e2e} sandbox is a standalone {@code maven-invoker}
 * project, never a reactor sibling of another one (see {@code DATABASE-E2E-SANDBOX-4}
 * for why these sandboxes duplicate rather than share test code), so "reuse" here means
 * porting this package verbatim into the next sandbox's own test tree, the same way {@code
 * SchemaResetExtension}/{@code SampleItConnectionConfig} are already duplicated across this rig's own
 * sub-sandboxes.
 *
 * <p><b>Grammar covered.</b> {@code # HELP <name> <help>} and {@code # TYPE <name> <type>} lines (help
 * text un-escaping {@code \\}/{@code \n}; any other {@code #}-led line is an ordinary ignored comment,
 * per the format's own rule); a data line {@code metric_name ["{" label_name "=" "\"" label_value "\""
 * {"," label_name "=" "\"" label_value "\""} [","] "}"] value [timestamp]}, label values un-escaping
 * {@code \\}/{@code \"}/{@code \n}; a value token of {@code +Inf}/{@code -Inf}/{@code NaN} (any case) or
 * an ordinary float; an optional trailing integer timestamp (milliseconds). Malformed input — an
 * unterminated label value, an invalid escape, a missing value, trailing garbage — throws {@link
 * PrometheusTextFormatParseException} naming the offending line, never silently drops or guesses at it.
 *
 * <p><b>Family grouping.</b> A data line is attributed to whichever family was most recently opened by
 * a {@code # HELP}/{@code # TYPE} line (the format's own contiguous-block guarantee — real exporters,
 * {@code KekropMetrics} included, never interleave two families' lines); a data line with no preceding
 * declaration at all opens its own single-sample family keyed by its own name (legal per the format).
 */
public final class PrometheusTextFormatParser {

    private static final @NotNull String HELP_PREFIX = "# HELP ";
    private static final @NotNull String TYPE_PREFIX = "# TYPE ";

    private PrometheusTextFormatParser() {
    }

    /**
     * Parses {@code text} — the whole body of one {@code GET /metrics} scrape — into its samples and
     * declared families.
     *
     * @param text the exposition document; an empty string parses to an empty {@link
     *             PrometheusExposition}
     * @return the parsed samples/families, never {@code null}
     * @throws PrometheusTextFormatParseException if {@code text} does not conform to the format's
     *                                             grammar
     */
    public static @NotNull PrometheusExposition parse(@NotNull String text) {
        Objects.requireNonNull(text, "text");
        Map<String, PrometheusMetricFamily.Builder> families = new LinkedHashMap<>();
        List<PrometheusSample> allSamples = new ArrayList<>();
        String currentFamily = null;

        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            int lineNumber = i + 1;
            String raw = lines[i];
            String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            if (line.isEmpty()) {
                continue;
            }
            if (line.charAt(0) == '#') {
                if (line.startsWith(HELP_PREFIX)) {
                    String rest = line.substring(HELP_PREFIX.length());
                    int space = rest.indexOf(' ');
                    String name = space < 0 ? rest : rest.substring(0, space);
                    if (name.isEmpty()) {
                        throw new PrometheusTextFormatParseException(
                                "Line " + lineNumber + ": malformed HELP line (no metric name): " + raw);
                    }
                    String help = space < 0 ? "" : unescapeHelp(rest.substring(space + 1), lineNumber, raw);
                    families.computeIfAbsent(name, PrometheusMetricFamily.Builder::new).help(help);
                    currentFamily = name;
                } else if (line.startsWith(TYPE_PREFIX)) {
                    String rest = line.substring(TYPE_PREFIX.length());
                    int space = rest.indexOf(' ');
                    if (space < 0) {
                        throw new PrometheusTextFormatParseException(
                                "Line " + lineNumber + ": malformed TYPE line (no type token): " + raw);
                    }
                    String name = rest.substring(0, space);
                    String type = rest.substring(space + 1).trim();
                    if (name.isEmpty() || type.isEmpty()) {
                        throw new PrometheusTextFormatParseException(
                                "Line " + lineNumber + ": malformed TYPE line: " + raw);
                    }
                    families.computeIfAbsent(name, PrometheusMetricFamily.Builder::new).type(type);
                    currentFamily = name;
                }
                // Any other '#'-led line is an ordinary comment, ignored per the format's own rule.
                continue;
            }

            PrometheusSample sample = parseSample(line, lineNumber, raw);
            allSamples.add(sample);
            String familyKey = currentFamily != null ? currentFamily : sample.name();
            families.computeIfAbsent(familyKey, PrometheusMetricFamily.Builder::new).addSample(sample);
            currentFamily = familyKey;
        }

        Map<String, PrometheusMetricFamily> built = new LinkedHashMap<>();
        for (Map.Entry<String, PrometheusMetricFamily.Builder> entry : families.entrySet()) {
            built.put(entry.getKey(), entry.getValue().build());
        }
        return new PrometheusExposition(Collections.unmodifiableList(allSamples), Collections.unmodifiableMap(built));
    }

    private static @NotNull PrometheusSample parseSample(@NotNull String line, int lineNumber, @NotNull String raw) {
        int len = line.length();
        int idx = 0;

        int nameStart = idx;
        if (idx >= len || !isNameStartChar(line.charAt(idx))) {
            throw new PrometheusTextFormatParseException("Line " + lineNumber + ": expected a metric name: " + raw);
        }
        idx++;
        while (idx < len && isNameChar(line.charAt(idx))) {
            idx++;
        }
        String name = line.substring(nameStart, idx);

        Map<String, String> labels = new LinkedHashMap<>();
        if (idx < len && line.charAt(idx) == '{') {
            idx = parseLabels(line, idx + 1, labels, lineNumber, raw);
            if (idx >= len || line.charAt(idx) != '}') {
                throw new PrometheusTextFormatParseException(
                        "Line " + lineNumber + ": unterminated label set: " + raw);
            }
            idx++;
        }

        int wsStart = idx;
        idx = skipSpaces(line, idx);
        if (idx == wsStart) {
            throw new PrometheusTextFormatParseException(
                    "Line " + lineNumber + ": expected whitespace before the value: " + raw);
        }

        int valueStart = idx;
        while (idx < len && !isSpace(line.charAt(idx))) {
            idx++;
        }
        if (idx == valueStart) {
            throw new PrometheusTextFormatParseException("Line " + lineNumber + ": missing sample value: " + raw);
        }
        double value = parseValue(line.substring(valueStart, idx), lineNumber, raw);

        idx = skipSpaces(line, idx);
        Long timestampMillis = null;
        if (idx < len) {
            int tsStart = idx;
            while (idx < len && !isSpace(line.charAt(idx))) {
                idx++;
            }
            String token = line.substring(tsStart, idx);
            try {
                timestampMillis = Long.parseLong(token);
            } catch (NumberFormatException e) {
                throw new PrometheusTextFormatParseException(
                        "Line " + lineNumber + ": invalid timestamp '" + token + "': " + raw, e);
            }
            idx = skipSpaces(line, idx);
            if (idx != len) {
                throw new PrometheusTextFormatParseException(
                        "Line " + lineNumber + ": unexpected trailing content after the timestamp: " + raw);
            }
        }

        return new PrometheusSample(name, Collections.unmodifiableMap(labels), value, timestampMillis);
    }

    /**
     * Parses the label list starting right after the opening {@code '{'}, writing each {@code
     * name=value} pair into {@code labels}, and returns the index of the closing {@code '}'} (never
     * consumed here — the caller checks for it, so a missing one is reported uniformly).
     */
    private static int parseLabels(@NotNull String line, int idx, @NotNull Map<String, String> labels,
                                    int lineNumber, @NotNull String raw) {
        int len = line.length();
        while (true) {
            if (idx < len && line.charAt(idx) == '}') {
                // Either an empty label set, or a legal trailing comma right before '}'.
                return idx;
            }
            int nameStart = idx;
            if (idx >= len || !isLabelNameStartChar(line.charAt(idx))) {
                throw new PrometheusTextFormatParseException("Line " + lineNumber + ": expected a label name: " + raw);
            }
            idx++;
            while (idx < len && isLabelNameChar(line.charAt(idx))) {
                idx++;
            }
            String labelName = line.substring(nameStart, idx);

            if (idx >= len || line.charAt(idx) != '=') {
                throw new PrometheusTextFormatParseException(
                        "Line " + lineNumber + ": expected '=' after label '" + labelName + "': " + raw);
            }
            idx++;
            if (idx >= len || line.charAt(idx) != '"') {
                throw new PrometheusTextFormatParseException(
                        "Line " + lineNumber + ": expected opening '\"' for label '" + labelName + "': " + raw);
            }
            idx++;

            StringBuilder value = new StringBuilder();
            boolean closed = false;
            while (idx < len) {
                char c = line.charAt(idx);
                if (c == '\\') {
                    if (idx + 1 >= len) {
                        throw new PrometheusTextFormatParseException(
                                "Line " + lineNumber + ": dangling escape in label '" + labelName + "': " + raw);
                    }
                    char next = line.charAt(idx + 1);
                    switch (next) {
                        case '\\' -> value.append('\\');
                        case '"' -> value.append('"');
                        case 'n' -> value.append('\n');
                        default -> throw new PrometheusTextFormatParseException(
                                "Line " + lineNumber + ": invalid escape '\\" + next + "' in label '" + labelName
                                        + "': " + raw);
                    }
                    idx += 2;
                } else if (c == '"') {
                    idx++;
                    closed = true;
                    break;
                } else {
                    value.append(c);
                    idx++;
                }
            }
            if (!closed) {
                throw new PrometheusTextFormatParseException(
                        "Line " + lineNumber + ": unterminated label value for '" + labelName + "': " + raw);
            }
            if (labels.put(labelName, value.toString()) != null) {
                throw new PrometheusTextFormatParseException(
                        "Line " + lineNumber + ": duplicate label '" + labelName + "': " + raw);
            }

            if (idx < len && line.charAt(idx) == ',') {
                idx++;
                continue;
            }
            if (idx < len && line.charAt(idx) == '}') {
                return idx;
            }
            throw new PrometheusTextFormatParseException(
                    "Line " + lineNumber + ": expected ',' or '}' after label '" + labelName + "': " + raw);
        }
    }

    private static double parseValue(@NotNull String token, int lineNumber, @NotNull String raw) {
        if (token.equalsIgnoreCase("+Inf") || token.equalsIgnoreCase("Inf")) {
            return Double.POSITIVE_INFINITY;
        }
        if (token.equalsIgnoreCase("-Inf")) {
            return Double.NEGATIVE_INFINITY;
        }
        if (token.equalsIgnoreCase("NaN")) {
            return Double.NaN;
        }
        try {
            return Double.parseDouble(token);
        } catch (NumberFormatException e) {
            throw new PrometheusTextFormatParseException(
                    "Line " + lineNumber + ": invalid sample value '" + token + "': " + raw, e);
        }
    }

    /**
     * Un-escapes a {@code # HELP} text — only {@code \\} and {@code \n} are defined escapes for HELP
     * (unlike a quoted label value, HELP text is never quoted, so {@code \"} has no meaning here).
     */
    private static @NotNull String unescapeHelp(@NotNull String text, int lineNumber, @NotNull String raw) {
        StringBuilder result = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                if (i + 1 >= text.length()) {
                    throw new PrometheusTextFormatParseException(
                            "Line " + lineNumber + ": dangling escape in HELP text: " + raw);
                }
                char next = text.charAt(++i);
                if (next == '\\') {
                    result.append('\\');
                } else if (next == 'n') {
                    result.append('\n');
                } else {
                    throw new PrometheusTextFormatParseException(
                            "Line " + lineNumber + ": invalid escape '\\" + next + "' in HELP text: " + raw);
                }
            } else {
                result.append(c);
            }
        }
        return result.toString();
    }

    private static int skipSpaces(@NotNull String line, int idx) {
        int len = line.length();
        while (idx < len && isSpace(line.charAt(idx))) {
            idx++;
        }
        return idx;
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t';
    }

    /**
     * The published grammar restricts {@code metric_name}/{@code label_name} to the ASCII ranges
     * {@code [a-zA-Z_:]}/{@code [a-zA-Z0-9_:]} and {@code [a-zA-Z_]}/{@code [a-zA-Z0-9_]} respectively
     * — deliberately NOT {@link Character#isLetter(char)}/{@link
     * Character#isLetterOrDigit(char)}, which are Unicode-aware and would silently accept a non-ASCII
     * letter the real grammar treats as malformed input, contradicting this parser's own fail-loudly
     * contract (class Javadoc).
     */
    private static boolean isAsciiLetter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isNameStartChar(char c) {
        return isAsciiLetter(c) || c == '_' || c == ':';
    }

    private static boolean isNameChar(char c) {
        return isAsciiLetter(c) || isAsciiDigit(c) || c == '_' || c == ':';
    }

    private static boolean isLabelNameStartChar(char c) {
        return isAsciiLetter(c) || c == '_';
    }

    private static boolean isLabelNameChar(char c) {
        return isAsciiLetter(c) || isAsciiDigit(c) || c == '_';
    }
}
