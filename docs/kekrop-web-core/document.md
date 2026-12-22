### WEB-CORE-DOCUMENT-1 — ApiDocumentAssembler merges every OpenAPI or AsyncAPI fragment found on a class loader's classpath into one document
- **kind:** req
- **depends:** WEB-CORE-DOCUMENT-6, WEB-CORE-DOCUMENT-21

`ApiDocumentAssembler` assembles an OpenAPI or an AsyncAPI document from a class loader, a title and a version (the last two supplied for `info`, WEB-CORE-DOCUMENT-21). It scans for every `.json` resource under `META-INF/kekrop/openapi/` and `META-INF/kekrop/asyncapi/` respectively, in an exploded classes directory (`file:`) and in a packaged jar (`jar:`), merges them in name order and returns the serialized JSON bytes. It needs no server, so a CI step can call it directly. With no fragment the result is a valid minimal document: the specification-version member, `info` and the empty section (`{"openapi":"3.1.1","info":{...},"paths":{}}` or `{"asyncapi":"3.1.0","info":{...},"channels":{}}`, WEB-CORE-DOCUMENT-6). A classpath root with any other protocol is an `ApiDocumentMergeException`.

### WEB-CORE-DOCUMENT-2 — OpenAPI fragments merge structurally by path and verb
- **kind:** req

The merged object has `paths` (always), `tags` (only when some fragment declared one) and `components.schemas` (only when some fragment declared one). Two fragments' operations for the same path land under one path-item node keyed by verb. A duplicate path and verb (compared with the verb upper-cased) declared by two different fragments, unreachable in practice because the build-time cross-controller check already rejects it, is an `ApiDocumentMergeException` naming both fragments, never a silent overwrite.

### WEB-CORE-DOCUMENT-3 — Tags, schemas and messages collapse when identical and fail when they differ, whatever the classpath order
- **kind:** req

A tag (keyed by `name`), a `components.schemas` entry and an AsyncAPI `components.messages` entry (keyed by their key) declared in several fragments collapse silently when their content is identical (the ordinary case: the same DTO used by several routes, or the same controller's tag across its verbs) and throw an `ApiDocumentMergeException` naming the item and both fragments when the content differs, never a silent pick that would make the produced document depend on classpath ordering. A tag's `name` is the simple controller class name, derived and not structural, so two controllers in different packages can genuinely collide on it.

### WEB-CORE-DOCUMENT-4 — AsyncAPI 3.1.0 fragments merge by channel id and operation id, with the channel address unique across fragments
- **kind:** req
- **depends:** WEB-CORE-DOCUMENT-3, WEB-HANDLER-ASYNCAPI-5, WEB-CORE-DOCUMENT-21

`FragmentMerger#mergeAsyncApi` merges AsyncAPI 3.1.0 fragments (WEB-HANDLER-ASYNCAPI-5) and returns `channels` (always, keyed by channel id), `operations`, `info.tags`, and `components.schemas` and `components.messages` (each only when non-empty). A fragment has no root `tags` (WEB-HANDLER-ASYNCAPI-5): the merger collects the Tag Objects carried by the operations, de-duplicates them by `name` under WEB-CORE-DOCUMENT-3, and writes the result to `info.tags`, writing it only when some operation declared a tag; `info` also carries `title` and `version` and keeps `info.tags` (WEB-CORE-DOCUMENT-21). The merged document never has a root `tags` member. A duplicate channel `address` across two fragments is always an `ApiDocumentMergeException` naming both fragments, even when the two channels are identical, mirroring the duplicate-route rule; tag definitions, schemas and messages follow WEB-CORE-DOCUMENT-3 verbatim.

### WEB-CORE-DOCUMENT-5 — A fragment that is not valid JSON or has a wrongly typed section is an ApiDocumentMergeException naming it
- **kind:** req

A fragment that is not parseable JSON, whose top level is not an object, or whose `paths`, `channels`, `components`, `components.schemas` or `components.messages` (or a path item or channel) is not an object, fails with a message naming the fragment (and the field); a read or walk failure of the classpath does the same.

### WEB-CORE-DOCUMENT-6 — The merged OpenAPI document starts with openapi 3.1.1 and info, the merged AsyncAPI one with asyncapi 3.1.0 and info, each followed by the merged sections
- **kind:** req
- **depends:** WEB-CORE-DOCUMENT-2, WEB-CORE-DOCUMENT-4, WEB-CORE-DOCUMENT-12, WEB-CORE-DOCUMENT-16, WEB-CORE-DOCUMENT-21

The merged OpenAPI document has `"openapi": "3.1.1"` as its first member, then `info` (WEB-CORE-DOCUMENT-21), then the merged `paths`, `tags` and `components` (WEB-CORE-DOCUMENT-2). The merged AsyncAPI document has `"asyncapi": "3.1.0"` first, then `info`, then `channels`, `operations` and `components` (WEB-CORE-DOCUMENT-4). The two version strings are constants of the merge, not read from a fragment. Whatever other top-level members a fragment holds are dropped by the merge. The member order is fixed, so the served bytes stay deterministic (WEB-CORE-DOCUMENT-12, WEB-CORE-DOCUMENT-16).

### WEB-CORE-DOCUMENT-7 — components.schemas is a generic pass-through keyed by the fragment's own already-unique names
- **kind:** info
- **depends:** WEB-DOC-10

A runtime document-merge step has no class model to derive a name from, so it trusts whichever key a fragment's `components.schemas` entry carries to be the fully qualified, structurally unique name (structural uniqueness beats derived uniqueness); it only unions the maps by that key and never derives or rewrites a name. The generated documents are `$ref` based (WEB-DOC-10).

### WEB-CORE-DOCUMENT-8 — The scanner is separate from the merger so the merge algorithm has no class loader involved
- **kind:** info
- **depends:** WEB-CORE-DOCUMENT-1

The scanner enumerates the fragments on a class loader's classpath for both classpath shapes a real deployment produces (WEB-CORE-DOCUMENT-1); the merger combines already-read fragments and involves no `ClassLoader`.

### WEB-CORE-DOCUMENT-9 — The merge machinery shares one separate unconfigured mapper and not KekropJson
- **kind:** info
- **depends:** WEB-CORE-JSON-11

`FragmentMerger` and `ApiDocumentAssembler` both need generic JSON-tree access that `KekropJson` does not expose, and one shared instance (`DocumentJson`) is the right shape, not one per class. Giving `KekropJson` a tree seam instead would widen a published, DTO-facing surface for one internal non-DTO caller.

### WEB-CORE-DOCUMENT-11 — The generated documents are served over HTTP only when the one flag is on, and when it is off neither path exists
- **kind:** req

With `apiDocumentServedOverHttp` (`web.api-document-http-enabled`, default `false`) on, `KekropWeb#prepare` registers `GET /kekrop/openapi.json` (`OPENAPI_DOCUMENT_PATH`) and `GET /kekrop/asyncapi.json` (`ASYNCAPI_DOCUMENT_PATH`) into the same `RouteTable.Builder` every registrar contributes to, before `build()` closes the table, and each answers `200` with the merged document as `application/json`. With the flag off `route(...)` is never called for either, so each path is an ordinary `404` from the table, never a `403`: the safe default leaves no trace of the feature at all. There is no second flag. A consumer registering either identical path gets the ordinary `DuplicateRouteException` whichever registration runs first, never a silent shadow in either direction.

### WEB-CORE-DOCUMENT-12 — Each document is merged exactly once at prepare time and the same bytes are served on every request
- **kind:** req

The fragments are written once at build time and cannot change while the process runs, so a per-request merge would only spend cycles reproducing identical bytes. Each assembled result is captured once in the handler's closure: the class loader handed to `prepare` is asked for the fragment-root resource exactly once, and every request is served identical bytes.

### WEB-CORE-DOCUMENT-13 — A merge failure at startup is logged, does not abort startup and makes only that document's path answer 500
- **kind:** req

The `ApiDocumentMergeException` is caught where the merge runs, logged in full through `KekropLogger#warn` (naming the path and that every request answers `500` until the fragments are fixed and the application restarted), and the route is still registered; every request to it answers a plain `500` through `ProblemDetails.internalServerError()`, leaking no internal detail. The two documents fail independently: an AsyncAPI failure never disables the OpenAPI route and vice versa. The route is kept so that a broken document is an explicit `500` at a path known to exist, never a vanished `404`; the generated documentation is a convenience, so startup is not aborted.

### WEB-CORE-DOCUMENT-15 — The kekrop-prefixed first path segment keeps the reserved paths recognizable and collision-unlikely
- **kind:** info

It mirrors the convention of the classpath resource prefix (`META-INF/kekrop/openapi/` and `META-INF/kekrop/asyncapi/`) deliberately; the two are unrelated otherwise, one a classpath prefix and the other an HTTP path, and neither is derived from the other.

### WEB-CORE-DOCUMENT-16 — The finished document is written raw because re-serializing it through the DTO mapper could reshape it
- **kind:** info
- **depends:** WEB-CORE-REQUEST-5

`ApiDocumentAssembler` already returns well-formed JSON bytes; `writeJson(Object)` would re-serialize them through `KekropJson`'s differently configured mapper (the `java.time` module, `NON_NULL` inclusion) for no reason and at the risk of reshaping a document that was never a DTO. `writeRawJson` is the fifth write method and goes through the same write-once path, with no new Jetty-facing seam and no relaxation of the exactly-one-write rule.

### WEB-CORE-DOCUMENT-17 — A channel id or an operation id declared by two fragments is an ApiDocumentMergeException naming both
- **kind:** req
- **depends:** WEB-CORE-DOCUMENT-4

Channel ids are the keys of `channels` and operation ids the keys of `operations`. The same id in two different fragments is refused even when the two entries are identical, because an id names one channel or operation; the message names the id and both fragments. The check is independent of the address check of WEB-CORE-DOCUMENT-4: two channels with different ids and the same address fail on the address, two with the same id and different addresses fail on the id.

### WEB-CORE-DOCUMENT-18 — A fragment in the AsyncAPI 2.x shape is an ApiDocumentMergeException naming it and is never merged
- **kind:** req
- **depends:** WEB-CORE-DOCUMENT-4

A channel holding a `publish` or a `subscribe` member marks a 2.x-shaped fragment. `mergeAsyncApi` fails with a message naming the fragment instead of merging it, so a mismatched classpath cannot produce a document mixing two specification versions.

### WEB-CORE-DOCUMENT-19 — A fragment whose operations section is not an object is an ApiDocumentMergeException naming it
- **kind:** req
- **depends:** WEB-CORE-DOCUMENT-5, WEB-CORE-DOCUMENT-4

The wrong-typed-section rule of WEB-CORE-DOCUMENT-5 extends to the AsyncAPI 3.1.0 `operations` member and to an individual operation: a fragment whose `operations`, or one operation in it, is not an object fails with a message naming the fragment and the field.

### WEB-CORE-DOCUMENT-20 — A channel without a string address is an ApiDocumentMergeException naming the fragment
- **kind:** req
- **depends:** WEB-CORE-DOCUMENT-4, WEB-CORE-DOCUMENT-5, WEB-HANDLER-ASYNCAPI-5

Every channel of a fragment must carry an `address` that is a JSON string; a channel with no `address`, a JSON null or a non-string `address` fails with a message naming the fragment, the channel id and the field. The duplicate-address rule of WEB-CORE-DOCUMENT-4 therefore holds for every channel, and two channels with a missing address cannot bypass it. The generator always writes an address (WEB-HANDLER-ASYNCAPI-5), so the case arises only from a hand-written or damaged fragment.

### WEB-CORE-DOCUMENT-21 — Both merged documents carry the same info with title and version from the two web settings, and the AsyncAPI info also holds the operation tags
- **kind:** req
- **depends:** WEB-CORE-DOCUMENT-4, WEB-CORE-DOCUMENT-6, WEB-CORE-CONFIG-14

`info` is `{title, version}` taken from `web.api-document-title` and `web.api-document-version` (WEB-CORE-CONFIG-14), identical in the OpenAPI and the AsyncAPI document of one run. In the AsyncAPI document `info` is always present: it holds `title` and `version` and, only when some operation declared a tag, `info.tags` (WEB-CORE-DOCUMENT-4), after the two. With the settings unset the served documents carry title `API` and version `unversioned`. The merge receives both values from its caller and applies no default of its own. A fragment's own `info` is dropped (WEB-CORE-DOCUMENT-6).
