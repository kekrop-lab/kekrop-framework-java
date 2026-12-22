package org.kekrop.web.handler.route;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * A minimal, hand-rolled JSON serializer for the value tree {@link OpenApiFragmentGenerator} builds
 * — {@code Map<String, Object>} for a JSON object (iterated in insertion order, so the
 * output is deterministic), {@code List<Object>} for an array, and {@code String}/{@code Number}/
 * {@code Boolean}/{@code null} for a scalar.
 *
 * <p><b>Why hand-rolled rather than a library.</b> This module is build-time only and must never carry
 * Jackson onto its own build classpath (WEB-HANDLER-CLASSPATH-2) — the fragment
 * this class writes is a document this generator composes by hand, not a value serialized through the
 * app runtime's own mapper.
 */
final class JsonWriter {

    private JsonWriter() {}

    /**
     * Serializes {@code value} to its UTF-8 JSON bytes, ready for {@code Context#registerResource}.
     *
     * @param value the value tree to serialize, never {@code null}
     * @return the serialized JSON, UTF-8 encoded, never {@code null}
     */
    static byte @NotNull [] toBytes(@NotNull Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out);
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void write(Object value, @NotNull StringBuilder out) {
        switch (value) {
            case null -> out.append("null");
            case String s -> writeString(s, out);
            case Boolean b -> out.append(b);
            case BigDecimal d -> out.append(d.toPlainString());
            case Number n -> out.append(n);
            case Map<?, ?> map -> writeObject(map, out);
            case List<?> list -> writeArray(list, out);
            default ->
                    throw new IllegalArgumentException(
                            "JsonWriter cannot serialize a value of type "
                                    + value.getClass().getName());
        }
    }

    private static void writeObject(@NotNull Map<?, ?> map, @NotNull StringBuilder out) {
        out.append('{');
        boolean first = true;
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!first) {
                out.append(',');
            }
            first = false;
            writeString(String.valueOf(entry.getKey()), out);
            out.append(':');
            write(entry.getValue(), out);
        }
        out.append('}');
    }

    private static void writeArray(@NotNull List<?> list, @NotNull StringBuilder out) {
        out.append('[');
        boolean first = true;
        for (Object element : list) {
            if (!first) {
                out.append(',');
            }
            first = false;
            write(element, out);
        }
        out.append(']');
    }

    private static void writeString(@NotNull String value, @NotNull StringBuilder out) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }
}
