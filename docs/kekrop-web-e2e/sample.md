### WEB-E2E-SAMPLE-1 — A path-group route binds the path and an unknown id answers the exception's own status with an RFC 7807 body and its fixed code
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-9, WEB-HANDLER-ERRORCODES-1

`sample-app` (`org.kekrop.it.web:sample-app`) declares four controllers and sockets woven by the real plugin and handler and exercised by `*IT` suites over real HTTP against a `KekropWeb` on an OS-assigned port. `ItemController` (`@Route("/items")`) carries `@Get` and `@Post` on one controller; `GET /items/{id}` binds a `@PathGroup`, and an unknown id throws `KekropNotFoundException`, whose own `@StatusCode` produces the problem body and whose fixed `@ErrorCode("NOT_FOUND")` is its `code`.

### WEB-E2E-SAMPLE-2 — A query-group route applies a build-time default and an unparseable value answers 422 INVALID_VALUE
- **kind:** req
- **depends:** WEB-HANDLER-VALIDATION-1, WEB-HANDLER-GROUPS-8

`GET /items` binds a `@QueryGroup` where `limit` is mandatory with a build-time-parsed default and `filter` is genuinely optional. A value that will not parse answers `422 INVALID_PARAMETER` with an `INVALID_VALUE` entry.

### WEB-E2E-SAMPLE-3 — A genuinely malformed JSON body posted to POST /items answers 400 MALFORMED_REQUEST, never BAD_REQUEST
- **kind:** req
- **depends:** WEB-HANDLER-ERRORCODES-7

It proves the framework's own distinct `KekropJsonParseException` catch, the one automatic 400 left.

### WEB-E2E-SAMPLE-4 — ValidationController proves the bound-value contract through the real generated dispatcher
- **kind:** req
- **depends:** WEB-HANDLER-VALIDATION-1, WEB-HANDLER-VALIDATION-2

`GET /validation` binds a query group `SearchQuery extends PageQuery` (a mandatory `term`, an optional enum `status` of type `ItemStatus`, an `int level` with a default) and a header group `TenantHeaders` (a mandatory `X-Tenant`), so one request can violate the contract in several places; the route only echoes what it bound and `ValidationController#INVOCATIONS` proves a rejected request never reached it. A real request shows an unknown enum constant (`422 INVALID_PARAMETER`, an `UNKNOWN_VALUE` entry with `in: query` and `allowed`), a non-numeric int (`INVALID_VALUE`, no `allowed`), a missing mandatory query value and a missing mandatory header (`REQUIRED`, `in: query` and `in: header`), a bad enum plus a bad `size` and every violation of a request across query and header, the `PageQuery` range check included, as one response, `GET /items/abc` (the standard `404 NOT_FOUND`, no `errors`), and a malformed JSON body (still `400`).

### WEB-E2E-SAMPLE-5 — The socket half of the contract refuses a handshake with an HTTP status and never opens the connection
- **kind:** req
- **depends:** WEB-HANDLER-CONNECT-9, WEB-HANDLER-CONNECT-10, WEB-CORE-SOCKET-2

`ValidationSocket` (`@Socket("/validation-socket")`) binds the same `SearchQuery` and `TenantHeaders` groups in `@OnOpen` and echoes them; `PagedSocket` (`@Socket("/paged-socket")`) binds `PageQuery` directly (a library interface); `ValidationSocket#OPENED` proves a refused handshake never reached `@OnOpen`. A real JDK WebSocket client against a started server shows that each of these is a refused handshake: an unknown enum constant (`422 INVALID_PARAMETER`, `UNKNOWN_VALUE` with `in: query` and `allowed`), a missing mandatory query value and header (`REQUIRED`), every violation of one handshake across query and header as one response, `PageQuery` used directly out of range (`OUT_OF_RANGE`) and non-numeric (`INVALID_VALUE` alone), and `GET /game/abc` (the standard `404`, no `errors`, answered ahead of `GameSocket`'s `401` interceptor); and that a valid handshake still upgrades and binds every value.

### WEB-E2E-SAMPLE-6 — A consumer-declared exception carries its own code and a fixed violation list into the real response
- **kind:** req
- **depends:** WEB-HANDLER-ERRORCODES-5

`POST /items` with the sentinel `name == "duplicate"` throws `DuplicateItemNameException`, a consumer exception proving the whole `code` and `errors` chain against a real generated dispatcher: the response is `409` with its own `@ErrorCode("DUPLICATE_ITEM_NAME")`, closer than the inherited `CONFLICT` of `KekropConflictException`, and a fixed `KekropViolation` list carried unchanged from `errors()` into the body. The sentinel mirrors the `id == 0` sentinel of `#get`: one documented trigger value, never a second endpoint.

### WEB-E2E-SAMPLE-7 — GameSocket proves the socket half over a real WebSocket client
- **kind:** req
- **depends:** WEB-HANDLER-SOCKET-8, WEB-HANDLER-SOCKET-7, WEB-HANDLER-CONNECT-7, WEB-HANDLER-SOCKET-5

`GameSocket` (`@Socket("/game/{id}")`) binds the path-template `id` segment and `@Secured` (the marker and interceptor pair that `SecureController` uses) at connect time in `@OnOpen`, and the produced identity is read back unchanged from `@OnMessage("whoami")`, since a text frame carries no headers to re-run the interceptor against. `@OnMessage("chat") @ToAddress` and address-scoped `@OnOpen` and `@OnClose` broadcasts prove the `@ToSender` versus `@ToAddress` recipients, address isolation, the fixed `@ToSender`-then-`@ToAddress` order within one event, and `@OnClose` firing with the closing connection already excluded from its broadcast. An unrecognized `type` label proves the automatic `{"type":"error",...}` reply with the connection kept open (WEB-HANDLER-SOCKET-5).

### WEB-E2E-SAMPLE-8 — One request binds all four group sources
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-9

`GET /items/{id}/echo` binds path, query, header and cookie in one request through `EchoHeaders`, whose member `echo` is declared `@Header("X-Echo")` so its derived and explicit keys differ.

### WEB-E2E-SAMPLE-9 — POST /items takes a JSON body and returns a Response with a repeated header, a secure cookie and the declared status
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-6

The route proves a repeated header value, an outbound `ResponseCookie` with its secure defaults and the declared `@Status(201)`.

### WEB-E2E-SAMPLE-10 — FileController proves multipart upload, the automatic 415, download and HEAD
- **kind:** req
- **depends:** WEB-HANDLER-MULTIPART-2, WEB-HANDLER-MULTIPART-9

`POST /files/upload` binds a `multipart/form-data` `@Body` (`UploadRequest`: a `String` field plus an `UploadedFile` field, the shape that makes the whole body multipart) and proves the automatic `415` for a mismatched content type with its fixed `UNSUPPORTED_MEDIA_TYPE` code. `GET /files/download` returns a `DownloadFile` with its own content type and disposition, and the automatic `HEAD` reports the true length with no body.

### WEB-E2E-SAMPLE-11 — SecureController proves the interceptor value, its refusal and the mapping of the refusal to 401
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-9

`GET /secure/whoami` binds `@Secured String user`, the consumer marker `@Secured` carrying `@Intercepts(SecuredInterceptor.class)`, which threads the produced value in. A missing or malformed `Authorization` header proves the refusal path: a thrown `KekropUnauthorizedException` maps to `401` exactly like a controller method's own failure.

### WEB-E2E-SAMPLE-12 — The merged OpenAPI document contains the fragments of every controller and verb and its error codes match the real exceptions
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-1, WEB-HANDLER-ERRORSCHEMA-3

The assertions are made on the document `ApiDocumentAssembler.assembleOpenApi(...)` merges from every fragment `kekrop-web-handler` writes for the sample controllers, never on one fragment file: fragments of one controller (`ItemController`'s `@Get` and `@Post`) and of different controllers merge into one document. A second test proves the error-response `code` enum on the real merged document: `GET /items/{id}`'s `404` names exactly `NOT_FOUND`, `POST /items`'s `409` exactly `DUPLICATE_ITEM_NAME`, `POST /items/passwords`'s `422` exactly `PASSWORD_REJECTED`, a distinct oracle from hand-built fixtures.

### WEB-E2E-SAMPLE-13 — The served OpenAPI document carries the identical error schema over real HTTP
- **kind:** req
- **depends:** WEB-E2E-SAMPLE-12, WEB-CORE-DOCUMENT-11

A third test starts a real `KekropWeb` and fetches `KekropWeb.OPENAPI_DOCUMENT_PATH` (`/kekrop/openapi.json`) over real HTTP, which is what "served" means and a materially different path (routing, content negotiation, wire serialization) from calling the assembler in-process.

### WEB-E2E-SAMPLE-14 — The route table's generic behaviour and CORS are exercised against a real generated dispatcher
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-1, WEB-CORE-DISPATCH-1, WEB-CORE-DISPATCH-2, WEB-CORE-DISPATCH-3, WEB-CORE-CORS-3

The route table is shown to answer an unregistered path with `404` (with its fixed `NOT_FOUND` code, which is never a thrown exception and so not covered by `ItemController`), a wrong verb with `405` and `Allow`, the automatic `OPTIONS` and the `HEAD`-from-`GET`; CORS is shown to answer a preflight for an allowed origin answered with the derived verbs and for a disallowed origin answered without a CORS header. This behaviour belongs to `RequestDispatchHandler` of `kekrop-web-core`; here it runs against a real generated dispatcher and not a hand-built `ServiceLoader` fixture registrar.

### WEB-E2E-SAMPLE-15 — A paged route proves the PageQuery extension form over real HTTP
- **kind:** req
- **depends:** WEB-HANDLER-PAGEQUERY-1, WEB-HANDLER-PAGEQUERY-7

`GET /items/paged` binds `ItemListQuery`, a consumer `@QueryGroup extends PageQuery`, and returns a real `KekropPage<ItemResponse>` built in the route (`kekrop-paging` is a compile dependency solely for that type; no database is started). The route is shown to produce the JSON shape `{"items":[...],"countTotal":N}` including the empty page (`"items":[]`, never an absent key), the omitted-`page`/`size` defaults `0` and `25` reaching the route method, `page` and `size` validity (`422 INVALID_PARAMETER`, combined violations, the route method never entered, `ItemController#PAGE_ROUTE_INVOCATIONS`) and a raised `web.page-size-max` accepting a larger `size`.

### WEB-E2E-SAMPLE-16 — The served OpenAPI document describes the inherited PageQuery parameters, the 422 code and the ItemResponsePage schema
- **kind:** req
- **depends:** WEB-HANDLER-GENERICS-1, WEB-HANDLER-GENERICS-6

For the paged route the merged document carries the inherited `page` and `size` query parameters, the `422` code enum and the `ItemResponsePage` schema of the `KekropPage<ItemResponse>` return type (`items` an array of `$ref ItemResponse`, the generic-name rule of WEB-HANDLER-GENERICS-1).

### WEB-E2E-SAMPLE-17 — The metrics scenario proves the HTTP, WebSocket and Jetty metrics on GET /metrics as parsable Prometheus text
- **kind:** req
- **depends:** WEB-CORE-METRICS-2, WEB-CORE-METRICS-3, WEB-CORE-METRICS-4, WEB-CORE-METRICS-6, WEB-CORE-METRICS-7

The suite starts the application through `KekropLifecycle.start(...)` with `monitor.port=0` (read back through `KekropMonitorModule#boundPort()`) and `kekrop-web`'s own port from a free-port lookup taken before the lifecycle opens it (the accepted race of `kekrop-database-e2e`'s `HealthProbe#freePort()`, since `KekropWebModule` exposes no accessor for its bound port). Over real scrapes taken before and after each action, every count asserted as a delta (the sandbox's one shared fork shares the `kekrop-metrics` registry JVM-wide), `GET /items/1`, `/2` and `/3` collapse into the one series `http.server.requests{route="/items/{id}"}`.

### WEB-E2E-SAMPLE-18 — BodyCapController proves the global body cap and the per-route @MaxBodySize through the generated binding
- **kind:** req
- **depends:** WEB-HANDLER-MAXBODYSIZE-5, WEB-HANDLER-FAILURECODES-4, WEB-CORE-BODY-1

`BodyCapController` (`@Route("/body-cap")`) is exercised through the real generated `@Body` JSON binding and a started server, not the hand-registered route of the `kekrop-web-core` unit-level body-size and Jetty-limit suites. (1) `POST /body-cap/narrow` (no `@MaxBodySize`) with a declared `Content-Length` one byte over the default 1 MiB is refused `413` with `CONTENT_TOO_LARGE`, and `BodyCapController#DEFAULT_ROUTE_INVOCATIONS` is unchanged, so the route method was never reached. (2) The same body with no declared length (chunked) is refused `413` once the running total crosses the limit (`BodySizeLimitInputStream`'s cut while reading). (3) A body one byte under the limit is accepted (`200`) and the response echoes the received length. Each suite builds its own `KekropWebConfig` directly; the sandbox builds no `kekrop.properties` bootstrap.

### WEB-E2E-SAMPLE-19 — The connection-limit refusal is proven at the unit level only, not here
- **kind:** info

The unit-level Jetty-limit suite of `kekrop-web-core` establishes that a non-default `maxConnections` is threaded through `KekropWeb#prepare` and still serves a request. Proving actual refusal of a connection beyond the limit over real HTTP would need a raw socket held open at the exact moment the (N+1)th attempts its TCP handshake; Jetty's `NetworkConnectionLimit` pauses the connector's acceptor and not the OS listen backlog, so a client's `connect()` can still complete and the only observable signal is "no response ever arrives", a timing race. The `web-e2e` job sits on the merge barrier gating every merge and must never carry a flaky check, so this leg stops at the wiring-level proof. Known limitation: the refusal itself is not proven over real HTTP.

### WEB-E2E-SAMPLE-20 — A server started with a small header limit answers 431 for an oversized request header
- **kind:** req
- **depends:** WEB-E2E-SAMPLE-18, WEB-CORE-SERVER-9

A server with a small `maxHeaderSizeBytes` answers `431` for an oversized request header: Jetty's own response with no `ProblemDetails` body, the shape the unit-level Jetty-limit suite of `kekrop-web-core` establishes. It runs against the existing `ItemController` route, since Jetty's header check precedes routing and needs no body-cap wiring.

### WEB-E2E-SAMPLE-21 — The trusted-proxy address resolution is proven through real generated dispatchers, for HTTP and WebSocket
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-2, WEB-CORE-PROXY-1, WEB-CORE-PROXY-3, WEB-CORE-PROXY-4, WEB-CORE-PROXY-5, WEB-CORE-CORS-15

`ClientAddressController` (`@Route("/client-address")`) and `ClientAddressSocket` (`@Socket("/client-address-socket")`) prove the wiring of `TrustedProxyResolver` (`kekrop-web-core`) through real generated dispatchers, not the hand-registered fixtures of that module's unit tests. Five scenarios run with the test client always connecting from loopback, so `web.trusted-proxies=127.0.0.1,::1` makes it a trusted directly-connecting proxy. (1) Default config: a spoofed `X-Forwarded-For` is ignored, `@ClientIp` sees the socket peer and the access log line carries the same peer. (2) A trusted proxy: the spoofable leftmost `X-Forwarded-For` value is never taken, `Forwarded` wins over `X-Forwarded-For` when both are present, and the access log carries the same resolved address. (5) A WebSocket `@OnOpen @ToSender` callback binding `@ClientIp` sees the same trusted-proxy-resolved address as HTTP.

### WEB-E2E-SAMPLE-22 — A trusted proxy's forwarded protocol narrows the WebSocket origin check, and an untrusted peer's header changes nothing
- **kind:** req
- **depends:** WEB-E2E-SAMPLE-21, WEB-CORE-CORS-15

The effective scheme behind a trusted proxy (`X-Forwarded-Proto`, read only alongside an address-forwarding header, the algorithm of `TrustedProxyResolver`) narrows the same-origin check of `SocketOriginPolicy`: a scheme-mismatched `Origin` is refused at the handshake with `403` once the peer is trusted, and the identical pair connects without issue while the peer is untrusted, because the header is then never read.

### WEB-E2E-SAMPLE-23 — A refused WebSocket handshake carries the interceptor's fixed error code in the failure response body
- **kind:** req
- **depends:** WEB-HANDLER-CONNECT-8

A missing `Authorization` header on the `GameSocket` connect fails the handshake itself with `SecuredInterceptor`'s `@StatusCode(401)`, observed by the real client as a `WebSocketHandshakeException` and never an opened-then-closed connection, and `KekropUnauthorizedException`'s fixed `@ErrorCode("UNAUTHORIZED")` is read back from `WebSocketHandshakeException#getResponse().body()`, which carries the real body as a `String`.

### WEB-E2E-SAMPLE-24 — An exception with no error code and two different 409 exceptions on one route are distinguishable by code
- **kind:** req
- **depends:** WEB-HANDLER-ERRORCODES-3, WEB-HANDLER-ANCESTRY-1

`BlockedItemNameException` extends `KekropWebException` directly with only `@StatusCode(403)` and no `@ErrorCode` anywhere in its chain, on its own dedicated route (`POST /items/blocked`, always rejecting): the response `code` is `FORBIDDEN`, the status-derived fallback, and `errors` is absent. `ReservedItemNameException` (`@StatusCode(409)`, `@ErrorCode("RESERVED_ITEM_NAME")`) is declared beside `DuplicateItemNameException` in `ItemController#create`'s `throws` clause and thrown for the sentinel `name == "reserved"`: both responses are `409` with their own, different codes (`DUPLICATE_ITEM_NAME` and `RESERVED_ITEM_NAME`).

### WEB-E2E-SAMPLE-25 — A dedicated route proves a 422 with two violations
- **kind:** req
- **depends:** WEB-HANDLER-ERRORCODES-5, WEB-E2E-SAMPLE-24

`POST /items/passwords` always rejects with `PasswordRejectedException` (`422`, two violations). It is a dedicated sibling route that declares exactly one consumer exception.

### WEB-E2E-SAMPLE-26 — An unmapped exception carrying violations answers a generic 500 that leaks neither its message nor its errors
- **kind:** req
- **depends:** WEB-HANDLER-DISPATCHER-10, WEB-HANDLER-ERRORCODES-4

`POST /items` with `name == "boom"` throws `UnmappedViolationCarryingException`, declared nowhere in `create`'s `throws` clause on purpose: unmapped, it falls through to the generic `500` path of `kekrop-web-core`, which leaks neither the exception's message nor its non-empty `errors()`.

### WEB-E2E-SAMPLE-27 — An ordinary HTTP request can push an unsolicited event to every connection on a socket address
- **kind:** req
- **depends:** WEB-E2E-SAMPLE-7

`GameAdminController` (`POST /game-admin/{id}/reveal`) calls `KekropWeb.address(...).send(...)` with nothing having arrived on the socket at all, and every connection on the address receives the event.

### WEB-E2E-SAMPLE-28 — The metrics scrape records unmatched paths, server errors, WebSocket connections and the Jetty gauges
- **kind:** req
- **depends:** WEB-E2E-SAMPLE-17

On the scrapes of WEB-E2E-SAMPLE-17: an unknown path records `route="UNMATCHED"` with status class `4xx`; `MetricsProbeController` (`@Get("/metrics-probe/boom")`, always throwing a plain unmapped `RuntimeException`, in its own controller so no other suite's route is touched) records `5xx`; opening and closing a `GameSocket` connection moves `ws.connections.active` up and back down and `ws.messages.in` and `ws.messages.out` count the exact frames; the Jetty thread-pool gauges are present; and the whole body parses as Prometheus text exposition format 0.0.4 with the ported grammar-based parser.

### WEB-E2E-SAMPLE-29 — A per-route @MaxBodySize widens the cap for that route only and a raised global cap takes effect
- **kind:** req
- **depends:** WEB-E2E-SAMPLE-18, WEB-HANDLER-MAXBODYSIZE-1

Continuing the scenarios of WEB-E2E-SAMPLE-18: (4) `POST /body-cap/wide` with `@MaxBodySize(5 MiB)` accepts 3 MiB while the same body posted to `/narrow` on the same server is refused. (5) A server started with a raised `maxBodySizeBytes` accepts a body the default would refuse.

### WEB-E2E-SAMPLE-30 — A header-group route reads Accept-Language as a whole String and as a List and User-Agent as a whole String over real HTTP
- **kind:** req
- **depends:** WEB-GROUP-3, WEB-GROUP-9, WEB-CORE-REQUEST-12, WEB-CORE-REQUEST-13, WEB-CORE-REQUEST-14

`GET /client-headers` (`ClientHeadersController`, `@Route("/client-headers")`) binds a header group `ClientHeaders` declaring `Accept-Language` as `@Nullable String`, `Accept-Language` again as `List<String>` and `User-Agent` as `String`, and echoes what it bound. Over a started server, `Accept-Language: de, ru;q=0.9, en;q=0.8` gives the `String` member `de, ru;q=0.9, en;q=0.8` (the whole value, not its first item) and the `List` member `[de, ru;q=0.9, en;q=0.8]` in that order; a `User-Agent` containing a comma (`Mozilla/5.0 (KHTML, like Gecko)`) reaches the `String` member whole.

### WEB-E2E-SAMPLE-31 — A repeated Accept-Language header joins its lines in the String member and lists them in the List member, and an absent one gives null and an empty list
- **kind:** req
- **depends:** WEB-E2E-SAMPLE-30, WEB-CORE-REQUEST-13

On `GET /client-headers` (WEB-E2E-SAMPLE-30), a request carrying `Accept-Language` on two lines, `de` then `ru;q=0.9`, gives the `String` member `de, ru;q=0.9` and the `List` member `[de, ru;q=0.9]`. A request with no `Accept-Language` gives the `@Nullable String` member `null` and the `List` member `[]`, never an absent list and never a `422`.

### WEB-E2E-SAMPLE-32 — The served OpenAPI document shows the List header member of the client-headers route as an array header parameter
- **kind:** req
- **depends:** WEB-E2E-SAMPLE-30, WEB-E2E-SAMPLE-13, WEB-HANDLER-OPENAPI-11

The document fetched over real HTTP from `KekropWeb.OPENAPI_DOCUMENT_PATH` describes the `Accept-Language` `List<String>` member of `GET /client-headers` as a `header` parameter whose schema is an array, per WEB-HANDLER-OPENAPI-11.

### WEB-E2E-SAMPLE-33 — The served OpenAPI document shows a file route with @DownloadType under its media types and one without under application/octet-stream, both as binary
- **kind:** req
- **depends:** WEB-E2E-SAMPLE-10, WEB-E2E-SAMPLE-13, WEB-HANDLER-OPENAPI-24, WEB-HANDLER-OPENAPI-25, WEB-HANDLER-OPENAPI-26

`FileController` has two `DownloadFile` routes: one carrying `@DownloadType` with at least two media types, and `GET /files/download` without it. The document fetched over real HTTP from `KekropWeb.OPENAPI_DOCUMENT_PATH` lists the `content` keys of the first success response in the order the annotation names them and the `content` of the second as `application/octet-stream` alone; every entry has `schema` `type: string` and `format: binary`, no `application/json` content appears on either, and `components.schemas` holds no `DownloadFile`.
