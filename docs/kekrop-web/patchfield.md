### WEB-PATCHFIELD-1 — PatchField<T> is a final value type with three states created only by absent(), cleared() and of(T)
- **kind:** req
- **depends:** WEB-CORE-JSON-23

`org.kekrop.web.PatchField<T>` is a public final generic class with no public constructor. `PatchField.absent()` is the state "the member was not sent", `PatchField.cleared()` is "the member was sent as JSON `null`", and `PatchField.of(T)` is "the member was sent with a value". `of` refuses a `null` argument, like every other `@NotNull` parameter of this API; a `null` is expressed only by `cleared()`. It is meant as a record component of a request body, where `KekropJson` reads it (WEB-CORE-JSON-23), so that the body can carry JSON Merge Patch semantics.

### WEB-PATCHFIELD-2 — The state accessors isAbsent(), isCleared() and hasValue() tell the three states apart, and value() returns the value of the third
- **kind:** req
- **depends:** WEB-PATCHFIELD-1

Exactly one of `isAbsent()`, `isCleared()` and `hasValue()` is `true` for any `PatchField`: the first for `absent()`, the second for `cleared()`, the third for `of(T)`. `value()` returns the value given to `of(T)`; in the other two states it is refused with an `IllegalStateException`, never a `null` result.

### WEB-PATCHFIELD-3 — PatchField has value semantics: equality by state and value, a toString naming the state, and it is immutable and thread-safe
- **kind:** req
- **depends:** WEB-PATCHFIELD-1, WEB-PATCHFIELD-2

`equals` and `hashCode` go by state and value: two `of` fields are equal exactly when their values are equal, and `absent()` and `cleared()` are each equal only to a field of their own state, so no two different states are equal. `toString` names the state and, for a value, the value. A `PatchField` never changes after it is created, and it is safe to share between threads (the value it holds is not copied, so its own mutability is the holder's).

### WEB-PATCHFIELD-4 — The type is named PatchField because Patch is the route annotation of the same package
- **kind:** info
- **depends:** WEB-ROUTE-1, WEB-PATCHFIELD-1

`org.kekrop.web.Patch` is the HTTP PATCH route annotation (WEB-ROUTE-1), so the value type cannot take that name.
