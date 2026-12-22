package org.kekrop.web.core.server;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.eclipse.jetty.http.BadMessageException;
import org.eclipse.jetty.http.HttpCookie;
import org.eclipse.jetty.http.HttpField;
import org.eclipse.jetty.http.QuotedCSV;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.util.Fields;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.core.parse.KekropQueryStringParseException;

/**
 * The query-parameter/header/cookie extraction {@link RequestDispatchHandler} and {@link
 * SocketDispatchHandler} both need off a live Jetty {@link Request} — factored out rather
 * than duplicated a second time, the identical "one matcher, one source" discipline {@code WEB-CORE-ROUTE-11} already
 * states for path-variable binding. A {@link
 * org.eclipse.jetty.websocket.server.ServerUpgradeRequest} (the socket half's own connect-time request)
 * IS-A {@link Request} (see that interface's own Javadoc), so the identical extraction applies
 * unchanged to a handshake — the same parameter groups as for an HTTP request.
 *
 * <p>Package-private, deliberately: this is a shared implementation detail of this module's own two
 * Jetty-facing dispatch classes, never a seam a generated dispatcher or an application ever calls
 * directly.
 */
final class RequestExtraction {

    private RequestExtraction() {}

    /**
     * The request target as received (WEB-CORE-REQUEST-15): the path of the request line exactly as sent,
     * percent-encoding and trailing slash untouched, then {@code ?} and the raw query string when the request
     * has one. Nothing is decoded, so two requests that differ only in their encoding differ here.
     *
     * @param request the live request, never {@code null}
     * @return the request target, never {@code null}
     */
    static @NotNull String target(@NotNull Request request) {
        String path = request.getHttpURI().getPath();
        String query = request.getHttpURI().getQuery();
        return query == null ? path : path + "?" + query;
    }

    /**
     * Extracts the decoded query parameters. A malformed percent-encoding (e.g. {@code ?name=%ZZ}) is the
     * client's fault: Jetty reports it as a {@link BadMessageException} with code {@code 400}
     * ("Bad query"), re-thrown here as a {@link KekropQueryStringParseException} so {@link RequestDispatchHandler}
     * answers {@code 400 MALFORMED_REQUEST} (WEB-CORE-DISPATCH-13, WEB-CORE-EXCEPTION-4).
     *
     * @param request the live request, never {@code null}
     * @return the decoded parameters, never {@code null}
     * @throws KekropQueryStringParseException if the query string is not validly percent-encoded
     */
    static @NotNull Map<String, List<String>> queryParams(@NotNull Request request) {
        Map<String, List<String>> queryParams = new LinkedHashMap<>();
        try {
            for (Fields.Field field : Request.extractQueryParameters(request)) {
                queryParams.put(field.getName(), List.copyOf(field.getValues()));
            }
        } catch (BadMessageException badQuery) {
            // Narrow on purpose: only Jetty's own 400 for an undecodable query is a client fault;
            // any other
            // code (or any other exception type) is a genuine server-side failure and still answers
            // 500.
            if (badQuery.getCode() != 400) {
                throw badQuery;
            }
            // The fixed message echoes no client bytes (WEB-CORE-DISPATCH-13); the cause stays for
            // debugging.
            throw new KekropQueryStringParseException(badQuery);
        }
        return Map.copyOf(queryParams);
    }

    /**
     * Extracts every request header, names lower-cased, one raw field value per field line in arrival order
     * ({@code WEB-CORE-REQUEST-12}); the value is not split at commas here, {@link KekropWebRequest#headers(String)}
     * itemises it on demand.
     *
     * @param request the live request, never {@code null}
     * @return an immutable map from lower-cased header name to the raw values of its field lines (an empty
     *         string for a field sent without a value), never {@code null}
     */
    static @NotNull Map<String, List<String>> lowerCaseHeaders(@NotNull Request request) {
        Map<String, List<String>> lowerCaseHeaders = new LinkedHashMap<>();
        for (HttpField field : request.getHeaders()) {
            lowerCaseHeaders
                    .computeIfAbsent(
                            field.getName().toLowerCase(Locale.ROOT), ignored -> new ArrayList<>())
                    .add(field.getValue() == null ? "" : field.getValue());
        }
        lowerCaseHeaders.replaceAll((name, values) -> List.copyOf(values));
        return Map.copyOf(lowerCaseHeaders);
    }

    /**
     * Splits one raw field-line value into its list items with Jetty's {@code QuotedCSV}, the parser behind
     * {@code HttpField#getValueList()} ({@code WEB-CORE-REQUEST-13}, {@code WEB-CORE-REQUEST-14}). Lives here, not
     * in {@link KekropWebRequest}, because that facade holds no Jetty type.
     *
     * @param line the raw value of one header line, never {@code null}
     * @return the items, possibly empty, never {@code null}
     */
    static @NotNull List<String> items(@NotNull String line) {
        // false: do not keep the quotes, as WEB-CORE-REQUEST-14 states
        return new QuotedCSV(false, line).getValues();
    }

    /**
     * Extracts the inbound cookies as name to value; for a name sent more than once the last one wins.
     *
     * @param request the live request, never {@code null}
     * @return an immutable map, never {@code null}
     */
    static @NotNull Map<String, String> cookies(@NotNull Request request) {
        Map<String, String> cookies = new LinkedHashMap<>();
        for (HttpCookie cookie : Request.getCookies(request)) {
            cookies.put(cookie.getName(), cookie.getValue());
        }
        return Map.copyOf(cookies);
    }
}
