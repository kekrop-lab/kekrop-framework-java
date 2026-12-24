### WEB-GROUP-1 — The four group markers are type-level, CLASS-retained marker annotations with no members
- **kind:** req

`@PathGroup`, `@QueryGroup`, `@HeaderGroup` and `@CookieGroup` each target only `TYPE`, have `RetentionPolicy.CLASS` and declare no member. Each is a pure marker naming which request source the methods of the annotated interface are read against; none carries `@KekropTrigger`.

### WEB-GROUP-2 — @Query binds a group method to a query key and its def member separates no default from an empty default
- **kind:** req

`@Query` targets only `METHOD`, has `RetentionPolicy.CLASS`, and declares `String value() default ""` (the query key; empty means derive it from the method's own name) and `String def() default NO_DEFAULT`. `NO_DEFAULT` is the constant `"\u0000"`, a sentinel distinct from the empty string so that an empty-string default stays legitimate; it adapts the `-1` sentinel of the database `Attribute` annotation to a `String` member.

### WEB-GROUP-3 — @Header binds a group method to a request header and has no default member
- **kind:** req

`@Header` targets only `METHOD`, has `RetentionPolicy.CLASS` and declares only the header-name member `value`. There is no build-time default for a header: a missing header and an empty header value are distinct client-observable facts the framework does not paper over with a compiled-in constant.

A `String` member receives the whole field value as received, never cut at a comma; a missing header and an empty one stay distinct.

### WEB-GROUP-4 — @Cookie binds a group method to an inbound cookie and is not the outbound cookie type
- **kind:** req
- **depends:** WEB-RESPONSE-7

`@Cookie` targets only `METHOD`, has `RetentionPolicy.CLASS` and declares only `String value() default ""` (the cookie name; empty means derive it from the method's own name). It is inbound only; the outbound cookie is the separate `ResponseCookie` (WEB-RESPONSE-7).

### WEB-GROUP-5 — Everything a handler receives except the body arrives as an interface group, never as a bare scalar
- **kind:** info
- **depends:** WEB-GROUP-1

The consumer declares an interface carrying one source marker (WEB-GROUP-1); `kekrop-web-handler` generates its implementation, the same shape as a `KekropEntity`. There is not one bare scalar in a route handler signature. The body is `@Body` on the parameter, not on the type.

### WEB-GROUP-6 — A group may only extend groups of its own source, and a member-name conflict between parents is a build error
- **kind:** info

Groups compose by ordinary Java `extends` (for example a shared pagination group extended by several endpoint groups), but a `@PathGroup` may only extend a `@PathGroup`, and likewise for the other sources. Java cannot catch a conflict between two extended parents because the signatures agree and only the binding differs, so the build-time handler does.

### WEB-GROUP-7 — The compiler flag -parameters is never required
- **kind:** info

A group interface's methods carry their names in the class file unconditionally, as named members and not as synthesized method parameters, so the key each method binds to is always resolvable.

### WEB-GROUP-8 — A group member other than a List is mandatory unless @Nullable or defaulted, and every violation of a request is reported together
- **kind:** info
- **depends:** WEB-CORE-PROBLEM-8, WEB-CORE-PROBLEM-11, WEB-GROUP-9

For `@Query`, `@Header` and `@Cookie` members: an ordinary (non-`@Nullable`, non-`List`) method with no default is mandatory and a missing value answers `422` with code `INVALID_PARAMETER` and a `REQUIRED` violation naming the parameter (`in: query`, `header` or `cookie`); a present value that cannot be converted to the method's return type answers `422` too (`INVALID_VALUE`, or `UNKNOWN_VALUE` for an enum). A `@Nullable` return type makes the member optional. A `List<T>` `@Query` or `@Header` member is never mandatory: its absence gives an empty list (WEB-GROUP-9). `@Query#def` is parsed at build time against the return type, so `def = "abc"` on an `int` member is a build error and the default is compiled in as a constant. The generated dispatcher and the build-time handler enforce this; the violation shapes are WEB-CORE-PROBLEM-8 to WEB-CORE-PROBLEM-11.

### WEB-GROUP-9 — A List member reads every occurrence of a repeated query key or every comma-separated header item, and unknown query keys are ignored
- **kind:** info
- **depends:** WEB-CORE-REQUEST-13, WEB-CORE-REQUEST-14

A `@Query` method returning `List<T>` reads every occurrence of the key (`ids=1&ids=2`). Comma-joined (`ids=1,2,3`) and bracket-suffixed (`ids[]=`) forms are deliberately not standards and are not read as repetition. Query parameters no method names are ignored, never an error.

A `@Header` method returning `List<T>` reads every comma-separated item of every line of the header in arrival order; an absent header gives an empty list. Each item is trimmed of surrounding whitespace, unquoted and dropped when empty, and a comma inside a quoted string does not split (WEB-CORE-REQUEST-13, WEB-CORE-REQUEST-14).

### WEB-GROUP-10 — A blank value means the key is derived from the declaring method's name
- **kind:** info
- **depends:** WEB-GROUP-2, WEB-HANDLER-BINDING-8

Deriving the key is the build-time handler's concern, not the annotations': the rules (a query key unchanged, a header in `Kebab-Case`, an explicit value overriding the derivation) are WEB-HANDLER-BINDING-8.

### WEB-GROUP-11 — An inbound cookie is always a plain String
- **kind:** info

A `@CookieGroup` method returns `String` or `@Nullable String`: cookie attributes (`Path`, `Domain`, `Max-Age`) never travel back from the client, so there is nothing else to bind. Setting an outbound cookie is an unrelated surface, `ResponseCookie` attached through `Response.cookie(...)`.

### WEB-GROUP-12 — A path group binds the template segments of the route it is used on
- **kind:** info
- **depends:** WEB-CORE-ROUTE-4, WEB-CORE-PROBLEM-9

Every method of a `@PathGroup` interface is by definition a path parameter, so no per-member annotation is needed. A path segment the group does not name is simply not reachable. The matched values come from the route table's own bindings (WEB-CORE-ROUTE-4); a path value that will not convert answers the standard `404` (WEB-CORE-PROBLEM-9), with no hint.

### WEB-GROUP-13 — There is no raw-access escape hatch of any kind, so a missing binding surfaces as a build error
- **kind:** info
- **depends:** WEB-CODEGEN-5

No request object and no map of all headers is ever exposed. Whatever a handler needs and the framework lacks must fail the build rather than be silently routed around. This is deliberate and load-bearing: an escape hatch hides the signal that the framework lacks something, especially where an agent rather than a human writes the consumer's code and would reach for the hatch instead of surfacing the gap. The only ways to step outside generation are structural: a hand-written method body, or not using the annotation for an endpoint (WEB-CODEGEN-5).

### WEB-GROUP-14 — A header List member is only for list-shaped headers, and the build does not check the header name
- **kind:** info
- **depends:** WEB-GROUP-3, WEB-GROUP-9, WEB-CORE-REQUEST-13, WEB-CORE-REQUEST-14

A `@Header` method returning `List<T>` splits at every unquoted comma without knowing the grammar of the header, and each item is trimmed of surrounding whitespace (WEB-CORE-REQUEST-13, WEB-CORE-REQUEST-14). It is therefore for list-shaped headers only (the RFC 9110 list headers such as `Accept`, `Accept-Language`, `Accept-Encoding`). On a single-value header that may contain a comma (`User-Agent`, a date) the `List` member returns fragments (`User-Agent: Mozilla/5.0 (KHTML, like Gecko)` gives `["Mozilla/5.0 (KHTML", "like Gecko)"]`); such a header is read with a `String` member, which receives the whole value (WEB-GROUP-3). The wrong choice is the consumer's, not the framework's. The framework keeps no registry of list-shaped headers: the build never rejects a `List` member by header name.
