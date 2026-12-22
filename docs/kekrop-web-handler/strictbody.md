### WEB-HANDLER-STRICTBODY-1 — A body node is checked strictly when its own type or any DTO or union type above it on the path from the body root carries @StrictBody
- **kind:** req
- **depends:** WEB-BODY-13, WEB-HANDLER-BODYVALIDATION-3, WEB-HANDLER-BODYVALIDATION-7

A DTO or union node of a JSON request body, whether the `@Body` of a route or of an interceptor's `before(...)` (WEB-HANDLER-BODYVALIDATION-7), is checked strictly when its own type, or any DTO or union type above it on the path from the body root, is marked `@StrictBody` (WEB-BODY-13). A `List` passes strictness on to its elements. Strictness inherited from a marked ancestor overrides the nested type's own `@JsonIgnoreProperties(ignoreUnknown = true)`, which does not make that node tolerant. The same type reached from a body with no marked type on its path is checked tolerantly: it keeps ignoring members it does not declare. Strictness adds to the check of WEB-HANDLER-BODYVALIDATION-3 and changes none of its other rules.

### WEB-HANDLER-STRICTBODY-2 — In a strict object node every JSON member that Jackson does not bind for the type is an UNKNOWN_MEMBER entry, named as sent
- **kind:** req
- **depends:** WEB-HANDLER-STRICTBODY-1, WEB-HANDLER-BODYVALIDATION-8, WEB-CORE-VIOLATION-3, WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-CONSTRUCTORS-2

In a strict object node, each JSON member whose name is not in the name set of WEB-HANDLER-BODYVALIDATION-8 for a bound member or parameter property (WEB-HANDLER-CONSTRUCTORS-2) (`@JsonProperty`, `@JsonAlias`, `@JsonSetter` and `@JsonGetter` names, a standard `@JsonNaming` strategy) records one `UNKNOWN_MEMBER` entry (WEB-CORE-VIOLATION-3) at the node's path, with the member's JSON name as sent. A name is not unknown when it is the discriminator property of a `@Variants` union, in the variant it selects, or when a class-level `@JsonIgnoreProperties` lists it. The name of any other unbound member, or of an ignored one (WEB-HANDLER-BODYVALIDATION-8), is unknown, since it binds nothing.

### WEB-HANDLER-STRICTBODY-3 — Unknown members join the one 422 INVALID_BODY in encounter order and are bounded only by the body size limit
- **kind:** req
- **depends:** WEB-HANDLER-STRICTBODY-2, WEB-HANDLER-BODYVALIDATION-4, WEB-BODY-10

`UNKNOWN_MEMBER` entries join the other entries of the one `422` `INVALID_BODY` (WEB-HANDLER-BODYVALIDATION-4). Within a strict object node the order is: first the node's own entries for its declared members (`REQUIRED`, `UNKNOWN_VALUE`, a type entry), then its `UNKNOWN_MEMBER` entries in the order the members appear in the sent JSON, then the entries of its child nodes. The body check stays on and every other rule is unchanged: a missing required member is still `REQUIRED`, and the route does not run. The answer grows with the body and is bounded by the body size limit (WEB-BODY-10); there is no cap of its own on the number of entries.

### WEB-HANDLER-STRICTBODY-4 — Strictness reaching a type the check cannot model, a contradictory marker or a marker on a type that is not a DTO or union fails the build
- **kind:** req
- **depends:** WEB-HANDLER-STRICTBODY-1, WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-CONSTRUCTORS-2

Each of these fails the build with an error naming the route, the type and the rule: strictness reaches a DTO the check cannot model (WEB-HANDLER-BODYVALIDATION-9), and likewise a plain-class DTO with a superclass other than `java.lang.Object` or with a bound property that has no field of that name (a record is not affected). Bound without a field means: a setter; a getter returning a `Collection` or `Map` type, which Jackson fills in place; an accessor annotated `@JsonProperty`, `@JsonSetter` or `@JsonGetter`. A `@JsonIgnore`d accessor binds nothing unless another names the property with `@JsonSetter` or `@JsonGetter`. Any other getter binds nothing, and a parameter property (WEB-HANDLER-CONSTRUCTORS-2) is modelled, so it is not one. The name follows Jackson's bean naming (`setURL` is `url`). Also an error: a `@StrictBody` type that carries `@JsonIgnoreProperties(ignoreUnknown = true)`; `@StrictBody` on a type that is neither a DTO nor a `@Variants` interface, when reached as a body.

### WEB-HANDLER-STRICTBODY-5 — @StrictBody has no effect on a response, on a socket message or on the OpenAPI schemas
- **kind:** req
- **depends:** WEB-BODY-13, WEB-HANDLER-SOCKET-13, WEB-HANDLER-OPENAPI-12

`@StrictBody` has no effect on writing a response and none on the DTO of a socket message, which keeps its own check (WEB-HANDLER-SOCKET-13). The OpenAPI schemas (WEB-HANDLER-OPENAPI-12) are unchanged: they carry no `additionalProperties: false`, since one component schema serves a strict and a tolerant use of the same type.

### WEB-HANDLER-STRICTBODY-6 — A route with a strict body lists INVALID_BODY and a 422 in its failure codes and its OpenAPI
- **kind:** req
- **depends:** WEB-HANDLER-STRICTBODY-1, WEB-HANDLER-FAILURECODES-4

A route whose body is checked strictly lists `INVALID_BODY` among its failure codes and a `422` response in its OpenAPI, as any route with a checked JSON body does (WEB-HANDLER-FAILURECODES-4).
