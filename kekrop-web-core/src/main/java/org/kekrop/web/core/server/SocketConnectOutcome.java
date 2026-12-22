package org.kekrop.web.core.server;

import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.core.problem.ProblemDetails;

/**
 * The outcome of {@link KekropSocketHandler#onConnect(KekropWebRequest)} — exactly one of two shapes,
 * never a third: the connection is accepted, carrying whatever
 * interceptor-produced values it must be opened with, or it is refused with an HTTP status and an RFC
 * 7807 body written directly on the handshake response — the identical route {@link
 * SocketDispatchHandler} already takes for a disallowed {@code Origin} or an unmatched
 * address. Modelled as a sealed interface for the identical reason {@link
 * org.kekrop.web.core.route.SocketMatch} is (its own Javadoc): the compiler's exhaustiveness check on a
 * {@code switch} over this type replaces a caller remembering which case it received, and a future third
 * case fails the build rather than falling through silently.
 */
public sealed interface SocketConnectOutcome {

    /**
     * The connection is accepted. {@code interceptorValues} is whatever a generated dispatcher's own
     * interceptor dispatch produced at connect time — this module never
     * interprets its contents, only carries it through: {@link SocketDispatchHandler} attaches it,
     * verbatim, under {@link KekropSocketConnection#FRAMEWORK_INTERCEPTOR_KEY} before {@link
     * KekropSocketHandler#onOpen} ever runs, so every later {@code @OnMessage}/{@code @OnClose} callback
     * on this same connection can read it back.
     *
     * @param interceptorValues the produced values to attach, possibly empty, never {@code null}
     */
    record Accepted(@NotNull Map<@NotNull Object, @NotNull Object> interceptorValues)
            implements SocketConnectOutcome {

        /**
         * Canonical constructor: takes an immutable copy of {@code interceptorValues}.
         *
         * @throws NullPointerException if {@code interceptorValues} is {@code null}, or holds a
         *                              {@code null} key or value
         */
        public Accepted {
            Objects.requireNonNull(interceptorValues, "interceptorValues must not be null");
            interceptorValues = Map.copyOf(interceptorValues);
        }

        /**
         * The outcome {@link KekropSocketHandler}'s own {@code default onConnect} returns — an accepted
         * connection carrying no interceptor-produced values at all, so a generated dispatcher that
         * declares no interceptors needs no {@code onConnect} of its own.
         *
         * @return the new instance, never {@code null}
         */
        public static @NotNull Accepted withNoInterceptorValues() {
            return new Accepted(Map.of());
        }
    }

    /**
     * The connection is refused before the handshake completes — answered as an ordinary HTTP response on
     * the upgrade request itself (connect is an ordinary HTTP request, so it
     * is refused with an HTTP status, not a connection that opens and is then closed — the client would
     * otherwise see a successful handshake immediately followed by a close, indistinguishable from a
     * dropped connection). {@code problem} carries both the status to answer with and the RFC 7807 body
     * to write; mapping a consumer's own declared refusal exception to a status code is {@code
     * kekrop-web-handler}'s own job (the generation half), exactly the way the
     * HTTP half's own generated dispatcher already maps a thrown {@code @StatusCode}-annotated exception
     * — this module must never learn {@code @StatusCode} and must never classload a consumer's exception
     * class, so the status/title/detail triple arrives here already resolved.
     *
     * @param problem the response to write, never {@code null}
     */
    record Refused(@NotNull ProblemDetails problem) implements SocketConnectOutcome {

        /**
         * Canonical constructor.
         *
         * @throws NullPointerException if {@code problem} is {@code null}
         */
        public Refused {
            Objects.requireNonNull(problem, "problem must not be null");
        }
    }
}
