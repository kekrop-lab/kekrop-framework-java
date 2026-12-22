package org.kekrop.web.core.route;

import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * The outcome of {@link SocketAddressTable#match(String)} — exactly one of two shapes, never a third:
 * a handler was selected for the connect address, or nothing registered matches it at all. Modelled as
 * a sealed interface for the identical reason {@link RouteMatch} is (its own Javadoc): the compiler's
 * exhaustiveness check on a {@code switch} over this type replaces a caller remembering to check which
 * case it received.
 *
 * <p>Deliberately narrower than {@link RouteMatch}: a socket address carries no verb, so there is no
 * {@code OptionsHandled}/{@code MethodNotAllowed} case to mirror — a path either resolves to exactly one
 * registered {@code @Socket} handler, or it does not.
 *
 * @param <H> the handler type the {@link SocketAddressTable} was built with; this module never
 *            constrains it, since selection never needs to invoke a handler, only choose one.
 */
public sealed interface SocketMatch<H> {

    /**
     * A handler was selected for this connect address.
     *
     * @param handler       the registered handler to invoke.
     * @param address       the resolved, canonical connect address — the actual requested path,
     *                      normalized (leading slash present, no trailing slash, no doubled slashes),
     *                      never the registered template. This is the value a connection is registered
     *                      under and the value {@code KekropWeb.address(...)} must be given to reach it
     *                      again ({@code WEB-CORE-ROUTE-13}).
     * @param pathVariables the matched template placeholder name to matched (raw, unparsed) segment
     *                      value, for every template segment the winning address pattern declares, in
     *                      the order those segments appear in the path — an empty map for a pattern
     *                      with no templates. Always immutable.
     */
    record Matched<H>(
            @NotNull H handler, @NotNull String address, @NotNull Map<String, String> pathVariables)
            implements SocketMatch<H> {}

    /**
     * No registered address pattern matches this path at all.
     */
    record NotFound<H>() implements SocketMatch<H> {}
}
