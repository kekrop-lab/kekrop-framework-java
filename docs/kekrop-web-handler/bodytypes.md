### WEB-HANDLER-BODYTYPES-1 — A request body that reaches a JDK type the mapper can never read fails the build
- **kind:** req
- **depends:** WEB-CORE-JSON-1, WEB-CORE-JSON-6, WEB-HANDLER-BODYTYPES-3, WEB-HANDLER-BODYTYPES-4, WEB-HANDLER-BODYTYPES-5

The build fails when the walk of WEB-HANDLER-BODYTYPES-3 over a checked request body (WEB-HANDLER-BODYTYPES-5) reaches one of these types: `java.time.LocalDateTime`, `LocalTime`, `OffsetDateTime`, `OffsetTime`, `ZonedDateTime`, `Year`, `YearMonth`, `MonthDay`, `Duration`, `Period`, `ZoneId` and `ZoneOffset`. The mapper reads none of them from a JSON string, number, boolean, array or object (WEB-CORE-JSON-6). The list is closed. `java.time.LocalDate`, `Instant`, the enums `DayOfWeek` and `Month`, `java.util.UUID` and any type not on the list are not refused. It is a failure and not a warning.

### WEB-HANDLER-BODYTYPES-2 — The failure names the binding, the path of the component, its type, the reason and what to use instead
- **kind:** req
- **depends:** WEB-HANDLER-BODYTYPES-1, WEB-HANDLER-BODYTYPES-6, WEB-HANDLER-CLASSES-2

The failure is a `RouteTableException`. Its message names what binds the body: the controller class and method of a route, the socket class and method of an `@OnMessage` callback, or the interceptor class. It names the path of the component from the body root, in Java member names joined by dots, such as `order.items.createdAt`; a list, array, collection or `Map` step, a union variant and a `PatchField` add no segment. A type that no member holds (the body type itself, or an element or value directly under it) has no path. It names the qualified name of the refused type, the reason (the mapper can never read it, or for a response (WEB-HANDLER-BODYTYPES-6) never write it) and the types to use instead: `java.time.Instant`, `java.time.LocalDate` or `String`.

### WEB-HANDLER-BODYTYPES-3 — The walk for refused types covers everything a body holds, at any depth
- **kind:** req
- **depends:** WEB-HANDLER-BODYVALIDATION-3, WEB-HANDLER-BODYVALIDATION-10, WEB-HANDLER-BODYTYPES-4, WEB-HANDLER-BODYTYPES-12

The walk starts at the body type itself and covers what the body check descends into (WEB-HANDLER-BODYVALIDATION-3): members of records and plain classes, `List` elements, the records of every `@Variants` variant, `PatchField<T>` as `T`, and substituted type arguments. A member of a plain class counts only under WEB-HANDLER-BODYTYPES-12. It also covers the elements of arrays and of other collections, and the values of a `Map`. A self-referencing type is walked once and the build terminates; a growing generic type keeps the refusal of WEB-HANDLER-BODYVALIDATION-10. A `@Nullable` member, although JSON `null` would bind it, is judged like any other. The walk does not look into the internals of another JDK type.

### WEB-HANDLER-BODYTYPES-4 — A member the mapper does not bind, or binds in a form of its own, is not judged
- **kind:** req
- **depends:** WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-MULTIPART-4, WEB-HANDLER-BODYTYPES-5, WEB-HANDLER-BODYTYPES-13

In a request and a response alike these are not judged: a `@JsonIgnore`d or `@JsonBackReference` member; a `@JsonIgnoreType` type; a member whose `@JsonProperty(access)` allows the other direction only; a name hidden by `@JsonIgnoreProperties` or `@JsonIncludeProperties` on the class, or on the holding member (in a request only for a held plain class, since the mapper fails on a record); a member with its own `@JsonDeserialize` (request) or `@JsonSerialize` (response); a member or class with a `@JacksonAnnotationsInside` annotation; a DTO the body check cannot model (WEB-HANDLER-BODYVALIDATION-9), with all below. Class and accessor annotations inherited from a superclass or interface count. `@JsonFormat` exempts nothing. A multipart body keeps WEB-HANDLER-MULTIPART-4. The build never refuses a body Jackson reads, but for the limits of WEB-HANDLER-BODYTYPES-13.

### WEB-HANDLER-BODYTYPES-5 — The request walk covers a route body, an interceptor's before body and a socket message
- **kind:** req
- **depends:** WEB-HANDLER-BODYVALIDATION-7, WEB-HANDLER-SOCKET-9, WEB-HANDLER-BODYTYPES-3

The request refusal applies to the `@Body` of a route, to the `@Body` of an interceptor's `before(...)` (WEB-HANDLER-BODYVALIDATION-7) and to the message DTO of an `@OnMessage` callback (WEB-HANDLER-SOCKET-9).

### WEB-HANDLER-BODYTYPES-6 — A declared response body that reaches a JDK type the mapper can never write fails the build
- **kind:** req
- **depends:** WEB-CORE-JSON-2, WEB-CORE-JSON-6, WEB-HANDLER-BODYTYPES-2, WEB-HANDLER-BODYTYPES-3, WEB-HANDLER-BODYTYPES-7, WEB-HANDLER-OUTCOME-1, WEB-HANDLER-OUTCOME-3, WEB-HANDLER-OUTCOME-4

The declared response body types of a route (the return type, the type a `Response` carries, the success type of an `Outcome` and each refusal record of its refusal set, WEB-HANDLER-OUTCOME-1) are walked by WEB-HANDLER-BODYTYPES-3; in a refusal record the path starts at its components. The build fails, by WEB-HANDLER-BODYTYPES-2, when one reaches `java.time.LocalDateTime`, `LocalTime`, `OffsetDateTime`, `OffsetTime`, `ZonedDateTime`, `Year`, `YearMonth`, `MonthDay`, `Duration`, `Period`, `ZoneId` or `ZoneOffset`: the mapper writes none of them. The list is closed. `java.util.UUID` is written as text and is allowed, as are `LocalDate`, `Instant`, `DayOfWeek` and `Month`.

### WEB-HANDLER-BODYTYPES-7 — A response is also not judged where a class writes itself
- **kind:** req
- **depends:** WEB-HANDLER-BODYTYPES-4, WEB-HANDLER-BODYTYPES-6, WEB-HANDLER-OUTCOME-1, WEB-HANDLER-OUTCOME-18

Beyond WEB-HANDLER-BODYTYPES-4, a response is not judged in these places. A class that writes itself, through a class-level `@JsonSerialize` or a `@JsonValue`, its own or inherited, a `@Variants` interface included, with everything below it. `@JsonValue(false)` is switched off and does not count: for one method the first annotation found decides (the class, then its interfaces depth first, then the superclass), and a `@JsonValue` that stays on for another method still counts. A member or class marked `@JsonIdentityReference`. A download response. A refusal record of a route (WEB-HANDLER-OUTCOME-1) never has the first of these exemptions: one that writes itself fails the build (WEB-HANDLER-OUTCOME-18).

### WEB-HANDLER-BODYTYPES-8 — The body check never takes a JDK class for a DTO, and such a member binds as the mapper binds it
- **kind:** req
- **depends:** WEB-CORE-JSON-26, WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-STRICTBODY-4

A class of the JDK, such as `java.util.UUID`, `URI`, `Locale`, `Currency` or `Date` (WEB-CORE-JSON-26), is never a DTO. A member, `List` element or variant member of such a class that has no type rule of its own in WEB-HANDLER-BODYVALIDATION-12 is not type-checked and not descended into: it binds as the mapper binds it. A body type that is such a class is not checked. The presence rule stays: a missing or `null` non-`@Nullable` member is `REQUIRED` (WEB-HANDLER-BODYVALIDATION-2), and so is a `null` `List` element a violation. A strict body does not fail the build on such a member.

### WEB-HANDLER-BODYTYPES-9 — A value that does not bind to a JDK value type answers 400 MALFORMED_REQUEST, never a 500
- **kind:** req
- **depends:** WEB-CORE-JSON-26, WEB-HANDLER-BODYVALIDATION-5, WEB-HANDLER-BODYVALIDATION-7, WEB-HANDLER-BODYTYPES-8

A body that passes the check but holds a value the mapper cannot bind to a member of WEB-HANDLER-BODYTYPES-8, such as `"abc"` or `""` for a `UUID`, answers `400` with `MALFORMED_REQUEST`, as any body that does not bind (WEB-HANDLER-BODYVALIDATION-5), for a route and for an interceptor's body alike. It is not an `INVALID_VALUE` entry, and the route method does not run. The check does not repeat the mapper's parsing of these types, so it cannot refuse a value the mapper reads.

### WEB-HANDLER-BODYTYPES-10 — OpenAPI and AsyncAPI describe a UUID, URI, Locale, Currency or Date as a string and no JDK class as an object of its internals
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-12, WEB-HANDLER-BODYTYPES-8

Wherever a schema holds a `java.util.UUID`, `java.net.URI`, `java.util.Locale`, `java.util.Currency` or `java.util.Date`, in a request body, a response, a refusal or a socket message, in the OpenAPI and AsyncAPI documents alike, it is a schema of type `string`. No `components.schemas` entry is emitted for it. No other JDK class is described as an object with the fields of the JDK class either. A JDK type that has its own mapping (WEB-HANDLER-OPENAPI-12) keeps it.

### WEB-HANDLER-BODYTYPES-11 — A socket message follows the same rule for JDK classes, and a value that does not bind sends the unparseable message frame
- **kind:** req
- **depends:** WEB-HANDLER-BODYTYPES-8, WEB-HANDLER-SOCKET-5, WEB-HANDLER-SOCKET-13

The check of an incoming socket message (WEB-HANDLER-SOCKET-13) never takes a JDK class for a DTO either: a member of WEB-HANDLER-BODYTYPES-8 binds as the mapper binds it and is required by the same presence rule. A value that does not bind to it sends the sender the error frame of an unparseable message (WEB-HANDLER-SOCKET-5), the callback does not run and the connection stays open.

### WEB-HANDLER-BODYTYPES-12 — A member of a plain class is judged only when the mapper binds it in the direction of the body
- **kind:** req
- **depends:** WEB-HANDLER-BODYTYPES-3, WEB-HANDLER-BODYVALIDATION-8

A record component is always bound. In a request, a visible setter `set<Name>` of the field alone decides, and counts only if its parameter has the field's type; without one, a visible field, or a visible getter `get<Name>` of a non-`transient` field, binds the member. In a response, a visible getter alone decides, and counts only if it returns the field's type; without one, a visible field binds it. A `transient` field is not visible; an `is<Name>` method counts for nothing. By default a setter is visible, and a field or getter only if `public`; `@JsonAutoDetect` on the class, or inherited by it, changes this. `@JsonProperty`, `@JsonFormat`, `@JsonView`, and `@JsonSetter` (request) or `@JsonGetter` (response) make a member a property whatever its visibility.

### WEB-HANDLER-BODYTYPES-13 — The search for refused types does not diagnose every way a member can be bound
- **kind:** info
- **depends:** WEB-HANDLER-BODYTYPES-12, BYTECODE-OPACITY-4

Not diagnosed: a member of a plain class bound only through a constructor or an accessor of another type, a property with no field of its name, and an inherited member. Skipped whole: a member or class with a bundled annotation, a `@JsonBackReference` member and, in a response, a `@JsonIdentityReference` one. Mix-ins and a `@JsonProperty` rename on an inherited accessor are not considered. Still refused although the mapper could bind it: a class with a public constructor of one `String`, judged by its members; a body hidden or replaced by `@JsonIgnore` or `@JsonValue` on an interface `default` method, which is not modelled (BYTECODE-OPACITY-4).
