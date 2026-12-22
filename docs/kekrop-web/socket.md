### WEB-SOCKET-1 — @Socket is the class-level trigger of the socket half and carries a mandatory address
- **kind:** req

`@Socket` targets only `TYPE`, has `RetentionPolicy.CLASS`, carries `@KekropTrigger` and declares `String value()` with no default: the address clients connect to, in the same path-template syntax as a route path (a template segment such as `{campaignId}` occupies a whole segment).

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

A socket carries plain text, so the universal practice applies: a discriminator field, conventionally `type` (for example `{"type":"move","x":3,"y":7}`). The runtime reads it, selects the method carrying that label and parses the remainder into the method's DTO parameter with the same build-time-known-types machinery as HTTP's `@Body`. A duplicate label on one `@Socket` class is a build error enforced by `kekrop-web-handler`.

### WEB-SOCKET-8 — A handler sends by its return value plus one recipient annotation and void sends nothing
- **kind:** info

The return value of an `@OnOpen`, `@OnMessage` or `@OnClose` method goes to the sender (`@ToSender`) or to everyone on the address (`@ToAddress`); a method with neither annotation sends nothing whatever it returns, and `void` sends nothing whichever recipient annotation is present. A handler's parameters are what arrived plus interceptor results, exactly as in HTTP.

### WEB-SOCKET-9 — At most one method per event and recipient, with the sender's method run first
- **kind:** info
- **depends:** WEB-SOCKET-8

Two methods handling the same event (two `@OnOpen` methods, or two `@OnMessage` methods with the same label) both carrying `@ToSender` is a build error, likewise for `@ToAddress`; the build-time handler enforces it. Where both recipients are needed for one event, `@ToSender` runs before `@ToAddress`, in two separate methods because a recipient annotation composes with the event annotation instead of replacing it. Known cost, accepted: both methods run, so shared preparatory work happens twice.

### WEB-SOCKET-11 — The system passes no Session or Room parameter and the address is the only grouping
- **kind:** info

A handler's parameters are what arrived plus interceptor results; a `Session` or `Room` would be a framework service handed to the consumer. "Room" is not a concept in this design: there is only the address, hence `@ToAddress` rather than a room-scoped send.

### WEB-SOCKET-12 — A socket callback is static and the socket class is never instantiated
- **kind:** info
- **depends:** WEB-CORE-SOCKET-7

Per-connection state lives in the framework's own registry (WEB-CORE-SOCKET-7), never in the consumer's class, the same rule a controller's handler methods follow and for the same reason. The rule is stated on `@OnOpen`, `@OnMessage` and `@OnClose` because that is where a consumer meets it; the build check that enforces it is in `kekrop-web-handler`. A socket class is stateless and single-instance, like a controller.

### WEB-SOCKET-13 — Unsolicited sending is an explicit service call and never a parameter
- **kind:** info
- **depends:** WEB-CORE-SERVER-5

An event born outside any message (an HTTP request, a timer, an admin action) is sent with `KekropWeb.address("/game/" + cid).send(event)`. Returning from an HTTP method cannot serve this: that response reaches only the caller, never the socket's subscribers.

### WEB-SOCKET-14 — A failed handler, an unknown type and an unparseable message answer the sender with an error message and keep the connection open
- **kind:** info

A socket has no status codes, so all three send the identical shape back to the sender, `{"type":"error","reason":...}`, the same logic a `400` follows in HTTP. The generated socket dispatcher implements it (`kekrop-web-handler`). The connection stays open: closing it would throw a player out of the game for one malformed frame.
