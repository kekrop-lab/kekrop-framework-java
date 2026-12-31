### WEB-HANDLER-SOCKET-1 — One handler owns @Socket and generates one dispatcher and one registrar per socket class, both implementing the runtime interface directly
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-1, WEB-HANDLER-ASYNCAPI-1, WEB-HANDLER-CLASSPATH-7

`SocketDispatcherHandler` is invoked once per socket class. `SocketDispatcherGenerator` creates one dispatcher implementing `org.kekrop.web.core.server.KekropSocketHandler` and one registrar implementing `org.kekrop.web.core.server.KekropSocketRouteRegistrar`, directly and never through an intermediate type, since the plugin's post-run scan reads only declared interfaces. The AsyncAPI fragment generator runs after it (WEB-HANDLER-ASYNCAPI-1). The aggregated services file is not written here (WEB-HANDLER-CLASSPATH-7).

### WEB-HANDLER-SOCKET-3 — An incoming message is parsed once into a Map and dispatched by its type label to the callback
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-1

The text is read once as a `java.util.Map`, its `"type"` entry is compared with every declared `@OnMessage` label, and a `null` or unmatched type falls through to the error reply.

### WEB-HANDLER-SOCKET-5 — A failed callback, an unknown type label, an unparseable message and a message missing required members each send an error frame to the sender and never close the connection
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-3, WEB-SOCKET-14, WEB-HANDLER-SOCKET-14

The frame is `{"type":"error","reason":...}`, with an optional `errors` member that is present only for a message missing required members (WEB-HANDLER-SOCKET-14) and absent from every other error frame. Every generated `onOpen`, `onMessage` and `onClose` body sends it and returns normally; a non-string `type` is reported the same way.

### WEB-HANDLER-SOCKET-6 — The socket error contract is the opposite of the HTTP half's on purpose
- **kind:** info
- **depends:** WEB-HANDLER-SOCKET-5

A socket has no status code per message. `KekropSocketHandler`'s methods declare no `throws` clause, so nothing may legitimately escape an override either way.

### WEB-HANDLER-SOCKET-7 — Within one event the sender's method runs before the address's, and a recipient-less method runs first
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-1, WEB-SOCKET-9

The order is fixed: `@ToSender` then `@ToAddress`. A method carrying neither sends nothing and is emitted first of the three; its relative order has no observable effect beyond its own side effects.

### WEB-HANDLER-SOCKET-8 — Values bound at connect time live in the connection's attachment map, not in the socket class
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-1, WEB-HANDLER-BINDING-4, WEB-SOCKET-15

Connect-time `@PathGroup`, `@QueryGroup`, `@HeaderGroup` (a `List<T>` header member included, WEB-HANDLER-BINDING-4), `@CookieGroup` and `@ClientIp` bindings that `@OnMessage` and `@OnClose` may also declare are built once in the generated `onOpen` from the connect-time `KekropWebRequest` and stored in `KekropSocketConnection`'s attachment slot, a plain `java.util.Map`, keyed by each group interface's qualified name (a fixed sentinel key for `@ClientIp`). `onMessage` and `onClose` read the same map back and cast per binding, since neither receives a request. The connection itself is not stored there: each callback passes on the connection it is called with (WEB-SOCKET-15).

### WEB-HANDLER-SOCKET-9 — A callback parameter must be the connection, a client address, an interceptor value, a group, or at most one message DTO on @OnMessage, else the build fails
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-8, WEB-SOCKET-15

The legal parameters are the callback's connection (WEB-SOCKET-15), `@ClientIp`, an interceptor marker, a resolvable group interface, and (on `@OnMessage` only, at most once) the message DTO. Anything else fails the build with an error saying that the parameter cannot be bound.

### WEB-HANDLER-SOCKET-10 — The @Socket path template and the @PathGroup members must agree across the whole class
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-6

The socket path is a class-level trigger, so unlike the per-route check every `{template}` segment must be bound by some `@PathGroup` member declared on some callback of the class, and the reverse; either difference fails the build. The segment extraction is `RouteTableBuilder.extractTemplateNames`, widened for this reuse.

### WEB-HANDLER-SOCKET-11 — At most one method per event and recipient, and one @OnMessage method per label and recipient
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-1, WEB-SOCKET-9

A duplicate `@OnOpen` or `@OnClose` recipient and a duplicate `@OnMessage` label for the same recipient are two build errors stating one rule, because an `@OnMessage` event's identity is its label. `SocketDispatcherGenerator.checkUniqueRecipient` raises "two methods declare the same (OnOpen, SENDER) pair".

### WEB-HANDLER-SOCKET-12 — A non-static callback and a mutable static field of a socket class are build errors
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-1, WEB-HANDLER-ROUTETABLE-6, WEB-HANDLER-ROUTETABLE-5, WEB-SOCKET-12

The socket class is never instantiated, so a non-static callback has no receiver, and a non-`final` static field is state shared across threads with no guard; this restates for sockets the reasoning of WEB-HANDLER-ROUTETABLE-5 and WEB-HANDLER-ROUTETABLE-6. A `static final` field is not refused (WEB-SOCKET-12).

### WEB-HANDLER-SOCKET-13 — An incoming message DTO is checked for required members by exactly the rule of the HTTP body
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-9, WEB-HANDLER-SOCKET-3, WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-BODYVALIDATION-3, WEB-HANDLER-BODYVALIDATION-8, WEB-HANDLER-BODYVALIDATION-9

The message DTO of an `@OnMessage` callback (WEB-HANDLER-SOCKET-9) is checked after the message is read and its type label matched (WEB-HANDLER-SOCKET-3) and before the callback runs. The check has the required-member definition (WEB-HANDLER-BODYVALIDATION-2), the descent into DTO members and list elements (WEB-HANDLER-BODYVALIDATION-3), the Jackson-name matching (WEB-HANDLER-BODYVALIDATION-8) and the set of skipped DTOs (WEB-HANDLER-BODYVALIDATION-9) of the HTTP JSON body, as one definition shared by both. The `"type"` entry that selects the callback is not a member of the DTO and is never reported missing. A callback with no message DTO parameter is not checked.

### WEB-HANDLER-SOCKET-14 — A message with violations is not delivered, and the sender receives an error frame listing every violation while the connection stays open
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-13, WEB-HANDLER-SOCKET-5, WEB-HANDLER-BODYVALIDATION-4

A message with at least one violation (WEB-HANDLER-SOCKET-13) does not reach the callback. The sender receives `{"type":"error","reason":<text>,"errors":[{"code":"REQUIRED","field":"<path>"}, ...]}`: the `reason` is one fixed text, the same for every such message, and `errors` holds every violation in the order the check meets them, each with the code `REQUIRED` and the path of WEB-HANDLER-BODYVALIDATION-4, and with no `in` and no `allowed`. For `{"type":"chat","to":{}}` against a DTO with a required `text` and a required `to` holding a required `room`, the entries are `text` and `to.room`. The connection stays open, and a following valid message is delivered. A message with no violation reaches the callback and its error frames carry no `errors` member (WEB-HANDLER-SOCKET-5).

### WEB-HANDLER-SOCKET-15 — The connection parameter is not the message DTO of an @OnMessage callback
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-9, WEB-HANDLER-SOCKET-13, WEB-SOCKET-15

An `@OnMessage` method may declare its connection (WEB-SOCKET-15) beside its one message DTO, in either order: the message is read into the DTO and checked as without the connection (WEB-HANDLER-SOCKET-13). A method that declares the connection and no DTO (WEB-HANDLER-SOCKET-9) has no message DTO.

### WEB-HANDLER-SOCKET-16 — The connection parameter does not appear in the AsyncAPI document
- **kind:** req
- **depends:** WEB-HANDLER-ASYNCAPI-1, WEB-SOCKET-15

The AsyncAPI fragment of a `@Socket` class (WEB-HANDLER-ASYNCAPI-1) is the same whether or not its callbacks declare a connection parameter (WEB-SOCKET-15): the parameter adds no message, payload, schema or channel parameter.

### WEB-HANDLER-SOCKET-17 — A KekropSocketConnection parameter of a controller method fails the build
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-1

An HTTP route has no connection: a route method that declares a `KekropSocketConnection` parameter is refused like any other parameter with no source (WEB-HANDLER-BINDING-1).

### WEB-HANDLER-SOCKET-18 — A KekropSocketConnection parameter of a connect-time interceptor fails the build
- **kind:** req
- **depends:** WEB-HANDLER-CONNECT-6

The `before(...)` of an interceptor used on a socket callback runs before a connection exists, so a `KekropSocketConnection` parameter there fails the build as one that cannot be bound at connect time (WEB-HANDLER-CONNECT-6).

### WEB-HANDLER-SOCKET-19 — The error for an unbindable callback parameter names the connection among the allowed parameters
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-9

The build error for a parameter of an `@OnOpen`, `@OnMessage` or `@OnClose` method that cannot be bound (WEB-HANDLER-SOCKET-9) names `KekropSocketConnection` among the parameters such a method may declare.

### WEB-HANDLER-SOCKET-20 — A socket class with pingIntervalSeconds above 0 has a keep-alive with the values of its @Socket
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-1, WEB-SOCKET-23, WEB-CORE-KEEPALIVE-1

The dispatcher (WEB-HANDLER-SOCKET-1) of a class whose `pingIntervalSeconds` is above `0` asks for a keep-alive (WEB-CORE-KEEPALIVE-1) with the interval, the time without an answer and the close code of its `@Socket`, a member that is not written having its default (WEB-SOCKET-23).

### WEB-HANDLER-SOCKET-21 — A socket class without a pingIntervalSeconds above 0 has no keep-alive
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-20, WEB-SOCKET-23, WEB-CORE-KEEPALIVE-11

A `@Socket` class that writes none of the three keep-alive members (WEB-SOCKET-23), or only `pingIntervalSeconds = 0`, builds and behaves as a socket without a keep-alive: its dispatcher asks for none, unlike that of WEB-HANDLER-SOCKET-20, and no ping is sent (WEB-CORE-KEEPALIVE-11).

### WEB-HANDLER-SOCKET-22 — A negative pingIntervalSeconds fails the build
- **kind:** req
- **depends:** WEB-SOCKET-23

The build error for a `pingIntervalSeconds` below `0` (WEB-SOCKET-23) names the socket class, the member and the allowed values: `0` or above.

### WEB-HANDLER-SOCKET-23 — A pongTimeoutSeconds below 1 fails the build
- **kind:** req
- **depends:** WEB-SOCKET-23, WEB-CORE-KEEPALIVE-2

The build error for a `pongTimeoutSeconds` below `1` (WEB-SOCKET-23, WEB-CORE-KEEPALIVE-2) names the socket class, the member and the allowed values: `1` or above.

### WEB-HANDLER-SOCKET-24 — A pongTimeoutCloseCode other than 1000 and 3000 to 4999 fails the build
- **kind:** req
- **depends:** WEB-SOCKET-23, WEB-CORE-KEEPALIVE-2

The build error for a `pongTimeoutCloseCode` (WEB-SOCKET-23) that a keep-alive does not accept (WEB-CORE-KEEPALIVE-2) names the socket class, the member and the allowed values: `1000` and `3000` to `4999`.

### WEB-HANDLER-SOCKET-25 — Writing pongTimeoutSeconds or pongTimeoutCloseCode without a pingIntervalSeconds above 0 fails the build
- **kind:** req
- **depends:** WEB-SOCKET-23, WEB-HANDLER-SOCKET-21

A `@Socket` that writes `pongTimeoutSeconds` or `pongTimeoutCloseCode`, its default value included, while its `pingIntervalSeconds` is not above `0` (WEB-SOCKET-23) would set nothing, so the build fails with an error that names the socket class and the member.

### WEB-HANDLER-SOCKET-26 — The keep-alive does not appear in the AsyncAPI document
- **kind:** req
- **depends:** WEB-HANDLER-ASYNCAPI-1, WEB-SOCKET-23

The AsyncAPI fragment of a `@Socket` class (WEB-HANDLER-ASYNCAPI-1) is the same with and without the keep-alive members (WEB-SOCKET-23).
