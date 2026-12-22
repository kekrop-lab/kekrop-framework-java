### WEB-CORE-ROUTE-1 — HttpVerb is the module's own closed set of seven verbs
- **kind:** req

`HttpVerb` is an enum of `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS` and `HEAD`. It is the module's own set, deliberately not borrowed from `kekrop-web`'s annotation surface, so the route table never imports an annotation type.

### WEB-CORE-ROUTE-2 — A path is normalized by dropping empty segments and a template is a whole segment braced around a non-empty name
- **kind:** req

Normalization splits on `/` and drops empty segments (a leading or trailing slash is optional and not significant, doubled slashes collapse) and preserves case. A segment is a template when it is at least three characters long, starts with `{` and ends with `}`; its name is the text between the braces. `{}` and anything else is a literal segment. There is no regular expression and no wildcard. `RouteTable` (registering and matching a path) and `SocketAddressTable` share this one implementation.

### WEB-CORE-ROUTE-3 — Matching prefers a literal segment to a template segment and backtracks to the template when a literal branch dead-ends
- **kind:** req

`RouteTable.match(path, verb)` walks a per-segment trie. At every depth a literal child wins over the template child, so a concrete segment always beats a template; when the literal branch fails further down, the walk falls back to the sibling template branch, at any depth. Paths stay case-sensitive. Only a node that has at least one registered verb matches; an intermediate node with only children is not a route.

### WEB-CORE-ROUTE-4 — A matched route carries the handler, the template-to-value bindings, the registered template and the body-drop and body-cap markers
- **kind:** req

`RouteMatch.Handled` is a record of `handler`, `bodyDropped`, `pathVariables`, `maxBodySizeBytes` (nullable) and `routeTemplate`. `pathVariables` maps each template name registered for this route to the raw segment value taken from the very walk that selected the route (an empty map for a route with no template); it is keyed by this route's own placeholder names. `routeTemplate` is the exact `pathPattern` string the route was registered with, never the concrete request path. `bodyDropped` is `true` only for the automatic `HEAD` entry.

### WEB-CORE-ROUTE-5 — A known path with an unregistered verb is a 405 with the declared verbs, OPTIONS is answered directly, and an unknown path is a 404
- **kind:** req

When the path matches a node but that node has no entry for the verb: `OPTIONS` yields `RouteMatch.OptionsHandled(allowedVerbs)`, any other verb `RouteMatch.MethodNotAllowed(allowedVerbs)`, both carrying the registered verbs (including the implicit `HEAD`), never a `404`. A path that matches no node yields `RouteMatch.NotFound`. A consumer's own `OPTIONS` handler makes `OPTIONS` a `Handled` match. The three non-handled outcomes carry no bindings because none names a handler to invoke.

### WEB-CORE-ROUTE-6 — The built table adds an implicit HEAD entry to every GET route that has none, sharing its handler, bindings and limits
- **kind:** req

`RouteTable.Builder#build()` registers, for every path with a `GET` entry and no `HEAD` entry, a `HEAD` entry with the same handler, the same placeholder names, the same per-route `maxBodySizeBytes` and the same `routeTemplate`, marked `bodyDropped`. A consumer's own `HEAD` registration on the same path cancels the automatic one.

### WEB-CORE-ROUTE-7 — The builder rejects a duplicate path and verb, a repeated placeholder name and a non-positive per-route body cap at registration
- **kind:** req

A second registration of the same structural path and verb is refused with `DuplicateRouteException` (two patterns with the same shape but different placeholder names are the same slot); a pattern naming the same placeholder twice (`/a/{id}/b/{id}`; the second would silently overwrite the first in a name-to-value map) with `DuplicatePathVariableException`; and a per-route `maxBodySizeBytes` that is given and not strictly positive with `KekropWebCoreException`. The runtime duplicate check is the last line of defence beside the build-time check of `kekrop-web-handler`.

### WEB-CORE-ROUTE-8 — Two verbs sharing one template slot may use different placeholder names
- **kind:** req

Bindings are tracked per `route(...)` call, so `GET /x/{a}` and `POST /x/{b}` each bind their own name.

### WEB-CORE-ROUTE-9 — allowedVerbsForPath reports the registered verbs independently of whether OPTIONS has a handler
- **kind:** req
- **depends:** WEB-CORE-CORS-8

`RouteTable#allowedVerbsForPath(path)` returns the verbs registered for the matched path including the implicit `HEAD`, the same set whether or not a consumer registered its own `OPTIONS`, and an empty set when no route matches. It exists because `match(path, OPTIONS)` cannot supply the set once a consumer registers `OPTIONS` (that returns `Handled`, which carries no allowed-verbs set), and a CORS preflight asks about the browser's follow-up request, not about the `OPTIONS` request that carries it (WEB-CORE-CORS-8).

### WEB-CORE-ROUTE-10 — The route package is generic over the handler type and imports nothing from kekrop-web or Jetty
- **kind:** req

`RouteTable<H>` and `SocketAddressTable<H>` only store and return an `H`, never invoke it, and import nothing from `kekrop-web` or Jetty. This lets a build-time annotation reader populate a table with whatever handler representation it constructs without this module depending on the annotation surface being read. The table is also free of any global state.

### WEB-CORE-ROUTE-11 — The route table is the one place that binds path variables and nothing downstream re-derives them
- **kind:** info

Matching already walks the path segment by segment, so the table already knows which raw segment belongs to which placeholder; the bindings come straight out of the same walk. Normalization rules (optional leading slash, collapsed doubles, insignificant trailing slash, case sensitivity) therefore live in one place, and a generated dispatcher or path-group implementation never re-splits the raw path against the template.

### WEB-CORE-ROUTE-13 — The socket address table matches an address without a verb and returns the canonical address with the bindings
- **kind:** req
- **depends:** WEB-CORE-ROUTE-2, WEB-CORE-ROUTE-3

`SocketAddressTable.match(path)` uses the same trie rules as `RouteTable` (WEB-CORE-ROUTE-2, WEB-CORE-ROUTE-3) with at most one handler per node: it returns `SocketMatch.Matched(handler, address, pathVariables)` or `SocketMatch.NotFound`. `address` is the canonical form of the requested path (the real value, never the registered template): `/` followed by the normalized segments joined with `/`, or `/` for none. The static `canonicalAddress(path)` computes the same value standalone, so `KekropWeb.address(...)` and a real connect agree on the registry key.

### WEB-CORE-ROUTE-14 — The socket builder rejects a second registration of an address and a repeated placeholder name
- **kind:** req

A second handler at the same structural address is refused with `DuplicateSocketAddressException`, and one pattern naming a placeholder twice with `DuplicatePathVariableException` (the route table's own exception, reused).
