package org.kekrop.database.handler.changelog;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * A deterministic, formatting-independent serialization of a raw SnakeYAML-parsed value tree ({@code
 * Map}/{@code List}/{@code String}/{@code Number}/{@code Boolean}/{@code null}), plus the SHA-256 hex
 * digest over it —'s own "frozen by its checksum" mechanism: a sealed
 * release file's {@code checksum} field is compared against a fresh recomputation over its own
 * {@code after}/{@code entries}/{@code snapshot} content, and one entry's own runtime checksum is computed
 * the identical way over its raw one-entry YAML node.
 * <p>
 * <b>Map keys are sorted, list order is preserved.</b> Two YAML documents describing the identical content
 * with keys written in a different order, or with different indentation/comment placement, hash identically
 * — only a genuine content change (an added/removed/changed key, value, or list element) changes the
 * checksum. List element order is semantically significant (entry application order, {@code after} parent
 * order for a merge node) and is never reordered.
 */
final class CanonicalJson {

    private CanonicalJson() {}

    /**
     * Renders {@code value} into its canonical string form.
     *
     * @param value a raw SnakeYAML-parsed value ({@code Map}/{@code List}/{@code String}/{@code Number}/
     *              {@code Boolean}/{@code null}), never a custom type
     * @return the canonical form, never {@code null}
     */
    @NotNull
    static String canonicalize(Object value) {
        StringBuilder builder = new StringBuilder();
        write(value, builder);
        return builder.toString();
    }

    /**
     * The SHA-256 hex digest of {@code content}, lower-case, 64 characters.
     *
     * @param content the content to hash, never {@code null}
     * @return the hex digest, never {@code null}
     */
    @NotNull
    static String sha256Hex(@NotNull String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(content.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            // Every JDK distribution ships SHA-256 (JDK 21's own list of mandatory MessageDigest
            // algorithms) — unreachable in practice; wrapped so a caller never has to declare a
            // checked
            // exception for a condition that cannot occur on a supported JDK.
            throw new IllegalStateException("SHA-256 MessageDigest unavailable on this JDK", e);
        }
    }

    private static void write(Object value, @NotNull StringBuilder out) {
        if (value == null) {
            out.append("null");
        } else if (value instanceof Map<?, ?> map) {
            writeMap(map, out);
        } else if (value instanceof List<?> list) {
            writeList(list, out);
        } else if (value instanceof String s) {
            writeString(s, out);
        } else if (value instanceof Boolean || value instanceof Number) {
            out.append(value);
        } else {
            // Defensive: any other scalar SnakeYAML might hand back (e.g. a YAML date) is rendered
            // as its
            // quoted string form, so the canonical form never depends on an unescaped Java
            // toString().
            writeString(String.valueOf(value), out);
        }
    }

    private static void writeMap(@NotNull Map<?, ?> map, @NotNull StringBuilder out) {
        List<String> keys = new ArrayList<>();
        for (Object key : map.keySet()) {
            keys.add(String.valueOf(key));
        }
        Collections.sort(keys);
        out.append('{');
        boolean first = true;
        for (String key : keys) {
            if (!first) {
                out.append(',');
            }
            first = false;
            writeString(key, out);
            out.append(':');
            write(valueForKey(map, key), out);
        }
        out.append('}');
    }

    /** Looks a raw map value up by its {@code String.valueOf} key form (every key in this schema is a string). */
    private static Object valueForKey(@NotNull Map<?, ?> map, @NotNull String key) {
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (key.equals(String.valueOf(entry.getKey()))) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static void writeList(@NotNull List<?> list, @NotNull StringBuilder out) {
        out.append('[');
        boolean first = true;
        for (Object item : list) {
            if (!first) {
                out.append(',');
            }
            first = false;
            write(item, out);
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
