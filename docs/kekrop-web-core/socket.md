### WEB-CORE-SOCKET-1 — SocketConnectOutcome is a sealed pair of an accepted outcome carrying interceptor values and a refused outcome carrying a resolved problem
- **kind:** req

`SocketConnectOutcome` permits exactly `Accepted` (carrying interceptor values) and `Refused` (carrying a resolved problem). `Accepted` holds an immutable copy of the given map and this module never interprets its contents; `Accepted.withNoInterceptorValues()` is the empty one. `Refused` carries an already-resolved `ProblemDetails` (status, title and detail all decided by the caller), so this module never learns `@StatusCode` and never classloads a consumer's exception class.

### WEB-CORE-SOCKET-2 — A handshake is checked for Origin, matched to an address, run through onConnect and then accepted or answered with a problem
- **kind:** req
- **depends:** WEB-CORE-CORS-10, WEB-CORE-DISPATCH-5

In order: a disallowed `Origin` is refused with the `403` problem (WEB-CORE-CORS-10); an address that matches no registered address is answered `404` with a problem (`No socket address matches '<path>'.`) without any handler being consulted; for a match, `KekropSocketHandler#onConnect(request)` runs once, before the connection is accepted. A `Refused` outcome answers the handshake itself with the problem's status and RFC 7807 body and opens no connection; an `Accepted` outcome returns the connection listener carrying the produced values. An `Exception` or `LinkageError` escaping `onConnect` is answered with the generic `500` problem and a `warn` log and opens no connection (caught by name, as WEB-CORE-DISPATCH-5, never `Throwable`).

### WEB-CORE-SOCKET-3 — The accepted values are attached before onOpen runs and a failing event callback is logged and never closes the connection
- **kind:** req
- **depends:** WEB-CORE-SOCKET-24

On open, the listener attaches `interceptorValues` under `KekropSocketConnection.FRAMEWORK_INTERCEPTOR_KEY` as its very first statement, registers the connection under its address and only then calls `handler.onOpen(connection, connectRequest)`, so every callback on the connection, `onOpen` included, can read them back. The parameter-group bindings key `FRAMEWORK_BINDINGS_KEY` is the generated dispatcher's own and is never touched here. An `Exception` thrown by `onOpen`, `onMessage` or `onClose` is logged with `warn` and swallowed; the connection stays open. A text frame is delivered to `onMessage(connection, text)`, except after a server close (WEB-CORE-SOCKET-24).

### WEB-CORE-SOCKET-4 — A connection is removed from the registry once and onClose runs exactly once, whichever way it ends
- **kind:** req
- **depends:** WEB-CORE-SOCKET-22

A connection ends by a clean close, by a dropped connection or a protocol violation, by the idle timeout, or by the cut-off of a server close, and more than one end signal may arrive for one connection. `onClose` runs on the first of them only. The connection is removed from the registry then, or earlier at a server close (WEB-CORE-SOCKET-22). A connection that the client or the network aborts without a close handshake is logged with `warn`.

### WEB-CORE-SOCKET-5 — The connection registry maps each address to its open connections, with idempotent add and remove and an immutable snapshot read
- **kind:** req

`SocketConnectionRegistry` maps each address to the set of its open connections and is lock-free under a connect, disconnect and broadcast race. `add` registers a connection under its address; `remove` deregisters only the named connection, is a no-op for one never registered and idempotent, and drops an address left empty; reading the connections of an address returns an immutable snapshot (empty for an unknown address), never a live mutable view.

### WEB-CORE-SOCKET-6 — KekropSocketAddress.send reaches every connection open on that address at the moment it is called
- **kind:** req

The handle's `address()` is the canonical address; `send(body)` reads the connection set fresh at call time (never a snapshot taken when the handle was obtained), sends to each connection, reaches no connection at another address and is a no-op for an address with no connection. It is the runtime primitive behind `@ToAddress` and behind an unsolicited, out-of-band send.

### WEB-CORE-SOCKET-7 — KekropSocketConnection sends JSON text frames, closes the connection from the server and keeps a keyed attachment slot with two framework keys no consumer value can equal
- **kind:** req
- **depends:** WEB-CORE-SOCKET-18, WEB-CORE-SOCKET-21

`address()` is the canonical address; `send(body)` writes the body as a text frame serialized with `KekropJson`, except after a server close (WEB-CORE-SOCKET-21); `close(statusCode, reason)` starts a server close (WEB-CORE-SOCKET-18). `attach(key, value)` and `attachment(key)` form a keyed slot: a `null` value removes the key (so "no attachment" and "explicitly cleared" are the same `null` reading) and an unknown key reads `null`. `FRAMEWORK_BINDINGS_KEY` (connect-time parameter-group bindings) and `FRAMEWORK_INTERCEPTOR_KEY` (interceptor results) are distinct instances of an otherwise uninstantiable marker type that overrides neither `equals` nor `hashCode`, so only that exact reference ever equals the key: not a `String` spelled the same, not a fresh `Object`, not each other. Namespacing is structural, not a naming convention a consumer could follow by coincidence. Two writers using different keys both survive.

### WEB-CORE-SOCKET-9 — Each key has one framework writer and an interceptor never calls attach itself
- **kind:** info

The generated dispatcher is the sole writer of `FRAMEWORK_BINDINGS_KEY` and the connection listener, at connect time, of `FRAMEWORK_INTERCEPTOR_KEY`. A consumer's own key is entirely its own to manage, with no coordination beyond "a different key never collides".

### WEB-CORE-SOCKET-10 — The nested connection listener is public because Jetty invokes its callbacks through a public lookup, and nothing else is widened
- **kind:** info
- **depends:** WEB-CORE-STRUCTURE-5

Jetty's core dispatch invokes every `Session.Listener` callback through a method handle resolved with `MethodHandles.publicLookup()`, so the nested connection listener must be `public`: a `private` nested class fails every handshake with `RuntimeException: Unable to access method ... onWebSocketOpen(...)` even though the method is already `public`. A `public` nested class inside a package-private top-level class is legal Java with its own independent `ACC_PUBLIC` flag, so nothing about `SocketDispatchHandler`'s package-private surface widens. Read mechanically, a public class whose public method names a Jetty type is what "no Jetty type on any public surface" forbids; the boundary actually held is narrower and practical: no Jetty type in a method signature of any class an application author can reference or obtain (WEB-CORE-STRUCTURE-5). The listener is never returned by a public method.

### WEB-CORE-SOCKET-11 — The interceptor runs at the handshake and not in onOpen so a refusal is a visible HTTP answer
- **kind:** info
- **depends:** ENGINE-LOGGING-1

Connect is an ordinary HTTP request carrying an upgrade header, so path, headers and cookies all exist, exactly what an ordinary HTTP refusal answers; the `Origin` check already refuses an upgrade with a `403` and a problem body through `writeProblem`, and a connect-time refusal writes the same way. Refusing inside `onOpen` would show the client a successful handshake followed by an immediate close, indistinguishable from a network drop. `onConnect` is a `default` method (the additive-growth shape `EngineLog` established, ENGINE-LOGGING-1) so every dispatcher generated earlier keeps compiling and behaving as before; the generation half is `kekrop-web-handler`'s. `SocketConnectOutcome` is sealed and an unmatched address never reaches a handler, structurally, because `onConnect` is only called from the matched case of the sealed `switch`.

### WEB-CORE-SOCKET-12 — An exception escaping onConnect is reported as a 500 while one escaping a later callback is swallowed
- **kind:** info
- **depends:** WEB-CORE-SOCKET-2, WEB-CORE-DISPATCH-5, WEB-CORE-KEEPALIVE-18

After `onOpen`, `onMessage` and `onClose` the connection is already open and the protocol has moved on, so there is no status code to map to; at connect time the handshake's HTTP response is still available and `WebSocketCreator` requires `createWebSocket` to answer it before returning `null`, so a failure at this stage, of `onConnect` or of reading the keep-alive (WEB-CORE-KEEPALIVE-18), can and must be reported the ordinary way. The `LinkageError` widening applies because `onConnect` is where a generated interceptor dispatcher runs, so mismatched generated bytecode is reported rather than swallowed; `OutOfMemoryError` and `StackOverflowError` stay uncaught, for the reason of WEB-CORE-DISPATCH-5.

### WEB-CORE-SOCKET-13 — The registry is keyed by address and never by identity because one person is not one connection
- **kind:** info

Room is not a concept in this design: there is only the address, and two browser tabs are two connections. There is no second index by any consumer-supplied identity, on purpose: a "send to this user, wherever they are connected" mapping is the consumer's own to keep, never this framework's.

### WEB-CORE-SOCKET-14 — The handshake request has an empty body and is otherwise extracted like an HTTP request
- **kind:** req
- **depends:** WEB-CORE-REQUEST-11

A WebSocket upgrade request carries no body the framework reads (RFC 6455), and `createWebSocket` runs during the low-level protocol switch itself, where calling `Request.asInputStream` risked interfering with it for no gain, so the connect-time `KekropWebRequest` is built with `InputStream.nullInputStream()`. Its verb is always `GET`; the path, path variables, query, headers, cookies, resolved remote address and scheme and config are extracted exactly as on the HTTP half (WEB-CORE-REQUEST-11).

### WEB-CORE-SOCKET-15 — A send failure on a socket is logged and does not throw into the sender
- **kind:** req
- **depends:** WEB-CORE-SOCKET-7

The session send is asynchronous; its failure callback logs `Failed to send socket message to address '<address>'` with the stack trace through `warn`. A body that cannot be serialized fails in the caller, before any send.

### WEB-CORE-SOCKET-17 — A binary frame is ignored and a text message over 64 KiB closes the connection with status 1009
- **kind:** req
- **depends:** WEB-CORE-SOCKET-3

The socket half has no binary-frame callback: a binary frame reaches no handler method and the connection stays open, still delivering later text frames. The module sets no message-size limit of its own for sockets, so Jetty's default applies: a text message larger than 65 536 bytes is not delivered and the server closes the connection with status `1009` (message too large).

### WEB-CORE-SOCKET-18 — A server close starts the closing handshake with a code and reason that the client receives, limited to codes 1000 and 3000 to 4999 and 123 bytes of reason
- **kind:** req

`KekropSocketConnection.close(statusCode, reason)` starts the WebSocket closing handshake from the server, and the client sees that code and reason. The accepted codes are 1000 and 3000 to 4999. The reason may be empty and takes at most 123 bytes in UTF-8; a longer one is never truncated. Any other code or a longer reason is refused to the caller and leaves the connection untouched; this check applies to every call, also on a connection that is closing or has ended.

### WEB-CORE-SOCKET-19 — A server close returns at once and may be called from any thread
- **kind:** req
- **depends:** WEB-CORE-SOCKET-18

`close` does not wait for the client or for the connection to end. It may be called from any thread, inside or outside a callback of the same connection (WEB-CORE-SOCKET-18).

### WEB-CORE-SOCKET-20 — Messages sent before a server close reach the client before the close frame
- **kind:** req
- **depends:** WEB-CORE-SOCKET-18, WEB-CORE-SOCKET-25

Every message sent on the connection before `close` (WEB-CORE-SOCKET-18) is delivered ahead of the close frame, as long as the connection is not cut off first (WEB-CORE-SOCKET-25).

### WEB-CORE-SOCKET-21 — A send after a server close does nothing
- **kind:** req
- **depends:** WEB-CORE-SOCKET-18

Once `close` has been called (WEB-CORE-SOCKET-18), a `send` on that connection transmits nothing, does not fail in the caller, writes no warning and is not counted in `ws.messages.out`.

### WEB-CORE-SOCKET-22 — A server close removes the connection from the registry at the call
- **kind:** req
- **depends:** WEB-CORE-SOCKET-18, WEB-CORE-SOCKET-6

The connection leaves the registry when `close` is called (WEB-CORE-SOCKET-18), not when it ends, so `KekropSocketAddress.send` does not reach it any more (WEB-CORE-SOCKET-6).

### WEB-CORE-SOCKET-23 — A server close lowers ws.connections.active at the call and only once
- **kind:** req
- **depends:** WEB-CORE-SOCKET-18

The `ws.connections.active` gauge drops by one for the connection when `close` is called (WEB-CORE-SOCKET-18), and does not drop again when the connection ends.

### WEB-CORE-SOCKET-24 — A client message that arrives after a server close is not passed to onMessage
- **kind:** req
- **depends:** WEB-CORE-SOCKET-18

After `close` (WEB-CORE-SOCKET-18), no message that arrives from the client is passed to `onMessage`. A callback already running when `close` is called finishes normally.

### WEB-CORE-SOCKET-25 — A connection that has not ended 10 seconds after a server close is cut off
- **kind:** req
- **depends:** WEB-CORE-SOCKET-18

A connection that has not ended 10 seconds after `close` (WEB-CORE-SOCKET-18) is cut off, whatever the reason, such as a client that does not answer the close frame or does not read. The bound is fixed, with no configuration key.

### WEB-CORE-SOCKET-26 — onClose of a server-closed connection runs exactly once, when the connection has ended
- **kind:** req
- **depends:** WEB-CORE-SOCKET-18, WEB-CORE-SOCKET-25, WEB-CORE-SOCKET-4

After `close` (WEB-CORE-SOCKET-18), `onClose` runs once, when the connection has ended and not at the call (WEB-CORE-SOCKET-4), whether it ends by the closing handshake, by the cut-off (WEB-CORE-SOCKET-25) or while the client is closing at the same moment.

### WEB-CORE-SOCKET-27 — Closing a connection again, or closing an ended one, does nothing
- **kind:** req
- **depends:** WEB-CORE-SOCKET-18

A `close` with an accepted code and reason on a connection that is already closing or has ended has no effect (WEB-CORE-SOCKET-18). The code and reason of the first `close` stand.

### WEB-CORE-SOCKET-28 — Stopping the server does not wait for a closing connection and no pending cut-off keeps the JVM alive
- **kind:** req
- **depends:** WEB-CORE-SERVER-11, WEB-CORE-SOCKET-25

`KekropWeb.stop()` stays immediate (WEB-CORE-SERVER-11) while a server close is in progress: it does not wait for the connection to end. The pending cut-off of a closing connection (WEB-CORE-SOCKET-25) never keeps the JVM alive.
