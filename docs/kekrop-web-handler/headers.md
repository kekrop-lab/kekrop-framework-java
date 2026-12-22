### WEB-HANDLER-HEADERS-1 — A registrar reports the header names its controller's routes actually bind
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-9

The generated `declaredHeaderNames()` returns the `key()` of every route parameter whose source is `ParameterSource.HEADER`, collected from the flattened parameters the per-controller-and-verb pass already builds with `RouteTableBuilder.buildParameters`. The key is the same resolved name the group implementation binds against, never a second derivation. Nothing is added by convention or by an allow-list: a header no route of the registrar reads is never a member.

### WEB-HANDLER-HEADERS-2 — The override is emitted for every registrar and returns an empty, non-null set when no header is bound
- **kind:** req
- **depends:** WEB-HANDLER-HEADERS-1

Every registrar declares its header names, instead of inheriting the interface's empty default for a controller without header parameters; the set is real and empty, never `null`, matching the interface's "may be empty, never null" contract.

### WEB-HANDLER-HEADERS-3 — The names are collected sorted so that two builds emit the same class
- **kind:** req
- **depends:** WEB-HANDLER-HEADERS-1

The names go into a `TreeSet<String>` before being handed to the generated body, so two builds of identical source never emit byte-different classes through a `Map` or declared-method iteration accident. The order governs the order of the emitted `.add(...)` calls, not the runtime `Set` type.

### WEB-HANDLER-HEADERS-4 — A registrar whose controller has an @Idempotent route also reports Idempotency-Key
- **kind:** req
- **depends:** WEB-HANDLER-HEADERS-1, WEB-HANDLER-IDEMPOTENT-6

The dispatcher of an `@Idempotent` route reads `Idempotency-Key` itself, and no group parameter binds it, so WEB-HANDLER-HEADERS-1 alone would leave it out of `declaredHeaderNames()`. The set of a registrar whose controller has at least one `@Idempotent` route (WEB-HANDLER-IDEMPOTENT-6) holds `Idempotency-Key` as well, sorted with the other names, and the set of any other registrar is unchanged.
