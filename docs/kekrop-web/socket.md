### WEB-SOCKET-1 — @Socket is the class-level trigger of the socket half and carries a mandatory address
- **kind:** req

`@Socket` targets only `TYPE`, has `RetentionPolicy.CLASS`, carries `@KekropTrigger`. Its only mandatory member is `String value()`, with no default: the address clients connect to, in the same path-template syntax as a route path (a template segment such as `{campaignId}` occupies a whole segment).

### WEB-SOCKET-2 — @OnOpen and @OnClose are method-level markers with no members
- **kind:** req

`@OnOpen` (run once when a connection is accepted) and `@OnClose` (run once when it closes) each target only `METHOD`, have `RetentionPolicy.CLASS` and declare no member.

### WEB-SOCKET-3 — @OnMessage is a method-level annotation with one mandatory label
- **kind:** req

`@OnMessage` targets only `METHOD`, has `RetentionPolicy.CLASS` and declares exactly one member, `String value()`, with no default: the `type` discriminator label that selects the method.

### WEB-SOCKET-4 — @ToSender and @ToAddress are method-level recipient markers with no members, and no event or recipient annotation is a trigger
- **kind:** req
- **depends:** WEB-ROUTE-3

`@ToSender` (the sending connection only) and `@ToAddress` (every connection currently open on the same `@Socket` address) each target only `METHOD`, have `RetentionPolicy.CLASS` and declare no member. Only `@Socket` carries `@KekropTrigger` on the socket half: `@OnOpen`, `@OnMessage`, `@OnClose`, `@ToSender` and `@ToAddress` do not, because a socket class always has an address, so there is always something to mark and no per-method trigger is needed the way the HTTP verb annotations are (WEB-ROUTE-3).

### WEB-SOCKET-5 — Both halves exist because a socket has no paths, verbs, status codes or request-response pairing
- **kind:** info

WebSocket is built into the same feature as HTTP, on the same server, port and configuration, not as a separate feature. HTTP is "do this, give me that"; WebSocket is "tell me when something changes".

### WEB-SOCKET-6 — Connect is an ordinary HTTP request so the same parameter groups work at connect time
- **kind:** info
- **depends:** WEB-GROUP-5, WEB-CORE-SOCKET-2

The upgrade request carries path, headers and cookies, so the path, query, header and cookie groups apply unchanged, and a connect-time interceptor can refuse the handshake with a Problem Details body (WEB-CORE-SOCKET-2).

### WEB-SOCKET-7 — A message is dispatched by its type field and the rest is parsed into the method's message DTO
- **kind:** info

A socket carries plain text, so the universal practice applies: a discriminator field, conventionally `type` (for example `{"type":"move","x":3,"y":7}`). The runtime reads it, selects the methods carrying that label and parses the remainder into each method's DTO parameter with the same build-time-known-types machinery as HTTP's `@Body`. Two `@OnMessage` methods of one `@Socket` class with the same label and the same recipient are a build error enforced by `kekrop-web-handler`.

### WEB-SOCKET-8 — A handler sends by its return value plus one recipient annotation and void sends nothing
- **kind:** info
- **depends:** WEB-SOCKET-15

The return value of an `@OnOpen`, `@OnMessage` or `@OnClose` method goes to the sender (`@ToSender`) or to everyone on the address (`@ToAddress`); a method with neither annotation sends nothing whatever it returns, and `void` sends nothing whichever recipient annotation is present. A handler's parameters are what arrived plus interceptor results, as in HTTP, and, where it declares one, its own connection (WEB-SOCKET-15).

### WEB-SOCKET-9 — At most one method per event and recipient, with the sender's method run first
- **kind:** info
- **depends:** WEB-SOCKET-8

Two methods handling the same event (two `@OnOpen` methods, or two `@OnMessage` methods with the same label) both carrying `@ToSender` is a build error, likewise for `@ToAddress`; the build-time handler enforces it. Where both recipients are needed for one event, `@ToSender` runs before `@ToAddress`, in two separate methods because a recipient annotation composes with the event annotation instead of replacing it. Known cost, accepted: both methods run, so shared preparatory work happens twice.

### WEB-SOCKET-11 — The system passes no Session or Room parameter and the address is the only grouping
- **kind:** info
- **depends:** WEB-SOCKET-15, WEB-CORE-SOCKET-13

The one framework object a callback can take is its own connection (WEB-SOCKET-15). There is no `Session` or `Room` type and no index of connections by user: which connection belongs to whom is the application's own record (WEB-CORE-SOCKET-13). There is only the address, hence `@ToAddress` rather than a room-scoped send.

### WEB-SOCKET-12 — A socket callback is static and the socket class is never instantiated
- **kind:** info
- **depends:** WEB-CORE-SOCKET-7, WEB-SOCKET-22

The framework never creates an instance of a `@Socket` class, as with a controller, and keeps the values bound at connect time in its own registry (WEB-CORE-SOCKET-7). The application's own record of its connections (WEB-SOCKET-22) may live anywhere, a `static final` thread-safe collection of the `@Socket` class included; a mutable static field of the class stays a build error. The `static` rule is stated on `@OnOpen`, `@OnMessage` and `@OnClose` because that is where a consumer meets it; the build check that enforces it is in `kekrop-web-handler`.

### WEB-SOCKET-13 — Unsolicited sending is an explicit call, to an address or on a kept connection
- **kind:** info
- **depends:** WEB-CORE-SERVER-5, WEB-SOCKET-17

An event born outside any message (an HTTP request, a timer, an admin action) is sent to everyone on an address with `KekropWeb.address("/game/" + cid).send(event)`, and to one connection with `send` on a reference the application kept (WEB-SOCKET-17). Returning from an HTTP method cannot serve this: that response reaches only the caller, never the socket's subscribers.

### WEB-SOCKET-14 — A failed handler, an unknown type and an unparseable message answer the sender with an error message and keep the connection open
- **kind:** info

A socket has no status codes, so all three send the identical shape back to the sender, `{"type":"error","reason":...}`, the same logic a `400` follows in HTTP. The generated socket dispatcher implements it (`kekrop-web-handler`). The connection stays open: closing it would throw a player out of the game for one malformed frame.

### WEB-SOCKET-15 — An @OnOpen, @OnMessage or @OnClose method may take its own connection as a parameter
- **kind:** req

A parameter of type `org.kekrop.web.core.server.KekropSocketConnection` receives the connection the event belongs to. It is optional, needs no annotation and may stand at any position among the other parameters of the method.

### WEB-SOCKET-16 — Every callback of one connection receives the same connection instance
- **kind:** req
- **depends:** WEB-SOCKET-15

The object a callback receives for its connection parameter (WEB-SOCKET-15) is the same one in `@OnOpen`, in every `@OnMessage` and in `@OnClose`, so it can be put into a collection at open and removed from it at close. Different connections are different instances.

### WEB-SOCKET-17 — A kept connection can be closed or sent to later from any thread
- **kind:** req
- **depends:** WEB-SOCKET-15, WEB-CORE-SOCKET-19

The application may keep the connection it received (WEB-SOCKET-15) and call `close` or `send` on it after the callback has returned, from any thread, for example from an HTTP route (WEB-CORE-SOCKET-19).

### WEB-SOCKET-18 — Taking the connection does not change what a callback's return value sends
- **kind:** req
- **depends:** WEB-SOCKET-8, WEB-SOCKET-15

The return value of a callback that declares a connection parameter (WEB-SOCKET-15) is sent to the recipient of its `@ToSender` or `@ToAddress` marker, and is not sent without one (WEB-SOCKET-8).

### WEB-SOCKET-19 — A callback that closed its own connection sends nothing more to it, without an error
- **kind:** req
- **depends:** WEB-SOCKET-15, WEB-CORE-SOCKET-21, WEB-CORE-SOCKET-22

When a callback has called `close` on its own connection (WEB-SOCKET-15), a value it returns is not sent to that connection and this is no error (WEB-CORE-SOCKET-21). An `@ToAddress` value still reaches the other connections of the address (WEB-CORE-SOCKET-22).

### WEB-SOCKET-20 — Closing the connection in @OnClose does nothing
- **kind:** req
- **depends:** WEB-SOCKET-15, WEB-CORE-SOCKET-27

In `@OnClose` the connection (WEB-SOCKET-15) has already ended, so a `close` with an accepted code and reason has no effect (WEB-CORE-SOCKET-27).

### WEB-SOCKET-21 — Sending on the connection in @OnClose never throws
- **kind:** req
- **depends:** WEB-SOCKET-15, WEB-CORE-SOCKET-15, WEB-CORE-SOCKET-21

A `send` on the connection (WEB-SOCKET-15) in `@OnClose` does not throw. On a connection the client ended, the failed send is logged (WEB-CORE-SOCKET-15); after a server close it does nothing (WEB-CORE-SOCKET-21).

### WEB-SOCKET-22 — An application removes the connections it keeps in @OnClose
- **kind:** info
- **depends:** WEB-SOCKET-16, WEB-CORE-SOCKET-13

The framework does not know the application's own collection of connections (WEB-CORE-SOCKET-13), so the application removes an entry in `@OnClose`, with the same instance it added (WEB-SOCKET-16). Without that the collection grows for ever.

### WEB-SOCKET-23 — @Socket declares three optional members for the keep-alive, which is off by default
- **kind:** req
- **depends:** WEB-SOCKET-1, WEB-CORE-KEEPALIVE-2

Besides its address (WEB-SOCKET-1), `@Socket` declares `int pingIntervalSeconds()` with the default `0`, which means no keep-alive, `int pongTimeoutSeconds()` with the default `10` and `int pongTimeoutCloseCode()` with the default `4408`. They are the interval between pings, the time a ping may stay unanswered and the status code of the close (WEB-CORE-KEEPALIVE-2).

### WEB-SOCKET-24 — @OnClose runs once for a connection that the keep-alive closed
- **kind:** req
- **depends:** WEB-SOCKET-23, WEB-CORE-KEEPALIVE-6

When the server closes a connection of a `@Socket` class that switches the keep-alive on (WEB-SOCKET-23) because a ping stayed unanswered (WEB-CORE-KEEPALIVE-6), the `@OnClose` methods of the class run once for it, as for any other end of a connection.
