### WEB-HANDLER-GROUPS-1 — GroupImplementationGenerator populates an already-created class into the full implementation of one group interface
- **kind:** info
- **depends:** WEB-HANDLER-ROUTETABLE-1, WEB-HANDLER-GROUPWIRING-1

The group generator is a plain function and never itself an `org.kekrop.engine.Handler`, like the route table builder (WEB-HANDLER-ROUTETABLE-1); it follows the `KekropEntity` shape of `kekrop-database-handler`. Creating the class in a live run belongs to four handlers (WEB-HANDLER-GROUPWIRING-1). Each accepted member type is dispatched at generation time to exactly one `ValueParsers` entry point; no runtime type switch is emitted.

### WEB-HANDLER-GROUPS-2 — The implementation lives in the group interface's package and is named with the KekropImpl suffix
- **kind:** req
- **depends:** WEB-HANDLER-GROUPS-1, WEB-HANDLER-PAGEQUERY-3

`implementationQName(...)` gives `<group interface qualified name>KekropImpl`, the `<Entity>KekropAccess` and `<Entity>KekropRegistrar` convention. The generated class is public in the interface's own package, except for a library interface used directly as a route parameter (WEB-HANDLER-PAGEQUERY-3).

### WEB-HANDLER-GROUPS-3 — Group composition and key derivation are reused from RouteTableBuilder, never copied
- **kind:** info
- **depends:** WEB-HANDLER-GROUPS-1, WEB-HANDLER-BINDING-8

Group composition and key derivation are shared with the route table builder, so the same extends-chain, same-source and name-conflict resolution and the same key rule back both the build-time check and the generated code, with no second copy that could drift.

### WEB-HANDLER-GROUPS-4 — The generated constructor takes one java.util.Map of raw values, typed per source
- **kind:** req
- **depends:** WEB-HANDLER-GROUPS-1, WEB-HANDLER-GROUPS-14, WEB-GROUP-9

`@PathGroup` takes `Map<String, String>` keyed and valued as `RouteMatch.Handled.pathVariables()` produces, never re-split here; `@QueryGroup` takes `Map<String, List<String>>` with one entry per key present and every raw occurrence in request order (an absent key is absent from the map, and an empty list is reserved for `?name=`, which is one empty string); `@CookieGroup` takes `Map<String, String>`; `@HeaderGroup` takes one raw-values `Map` whose shape is stated in WEB-HANDLER-GROUPS-14. `repeated` applies to `@QueryGroup` only.

### WEB-HANDLER-GROUPS-14 — Members of one header group may read the same header name with different shapes, each parsed independently
- **kind:** req
- **depends:** WEB-HANDLER-GROUPS-1, WEB-GROUP-9, WEB-CORE-REQUEST-12, WEB-CORE-REQUEST-13, WEB-CORE-REQUEST-14

The raw-values `Map` of a `@HeaderGroup` never ties a header name to one member shape: any number of members of one group may read the same header name with different shapes (for example a `String` member and a `List<T>` member on `Accept-Language`), and each gets its value as if it were the only reader. A `String` member gets the whole header value (WEB-CORE-REQUEST-12); a `List<T>` member gets the items of `KekropWebRequest.headers(name)` in arrival order (item rules: WEB-CORE-REQUEST-13, WEB-CORE-REQUEST-14). The members are parsed independently, so no member's value is read, cast or overwritten through another's. A header absent from the request is absent for every member, and the absent and nullability rules are unchanged. The HTTP dispatcher and the WebSocket connect binding behave alike.

### WEB-HANDLER-GROUPS-15 — The header raw map is Map<String, Object>: a String member reads the entry "<Name>", a List<T> member the entry "<Name>[]"
- **kind:** info
- **depends:** WEB-HANDLER-GROUPS-14, WEB-HANDLER-GROUPS-7

The `@HeaderGroup` map is `Map<String, Object>` keyed by the Kebab-Case header name. A `String` member's entry is under `<Name>` and holds the whole `header(name)` string, written only when the header is present. A `List<T>` member's entry is under `<Name>[]` and holds the `List<String>` of `headers(name)`, written only when that list is non-empty; an absent entry means an empty list (WEB-HANDLER-GROUPS-7). The suffix `[]` cannot collide with a header name, because an HTTP token never contains it, so both entries of one header coexist. The dispatcher and the connect-time code write the same keys. Query, path and cookie maps are unchanged.

### WEB-HANDLER-GROUPS-5 — A header is looked up by a plain Map.get on the Kebab-Case key, so the caller supplies a case-insensitive map
- **kind:** req
- **depends:** WEB-HANDLER-GROUPS-4, WEB-HANDLER-BINDING-8

The generated accessor does `Map.get(key)` and no scan. HTTP matches header names case-insensitively, so the caller (the HTTP dispatcher and the connect-time code) must hand over a case-insensitively keyed map, for example `new TreeMap<>(String.CASE_INSENSITIVE_ORDER)`. With such a map, `x-request-id` is found for the member `xRequestId`.

### WEB-HANDLER-GROUPS-7 — A repeated query member and a List header member resolve to an empty list when their key is absent, whatever their nullability or default
- **kind:** req
- **depends:** WEB-HANDLER-GROUPS-4, WEB-GROUP-9

An absent key of a `List<T>` member yields an empty list: no throw and no `null`, even with a stray `@Nullable`. The same holds for an absent header of a `@HeaderGroup` `List<T>` member. A `@Query(def = ...)` on a repeated member is ignored, because no single scalar default applies to a possibly-many-valued key and "absent already means empty" is the least surprising reading of that combination.

### WEB-HANDLER-GROUPS-8 — A @Query default is a build-time constant and nothing is parsed per request
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-5, WEB-HANDLER-ENUMCODE-1

`int`, `long`, `boolean` and `String` defaults are embedded as real literals computed once at generation time. `BigDecimal`, `LocalDate`, `Instant` and enum defaults have no Java literal form: each gets a `private static final` field set once in a static initializer from the already-validated text; an enum default is resolved to the constant whose code equals the text (WEB-HANDLER-ENUMCODE-1), so the Java name of a constant whose code differs never resolves. Either way a request parses no default.

### WEB-HANDLER-GROUPS-9 — An enum default is validated at build time against the codes of the enum's constants
- **kind:** req
- **depends:** WEB-HANDLER-GROUPS-8, WEB-HANDLER-ENUMCODE-1

Every other default is proven parsable by `validateParsableDefault`; an enum default has no such parse, so a typo would have surfaced as `ExceptionInInitializerError` on first use. The generator matches the text, case-sensitively like `ValueParsers.parseEnumByCode`, against the codes of the enum's constants (WEB-HANDLER-ENUMCODE-1) and fails with a `RouteTableException` naming the annotation, the value and the legal codes. The Java name of a constant whose code differs is refused; the Java name of a constant without `@Code` is its code and is accepted.

### WEB-HANDLER-GROUPS-13 — A call site constructing a group implementation passes an argument declared java.util.Map
- **kind:** req
- **depends:** WEB-HANDLER-GROUPS-4

The constructor descriptor is `(Ljava/util/Map;)V`. `kekrop-bytecode` derives an `invokespecial` descriptor from the declared type of the argument expression, so `DispatcherGenerator.buildGroupArgument` and `SocketDispatcherGenerator.buildGroupConstructionExpr` declare their raw-map local as `java.util.Map`, never `java.util.HashMap`: the generated constructor is not narrowed to a concrete class, which would pin it into a published generated contract.
