### WEB-HANDLER-ASYNCAPI-1 — One AsyncAPI fragment is written per @Socket class, directly from the socket handler, after the dispatcher generator
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-1, WEB-DOC-11

`SocketAsyncApiGenerator` is called from `SocketDispatcherHandler.handle` after `SocketDispatcherGenerator`, which runs first and unchanged, so it documents only a class that already passed every build-time check. It registers the resource `META-INF/kekrop/asyncapi/<socket class qualified name with slashes>.json`, one fragment per class with no verb suffix, collision-free by construction.

### WEB-HANDLER-ASYNCAPI-2 — The AsyncAPI generator is not a second Handler because a socket has one trigger and OpenAPI does not describe sockets
- **kind:** info
- **depends:** WEB-HANDLER-ASYNCAPI-1

`@Socket` is one class-level trigger and the engine's "one annotation, one handler" rule is a hard invariant, so the seven-handler split of HTTP (seven verb annotations to separate codegen from documentation across) has no socket equivalent. OpenAPI describes no socket at all.

### WEB-HANDLER-ASYNCAPI-5 — A fragment is an AsyncAPI 3.1.0 {channels, operations} object keyed by channel id, with optional tags and components, and the channel address is the @Socket path as declared
- **kind:** req
- **depends:** WEB-HANDLER-ASYNCAPI-1, WEB-HANDLER-OPENAPI-1, WEB-HANDLER-ASYNCAPI-16, WEB-HANDLER-ASYNCAPI-12, WEB-HANDLER-ASYNCAPI-6, WEB-CORE-DOCUMENT-6

The top-level `"channels"` is keyed by a channel id (WEB-HANDLER-ASYNCAPI-16); each channel holds `"address"` (the `@Socket` path as declared), its `"parameters"` (WEB-HANDLER-ASYNCAPI-12) and its own `"messages"` map. The top-level `"operations"` is keyed by operation ids (WEB-HANDLER-ASYNCAPI-6). The fragment has no root-level `"tags"` (the AsyncAPI 3.1.0 root does not allow one): each operation carries its own `"tags"`, Tag Objects of the shape of the OpenAPI tag (WEB-HANDLER-OPENAPI-1) identified by `name`. `"components"` holds `schemas` and `messages`. The fragment has no `asyncapi` or `info` member (WEB-CORE-DOCUMENT-6), and no `publish` or `subscribe` key appears anywhere in it. AsyncAPI's `{name}` channel-parameter syntax matches the framework's path-template syntax, so no translation is applied.

### WEB-HANDLER-ASYNCAPI-6 — A receive operation lists what the application receives and a send operation what it sends, always including the fixed error message
- **kind:** req
- **depends:** WEB-HANDLER-ASYNCAPI-5, WEB-HANDLER-SOCKET-5

Direction is the AsyncAPI 3.x `action` from the application's point of view. The `receive` operation lists every `@OnMessage` label a client sends; the `send` operation lists every `@ToSender` and `@ToAddress` return value plus the runtime's fixed error shape (WEB-HANDLER-SOCKET-5), always present because any handler can fail. Each operation holds `"channel": {"$ref": "#/channels/<channel id>"}` and a `"messages"` list of `$ref`s into that channel's own `messages` map. `@OnOpen` and `@OnClose` never appear in the `receive` operation, since neither is a client-authored JSON message; a socket without `@OnMessage` has no `receive` operation and keeps `send`.

### WEB-HANDLER-ASYNCAPI-7 — Outgoing messages are components keyed by event and recipient and incoming ones by label
- **kind:** req
- **depends:** WEB-HANDLER-ASYNCAPI-6

The keys are `out:<event>:<sender|address>` and `in:<label>`, referenced from the channel's own `messages` map, which the operations in turn reference (WEB-HANDLER-ASYNCAPI-6). A `void` return, or a callback declaring neither `@ToSender` nor `@ToAddress`, contributes no outgoing message.

### WEB-HANDLER-ASYNCAPI-8 — When two recipients declare one label with different message types only the first one encountered is documented
- **kind:** req
- **depends:** WEB-HANDLER-ASYNCAPI-7

A stated scope decision, not a silent gap: `classifyParameters` validates each recipient's callback independently and never requires the recipients of one label to agree on a DTO shape, while AsyncAPI models one payload schema per incoming message. A well-formed socket class declares the same DTO for every recipient of a label.

### WEB-HANDLER-ASYNCAPI-9 — The type-discriminator convention is stated in prose and never encoded as a schema property
- **kind:** info
- **depends:** WEB-HANDLER-ASYNCAPI-7, WEB-HANDLER-SOCKET-3

The incoming `"type"` field is read once to select the callback, and `KekropJson`'s reader ignores unknown properties, so it is a wire-level convention a client must reproduce and not a declared property of the payload (unless a DTO declares a field literally named `type`). The `description` of the `receive` operation states it once for the channel, and each incoming message's `summary` restates the exact label.

### WEB-HANDLER-ASYNCAPI-10 — The runtime's error message is one class-independent SocketError component whose reason is optional
- **kind:** req
- **depends:** WEB-HANDLER-ASYNCAPI-6, WEB-HANDLER-SOCKET-5, WEB-HANDLER-SOCKET-14

The component has the stable key `SocketError` and the payload object with `type` (const `error`) and `reason` (string), `required: ["type"]` only, and an optional `errors` array whose items are objects with `code` (string) and `field` (string), both required. `errors` is documented because a message missing required members is answered with it (WEB-HANDLER-SOCKET-14) and every other error frame omits it. The message `summary` names all four cases of WEB-HANDLER-SOCKET-5 (handler throws, unknown `"type"`, unparseable JSON, missing required members) and says only the last carries `errors`. `reason` is optional because it is filled from the exception's `getMessage()`, legitimately `null` for many exceptions, and `KekropJson`'s `NON_NULL` inclusion then omits the key; requiring it would make a spec-compliant client reject a message the runtime sends. It is byte-for-byte identical in every socket's fragment so a cross-fragment merge can dedup it by content.

### WEB-HANDLER-ASYNCAPI-11 — Every $ref into components.messages is escaped per RFC 6901 and the map key is not
- **kind:** req
- **depends:** WEB-HANDLER-ASYNCAPI-7

`~` becomes `~0` first, then `/` becomes `~1`, because the message id contains a free-form `@OnMessage` label with no character restriction, and an unescaped `/` in `"chat/send"` would be read as a JSON Pointer separator and break the reference. The `components.messages` key is a JSON member name and needs no escaping.

### WEB-HANDLER-ASYNCAPI-12 — Channel parameters cover path members only and connect-time query, header and cookie bindings are not documented
- **kind:** req
- **depends:** WEB-HANDLER-ASYNCAPI-5, WEB-HANDLER-CONNECT-9

Every bound `{name}` segment of the channel `address` gets one channel parameter, reusing `gatherGroupMembers` and `deriveKey`. A parameter is an AsyncAPI 3.x Parameter Object and so has no `schema` member (3.x dropped it from 2.x): the object carries a `description` when the member has one and nothing else is invented, so the Java type of the segment is not written. AsyncAPI's channel-parameter mechanism covers address-template segments only, and a connect-time binding would need the document's protocol-binding extension, outside this document's scope. The `422` and `404` of a refused handshake (WEB-HANDLER-CONNECT-9) therefore have no place in the AsyncAPI document, and no socket endpoint appears in the OpenAPI one.

### WEB-HANDLER-ASYNCAPI-13 — Static callbacks and the connection registry are invisible on the wire and so in the document
- **kind:** info
- **depends:** WEB-HANDLER-ASYNCAPI-5

Nothing in the generated JSON mentions `static` or the connection registry; a client author sees neither.

### WEB-HANDLER-ASYNCAPI-14 — The document is composed by hand with JsonWriter and never through the application's mapper
- **kind:** info
- **depends:** WEB-HANDLER-OPENAPI-8, WEB-HANDLER-CLASSPATH-2

The generator is build-time only and never depends on `kekrop-web-core` (WEB-HANDLER-CLASSPATH-2).

### WEB-HANDLER-ASYNCAPI-16 — Channel and operation ids must be deterministic, derived from the socket class, and unique for distinct @Socket classes
- **kind:** info
- **depends:** WEB-CORE-DOCUMENT-17, WEB-HANDLER-ASYNCAPI-11

The channel id and each operation id of a fragment are derived from the `@Socket` class alone, never from declaration order or a counter, so the same class yields the same ids on every build; two distinct `@Socket` classes never yield the same id, so two fragments cannot collide by construction (a collision is still refused at merge, WEB-CORE-DOCUMENT-17). Derivation (`SocketAsyncApiGenerator#channelId` and `#operationId`): the channel id is the `@Socket` class's qualified name verbatim (the `address` carries the declared path); the operation ids are `<qualified name>:receive` and `<qualified name>:send`. A `:` cannot occur in a Java qualified name, so ids collide neither across classes nor between a class's two operations. An operation `$ref` into the channel is `#/channels/<RFC 6901-escaped channel id>/messages/<escaped message id>`, and each channel `messages` entry points to `#/components/messages/<escaped id>` (WEB-HANDLER-ASYNCAPI-11).

### WEB-HANDLER-ASYNCAPI-17 — A socket class yields one channel, one send operation and a receive operation only when it has an @OnMessage
- **kind:** req
- **depends:** WEB-HANDLER-ASYNCAPI-6, WEB-HANDLER-ASYNCAPI-16

The fragment of one `@Socket` class holds exactly one channel whose `address` is the declared path. It holds exactly one `send` operation, always, because the `SocketError` message is always sent, and exactly one `receive` operation when at least one `@OnMessage` label exists and none otherwise. Both reference the one channel by `$ref`, and every message they list is a member of that channel's `messages` map.
