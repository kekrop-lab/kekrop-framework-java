### WEB-RESPONSE-1 — A response has exactly two paths and the status is always known at build time
- **kind:** info
- **depends:** WEB-ERROR-1, WEB-DOC-9, WEB-RESPONSE-16, WEB-RESPONSE-17, WEB-OUTCOME-1, WEB-REFUSAL-2, WEB-HANDLER-OUTCOME-20

Success returns the code from `@Status`, else `200`, and `204` for a `void` method (whether or not `@Status` is present, since a `void` method has no body to carry a `200` with). A route returning `Outcome<Void, R>` does the same (WEB-HANDLER-OUTCOME-20). A `@ConditionalGet` route (WEB-RESPONSE-16) may instead return the not-modified outcome (WEB-RESPONSE-17), which answers `304`: a typed alternative on the success path, whose status is likewise known at build time. Failure is a thrown exception whose code comes from `@StatusCode` on the exception class (WEB-ERROR-1), or a refusal returned inside an `Outcome` (WEB-OUTCOME-1) whose code comes from `@StatusCode` on the refusal type (WEB-REFUSAL-2); never from `@Status`. Because all are declared statically, the generated documentation can list every code (WEB-DOC-9). The generated dispatcher implements the two paths. A route has no access to the raw response stream: its value is a `Response`, a `DownloadFile` or an `Outcome`.

### WEB-RESPONSE-2 — A null return is rejected unless the type is @Nullable, and a nullable null answers 404
- **kind:** info
- **depends:** WEB-CORE-DISPATCH-4

A route handler method may not return `null` unless its return type is `@Nullable`; `@Nullable` plus an actual `null` result maps to `404`, unconditionally and whatever `@Status` names. An unhandled exception answers `500`, logged in full, with nothing leaking into the response (WEB-CORE-DISPATCH-4).

### WEB-RESPONSE-3 — @Status is a method-level annotation with one mandatory status code
- **kind:** req

`@Status` targets only `METHOD`, has `RetentionPolicy.CLASS` and declares exactly one member, `int value()`, with no default: the success-path HTTP status.

### WEB-RESPONSE-4 — Response is a final generic carrier of body, headers and cookies with no status member
- **kind:** req
- **depends:** WEB-RESPONSE-17, WEB-OUTCOME-1

`Response<T>` is the success value of a route and the one carried by `Outcome.ok` (WEB-OUTCOME-1). It is a final class with no public constructor, created by `Response.of(body)` or, for the not-modified outcome, by `Response.notModified(entityTag)` (WEB-RESPONSE-17); it exposes `body()` (may be `null`), `headers()` and `cookies()` and declares no status member. `of(null)` is legitimate (for example `Response<Void>`). `headers()` is a map from name to value list and `cookies()` a list of `ResponseCookie`; neither accessor allows mutation.

### WEB-RESPONSE-5 — Response.header returns a new instance and a repeated header name appends a value
- **kind:** req

`header(name, value)` never mutates the receiver and returns a new `Response` with the same body and cookies; a second value under an already used name is appended to that name's value list (a name may repeat).

### WEB-RESPONSE-6 — Response.cookie returns a new instance carrying the added cookie
- **kind:** req

`cookie(cookie)` never mutates the receiver and returns a new `Response` with the same body and headers and the cookie appended to the cookie list.

### WEB-RESPONSE-7 — ResponseCookie is final and immutable and its builder defaults to HttpOnly, Secure and SameSite Lax
- **kind:** req
- **depends:** WEB-RESPONSE-12

`ResponseCookie` is built through a builder whose defaults are `httpOnly = true`, `secure = true` and `sameSite = SameSite.LAX`; once built it is immutable. Relaxing `Secure` for local development is a runtime configuration concern (WEB-RESPONSE-12), not a lowered builder default.

### WEB-RESPONSE-8 — SameSite has exactly the three values STRICT, LAX and NONE
- **kind:** req
- **depends:** WEB-RESPONSE-7

`SameSite` is an enum of `STRICT`, `LAX` and `NONE`, the values of the `Set-Cookie` `SameSite` attribute (secure by default, relaxed only by an explicit, deliberate choice).

### WEB-RESPONSE-9 — Response carries no status so that the build-time status stays single-sourced
- **kind:** info
- **depends:** WEB-RESPONSE-16, WEB-RESPONSE-17, WEB-OUTCOME-3

The status always comes from `@Status` (or the implicit `200` and `204`) on success or from `@StatusCode` on the thrown exception or on the returned refusal's type on failure, both resolved at build time; `Outcome` carries no status either (WEB-OUTCOME-3). The one exception is the not-modified outcome of a `@ConditionalGet` route (WEB-RESPONSE-16): it is a typed alternative that `Response` reports through an outcome accessor (WEB-RESPONSE-17), not a free status value, so a route still cannot choose an arbitrary status. A status field on `Response` as well would let the two disagree at runtime. For the same single-path reason the system offers no controller base class with `setHeader(...)`: it would need thread-bound hidden state, which breaks silently when work moves to another thread.

### WEB-RESPONSE-12 — Cookies come in through a group and go out through the builder, and Secure relaxation is configuration
- **kind:** info
- **depends:** WEB-CORE-DISPATCH-12, WEB-GROUP-11

An inbound cookie is just a `String` (WEB-GROUP-11). An outbound cookie is built with `ResponseCookie` and attached through `Response.cookie(...)`. The runtime writes it with `Secure` unless the cookie was built without it or the server runs with `web.secure-cookies-relaxed`, a flag for local development only (WEB-CORE-DISPATCH-12).

### WEB-RESPONSE-13 — A response cookie with an invalid name, value or path is refused when the response is written and is never sent
- **kind:** req
- **depends:** WEB-RESPONSE-7, WEB-RESPONSE-12, WEB-CORE-DISPATCH-4, WEB-CORE-DISPATCH-12, WEB-CORE-DISPATCH-16

`ResponseCookie.builder(...)` and `build()` validate neither the name nor the value. The check is made by the server (Jetty 12) when the response is written: a name that is empty or not an RFC 2616 token (whitespace, `;`, `=`, CR or LF), or a value outside the RFC 6265 cookie-value syntax (whitespace, `;`, `\`, an inner `"`, a control character such as CR or LF, a non-ASCII character), is refused; so is a present path (WEB-CORE-DISPATCH-16). The cookie is then not sent: the response carries no `Set-Cookie` header for it and the request answers the generic `500` of WEB-CORE-DISPATCH-4, logged in full. A value wrapped in double quotes and a value containing `,` are accepted. A caller must not pass client-controlled text as a name or value without encoding it first.

### WEB-RESPONSE-14 — ResponseCookie path is optional, absent by default and stored verbatim
- **kind:** req
- **depends:** WEB-RESPONSE-7, WEB-RESPONSE-13

`ResponseCookie.Builder.path(String path)` sets the cookie path and `ResponseCookie.path()` returns it. The path is absent by default: a cookie built without it has no path, and `path()` returns `null` (the `@Nullable` return that `kekrop-web` uses for an absent optional value). The builder stores the given path verbatim and does not validate its characters; the check belongs to the server when the response is written (WEB-RESPONSE-13). A `null` argument is refused like every other `@NotNull` parameter of this API.

### WEB-RESPONSE-15 — ResponseCookie maxAge is optional, absent by default and a negative or fractional-second duration is refused at the call
- **kind:** req
- **depends:** WEB-RESPONSE-7, WEB-RESPONSE-14

`ResponseCookie.Builder.maxAge(java.time.Duration maxAge)` sets the cookie lifetime and `ResponseCookie.maxAge()` returns it. The lifetime is absent by default (a session cookie): a cookie built without it has no maxAge, and `maxAge()` returns `null`. `Duration.ZERO` is legal (it deletes the cookie). `maxAge(...)` throws `IllegalArgumentException` for a negative duration and for a duration with a non-zero fractional-second part, so no `ResponseCookie` can hold either; this keeps the `Max-Age=<seconds>` wire value always exactly the stored duration, never a silent truncation that could turn a short positive age into a deletion. A `null` argument is refused like every other `@NotNull` parameter of this API.

### WEB-RESPONSE-16 — @ConditionalGet declares that a route may answer 304 Not Modified
- **kind:** req
- **depends:** WEB-STRUCTURE-4, WEB-RESPONSE-17

`@ConditionalGet` targets only `METHOD`, has `RetentionPolicy.CLASS` (WEB-STRUCTURE-4) and declares no members. It states that the route may answer `304 Not Modified`, which the route does at run time by returning `Response.notModified(entityTag)` (WEB-RESPONSE-17). Where the annotation is legal and what the generated code does with it belong to `kekrop-web-handler`, not to this module.

### WEB-RESPONSE-17 — Response.notModified builds a bodiless not-modified outcome carrying the ETag header and refuses anything but a full entity-tag
- **kind:** req
- **depends:** WEB-RESPONSE-4, WEB-RESPONSE-5, WEB-RESPONSE-6, WEB-RESPONSE-9

`Response.notModified(entityTag)` returns a `Response` that is the not-modified outcome: its `body()` is `null`, its `headers()` carry `ETag` with the value `entityTag`, and `header(...)` and `cookie(...)` (WEB-RESPONSE-5, WEB-RESPONSE-6) work on it as on any response, for example for `Cache-Control` and `Vary`. A public accessor tells the generated dispatcher that the response is this outcome; an ordinary `Response.of(...)` is not. `entityTag` must be the full wire form of an RFC 9110 section 8.8.3 entity-tag, strong (`"a3f9"`) or weak (`W/"a3f9"`); any other value, such as a tag without quotes, `W/` alone or a tag with an inner quote, throws `IllegalArgumentException` naming the value. The outcome is not a free status: `Response` still has no status member (WEB-RESPONSE-9).

### WEB-RESPONSE-18 — The If-None-Match helper matches by RFC 9110 weak comparison and never throws on a malformed member
- **kind:** req
- **depends:** WEB-RESPONSE-17, WEB-RESPONSE-20

`EntityTags.matches` in `org.kekrop.web` is the `If-None-Match` helper (its strong `If-Match` counterpart is WEB-RESPONSE-20). It takes a field value and the route's current tag and returns `true` when they match by the weak comparison of RFC 9110 section 8.8.3.2: the value is a comma-separated list of entity-tags with optional whitespace around members, the `W/` prefix is ignored on both sides (so `W/"x"` matches `"x"` and back), and `*` matches any current tag. A `null` or blank field value gives `false`. A malformed list member never matches and never throws, so a valid member beside it still can match. The current tag is validated like the argument of `Response.notModified` (WEB-RESPONSE-17): an invalid one throws `IllegalArgumentException`.

### WEB-RESPONSE-19 — The static factory Response.notModified(entityTag) and the instance accessor notModified() deliberately share one name
- **kind:** info
- **depends:** WEB-RESPONSE-17

The factory builds the not-modified outcome and the accessor reports it, so one name states one concept from both sides: `Response.notModified(tag)` creates it and `response.notModified()` asks for it, in the record-style accessor form of `body()`, `headers()` and `cookies()`. The generated dispatcher calls the accessor by this name, so the name is part of the contract between the generated code and `kekrop-web` and is not renamed.

### WEB-RESPONSE-20 — The If-Match helper matches by RFC 9110 strong comparison and never throws on a malformed member
- **kind:** req
- **depends:** WEB-RESPONSE-17, WEB-RESPONSE-18

`EntityTags.matchesStrong(ifMatch, currentTag)` in `org.kekrop.web` is the `If-Match` helper and returns `true` when the field value matches the route's current tag by the strong comparison of RFC 9110 section 13.1.1. The value is `*` or a comma-separated list of entity-tags, parsed with the same list grammar and malformed-member recovery as WEB-RESPONSE-18. `*` matches any valid current tag, a weak one included. A list member matches only when neither it nor the current tag carries the `W/` prefix and the opaque-tags are identical octet for octet, so a weak current tag matches nothing but `*`. A malformed member never matches and never throws. A `null` or blank value gives `false`. The current tag is validated first (WEB-RESPONSE-17): `NullPointerException` when `null`, even if the value is `null` too, `IllegalArgumentException` when invalid, whatever the value is.
