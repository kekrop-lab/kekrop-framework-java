### WEB-OUTCOME-1 — Outcome is a final generic type created only by an ok factory or by refuse(refusal)
- **kind:** req
- **depends:** WEB-REFUSAL-1, WEB-RESPONSE-4, WEB-OUTCOME-5

`Outcome<T, R extends KekropRefusal>` is a public final class with no public constructor. `Outcome.ok(Response<T> response)` creates the success outcome carrying that response, and `Outcome.ok()` the success outcome without a body (WEB-OUTCOME-5); `Outcome.refuse(R refusal)` creates the refusal outcome carrying that refusal. A `null` argument to `ok(response)` or `refuse` is refused like every other `@NotNull` parameter of this API. An `Outcome` is immutable and holds exactly one of the two.

### WEB-OUTCOME-2 — Outcome tells the two outcomes apart through refused() and returns the carried value through response() and refusal()
- **kind:** req
- **depends:** WEB-OUTCOME-1, WEB-OUTCOME-5

`refused()` returns `false` for an outcome made by `ok` and `true` for one made by `refuse`. `response()` returns the very `Response` given to `ok(response)` (for `ok()`, the one of WEB-OUTCOME-5), and `refusal()` returns the very refusal given to `refuse`, each the same instance, never a copy. Asking for the value of the other outcome, `response()` on a refusal or `refusal()` on a success, throws `IllegalStateException`, so a caller must test `refused()` first.

### WEB-OUTCOME-3 — Outcome carries no status member so that both statuses stay single-sourced at build time
- **kind:** req
- **depends:** WEB-OUTCOME-1, WEB-RESPONSE-9, WEB-REFUSAL-2

`Outcome` declares no status member. The status of a success comes from `@Status` (or the implicit `200` and `204`) on the route, the status of a refusal from `@StatusCode` on the refusal's type (WEB-REFUSAL-2), both resolved at build time (WEB-RESPONSE-9). A route therefore still cannot choose a status at run time.

### WEB-OUTCOME-4 — The accessor names refused, response and refusal are the contract with the generated code
- **kind:** info
- **depends:** WEB-OUTCOME-2, WEB-RESPONSE-19

They follow the record-style accessor form of `Response` (`body()`, `headers()`, `cookies()`, `notModified()`, WEB-RESPONSE-19). The generated dispatcher calls them by these names (WEB-OUTCOME-2), so the names are part of the contract between the generated code and `kekrop-web` and are not renamed.

### WEB-OUTCOME-5 — Outcome.ok() is the success outcome without a body, typed Outcome<Void, R>
- **kind:** req
- **depends:** WEB-OUTCOME-1, WEB-RESPONSE-4

`Outcome.ok()` takes no argument and returns an `Outcome<Void, R>`. It is not refused, and its `Response` has a `null` body, no header and no cookie. A success that carries headers or cookies is made by `Outcome.ok(Response<Void>)`.
