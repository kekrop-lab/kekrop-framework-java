### WEB-CORE-KEEPALIVE-1 — A socket handler may ask for a keep-alive of its connections and by default asks for none
- **kind:** req

A `KekropSocketHandler` can ask for a keep-alive of its connections: an interval between pings, a time without an answer and the status code of the close. It asks through a `default` method of the contract that asks for nothing, so a dispatcher that does not override it, including one generated earlier, compiles and behaves as before. No Jetty type appears in what it asks with.

### WEB-CORE-KEEPALIVE-2 — A keep-alive takes whole seconds of at least 1 and a close code that a server close accepts, and refuses anything else when it is built
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-1, WEB-CORE-SOCKET-18

The interval and the time without an answer are whole seconds, each at least 1. The close code is one that a server close accepts, by the same rules as WEB-CORE-SOCKET-18. Any other value is refused where the keep-alive is built, never at the first ping.

### WEB-CORE-KEEPALIVE-3 — A connection with a keep-alive is sent a ping frame one interval after it opens and then at that interval
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-1

The server sends a protocol ping frame (RFC 6455, 5.5.2) on every open connection of a socket that asks for a keep-alive: the first one interval after the connection opened, then at that interval.

### WEB-CORE-KEEPALIVE-4 — At most one ping of a connection is unanswered at a time
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-3

While a ping waits for its pong, no further ping is sent on that connection.

### WEB-CORE-KEEPALIVE-5 — Any pong frame counts as the answer and a pong nobody asked for breaks nothing
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-4

Any pong frame that arrives answers the unanswered ping. A pong that arrives while no ping is waiting is accepted and leaves the connection open and working.

### WEB-CORE-KEEPALIVE-6 — A connection whose ping stays unanswered for the time without an answer is closed by the server with the code of the keep-alive
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-4, WEB-CORE-SOCKET-18, WEB-CORE-SOCKET-22, WEB-CORE-SOCKET-25, WEB-CORE-SOCKET-26

When the time without an answer has passed since an unanswered ping was sent, the server closes the connection with the code of the keep-alive and a short fixed reason. It is a server close in every respect, as `KekropSocketConnection.close` is (WEB-CORE-SOCKET-18): the connection leaves the registry at once (WEB-CORE-SOCKET-22), it is cut off after the bound when the client is gone (WEB-CORE-SOCKET-25), and `onClose` runs exactly once (WEB-CORE-SOCKET-26).

### WEB-CORE-KEEPALIVE-7 — Time during which a callback of the connection runs does not count against the client
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-6

The time without an answer does not run while a callback of the connection is running, so a client that answers is never closed because the application's own `onMessage` is slow. The next frame, and so the pong, is not read before the callback returns. When a callback of the connection ran while a ping was waiting for its answer, the connection may be closed up to one second later than the time without an answer; this is allowed once per ping, not once per callback.

### WEB-CORE-KEEPALIVE-8 — A connection that answers stays open while the application sends and receives nothing
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-6

A connection with a keep-alive stays open for as long as it answers the pings, also when no message passes in either direction.

### WEB-CORE-KEEPALIVE-9 — The idle timeout does not close a connection of a socket with a keep-alive
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-8, WEB-CORE-KEEPALIVE-6, WEB-CORE-SERVER-8

`web.idle-timeout-seconds` (WEB-CORE-SERVER-8) does not close an open WebSocket connection of a socket with a keep-alive, also when the interval is longer than the timeout. A client that answers stays open (WEB-CORE-KEEPALIVE-8) and one that does not is closed with the code of the keep-alive (WEB-CORE-KEEPALIVE-6).

### WEB-CORE-KEEPALIVE-10 — The idle timeout closes a silent connection of a socket without a keep-alive with status 1001
- **kind:** req
- **depends:** WEB-CORE-SERVER-8, WEB-CORE-SOCKET-4

An open WebSocket connection of a socket without a keep-alive, on which no frame is received or sent for `web.idle-timeout-seconds` (WEB-CORE-SERVER-8), is closed by the server with status `1001`, and `onClose` runs once. A frame in either direction, a ping or pong from the client included, starts the time again.

### WEB-CORE-KEEPALIVE-11 — A socket without a keep-alive is sent no ping frame
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-1

The server sends no ping frame on a connection of a socket that asks for no keep-alive.

### WEB-CORE-KEEPALIVE-12 — Pings and pongs do not reach onMessage
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-3

No ping or pong frame is passed to `onMessage`.

### WEB-CORE-KEEPALIVE-13 — Pings and pongs are not counted in ws.messages.in and ws.messages.out
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-3, WEB-CORE-METRICS-6

Neither a ping nor a pong changes `ws.messages.in` or `ws.messages.out` (WEB-CORE-METRICS-6).

### WEB-CORE-KEEPALIVE-14 — Nothing of the keep-alive runs for a connection that is closing or has ended, or holds a reference to it
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-3, WEB-CORE-SOCKET-18, WEB-CORE-SOCKET-25

Once a connection is closing or has ended, no ping is sent for it, no time without an answer is measured for it and the keep-alive holds no reference to it. The cut-off of a server close is not part of the keep-alive (WEB-CORE-SOCKET-25).

### WEB-CORE-KEEPALIVE-15 — No thread of the keep-alive keeps the JVM alive
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-3

A thread that serves only the keep-alive never keeps the JVM from exiting.

### WEB-CORE-KEEPALIVE-16 — Stopping the server stays immediate with a keep-alive running
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-3, WEB-CORE-SERVER-11

`KekropWeb.stop()` stays immediate (WEB-CORE-SERVER-11) while connections with a keep-alive are open.

### WEB-CORE-KEEPALIVE-17 — A slow or stuck connection does not delay the pings of the others
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-3

A connection that is slow or stuck, such as one whose client does not read, does not delay the pings of the other connections.

### WEB-CORE-KEEPALIVE-18 — A keep-alive is read only for an accepted handshake and a failure reading it is answered 500 without a connection
- **kind:** req
- **depends:** WEB-CORE-KEEPALIVE-1, WEB-CORE-SOCKET-2

The keep-alive of a handler is read only when `onConnect` accepts the handshake, before the connection opens. An `Exception` or `LinkageError` out of the reading is answered with the same generic `500` problem as one out of `onConnect` (WEB-CORE-SOCKET-2), and no connection opens. A refusal by `onConnect` stays that refusal.
