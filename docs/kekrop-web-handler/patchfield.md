### WEB-HANDLER-PATCHFIELD-1 — PatchField<T> is allowed only as the declared type of a record component of a DTO reached in a JSON request body, at any depth
- **kind:** req
- **depends:** WEB-PATCHFIELD-1, WEB-HANDLER-RECORDS-1

A route's or an interceptor's JSON `@Body` may reach a record DTO whose component is declared `PatchField<T>` (`org.kekrop.web.PatchField`), and the build accepts it at any depth: in a component of the body record, of a nested record, of a `@Variant` record of a `@Variants` union, and of a record that is an element of a `List`. The component's type argument `T` is the whole of the member's type; `T` is read, bound and described as the type of a plain member. Every other use of `PatchField` is a build error.

### WEB-HANDLER-PATCHFIELD-2 — A PatchField misplaced inside a JSON body DTO fails the build naming the route, the type and the rule
- **kind:** req
- **depends:** WEB-HANDLER-PATCHFIELD-1

Each of these uses in the DTOs reached by a JSON request body fails the build with a message naming the route, the type at fault and the rule: a `PatchField` field of a plain-class DTO (it would bind to `null` when absent); the body type itself; a `PatchField` used as a type argument of anything but the component's own type, such as `List<PatchField<X>>`, `PatchField<PatchField<X>>` or a `Map` value; a raw `PatchField` without a type argument; a multipart `@Body`, a record included, whose members are bound as parts and not read as JSON; a `PatchField` component marked `@Nullable` (the member is never `null`, its state says absent or cleared). The same applies to a body reached through an interceptor's `@Body`.

### WEB-HANDLER-PATCHFIELD-3 — A PatchField in a response type, a refusal record, a socket message DTO, a parameter or a parameter group fails the build
- **kind:** req
- **depends:** WEB-HANDLER-PATCHFIELD-1, WEB-PATCHFIELD-1

Any use of `PatchField` anywhere in a type returned by a route or carried by a `Response`, in a refusal record of an `Outcome`, in a `@Socket` message DTO, as a parameter type, or as a member of a parameter group fails the build with a message naming the route (or the socket class and method), the type at fault and the rule. The state of a member exists only for a request body: a response has no JSON shape for it, and a parameter or a group member has no absent-versus-`null` distinction to carry.

### WEB-HANDLER-PATCHFIELD-4 — A PatchField member is never required, and absent or JSON null is accepted and not descended into
- **kind:** req
- **depends:** WEB-HANDLER-PATCHFIELD-1

The body check never reports a `PatchField` member as `REQUIRED`, without any `@Nullable`: a member that is absent from the JSON object and a member that is JSON `null` are both accepted, and the check does not descend into either. A DTO that the check does not check (a custom `@JsonDeserialize`, `@JsonCreator`, `@JsonUnwrapped` and the other limits of its Jackson binding) stays unchecked, its `PatchField` members included.

### WEB-HANDLER-PATCHFIELD-5 — A present PatchField value is checked exactly as a member of type T at the same path
- **kind:** req
- **depends:** WEB-HANDLER-PATCHFIELD-1, WEB-HANDLER-PATCHFIELD-4

A `PatchField<T>` member whose JSON value is present and not `null` is checked as a member declared `T` would be, and a violation has the same entry as for `T`, with the member's own path and no extra path segment: the type check (`INVALID_VALUE`), an enum code that names no constant (`UNKNOWN_VALUE` with `allowed`), the required members of a present DTO and the descent into a DTO, a `@Variants` union or a `List` (so `stats.strength` is `REQUIRED` for a present `stats` object lacking it). Several violations of one body answer one `422` `INVALID_BODY` in encounter order.

### WEB-HANDLER-PATCHFIELD-6 — The OpenAPI schema of a PatchField member is the schema of T, accepting null, and the member is never in required
- **kind:** req
- **depends:** WEB-HANDLER-PATCHFIELD-1, WEB-HANDLER-RECORDS-10, WEB-CORE-DOCUMENT-6

The object schema of the DTO lists a `PatchField<T>` member among its `properties` under the member's Jackson name, described by the schema of `T` and made nullable in the dialect of the emitted document (OpenAPI 3.1): the property is an `anyOf` of the schema of `T`, a reference included, and `{"type": "null"}`. The member is never listed in `required`, so a DTO whose only members are `PatchField` ones has no `required` key. `@Doc` and `@Example` placed on the component apply as for a member of type `T`.

### WEB-HANDLER-PATCHFIELD-7 — A route whose body holds a PatchField member lists INVALID_BODY and a 422 exactly as the same body with T members would
- **kind:** req
- **depends:** WEB-HANDLER-PATCHFIELD-5, WEB-HANDLER-BODYVALIDATION-12

A route whose checked body has a `PatchField<T>` member lists the failure code `INVALID_BODY`, and its operation lists the `422` response, exactly when the rule of WEB-HANDLER-BODYVALIDATION-12 gives it for the body with that member declared `T`: a `PatchField` member whose `T` is type-checked makes the route list it even when no other member is required. No other failure code or status of the route changes, and the `INVALID_BODY` entries keep their shape (WEB-HANDLER-PATCHFIELD-5).
