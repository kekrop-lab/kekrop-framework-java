### WEB-E2E-CONDITIONALGET-1 — The conditional-get-app sandbox is a consumer-shaped catalog whose @ConditionalGet routes compare the request tag with the current tag through the framework helper
- **kind:** info
- **depends:** WEB-E2E-MECHANISM-2, WEB-RESPONSE-16, WEB-RESPONSE-18

`conditional-get-app` has one controller with a `@Get @ConditionalGet` catalog route and a `@Head @ConditionalGet` route over the same data. Each takes a `@HeaderGroup` interface whose accessor reads the `If-None-Match` header, computes the current tag, calls the `EntityTags` comparison helper (WEB-RESPONSE-18) and returns `Response.notModified(tag)` on a match and `Response.of(body).header("ETag", tag)` otherwise. The plugin execution weaves it, and its suite starts a real `KekropWeb` and talks to it over HTTP.

### WEB-E2E-CONDITIONALGET-2 — Over HTTP the catalog route answers 200 with the body and the ETag without If-None-Match, and 304 with the ETag and no body and no Content-Type when the current tag is sent back
- **kind:** req
- **depends:** WEB-E2E-CONDITIONALGET-1, WEB-RESPONSE-17, WEB-HANDLER-DISPATCHER-15

A request with no `If-None-Match` answers `200` with the body and an `ETag` header. A request that sends that same tag back in `If-None-Match` answers `304` with an empty body, the `ETag` header present and no `Content-Type` header.

### WEB-E2E-CONDITIONALGET-3 — Over HTTP a different tag answers 200, and the star, the weak form of the tag and a list holding the tag in the middle each answer 304
- **kind:** req
- **depends:** WEB-E2E-CONDITIONALGET-1, WEB-RESPONSE-18, WEB-HANDLER-DISPATCHER-15

On the catalog route an `If-None-Match` holding a tag other than the current one answers `200` with the body. `*` answers `304`. `W/"<tag>"`, the current tag in its weak form, answers `304` (weak comparison). A comma-separated list with the current tag between two other tags answers `304`.

### WEB-E2E-CONDITIONALGET-4 — Over HTTP the @Head @ConditionalGet route answers the same statuses as the catalog route
- **kind:** req
- **depends:** WEB-E2E-CONDITIONALGET-2, WEB-E2E-CONDITIONALGET-3, WEB-HANDLER-DISPATCHER-15

On the `@Head` route a request with no `If-None-Match` and a request with a different tag answer `200`, and a request with the current tag, `*`, the weak form of the current tag and a list holding the current tag in the middle each answer `304`.

### WEB-E2E-CONDITIONALGET-5 — The OpenAPI document served by the running server lists a 304 response with no content for both @ConditionalGet routes
- **kind:** req
- **depends:** WEB-E2E-CONDITIONALGET-1, WEB-HANDLER-OPENAPI-23

In the document served by the running server, the operation of the `@Get @ConditionalGet` route and the operation of the `@Head @ConditionalGet` route each list a `304` response that has no `content`.
