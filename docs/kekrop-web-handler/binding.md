### WEB-HANDLER-BINDING-1 — Every route parameter is a body, a client address, an interceptor value or a resolvable group interface, and anything else fails the build
- **kind:** req
- **depends:** WEB-HANDLER-INTERCEPTORS-1, WEB-HANDLER-INTERCEPTORS-2, WEB-HANDLER-VARIANTS-7

A parameter carrying `@Body` or `@ClientIp`, a marker annotation resolving to `@Intercepts` (WEB-HANDLER-INTERCEPTORS-1), or a type that resolves to a group interface carrying exactly one of `@PathGroup`, `@QueryGroup`, `@HeaderGroup`, `@CookieGroup` is bound. Any other parameter fails the build with "the source of parameter ... cannot be determined", the message also naming `@Intercepts` as a possible cause. The interceptor-marker test is structural, not a deny-list (WEB-HANDLER-INTERCEPTORS-2).

A `List<E>` body binds each element as `E`: a plain class, a union (WEB-HANDLER-VARIANTS-7), a parameterised class type like `Wrapper<Item>`, an array, or a wildcard read by its upper bound. This holds at a route's `@Body` and at an interceptor's before method; the shared mapper reads the body by the canonical form of the declared type, and a type the build cannot express (a type variable, an array of a parameterised type) fails it. Only a raw `List` is bound erased, elements as maps.

### WEB-HANDLER-BINDING-2 — A @ClientIp parameter binds only a java.lang.String
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-1

A `@ClientIp` parameter of any other type fails the build with a `RouteTableException` naming the parameter and its type.

### WEB-HANDLER-BINDING-3 — A group may extend only groups of the same source and a conflict between its parents is a build error
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-1, WEB-GROUP-6

A group interface extending an interface that is not a resolvable group, or a group of another source, fails the build. The members of a group are composed along its `extends` chain with the same-source rule; two parents declaring the same method name fail the build with a name conflict, while a child redeclaring a parent's method is an ordinary override.

### WEB-HANDLER-BINDING-4 — A group member type must be in the accepted set, and a repeated query member or a header member may be a List of one type argument
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-3, WEB-CORE-REQUEST-13, WEB-CORE-REQUEST-14

The accepted member types are `String`, `int`/`Integer`, `long`/`Long`, `boolean`/`Boolean`, `BigDecimal`, `LocalDate`, `Instant` and any enum; a `@QueryGroup` member may also be a `List<T>` of those (a repeated key), and so may a `@HeaderGroup` member (the comma-separated items of the header, split as WEB-CORE-REQUEST-13 and WEB-CORE-REQUEST-14 state), each with exactly one type argument. Any other type, or a `List` with another number of arguments, fails the build naming the member.

### WEB-HANDLER-BINDING-5 — A @Query default that does not parse into the member type fails the build
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-4, WEB-HANDLER-GROUPS-9, WEB-GROUP-2

`@Query(def = "...")` is validated at build time by parsing the text into the member type; a failure is a `RouteTableException` ("does not parse into type"). The enum default is validated by the group generator against the codes of the enum's constants (WEB-HANDLER-GROUPS-9).

### WEB-HANDLER-BINDING-6 — The path template and the @PathGroup members of a route must name the same segments
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-3, WEB-HANDLER-SOCKET-10

A `{template}` segment with no `@PathGroup` method of the same name, and a `@PathGroup` method with no matching template segment, each fail the build, the message listing both difference sets. The check is scoped to one route. The segment names are extracted by `RouteTableBuilder.extractTemplateNames`, the one place that rule lives, which the socket check also calls (WEB-HANDLER-SOCKET-10).

### WEB-HANDLER-BINDING-7 — A route with no class prefix whose whole path is one template segment earns a warning
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-6

With no class-level `@Route` prefix, a path consisting of a single `{template}` segment is logged as a WARN ("matches exactly one path segment"): it reads as if it might match more. The build still succeeds, because a concrete route already beats a template one. A class prefix or a concrete segment suppresses the warning.

### WEB-HANDLER-BINDING-8 — The key of a group member without an explicit annotation value is derived from its name
- **kind:** req

`@PathGroup`, `@QueryGroup` and `@CookieGroup` members use the method name unchanged. `@HeaderGroup` members use Kebab-Case: the name is split on camelCase word boundaries and each word capitalized (`xRequestId` gives `X-Request-Id`). The `@Query` and `@Cookie` annotations state no snake_case transform, so none is applied.

### WEB-HANDLER-BINDING-9 — A member's key is resolved in exactly one place: the explicit annotation value, else the derived key
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-8

`RouteTableBuilder.findMemberBinding` finds the `@Query`/`@Header`/`@Cookie` annotation and `resolveMemberKey` returns its explicit value, or the derived key only when none is given. The route model, the generated accessor, the HTTP dispatcher and the socket dispatcher all call them, so the dispatcher that writes the raw map and the accessor that reads it can never use different keys.

### WEB-HANDLER-BINDING-11 — A group member's @Doc reaches its parameter at binding time and is absent when the member has none
- **kind:** req

`RouteParameter` carries a doc text read from the member itself (`owned.method()`) in `bindMember`, the same place the key is derived. A member without `@Doc` carries `null`, never an empty string. A member whose explicit key differs from its method name keeps its own `@Doc`, which is why the text is read at binding time and not reconstructed afterwards by key.

### WEB-HANDLER-BINDING-12 — The generated binding of an enum member parses by code with the codes read at build time
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-4, WEB-HANDLER-ENUMCODE-1, WEB-CORE-PARSE-10, WEB-HANDLER-VALIDATION-8

For an enum member of a path, query, header or cookie group, and for the elements of a `List` of an enum, the generated accessor calls `ValueParsers.parseEnumByCode` (single value) or `ValueParsers.parseEnumListByCode` (list form) with the enum class and the codes of its constants in declaration order (WEB-HANDLER-ENUMCODE-1), emitted into the generated class as constants at build time. A request-time parse therefore reads no annotation and does no reflection beyond WEB-CORE-PARSE-10. A value that is no code is refused as `UNKNOWN_VALUE` with the codes under `allowed` (WEB-HANDLER-VALIDATION-8), and the Java name of a constant whose code differs is such a value. An enum without any `@Code` binds by Java name.
