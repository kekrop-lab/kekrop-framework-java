# `kekrop-web`: reference

The details behind the [`kekrop-web` README](README.md). Read the README first: it shows the shortest working
example and lists every annotation. This file explains each part of the feature in turn.

## Contents

1. [Routing: `@Route` and the verb annotations](#routing-route-and-the-verb-annotations)
2. [Parameter binding: groups and `@Body`](#parameter-binding-groups-and-body)
3. [Responses, status codes and errors](#responses-status-codes-and-errors)
4. [Cookies](#cookies)
5. [CORS](#cors)
6. [Multipart upload and file download](#multipart-upload-and-file-download)
7. [Interceptors](#interceptors)
8. [Idempotent routes](#idempotent-routes)
9. [WebSockets](#websockets)
10. [Generated API documentation](#generated-api-documentation)
11. [Starting the server](#starting-the-server)
12. [Settings](#settings)
13. [Readiness and metrics](#readiness-and-metrics)
14. [What is not supported](#what-is-not-supported)

---

## Routing: `@Route` and the verb annotations

`@Route` on the class is an **optional** path prefix; the seven verb annotations —
`@Get`/`@Post`/`@Put`/`@Patch`/`@Delete`/`@Options`/`@Head` — go on the methods. Every route method is
**`static`**: a controller is a routing table and is never instantiated:

```java
package org.kekrop.it.web;

import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Get;
import org.kekrop.web.KekropNotFoundException;
import org.kekrop.web.Post;
import org.kekrop.web.Response;
import org.kekrop.web.ResponseCookie;
import org.kekrop.web.Route;
import org.kekrop.web.Status;

@Route("/items")
public final class ItemController {

    private ItemController() {
    }

    @Get("/{id}")
    public static @NotNull Item get(@NotNull IdPath id) throws KekropNotFoundException {
        long value = id.id();
        if (value == 0) {
            throw new KekropNotFoundException("No item with id " + value + ".");
        }
        return new Item(value, "item-" + value);
    }

    @Get
    public static @NotNull List<Item> list(@NotNull ItemQuery query) {
        String suffix = query.filter() == null ? "" : "-" + query.filter();
        return List.of(new Item(1, "item-1" + suffix), new Item(2, "item-2" + suffix))
                .subList(0, query.limit() < 2 ? 1 : 2);
    }

    @Post
    @Status(201)
    public static @NotNull Response<Item> create(@NotNull @Body ItemRequest body) {
        Item created = new Item(42, body.name());
        return Response.of(created)
                .header("X-Created-Id", String.valueOf(created.id()))
                .cookie(ResponseCookie.builder("session", "created-42").build());
    }
}
```

`Item` and `ItemRequest` are plain Java types. `IdPath` and `ItemQuery` are parameter groups, shown next.

Every check on the route table is resolved **at build time**: joining a class prefix with a method path
is normalized (a trailing slash is not significant, paths are case-sensitive), a duplicate path+verb is
a build error, a concrete path segment always beats a template one, and a template (`{name}`) occupies a
whole segment — there is no regex or wildcard matching. `HEAD` is served automatically from `GET`, and
`OPTIONS`/`405` are generated from the route table — a consumer never writes either by hand unless a
route genuinely needs its own. The **whole route table is printed into the build log**, verb by verb —
no route is ever invisible. The handler prints it once, at the end of the build run, after it has also
checked that no two controllers of the module declare the same verb and path.

## Parameter binding: groups and `@Body`

Everything that is not the request body arrives as an **interface group**, never a bare scalar
parameter. You declare the interface and the build generates the implementation. **Four separate files** (each a public top-level type, so each needs its own
file in real code), shown together here with their imports omitted for brevity:

```java
@PathGroup
public interface IdPath {
    long id();
}

@QueryGroup
public interface ItemQuery {
    @Query(def = "10")
    int limit();

    @Query
    @Nullable String filter();
}

@HeaderGroup
public interface EchoHeaders {
    @Header("X-Echo")
    @Nullable String echo();
}

@CookieGroup
public interface EchoCookies {
    @Cookie("session")
    @Nullable String session();
}
```

* **Closed type set**, shared with `database-controller`'s own logical types: `String`,
  `int`/`Integer`, `long`/`Long`, `boolean`/`Boolean`, `BigDecimal`, `LocalDate`, `Instant`, any enum (by its `@Code`, see [Enum codes](#enum-codes-code)),
  plus `List<T>` of those for a repeated query key. `LocalDateTime` and `UUID` are deliberately excluded
  from these path, query, header and cookie values — see [What is not supported](#what-is-not-supported). A body
  follows its own rule ([Body types](#body-types)).
* **Header members.** A `String` `@Header` member receives the **whole** header value (a header sent on
  several lines is joined with `", "`), not the part before the first comma; the same holds for the
  request's `header(...)`/`contentType()` accessors. A `List<T>` `@Header` member reads every
  comma-separated item (commas inside quotes do not split), on HTTP and at WebSocket connect, and the
  generated OpenAPI document declares it as an array parameter. Use `List<T>` only for list-shaped
  headers (`Accept`, `Accept-Language`, `Accept-Encoding`): on a header whose single value may contain
  a comma (`User-Agent`, a date) it returns fragments, and the build does not check the header name. A
  `String` and a `List<T>` member may read the same header.
* **`@Query(def = "...")` is a genuine build-time default**, parsed once at generation time — never
  parsed per request.
* A group's own methods carry their names in the class file unconditionally, which is exactly why the
  `-parameters` compiler flag is never required for this feature.
* Groups compose by ordinary Java `extends`; a group may only extend groups of the **same** source, and
  a name conflict between two parents is a build error.
* **`PageQuery`** (`org.kekrop.web`) is a ready-made `@QueryGroup` for page-based pagination —
  `page()` (0-based, default `0`) and `size()` (default `25`). Use it directly as a route parameter's
  type, or `extends` it from your own group to add further query members (e.g.
  `interface UserListQuery extends PageQuery { @Query @Nullable String login(); }`). The framework
  checks only `page >= 0` and `1 <= size <= web.page-size-max` (a `kekrop-web-core` setting, default
  `100`), answered `422 INVALID_PARAMETER` (an `OUT_OF_RANGE` entry per offending field, in the same
response as any other violation of the request); everything else is your own check.
* **The request body is `@Body` on the parameter**, never a type-level marker — the body's own Java type
  is the consumer's model leading its own life, so the marker belongs on the parameter, not the type.
  Whether a `@Body` type is bound as JSON or `multipart/form-data` is decided by the type's own shape
  ([Multipart](#multipart-upload-and-file-download)).
* **A `List<E>` body binds every element as `E`**: a plain DTO, a tagged union, a parameterised class such as
  `Wrapper<Item>`, an array, or a wildcard read by its upper bound; the elements are typed values, never
  maps. A type the build cannot express (a type variable, an array of a parameterised type) fails the build;
  only a raw `List` is bound erased, its elements as maps.
* **A non-multipart request body is capped in size**, `web.max-body-size-bytes` ([Settings](#settings), default 1 MiB) —
  a declared `Content-Length` above the limit is refused before the body is read, an undeclared
  (chunked) body is cut the instant it crosses the limit, both answered `413`/`CONTENT_TOO_LARGE`.
  **`@MaxBodySize(bytes)`** on a route handler method overrides that global default for that one route
  only, larger or smaller — must be strictly positive, enforced at build time. It does not apply to a
  multipart route, which keeps its own per-file/per-request upload limits ([Multipart](#multipart-upload-and-file-download)) instead — a
  `@MaxBodySize` on a multipart route fails the build.
* **`@ClientIp String` binds the request's client address** — by default (an empty `web.trusted-proxies`,
  `kekrop-web-core`'s own config, unset) this is always the socket peer address, the same value as before trusted-proxy resolution existed. Once `web.trusted-proxies` names one or more trusted proxy IPs/CIDRs, a request whose
  socket peer is trusted resolves this instead from the `Forwarded`/`X-Forwarded-For` header, walked
  right to left skipping trusted hops, and falls back to the socket peer on an untrusted peer or an
  unparseable header. **Naming a peer that does not itself overwrite the forwarding header before
  forwarding a request lets any client behind it spoof its own `@ClientIp` value** — only configure a
  proxy address known to do that. The annotation's own contract is the Javadoc of `ClientIp`.
* **No raw-access escape hatch of any kind** — no request object, no map of all headers. Whatever is
  missing must surface as a build error, never be silently routed around; this is deliberate.

Binding all four sources in one request (path/query/header/cookie) — `echo`, one more method on the
same `ItemController` from [Routing](#routing-route-and-the-verb-annotations) (a method fragment, not a standalone file):

```java
@Get("/{id}/echo")
public static @NotNull EchoResult echo(@NotNull IdPath id, @NotNull ItemQuery query,
                                        @NotNull EchoHeaders headers, @NotNull EchoCookies cookies) {
    return new EchoResult(id.id(), query.filter(), query.limit(), headers.echo(), cookies.session());
}
```

### Enum codes (`@Code`)

An enum constant is bound, written and documented by its **code**: the value of `@Code` on the constant
(the annotation of the zero-dependency [`kekrop-enum-code`](../kekrop-enum-code/README.md) module), else its
Java name. An enum without any `@Code` behaves exactly as before. `kekrop-web-core` depends on
`kekrop-enum-code`, so `@Code` is already on your classpath; a domain module that declares enums but has no
web dependency adds this coordinate (with the version of your other Kekrop modules, see the
[root README](../README.md#how-to-connect)):

```xml
<dependency>
  <groupId>org.kekrop.framework</groupId>
  <artifactId>kekrop-enum-code</artifactId>
  <version>${kekrop.version}</version>
</dependency>
```

```java
public enum Skill {
    @Code("sleightOfHand") SLEIGHT_OF_HAND,
    @Code("skill.athletics") ATHLETICS,
    STEALTH
}

@QueryGroup
public interface SkillQuery {
    @Query(def = "skill.athletics") @NotNull Skill skill();   // the default is given by code
    @Query @Nullable List<Skill> more();
}
```

* **JSON.** A DTO field, record component, `List` element or top-level body holding the enum is written as
  its code and read back from it, so `{"skill":"sleightOfHand"}` binds to `SLEIGHT_OF_HAND`. In a DTO body
  (a member, a `List` element, a member of a nested DTO or of a tagged-union variant) a value that is no
  code, including the Java name of a coded constant, is a `422 INVALID_BODY` with an `UNKNOWN_VALUE` entry
  (see "Enum values of a JSON body" in [Responses](#responses-status-codes-and-errors)); the same holds for an enum without `@Code`. A body that is
  itself an enum stays a `400` for such a value.
* **A JSON number never binds an enum.** A JSON number, boolean, object or array is never read as an enum
  value, coded or not; in particular a number is no ordinal. In a DTO body it is the same `422
  INVALID_BODY` / `UNKNOWN_VALUE`; read directly with `KekropJson` it is a `KekropJsonParseException`.
* **Path, query, header, cookie.** The raw text is matched against the codes, exactly and case-sensitively,
  for a single value and for every element of a `List`. A query, header or cookie value that is no code is
  answered `422 INVALID_PARAMETER` with an `UNKNOWN_VALUE` entry whose `allowed` holds the codes in
  declaration order; the Java name of a coded constant is such a value. A path value that matches no code
  answers the standard `404`.
* **`@Example` and `@Query(def = "...")`** are checked against the codes at build time, so a default or
  example given by Java name on a coded constant fails the build.
* **Generated documents.** The schema of an enum, in OpenAPI and AsyncAPI alike (DTO members, the four
  parameter sources and socket messages), is a `string` whose `enum` list holds the codes in declaration
  order; an enum without `@Code` yields the plain Java-name list.
* **Fail-fast.** A blank code, or two constants of one enum with one code (a `@Code` value equal to the Java
  name of another, unannotated constant included), fails the build with a `RouteTableException` naming the
  enum, the constants and the code. An enum that was never checked and reaches the JSON mapper at runtime
  fails there with an unchecked exception that names the same things: a server defect, not a client error.

### Tagged unions (`@Variants` / `@Variant`)

A body, response or member that is one of several record shapes, told apart by one property, is declared as a
`sealed` interface carrying `@Variants(by = "...")` whose permitted subtypes are records carrying
`@Variant("tag")`:

```java
@Variants(by = "kind")
public sealed interface Payment permits Card, Transfer {}

@Variant("card")
public record Card(@NotNull String number) implements Payment {}

@Variant("transfer")
public record Transfer(@NotNull String iban) implements Payment {}
```

`{"kind":"card","number":"..."}` binds to `Card`.

* **Reading.** Wherever the union is the target type (a body, a field, a `List` element, a member of a
  variant, so unions nest) the property named by `by` is read wherever it stands in the object, its string is
  matched exactly and case-sensitively to a `@Variant` tag, and the other members bind to that record; the
  discriminator is not a member of the record. A payload never names a class: a property such as `@class`
  never instantiates anything.
* **Writing.** A `@Variant` record is always written with its discriminator first, whatever its declared
  type (the union or the record itself), so a value written through the union reads back to an equal record.
* **Body check.** A union value with no discriminator is a `REQUIRED` entry at `<path>.<by>`; one whose
  discriminator is not a string or matches no tag is an `UNKNOWN_VALUE` entry whose `allowed` lists the tags
  in the permits order. Both come in the one `422 INVALID_BODY`, and the check goes on into the selected
  variant.
* **Fail-fast.** The build fails with a `RouteTableException` naming the type when `@Variants` is not on a
  `sealed` interface or `by` is blank; a permitted subtype is not a record, has no `@Variant` or has a blank
  or repeated tag; a variant record has a member named like the discriminator; or one record is permitted by
  two unions.
* **Documentation.** OpenAPI (and AsyncAPI for a socket message) documents a union as `oneOf` the variant
  schemas with a `discriminator` whose `mapping` lists every tag; each variant schema holds the tag property
  as a required one-value string.

## Responses, status codes and errors

**Exactly two paths, no third.** Success: the code from `@Status(...)` on the method, else `200`, and
`204` for `void` and for `Outcome<Void, R>`. Failure: an exception, whose code comes from `@StatusCode(...)` on the exception
class — walking that class's own superclass chain, so a subclass of a ready-made exception inherits its
mapped status unless it redeclares its own. **The status is therefore always known at build time**,
which is what makes the generated documentation ([Generated API documentation](#generated-api-documentation)) complete.

Ready-made exceptions, all extending the abstract `KekropWebException` (which itself carries no
`@StatusCode`/`@ErrorCode` and is never thrown directly):

| Exception | Status | Code |
|---|---|---|
| `KekropBadRequestException` | 400 | `BAD_REQUEST` |
| `KekropUnauthorizedException` | 401 | `UNAUTHORIZED` |
| `KekropForbiddenException` | 403 | `FORBIDDEN` |
| `KekropNotFoundException` | 404 | `NOT_FOUND` |
| `KekropConflictException` | 409 | `CONFLICT` |
| `KekropTooManyRequestsException` | 429 | `TOO_MANY_REQUESTS` |

A request body that arrives slower than `web.min-request-data-rate-bytes-per-second` ([Settings](#settings)) is answered
`408` with the problem code `REQUEST_TIMEOUT` and `Connection: close`, on a JSON and on a multipart route
alike; the generated OpenAPI document declares that `408` on every route that takes a body.

The one automatic 400 left is a malformed request body (malformed JSON, malformed multipart framing),
thrown as `KekropBadRequestException`; a bound query/header/cookie value or path value that is missing or
will not convert is not a 400 — see **Bound-value validation** below. An unhandled exception with no `@StatusCode` anywhere in its hierarchy maps
to a plain `500`, logged in full server-side and never leaking its message to the client. Every error
response — automatic or from a mapped exception — is an RFC 7807 body:
`{"status":…, "title":…, "detail":…}` (`ProblemDetails`, `kekrop-web-core`). The `title` is the
standard reason phrase of the status (`Not Found`, `Unprocessable Entity`, `Too Many Requests`, ...),
`Internal Server Error` for `500`, and `Error` for a status with no standard phrase; the generated OpenAPI
document labels each declared error response with the same text.

**Machine-readable codes and violations.** `@ErrorCode("...")` on an exception class
declares its machine-readable problem code, `UPPER_SNAKE` (`[A-Z][A-Z0-9_]*`) — resolved at build time
exactly like `@StatusCode`, including the superclass-chain walk; an exception with no `@ErrorCode`
anywhere in its hierarchy falls back to a code derived from its resolved status (any `5xx` falls back to
`INTERNAL_ERROR`). `KekropWebException#errors()` returns the per-occurrence violation list — `@NotNull
List<KekropViolation>`, empty by default — for reporting several rejected fields at once (e.g. a failed
validation); a subclass supplies a non-empty one through the `KekropWebException(String message,
List<KekropViolation> errors)` constructor, or by overriding `errors()`. `KekropViolation` is the one
violation type of the framework: an immutable `{code, field, in, allowed}` record, `code` the same `UPPER_SNAKE` format
as `@ErrorCode`, `field` an optional plain member name or dot path (`"address.city"`) — never a JSON
Pointer — for a violation attributable to one member. `in` (a `ParameterSource`: `query`/`header`/`cookie`) and
`allowed` (an immutable list of strings, e.g. an enum's constants) are optional, `null` by default and omitted
from the response body when absent. `code`/`errors()` are declared here (`kekrop-web`)
and are carried by `ProblemDetails`'s own response body (`kekrop-web-core`); the
resolving-and-dispatching half (the build-time handler, the status-derived fallback) is
`kekrop-web-handler`'s own generated dispatcher.

**Bound-value validation — one contract for every value the request supplies.** Before your
route method runs, every bound `@QueryGroup`/`@HeaderGroup`/`@CookieGroup` value is checked, and **all** of
its violations are answered at once as one `422` with the problem code `INVALID_PARAMETER`; each `errors[]`
entry names the `field` and where it was read from (`in`: `query`, `header` or `cookie`):

| Violation `code` | When | Extra |
|---|---|---|
| `REQUIRED` | a mandatory value (not `@Nullable`, no default, not a `List`) is absent | |
| `INVALID_VALUE` | the value cannot be converted to its declared type (a non-numeric `int`, an unparsable date, ...) | |
| `UNKNOWN_VALUE` | an enum value is no code of the enum (see [Enum codes](#enum-codes-code)) | `allowed`: the enum's codes, in declaration order |
| `OUT_OF_RANGE` | `PageQuery`'s `page`/`size` is outside its range | |

```json
{"status":422,"title":"Unprocessable Entity","detail":"One or more request parameters are missing or invalid.",
 "code":"INVALID_PARAMETER","errors":[
   {"code":"UNKNOWN_VALUE","field":"status","in":"query","allowed":["ACTIVE","BLOCKED","DELETED"]},
   {"code":"OUT_OF_RANGE","field":"size","in":"query"}]}
```

An optional value (`@Nullable`, or `@Query(def = ...)`) that is left out is never a violation. A `List<T>` query or
header member is always optional: left out, it is an empty list, and a `def` on it is ignored. A **path**
value that cannot be converted to its declared type (an unknown enum constant included) is not a `422`: it
answers the standard `404`, with no hint of what was wrong. The `@Body` has its own check (below) — a
malformed JSON body or malformed multipart framing stays a `400`. The generated OpenAPI document declares
the `422` (code `INVALID_PARAMETER`) wherever a route binds a query, header or cookie value. The same contract applies to a WebSocket's
connect-time values ([WebSockets](#websockets)).

**Required members of a JSON body.** A non-multipart `@Body` of a DTO (a record or a plain class) or a
`List` is checked on its parsed JSON, recursively, before it is bound and after the parameter checks have
passed clean (so `INVALID_BODY` is never mixed with `INVALID_PARAMETER`). A member is required unless it is
`@Nullable` (for a record, read from the component's accessor) — the same rule that fills `required` in the
generated OpenAPI schema. A member that is absent, or present as an explicit JSON `null`, is a violation,
and so is a primitive member that is absent. Every violation is answered at once as one `422` with the
problem code `INVALID_BODY`; each `errors[]` entry is `{"code":"REQUIRED","field":"..."}`, where `field` is
the path from the body root (`name`, `address.city`, `items.2.name`; a list index is zero-based), with no
`in`:

```json
{"status":422,"title":"Unprocessable Entity","detail":"The request body failed validation.",
 "code":"INVALID_BODY","errors":[
   {"code":"REQUIRED","field":"email"},
   {"code":"REQUIRED","field":"items.1.name"}]}
```

* Declare an optional body member `@Nullable`: a body lacking any other member is rejected instead of
  reaching your route.
* A `@Body` bound by an interceptor's `before(...)` is checked by the same rules, at that interceptor's own
  stage, before `before(...)` runs.
* Members are matched by their Jackson name: `@JsonProperty`, `@JsonAlias`, the name of an
  `@JsonSetter`/`@JsonGetter`, and a class-level `@JsonNaming` that names one of Jackson's standard
  strategies; an `@JsonIgnore`d member is never checked. A violation's `field` uses the Java member name.
* **Constructor parameters.** A `@JsonProperty` with a value on a constructor parameter is a Jackson name
  too. A parameter whose name belongs to no member is a body property of its own: it is checked by the
  parameter's type and `@Nullable`, listed in the request schema, and reported by that name. A constructor
  whose parameters all have names (`@JsonProperty` or `@ConstructorProperties`) binds only those; a member
  it does not name is required only if the mapper binds it in another way. A name given through a bundled
  annotation is not seen.
* **Skipped, never a false `422`.** A DTO that uses a custom naming strategy, `@JsonUnwrapped`,
  `@JsonAnySetter`, `@JsonDeserialize`, `@JsonTypeInfo`, or a `@JsonCreator` on any constructor or static
  factory is not checked, nor is anything reachable below it; the build logs one line for each. A route
  whose body is skipped, or is a raw (untyped) `List`, never answers `INVALID_BODY` and documents no such
  code. A scalar, an absent, a malformed or a multipart body is unchanged (a body whose top-level JSON shape
  does not match its type, such as `[]` for a DTO, stays `400 MALFORMED_REQUEST`).
* The generated OpenAPI document declares the `422` with `INVALID_BODY` for a checked body, next to
  `INVALID_PARAMETER` when the route also binds a query, header or cookie value.

**Enum values of a JSON body.** The same `INVALID_BODY` check covers every enum-typed member it reaches: a
DTO field, a `List` element, a member of a nested DTO and a member of a tagged-union variant ([Parameter binding](#parameter-binding-groups-and-body)). A present
value is accepted only as a JSON string equal to a code of the enum (the names, for an enum without `@Code`).
An unknown code, the Java name of a coded constant and any value that is not a string (a number, boolean,
object or array: a number never binds as an ordinal) is an `UNKNOWN_VALUE` entry, with the member's `field`
path and `allowed` holding the codes in declaration order, no `in`; it comes in encounter order among the
`REQUIRED` entries of the one `422`, and your route does not run. Malformed JSON stays `400`:

```json
{"status":422,"title":"Unprocessable Entity","detail":"The request body failed validation.",
 "code":"INVALID_BODY","errors":[
   {"code":"UNKNOWN_VALUE","field":"skill","allowed":["sleightOfHand","skill.athletics","STEALTH"]}]}
```

**Wrong-typed and unknown members of a JSON body.** A present member is type-checked against its declared
type by the strict rules `KekropJson` reads with: a `String` takes only a JSON string, a `boolean` only
`true`/`false`, an integer type only a JSON integer in its range (a decimal such as `1.0` never binds), a
number never binds a `String`, `boolean` or `char`, a DTO or union takes a JSON object and a `List` a JSON
array. A mismatch is one `INVALID_VALUE` entry at the member's path in the one `422 INVALID_BODY`; the check does not descend into that member and your route does not run. Read
directly, `KekropJson` fails the same input with a `KekropJsonParseException`. The `detail` of an
`INVALID_BODY` is one fixed text, `The request body failed validation.`, whichever violation codes the
`errors[]` list holds.

#### Body types

**JDK value types.** A body member may be a `UUID`, `URI`, `Locale`, `Currency` or `java.util.Date`, bound as
`KekropJson` binds it and written as a JSON string; OpenAPI and AsyncAPI describe it as a `string`. A missing
member is still `REQUIRED` unless it is `@Nullable`. The check does not type-check these members: a value that
cannot be read (`"abc"` for a `UUID`) answers `400 MALFORMED_REQUEST`, and on a socket the error frame of an
unparseable message. An empty or blank string is such a value for a `UUID`, `Currency` or `Date`. `URI` and
`Locale` also read a JSON number or boolean, and `Date` a JSON integer. No class of the JDK is checked as a DTO.

**Refused at build time.** `LocalDateTime`, `LocalTime`, `OffsetDateTime`, `OffsetTime`, `ZonedDateTime`,
`Year`, `YearMonth`, `MonthDay`, `Duration`, `Period`, `ZoneId` and `ZoneOffset` can be neither read nor written
by `KekropJson`. A body holding one, at any depth (nested members, `List`, array, collection and `Map` values,
union variants, `PatchField`), fails the build: the `@Body` of a route or an interceptor, a socket message, a
response, and each refusal record of an `Outcome`. The error names the route and the member (the rule number at
its end is left out here):

`route com.example.BookRoutes#create(): the request body holds java.time.LocalDateTime at 'items.createdAt', which the JSON mapper can never read; use java.time.Instant, java.time.LocalDate or String instead`

A response reads `the response body holds ...` and `can never write`. A member Jackson does not bind, or binds
through a serializer or deserializer of its own, is not judged: for example one hidden by `@JsonIgnore` or
`@JsonIgnoreProperties`, or a response class with a `@JsonValue`. Neither are a multipart body and a download.
`@JsonFormat` does not help. The search has limits: it does not diagnose an inherited member, or a member bound
only through a constructor or an accessor of another type. It still refuses a body that `@JsonValue` or
`@JsonIgnore` on an interface `default` method would let through.

By default a member the body type does not declare is ignored. Mark a record, a DTO class or a `@Variants`
interface `@StrictBody` to refuse it: in a body whose root, or any type above the node, carries the marker,
every JSON member the type does not bind (by the Jackson names of the rule above) is an `UNKNOWN_MEMBER`
entry, named as sent, in the same `422` (a `@Variants` discriminator property and a name listed in a
class-level `@JsonIgnoreProperties` are not unknown). There is no per-route or global switch, and the
marker does not affect responses, socket messages or the OpenAPI schemas.

```json
{"status":422,"title":"Unprocessable Entity","detail":"The request body failed validation.",
 "code":"INVALID_BODY","errors":[
   {"code":"INVALID_VALUE","field":"abilityScores.strength"},
   {"code":"UNKNOWN_MEMBER","field":"nmae"}]}
```

**Tri-state members (`PatchField<T>`).** For a `PATCH` route with JSON Merge Patch semantics, declare a
record component of the body `PatchField<T>`: `KekropJson` binds it to `PatchField.absent()` when the member
is omitted, to `PatchField.cleared()` when it is JSON `null`, and to `PatchField.of(value)` otherwise (the
value read exactly as a `T` member would be). Ask `isAbsent()`/`isCleared()`/`hasValue()`, and read `value()`
only when `hasValue()` (otherwise `IllegalStateException`). A `PatchField` member is never required, and a
present value is checked like a `T` member (a wrong type is an `INVALID_VALUE` entry). Its OpenAPI schema is
the schema of `T`, accepting `null`, and the member is not in `required`. The type is allowed only as a
record component of a DTO reached in a JSON request body; anywhere else (a response, a refusal, a socket
message, a parameter) it fails the build, and `KekropJson` refuses to write one.

**Response headers on a thrown exception — general mechanism, not a `429` special
case.** Any thrown `KekropWebException`, from a route handler method or an `Interceptor#before`, may
carry response headers: `header(name, value)` attaches one, validated immediately (fail-fast) — a value
containing `CR`/`LF` (header injection) or a name outside the RFC 7230 header-name token grammar throws
`IllegalArgumentException` right there, never silently accepted. A repeated name appends to that
header's own value list, mirroring `Response#header(String, String)`'s own rule exactly. The generated
dispatcher writes every attached header onto the error response, alongside the `ProblemDetails` body:

```java
throw new KekropTooManyRequestsException("Try again shortly.", 30); // sets Retry-After: 30 itself

throw new KekropConflictException("Duplicate slug.").header("X-Retry-Token", token); // any exception
```

`KekropTooManyRequestsException(message, retryAfter)` is the ready-made exception for `429` —
`retryAfter` (seconds, strictly positive) sets its own `Retry-After` header. An exception with no
attached header carries an empty `headers()`, exactly as it already carries an empty `errors()` — an
existing error response is unaffected.

A header set imperatively (`Response.header(...)`, `KekropWebException.header(...)`) cannot be derived by
the build, so it is declared for the generated documentation with `@ResponseHeader` ([Generated API documentation](#generated-api-documentation)).

**A route method may return `null` only when its return type is `@Nullable`**
(`org.jetbrains.annotations.Nullable`; add `org.jetbrains:annotations` to your build, `provided` scope). A
`@Nullable` return that is `null` answers `404` with an empty body, whatever `@Status` says. The build cannot
see inside your method body, so mark every return that may be `null` as `@Nullable`. The build itself insists on
the annotation only for a bare `Void` or a `Response<Void>` return.

**Response headers/cookies come from returning `Response<T>`** — body + headers/cookies only, **never**
the status (that always comes from `@Status`/`@StatusCode`, above). A concrete generic argument is
mandatory; `Response<?>`/`Response<Object>` is a build error. Returning a plain DTO stays fully
supported — `Response<T>` is opt-in, only when a route needs to set a header or cookie.

**Returning a refusal (`Outcome<T, R>`).** A route with an expected "no" answer of its own, not a failure, may
return `Outcome<T, R extends KekropRefusal>` instead of throwing: `Outcome.ok(Response.of(body))` for the success,
`Outcome.refuse(refusal)` for the refusal. A refusal is a record implementing `KekropRefusal` (one method,
`String detail()`), directly or through your own `sealed` interface whose permitted records are the closed set of
the route's refusals. Each record carries `@StatusCode` (a `4xx`) and an explicit `@ErrorCode` on its type:

```java
@StatusCode(409)
@ErrorCode("STOCK_LOW")
public record StockLow(int available) implements KekropRefusal {
    @Override public String detail() { return "Only " + available + " left"; }
}

@Post("/orders")
public static @NotNull Outcome<Order, StockLow> place(@NotNull @Body OrderRequest body) {
    return stock(body) < body.qty()
            ? Outcome.refuse(new StockLow(stock(body)))
            : Outcome.ok(Response.of(create(body)));
}
```

* **The answer.** A refusal is written as `application/problem+json`: `status`, `title`, `detail`, `code`, then one
  member per record component in declaration order (a `null` component is omitted); there is no `errors` member.
  It carries no header or cookie of the route. A success is answered exactly as a returned `Response`, except on
  an `Outcome<Void, R>` route (below).
* **No body on success.** Declare `Outcome<Void, R>` and return `Outcome.ok()`: the answer is `204` with no body
  and no `Content-Type`, whatever `@Status` says, and no `@Nullable` is needed. To send headers or cookies with
  it, return `Outcome.ok(Response...)` with a `null` body, such as
  `Outcome.ok(Response.<Void>of(null).header("X-Deleted", "1"))`. OpenAPI lists the `204` without content.
  `@ConditionalGet` on such a route fails the build.

  ```java
  @Delete("/items/{id}")
  public static @NotNull Outcome<Void, HasChildren> delete(@NotNull IdPath path) {
      int children = childrenOf(path.id());
      if (children > 0) {
          return Outcome.refuse(new HasChildren(children));
      }
      remove(path.id());
      return Outcome.ok();
  }
  ```

  Here `HasChildren` is a refusal record like `StockLow` above.
* **Reading the outcome.** `refused()` tells the two apart; `response()` or `refusal()` of the other kind throws
  `IllegalStateException`.
* **Fail-fast.** The build fails, naming the route, the type and the rule, for a refusal record without
  `@StatusCode` or with a status outside `400`..`499`; without an explicit `@ErrorCode` or with a code that is not
  `UPPER_SNAKE`; with a component named `status`, `title`, `detail`, `code` or `errors` (write `detail()` as a
  method, not a component); for a record that writes itself, through a `@JsonValue` or a class-level
  `@JsonSerialize` with `using` or `converter`, its own or inherited from an interface (the body is one member per
  component; a `@JsonSerialize` on a single component is fine, and a `@JsonValue` on an interface `default` method is
  not seen);
  for two refusals of one route with the same code, or a code the same route also
  throws; for an `R` that is neither a refusal record nor a sealed interface of records; and for an
  `@Nullable Outcome` return.
* **Documentation.** The operation lists the status of each refusal; each refusal body is one schema in
  `components.schemas`, used by `$ref`, and a status with several body shapes (two refusals, or a refusal and a
  thrown problem) gets a `oneOf`.
* **`@Idempotent`.** A refusal is stored with the key like any response and replayed unchanged on a repeat,
  without running the route again.

**Conditional GET (`@ConditionalGet`, `304 Not Modified`).** A `@Get` or `@Head` route that returns
`Response<T>`, or `Outcome<T, R>` with a body type, may be marked `@ConditionalGet` (no members). It then may
answer `304` by returning `Response.notModified(entityTag)` (from an `Outcome` route,
`Outcome.ok(Response.notModified(entityTag))`); the status is still not a free value a route picks, it is that one typed
outcome. Your route compares the request tag with its current tag with `EntityTags.matches(ifNoneMatch,
currentTag)` (`org.kekrop.web`), reading `If-None-Match` through a `@HeaderGroup` as any other header:

```java
@Get("/catalog")
@ConditionalGet
public static @NotNull Response<Catalog> catalog(@NotNull CatalogHeaders headers) {
    String tag = currentTag();                      // e.g. "\"v42\"" or "W/\"v42\"", wire form
    if (EntityTags.matches(headers.ifNoneMatch(), tag)) {
        return Response.notModified(tag);
    }
    return Response.of(loadCatalog()).header("ETag", tag);
}
```

* **The tag.** `notModified(entityTag)` and `matches(...)` need the full wire form of an RFC 9110 entity-tag,
  strong (`"a3f9"`) or weak (`W/"a3f9"`); anything else (no quotes, `W/` alone, an inner quote) throws
  `IllegalArgumentException` naming the value, even when the request header is absent.
* **The match.** `matches` is the weak comparison of RFC 9110: a comma-separated list with optional
  whitespace, `W/` ignored on both sides, `*` matches any current tag; a `null` or blank value is `false`, and a
  malformed member never matches and never throws.
* **`If-Match`.** For a precondition on an update, `EntityTags.matchesStrong(ifMatch, currentTag)` is the strong
  comparison of RFC 9110: a `W/` tag on either side matches nothing, except that `*` matches any current tag; the
  list grammar, the malformed-member rule and the current-tag check are those of `matches`. It is a helper only:
  the route decides what a failed match answers (for example a refusal, above).
* **The answer.** The generated dispatcher answers `304` with the headers and cookies of the `Response` (the
  `ETag` among them; add `Cache-Control` or `Vary` with `header(...)`), no body and no `Content-Type`. Any
  other return of the route gets the normal answer, `@Status` included. You write the `ETag` of the `200`
  yourself, as the example does.
* **Fail-fast.** `@ConditionalGet` on a method that is not `@Get` or `@Head`, or whose return type is neither
  `Response<T>` nor `Outcome<T, R>` with a body type (`Outcome<Void, R>` is not allowed), fails the build with a `RouteTableException`. Returning `Response.notModified(...)` from a
  route without `@ConditionalGet` is a defect of the route: it answers `500`, never `304`.
* **Documentation.** The OpenAPI operation of such a route lists a `304` with no content and an `ETag`
  header ([Generated API documentation](#generated-api-documentation)); any other operation lists no `304`.

## Cookies

Inbound, through a `@CookieGroup` (an inbound cookie is just a `String` — attributes never travel
back, as shown in [Parameter binding](#parameter-binding-groups-and-body)); outbound through a builder on `Response`, defaulting to `HttpOnly` + `Secure` +
`SameSite=Lax` — see `ItemController#create` in [Routing](#routing-route-and-the-verb-annotations), which sets one on a `201` response. The `Secure`
default can be relaxed for local development only, via `KekropWebConfig#secureCookiesRelaxed()`
([Settings](#settings)) — never per-cookie.

Two attributes are optional and absent by default: `path(String)` and `maxAge(Duration)` on the
`ResponseCookie` builder. `maxAge` refuses a negative or fractional-second duration at the call
(`IllegalArgumentException`); `Duration.ZERO` is legal and deletes the cookie. The runtime writes them
as `Path=` and `Max-Age=` (Jetty adds its `Expires` companion to every `Max-Age`; clients give
`Max-Age` precedence). The builder stores the path verbatim; at write time a path that is not an
RFC 6265 path-value (no leading `/`, or a `;`, whitespace, control or non-ASCII character) is refused:
the cookie is not sent and the request answers the generic `500`, exactly as for an invalid name or
value.

## CORS

Origins, credentials and preflight max-age are hand-configured (`KekropWebConfig`, [Settings](#settings)); the
**allowed verbs and headers are derived** from the route table and the declared header groups, so the
classic "added a header, forgot to update the CORS config" desync cannot happen. The default is
everything forbidden (an empty allowed-origin list); `*` together with credentials is a startup error
unless explicitly relaxed. The server **never refuses** a request over a disallowed `Origin` — it
answers normally, without any `Access-Control-*` header; CORS is a browser-side enforcement mechanism,
and this runtime's only lever is which headers it sends. To let a browser script on an allowed origin
read a response header outside the CORS safelist (`ETag`, `Retry-After`, `Location`, `X-Request-Id`...),
list it in `web.cors-exposed-headers` ([Settings](#settings)); it is sent as `Access-Control-Expose-Headers`. The default
is an empty list (nothing extra exposed); `*` and a name that is not a valid header name are refused at
startup.

## Multipart upload and file download

A `@Body` type carrying an `UploadedFile` field is bound as `multipart/form-data`; one without it is
bound as JSON — a content-type mismatch is `415`. Construction is direct (no reflection): the generator
emits `new <BodyType>()` plus one field assignment per declared field, so a bound multipart DTO needs a
no-argument constructor and mutable (non-`final`) fields — its own file, imports omitted for brevity:

```java
public final class UploadRequest {
    public @NotNull String title;
    public @NotNull UploadedFile file;
}
```

The controller — a separate file, imports included; `UploadedFile#content()` declares a checked
`IOException`, so reading it is wrapped and rethrown unchecked, exactly as the real handler does:

```java
package org.kekrop.it.web;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.DownloadFile;
import org.kekrop.web.Get;
import org.kekrop.web.Post;
import org.kekrop.web.Route;

@Route("/files")
public final class FileController {

    private FileController() {
    }

    @Post("/upload")
    public static @NotNull UploadSummary upload(@NotNull @Body UploadRequest request) {
        try {
            byte[] content = request.file.content().readAllBytes();
            return new UploadSummary(request.title, request.file.fileName(), content.length);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read the uploaded file's content.", e);
        }
    }

    @Get("/download")
    public static @NotNull DownloadFile download() {
        byte[] bytes = "the downloaded file's own content".getBytes(StandardCharsets.UTF_8);
        return DownloadFile.of("greeting.txt", "text/plain; charset=UTF-8", bytes.length,
                new ByteArrayInputStream(bytes));
    }
}
```

(`UploadSummary` is a plain record. `UploadRequest` is shown above, with
`UploadRequest` shown above with its imports omitted for brevity.)

* `UploadedFile` exposes a **stream**, never a `byte[]` — a `byte[]` would publicly promise "the whole
  file is in memory". A field the DTO does not declare `@Nullable` (including a field with **no**
  nullability annotation at all) is required; a required part the request does not supply binds `400`,
  naming the missing part.
* `DownloadFile` is also stream-based, and its content is streamed straight to the wire — never buffered
  whole in memory. A negative `size()` means "genuinely unknown": no `Content-Length` is sent and Jetty
  falls back to chunked transfer encoding.
* Both a per-file and a per-request hard size limit are enforced **while streaming**, from
  `KekropWebConfig` ([Settings](#settings)) — a single oversized file is rejected within roughly one read chunk of crossing
  its own limit, never only once the (typically larger) per-request limit is reached.
* Three distinct failures, three distinct statuses: `415` (content-type mismatch), `413` (a crossed hard
  limit), `400` (a body that does not honor the multipart framing it declared).
* Raw stream request/response bodies of any other shape are out of scope — see [What is not supported](#what-is-not-supported).

## Interceptors

The consumer declares their own **marker annotation** and their own `Interceptor<T>`; the marker's own
declaration carries `@Intercepts(TheInterceptor.class)`, naming the interceptor that serves it — never
the other way around, since the handler discovers the marker first (already present on a controller) and
must resolve the interceptor from it, not vice versa. **Three separate files** (each a public top-level
type), shown together here with their imports omitted for brevity:

```java
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.CLASS)
@Intercepts(SecuredInterceptor.class)
public @interface Secured {
}

public final class SecuredInterceptor implements Interceptor<String> {

    public @NotNull String before(@NotNull AuthHeaders headers) throws KekropUnauthorizedException {
        String authorization = headers.authorization();
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new KekropUnauthorizedException("Missing or invalid Authorization header.");
        }
        return authorization.substring("Bearer ".length());
    }
}

@Route("/secure")
public final class SecureController {

    @Get("/whoami")
    public static @NotNull WhoAmI whoami(@Secured @NotNull String user) {
        return new WhoAmI(user);
    }
}
```

(Three separate files, shown together with their imports omitted. `WhoAmI` and `AuthHeaders` are your own types: a record and a header group.)

* The marker annotation goes **on the parameter** when the handler needs the interceptor's produced
  value (as above), or on the method/class when it does not.
* One interceptor run per request, however many places its marker annotation appears on the same route.
* Ordering across several interceptors on one route is declared via `@Intercepts#after()`, resolved with
  a cycle check at build time.
* Refusal is a thrown exception — `before(...)` can declare `throws`, mapped by `@StatusCode` exactly
  like a controller method's own thrown exceptions, response headers included: `throw
  new KekropTooManyRequestsException("Slow down.", 30);` from inside `before(...)` writes `429` +
  `Retry-After: 30` exactly as it would from a controller method — the generated dispatcher runs an
  interceptor's `before(...)` inside the same `try` block as the controller call.
* The generated OpenAPI operation lists what an interceptor's `before(...)` declares in `throws`: the
  failure codes, error codes and `@ResponseHeader` headers of those exception types, by the same rules as
  the route method's own `throws` (route method's types first, then interceptors in run order). So declare
  `throws KekropTooManyRequestsException` on `before(...)` and the `429` with its `Retry-After` reaches the
  document; a throw that is not declared adds nothing. The interceptor's own parameter codes (a group's
  `422`, body codes) are not modelled.
* `Interceptor<T>` carries **no members of its own**: `before(...)`'s parameter list is discovered
  structurally, and `T` is read off the implementation's own generic signature — a design consequence of
  method bodies being opaque to this framework (a value returned from inside one cannot be read at build
  time). See `Interceptor`'s and `@Intercepts`'s own Javadoc for the full argument.
* **Deliberately excluded: an interceptor "after" stage.** Post-handler work is the consumer's own code,
  never a framework hook.

## Idempotent routes

`@Idempotent` on a route method makes a retry safe: the client sends an `Idempotency-Key` header, the
route runs once per key, and a repeat of the same request gets the stored response back instead of a
second run. A route without it is unchanged and pays nothing.

The full description, with an example, the three members of the annotation and the limits, is in the
[`kekrop-web-idempotency` README](../kekrop-web-idempotency/README.md). In short:

* The key must be a UUID of version 4. A missing key is `400` `IDEMPOTENCY_KEY_REQUIRED`, a malformed one
  `400` `INVALID_IDEMPOTENCY_KEY`. A replay carries the header `Idempotent-Replayed: true`.
* The route runs inside one joinable database transaction together with the claim of the key and the
  stored response. The store needs PostgreSQL 18, and the application must depend on `kekrop-web-idempotency`,
  otherwise the build fails naming it.
* A `DownloadFile` result on an `@Idempotent` route fails the build, and so does a multipart body unless
  `requestFingerprint = false`.

## WebSockets

WebSocket is built into the **same** feature as HTTP, on the same server/port/configuration. Connect is
an ordinary HTTP request carrying an upgrade header, so the same parameter groups from [Parameter binding](#parameter-binding-groups-and-body) (including
interceptors, [Interceptors](#interceptors)) work unchanged at connect time. Its own file, imports omitted for brevity:

```java
@Socket("/game/{id}")
public final class GameSocket {

    @OnOpen
    @ToSender
    public static @NotNull GameWelcome welcome(@NotNull IdPath id, @Secured @NotNull String player) {
        return new GameWelcome(id.id(), player);
    }

    @OnOpen
    @ToAddress
    public static @NotNull GameJoined announceJoin(@NotNull IdPath id) {
        return new GameJoined(id.id());
    }

    @OnMessage("chat")
    @ToAddress
    public static @NotNull GameChat chat(@NotNull IdPath id, @NotNull ChatMessage message) {
        return new GameChat(id.id(), message.text());
    }

    @OnClose
    @ToAddress
    public static @NotNull GameLeft leave(@NotNull IdPath id) {
        return new GameLeft(id.id());
    }
}
```

(Imports omitted. The `@Secured` interceptor from [Interceptors](#interceptors) authenticates the handshake
here too.)

* **A socket callback is `static`**, and the `@Socket` class is never instantiated. The values bound at
  connect time are kept per connection by the framework; what your application remembers about a connection
  is its own record ([Keeping and closing a connection](#keeping-and-closing-a-connection)).
* **Message dispatch is by a `type` discriminator field**, read once per message: the runtime reads it,
  selects the `@OnMessage(label)` methods carrying that label, and parses the remainder into each one's DTO
  parameter. Two `@OnMessage` methods of one `@Socket` class with the same label and the same recipient are a
  build-time error.
* **Sending is the return value plus one recipient annotation**: `@ToSender` (the connection that sent
  the message) or `@ToAddress` (every connection currently open on the same `@Socket` address); `void`
  sends nothing. At most one method per (event, recipient) pair; when both are needed for one event,
  `@ToSender` runs before `@ToAddress`.
* **There is no `Session`/`Room` type** — a handler's parameters are what arrived, interceptor results
  and, if it asks, its own connection (a `KekropSocketConnection`); there is only the address, never a
  room-scoped concept.
* **An unsolicited send** — an event born outside any message (an HTTP request, a timer, an admin
  action) — is an explicit call: `KekropWeb.address("/game/" + id).send(event)` for everyone on an address,
  `connection.send(event)` for one connection you kept.
* **Errors never close the connection.** A socket has no status codes, so a failed handler, an unknown
  `type` label and an unparseable message all send the identical shape back to the sender
  (`{"type":"error","reason":...}`), and the connection stays open. A message whose DTO misses a required
  member (checked by the same rules as a JSON body, before the callback runs; the `"type"` entry is never
  reported) gets that frame with an extra `errors` array of `{"code":"REQUIRED","field":"..."}` entries,
  one per missing member; no other error frame carries `errors`. The generated AsyncAPI error message
  summary names this case.
* **Connect-time refusal** (e.g. a failed `@Secured` check on `@OnOpen`, per [Interceptors](#interceptors)) answers the handshake
  itself with an RFC 7807 body — the socket never opens and no callback ever runs for that attempt.
* **Connect-time values follow the same validation contract as HTTP ([Parameter binding](#parameter-binding-groups-and-body)).** The query, header and cookie
  values a `@Socket` class binds — its own and a connect-time interceptor's — are checked before the
  upgrade, and every violation is answered at once as one `422` `INVALID_PARAMETER` on the handshake
  itself (`PageQuery`'s range check included, whether you take `PageQuery` directly or extend it); a path
  value that cannot be converted is the standard `404`. An interceptor's refusal still comes first, and the
  socket never opens for a refused handshake. The check is per stage: an interceptor's own parameters and
  the socket's own parameters are not reported together.
* **A CORS-style `Origin` check runs on every handshake, with no configuration needed for a same-host
  connection**: a browser applies no same-origin check to a WebSocket handshake, so this server checks it
  itself. No `Origin` header at all is allowed (a non-browser client); `Origin` naming the same host/port
  the request itself arrived on is allowed automatically; anything else falls through to the ordinary
  CORS allowed-origin list ([CORS](#cors)) — no second, socket-specific setting exists. **Accepted trade-off:** the
  same-host check compares host and port only, never the scheme — deliberately, so a same-origin socket
  still works behind a TLS-terminating reverse proxy, where this server itself sees plain HTTP even
  though the browser used `https`. This also means a plain-`http` page can open a `wss://` socket here
  with no configuration, exactly as a same-origin one would; operators should serve HSTS or force an
  `http`->`https` redirect at the network edge to close that gap.

### Keeping and closing a connection

An `@OnOpen`, `@OnMessage` or `@OnClose` method may declare a parameter of type
`org.kekrop.web.core.server.KekropSocketConnection` and gets the connection the event belongs to. The parameter
needs no annotation, may stand at any position and does not count as the message DTO; it does not appear in the
AsyncAPI document. Every callback of one connection gets the same instance. A controller method and an
interceptor cannot take it.

Keep the instance in your own collection to close it from elsewhere, for example when a user signs out (two
files, imports omitted):

```java
@Socket("/session")
public final class SessionSocket {

    private static final Map<String, Set<KekropSocketConnection>> OPEN = new ConcurrentHashMap<>();

    @OnOpen
    public static void opened(@Secured @NotNull String user, @NotNull KekropSocketConnection connection) {
        OPEN.compute(user, (key, connections) -> {
            Set<KekropSocketConnection> all = connections == null ? ConcurrentHashMap.newKeySet() : connections;
            all.add(connection);
            return all;
        });
    }

    @OnClose
    public static void closed(@Secured @NotNull String user, @NotNull KekropSocketConnection connection) {
        OPEN.computeIfPresent(user, (key, connections) -> {
            connections.remove(connection);
            return connections.isEmpty() ? null : connections;
        });
    }

    static void signOut(@NotNull String user) {
        OPEN.getOrDefault(user, Set.of())
                .forEach(connection -> connection.close(4401, "Session expired"));
    }
}

@Route("/session")
public final class SessionRoutes {

    @Delete("/current")
    public static void signOut(@Secured @NotNull String user) {
        SessionSocket.signOut(user);
    }
}
```

* **Remove the connection in `@OnClose`.** The framework does not know your collection; without the removal it
  grows for ever. `@OnClose` runs once however the connection ends, including after your own `close`.
* **`close(statusCode, reason)`** sends the code and reason to the client, after every message sent before it, and
  returns at once; call it from any thread, inside or outside a callback. The code is `1000` or from `3000` to
  `4999`, the reason takes at most 123 bytes in UTF-8; anything else throws `IllegalArgumentException`. A client
  that does not answer is cut off after 10 seconds.
* **After `close`** a `send` on the connection does nothing, the client's later messages are not delivered and
  the address no longer reaches it. So a callback that closed its own connection may still return a value: it is
  not sent to that connection (`@ToAddress` still reaches the others).
* **In `@OnClose`** the connection has ended: `close` does nothing and `send` does not throw.
* The collection lives in one process. With several instances of the application, each closes only its own
  connections.

### Keep-alive

A keep-alive makes the server send a WebSocket ping frame on every open connection of a socket and close a
connection whose client no longer answers. It is off by default; switch it on in `@Socket` (imports omitted):

```java
@Socket(value = "/ticker", pingIntervalSeconds = 20, pongTimeoutSeconds = 5, pongTimeoutCloseCode = 4000)
public final class TickerSocket {

    @OnClose
    public static void closed(@NotNull KekropSocketConnection connection) {
        // release what the application keeps for this connection
    }
}
```

| Member | Default | Meaning | Allowed |
|---|---|---|---|
| `pingIntervalSeconds` | `0` | Seconds from the opening to the first ping, and between pings. `0` means no keep-alive. | `0` or above |
| `pongTimeoutSeconds` | `10` | Seconds a ping may stay unanswered. | `1` or above |
| `pongTimeoutCloseCode` | `4408` | Status code of the close. | `1000`, or `3000` to `4999` |

A value outside the last column fails the build. Writing `pongTimeoutSeconds` or `pongTimeoutCloseCode` without a
`pingIntervalSeconds` above `0` fails it too, because it would do nothing.

* **The page needs no code.** A browser answers a ping by itself. A ping or a pong never reaches `@OnMessage`.
* **Why you need it behind a reverse proxy.** The server's writes go to the proxy and succeed although the client
  is gone, so the server may never notice. An unanswered ping shows it.
* **`@OnClose` runs** once for a connection closed this way, as for any other end.
* **A slow callback of yours is not the client's fault.** Time in which a callback of the connection runs does not
  count against `pongTimeoutSeconds`.
* **Without a keep-alive**, `web.idle-timeout-seconds` (default `30`) closes a connection on which no frame is
  received or sent for that long, with status `1001`, even if the client is still there; a frame in either
  direction starts the time again. **With a keep-alive** that setting does not close the socket's connections:
  one that answers stays open with no message at all, also when the interval is longer than the timeout.

The AsyncAPI document does not mention the keep-alive.

## Generated API documentation

The build already knows the whole contract — path, verb, parameter sources and types, return type,
success code, every reachable failure code. **OpenAPI** documents the HTTP half, **AsyncAPI** the socket
half (AsyncAPI 3.1.0: channels keyed by id plus operations, no `publish`/`subscribe`; the OpenAPI
document is 3.1.1) — both generated, both merged and (optionally) served over HTTP at runtime by `kekrop-web-core`.

Four annotations add documentation. Everything structural is already derived from the route and parameter
annotations above:

* **`@Doc("...")`** — human prose only, placed on a controller class (becomes the tag description), a
  route handler method (the operation summary), a route/group parameter, or a DTO field.
* **`@Example("...")`** — one specimen value, on a DTO field or record component only, never a whole endpoint. Build-checked
  at generation time against the field's own declared type; an unparseable value is a build error, so an
  example can never rot silently when a field's type changes.

* **`@ResponseHeader(name = "...")`** (repeatable) — documents one response header in the generated
  OpenAPI document, under `responses.<status>.headers`; optional `doc`, `type` (a scalar or an enum, as
  for a query parameter; default `String`), `required` (default `true`) and `example` (parsed against
  `type` at build time). On a route method returning `Response<T>` it documents the success response; on
  a `KekropWebException` subclass it documents the error response of that class's status, in every route
  listing it in `throws`. Documentation only: it never changes what is sent. `KekropTooManyRequestsException`
  already documents its `Retry-After` on every `429`, with no annotation needed. A declaration that
  cannot be read fails the build: on a route not returning `Response<T>`, on a class that is not a
  `KekropWebException`, on a controller class or on a method that is not a route, with a bad or duplicate
  name (`Content-Type` is not allowed), a non-scalar type or an unparseable example. An exception class
  no route lists is not refused.

* **`@DownloadType({"...", ...})`** — names the file types a route answers with, for the generated
  OpenAPI document. It goes on a route method that returns a `DownloadFile` (bare, as
  `Response<DownloadFile>` or as `Outcome<DownloadFile, R>`), and the build cannot guess the type because
  a `DownloadFile` takes its type at run time. The document then describes the answer as a binary file
  (`type: string`, `format: binary`), once for each type you list, in the order you list them, and never
  as JSON. Without the annotation the document names one type, `application/octet-stream`. Documentation
  only, like `@ResponseHeader`: the `Content-Type` really sent is the one the returned `DownloadFile`
  names, and the two are never compared, so keep them in step yourself. Each entry must be a plain
  `type/subtype` (no `; charset=...`, no `image/*`, no spaces), and the list must not be empty or repeat
  a type (ignoring case). The build fails, naming the method, on that, on a method that is not a route
  and on a route that does not return a `DownloadFile`.

  ```java
  @Get("/{id}/image")
  @DownloadType({"image/jpeg", "image/png"})
  public DownloadFile image(ImagePath path) { ... }
  ```

The generated document also declares the `408 REQUEST_TIMEOUT` answer of every route that takes a body ([Responses](#responses-status-codes-and-errors)).

**Example bodies.** When a body type holds an `@Example`, the document shows a whole example request or response
body. A required member without one gets a value made from its type, which need not satisfy your own rules (`@Size`,
`@Pattern` and the like): give such a member an `@Example`. A file part is left out, and a body for which no finite
example fits has none.

These four, like most annotations of this module, are kept in the class file only (`CLASS` retention): the
build reads them from the compiled bytecode and the running application never does. The exceptions are
`@Variants` and `@Variant`, which the JSON layer reads at run time.

**A generic-argument-carrying return type or field gets its own named schema, derived automatically —
no annotation needed.** `KekropPage<UserResponse>` (`org.kekrop.paging.KekropPage`) generates a schema named `UserResponsePage`;
`KekropPage<List<UserResponse>>` generates `UserResponseListPage`; a nested generic resolves the same
way, one level at a time. This is what makes a route returning `KekropPage<T>` ([Parameter binding](#parameter-binding-groups-and-body)'s `PageQuery`) or any
other generic DTO document correctly with no extra work.

**A JSON body DTO is documented under the names Jackson binds it by.** Its `properties`, its `required` array
and the generated `example` use the `@JsonProperty` name of a member, or else its Java name transformed by a
class-level `@JsonNaming`; a `@JsonAlias` is accepted by the check but not documented, and a `@JsonIgnore`d
member is left out. A multipart body keeps Java names. When a DTO is used both as a JSON and as a multipart
body and the two schemas differ, the multipart one is emitted under the plain key with `Multipart` appended.

**A tagged union ([Parameter binding](#parameter-binding-groups-and-body)) is a `oneOf`** of the schemas of its variants, with a `discriminator` whose `mapping`
sends every tag to its variant; a route whose body holds a union lists `INVALID_BODY` and a `422`. A
`@ConditionalGet` route lists a `304` with an `ETag` header ([Responses](#responses-status-codes-and-errors)).

At build time, `kekrop-web-handler` writes one OpenAPI fragment per (controller x verb) and one AsyncAPI
fragment per `@Socket` class into the jar's own `META-INF/kekrop/openapi/`/`META-INF/kekrop/asyncapi/`
resources — unconditionally, regardless of whether serving is turned on. At runtime, when
`KekropWebConfig#apiDocumentServedOverHttp()` is `true` (off by default — an explicit opt-in, [Settings](#settings)),
`kekrop-web-core` scans the classpath, merges every fragment of each kind into one document exactly once
at startup, and serves each one at a fixed path: `/kekrop/openapi.json` and `/kekrop/asyncapi.json`.
A duplicate channel `address` across two AsyncAPI fragments fails the merge with an
`ApiDocumentMergeException` naming both fragments. When the flag is `false`, neither path exists at all — an ordinary `404`, not merely a refusal.

## Starting the server

**Through `kekrop-lifecycle` (recommended for a multi-module application).** `kekrop-web-core` ships an
ordinary `org.kekrop.lifecycle.KekropModule` participant, `KekropWebModule`, `ServiceLoader`-discovered
the moment `kekrop-web-core` is on the classpath — no registration needed beyond depending on it.
`init()` resolves the config and builds the (not-yet-listening) server; `started()` opens the port only
once every other module's own `init()` has already succeeded, so this server never accepts a request
before the rest of the application has come up (a method body fragment; imports omitted):

```java
KekropModuleRegistry registry = KekropModuleRegistry.builder()
        // KekropWebConfig is optional here — a registry entry always wins when present, otherwise
        // KekropWebModule falls back to the shared kekrop.properties/environment config source (see Settings).
        .build();

KekropLifecycleHandle handle = KekropLifecycle.start(getClass().getClassLoader(), registry);
// ... application runs ...
handle.shutdown();   // stopping() on every module (the server stops here), then shutdown() on every module
```

See [`kekrop-lifecycle`](../kekrop-lifecycle/README.md) for the loader itself.

**Directly, with no lifecycle loader.** `KekropWeb.start(config)` returns the running instance
(`AutoCloseable`) — the same idiom `KekropDatabase.open(config)`/`close()` already uses (a method body
fragment; imports omitted):

```java
KekropWebConfig config = KekropWebConfig.builder().port(0).build();

try (KekropWeb web = KekropWeb.start(config)) {
    // ... use web ...
} // close() stops the server
```

(The builder sets only what differs from the documented defaults, and is the way to build a
`KekropWebConfig` in code: the canonical constructor stays public but gains a parameter whenever the
record gains a member, so a direct `new KekropWebConfig(...)` call breaks when a member is added.) `port` of `0` means "let the OS pick a free ephemeral port" —
the standard `ServerSocket` convention. Both the loader path and the manual path can coexist: whichever
one binds a configured port second fails loudly, naming the port and the two most likely collision
shapes, never a bare `BindException`.

## Settings

Every `KekropWebConfig` member documents its own default, so a consumer can run with **no**
`kekrop.properties` file at all. Through `KekropWebConfigLoader` (used automatically by `KekropWebModule`,
[Starting the server](#starting-the-server)), each key below is read at the `web.` prefix from `kekrop-lifecycle`'s shared config source:
environment variable (every `.` and `-` mapped to `_`, upper-cased — e.g. `web.port` &rarr; `WEB_PORT`,
`web.access-log-enabled` &rarr; `WEB_ACCESS_LOG_ENABLED`) &rarr; `kekrop.properties` &rarr; the framework
default.

**The generated example is the authoritative list of `web.*` keys.** Run `mvn kekrop:config-example`
(see the [plugin README](../kekrop-maven-plugin/README.md)) to write `target/kekrop.properties.example`. It
lists the type, default and description of every key of every Kekrop module on your classpath. The table below
is a summary.

| `kekrop.properties` key | Type | Default |
|---|---|---|
| `web.port` | int (`0`-`65535`, `0` = OS-assigned) | `8080` |
| `web.max-upload-size-per-file-bytes` | long, bytes | 10 MiB |
| `web.max-upload-size-per-request-bytes` | long, bytes (&ge; per-file) | 50 MiB |
| `web.cors-allowed-origins` | comma-separated origin list, or `*` | empty (no cross-origin allowed) |
| `web.cors-allow-credentials` | boolean | `false` |
| `web.cors-max-age-seconds` | int | `3600` |
| `web.cors-allow-wildcard-with-credentials` | boolean (SECURITY: unsafe combination errors unless set) | `false` |
| `web.secure-cookies-relaxed` | boolean (SECURITY: local-dev escape only) | `false` |
| `web.access-log-enabled` | boolean | `true` |
| `web.access-log-level` | `basic` or `detailed` (`detailed` adds the `Referer` and `User-Agent`) | `basic` |
| `web.api-document-http-enabled` | boolean (SECURITY: explicit opt-in) | `false` |
| `web.api-document-title` | text, not blank: `info.title` of the generated documents | `API` |
| `web.api-document-version` | text, not blank: `info.version` of the generated documents | `unversioned` |
| `web.cors-exposed-headers` | comma-separated header names (never `*`) | empty (no extra header exposed) |
| `web.max-body-size-bytes` | long, bytes | 1 MiB (`1048576`) |
| `web.min-request-data-rate-bytes-per-second` | long, bytes/s; `0` = no check | `1024` |
| `web.min-threads` | int, thread pool minimum | `8` |
| `web.max-threads` | int, thread pool maximum (&ge; min-threads) | `200` |
| `web.idle-timeout-seconds` | int, connector idle timeout | `30` |
| `web.max-header-size-bytes` | int, max request-header size | `8192` |
| `web.max-connections` | int, max concurrent connections; `0` = unlimited | `0` |
| `web.page-size-max` | int, `PageQuery` max `size` | `100` |
| `web.trusted-proxies` | comma-separated IPv4/IPv6 address/CIDR list | empty (no peer trusted — [Parameter binding](#parameter-binding-groups-and-body)'s `@ClientIp` always reads the socket peer address, unchanged) |

Every value-level invariant (a valid port range, a positive upload limit, a non-negative CORS max-age, no
blank origin entry, the wildcard-with-credentials guard, `min-threads <= max-threads`, every strictly-
positive member above, a non-negative `max-connections`) is enforced in `KekropWebConfig`'s own compact
constructor and names the offending value in its exception message — never left to surface later as a
Jetty/Jackson bind error.

`web.min-request-data-rate-bytes-per-second` bounds a trickled body: the rate is judged on the average
after a 1 s grace, and a slower body answers `408 REQUEST_TIMEOUT` ([Responses](#responses-status-codes-and-errors)). Two more slow-client bounds
are fixed and have no key: the request line and header block must arrive within 20 s of the first byte
(else the connection is closed with no answer), and the discard of unread content after a
`Connection: close` answer ends 30 s after it starts.

`web.max-body-size-bytes` and the five Jetty limits below it are a second line of defence
behind a reverse proxy's own limits, never assuming one is deployed in front of this server; each Jetty
limit defaults to Jetty's own current out-of-the-box value, so a consumer supplying none of them sees no
behaviour change. `web.max-body-size-bytes` governs every non-multipart request body and can be
overridden per route with `@MaxBodySize` ([Parameter binding](#parameter-binding-groups-and-body)); a multipart body is governed by
`web.max-upload-size-per-file-bytes`/`web.max-upload-size-per-request-bytes` instead ([Multipart](#multipart-upload-and-file-download)), never by
either of these. `web.max-connections` of `0` (the default) installs no connection limit at all — never
read as a limit of literal zero. A request whose header block exceeds `web.max-header-size-bytes` gets
Jetty's own `431` response, produced before this framework's routing ever runs — no `ProblemDetails`
body and no `code`.

## Readiness and metrics

Both need no wiring beyond depending on `kekrop-web-core`. To read them over HTTP add
[`kekrop-monitor`](../kekrop-monitor/README.md), which serves `GET /health/ready` and `GET /metrics` on
a separate port.

* **Readiness.** `KekropWebModule.ready()` is `true` only while the public API port is open. It is `false`
  before startup has finished, after a failed start, and from the moment shutdown begins.
* **Metrics** (through [`kekrop-metrics`](../kekrop-metrics/README.md)):

| Metric | Kind | Meaning |
|---|---|---|
| `http.server.requests` | timer, tags `method`, `route`, `status` | One per request. `route` is the matched route template, or `UNMATCHED` for a `404`. `status` is the class (`2xx` to `5xx`), never the exact code. |
| `http.server.requests.active` | gauge | Requests in flight. |
| `http.server.requests.rejected` | counter, tag `reason` (`upload-size` or `body-size`) | Requests refused for their size. |
| `ws.connections.active` | gauge | Open WebSocket connections. |
| `ws.messages.in`, `ws.messages.out` | counters | WebSocket messages received and sent. |
| `jetty.threads.size`, `.busy`, `.idle`, `.queue`, `jetty.connections.active` | gauges | Jetty thread pool and connections. |

## What is not supported

These are design boundaries, not unfinished work:

* No form-urlencoded (`application/x-www-form-urlencoded`) request bodies — only JSON and multipart.
* No raw-stream request/response body of any other shape.
* No wildcard route paths — a path template occupies a whole segment; no regex, no `*`/`**`.
* No custom HTTP verbs — the seven-verb set is closed; anything else is treated as an ordinary `404`.
* No interceptor "after" stage — post-handler work is the consumer's own code.
* No `bytes()` convenience on `UploadedFile` — its contract is stream-only, by design.
* No map of all request headers, and no other raw-access escape hatch.
* No several named examples per endpoint (`@Example` is field-level, one specimen per field).
* No documentation prose sourced from Javadoc instead of `@Doc` — structurally impossible for a
  bytecode-reading framework, not merely undesirable.
* `LocalDateTime` and `UUID` are excluded from the accepted parameter type set ([Parameter binding](#parameter-binding-groups-and-body)) — a zone-less
  wall clock has no honest place in a public API, and this framework's entity identity is always a
  `long`. A body may hold a `UUID`; a `LocalDateTime` in a body fails the build ([Body types](#body-types)).

Any of the above, if it is ever wanted, is a new feature request, not a silent addition.
