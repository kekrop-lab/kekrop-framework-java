package org.kekrop.web.idempotency;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.json.KekropJsonParseException;

/**
 * The response headers of a key record: which of a route's headers are stored (WEB-IDEMPOTENCY-HEADERS-1,
 * -2) and how they are written to and read from the {@code response_headers} {@code jsonb} column. The
 * column holds an array of {@code {name, values}} entries: a JSON array keeps its order, so the order of
 * the names and of the values under each survives the round trip (a JSON object would not promise it).
 */
final class StoredHeaders {

    private static final Set<String> NEVER_STORED =
            Set.of(
                    "set-cookie",
                    "date",
                    "content-length",
                    "connection",
                    "keep-alive",
                    "proxy-connection",
                    "te",
                    "trailer",
                    "transfer-encoding",
                    "upgrade");

    private StoredHeaders() {}

    /** One header in the stored array: the name and its values in order. */
    record Entry(@NotNull String name, @NotNull List<String> values) {}

    /** Whether the response carries a {@code Set-Cookie} header, whatever the case of its name. */
    static boolean hasSetCookie(@NotNull Map<String, List<String>> headers) {
        return headers.keySet().stream().anyMatch(name -> name.equalsIgnoreCase("Set-Cookie"));
    }

    /**
     * The headers that are stored: all but the denylist, which includes every field the response's own
     * {@code Connection} header names. Names keep the case the route gave them.
     */
    static @NotNull Map<String, List<String>> storable(@NotNull Map<String, List<String>> headers) {
        Set<String> named = new HashSet<>();
        headers.forEach((name, values) -> {
            if (name.equalsIgnoreCase("Connection")) {
                for (String value : values) {
                    for (String token : value.split(",")) {
                        String trimmed = token.trim();
                        if (!trimmed.isEmpty()) {
                            named.add(trimmed.toLowerCase(Locale.ROOT));
                        }
                    }
                }
            }
        });
        Map<String, List<String>> kept = new LinkedHashMap<>();
        headers.forEach((name, values) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            if (!NEVER_STORED.contains(lower) && !named.contains(lower)) {
                kept.put(name, values);
            }
        });
        return kept;
    }

    /**
     * Refuses a stored header whose name or value holds NUL, CR or LF: those are invalid in an HTTP field
     * (RFC 9110 section 5.5), and NUL cannot be stored in PostgreSQL text or jsonb. The refusal comes
     * before the response is written, so everything rolls back as for any refusal.
     *
     * @throws KekropIdempotencyException naming the header
     */
    static void requireStorable(
            @NotNull String routeId, @NotNull Map<String, List<String>> headers) {
        for (Map.Entry<String, List<String>> header : headers.entrySet()) {
            if (hasForbiddenCharacter(header.getKey())) {
                throw refused(routeId, header.getKey(), "name");
            }
            for (String value : header.getValue()) {
                if (hasForbiddenCharacter(value)) {
                    throw refused(routeId, header.getKey(), "value");
                }
            }
        }
    }

    private static boolean hasForbiddenCharacter(@NotNull String text) {
        return text.indexOf('\0') >= 0 || text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0;
    }

    private static @NotNull KekropIdempotencyException refused(
            @NotNull String routeId, @NotNull String header, @NotNull String part) {
        // The name may itself hold the bad character, so it is shown with those characters masked.
        return new KekropIdempotencyException(
                "The response of route '"
                        + routeId
                        + "' has a header "
                        + part
                        + " with NUL, CR or LF in the header '"
                        + header.replaceAll("[\\x00\\r\\n]", "?")
                        + "'; such a character is invalid in an HTTP field and cannot be stored.");
    }

    /** The column text: an array of {@code {name, values}} entries, so the order survives. */
    static @NotNull String toJson(@NotNull Map<String, List<String>> headers) {
        List<Entry> entries = new ArrayList<>();
        headers.forEach((name, values) -> entries.add(new Entry(name, values)));
        return KekropJson.writeValueAsString(entries);
    }

    /**
     * Reads the column back.
     *
     * @throws KekropIdempotencyException if the text is not the stored shape (the table was edited by hand)
     */
    static @NotNull Map<String, List<String>> fromJson(@NotNull String json) {
        Entry[] entries;
        try {
            entries = KekropJson.readValue(json, Entry[].class);
        } catch (KekropJsonParseException e) {
            throw new KekropIdempotencyException(
                    "The stored response headers of an idempotency record are "
                            + "not the documented JSON shape; the table was changed outside the store.",
                    e);
        }
        Map<String, List<String>> headers = new LinkedHashMap<>();
        for (Entry entry : entries) {
            headers.put(entry.name(), entry.values());
        }
        return headers;
    }
}
