### WEB-HANDLER-VALIDATION-1 — Every bound query, header and cookie value is validated before the route method runs and all violations answer one 422 INVALID_PARAMETER
- **kind:** req
- **depends:** WEB-GROUP-8

The generated dispatcher asks every bound member for all its violations at once (`ValidatableGroup.collectViolations`) and a non-empty list answers `ParameterProblem.invalidParameter(list)` and returns, so the route method never runs for a rejected request. `REQUIRED` marks a missing mandatory value, `INVALID_VALUE` an unconvertible one (a failing item of a `List` query or header member is reported the same way, as a violation of that member) and `UNKNOWN_VALUE` an unknown enum constant. The runtime primitives (`ParameterProblem`, `KekropViolation`'s `in` and `allowed`, `KekropValueParseException.reason`) belong to `kekrop-web-core`.

### WEB-HANDLER-VALIDATION-2 — A path value that will not convert answers the standard 404 with no violation detail, ahead of every interceptor
- **kind:** req
- **depends:** WEB-HANDLER-VALIDATION-1, WEB-GROUP-12

Any failing entry of a path group answers `ParameterProblem.unresolvablePath(request.path())`, the router's own not-found problem with status `404` and no violation detail, since a path is not something the client can correct. It is checked in the pre-try statements once every group local is declared and wins over a query violation of the same request.

### WEB-HANDLER-VALIDATION-3 — Validation runs per stage: path groups first, each interceptor's own groups before its before call, the route method's groups last
- **kind:** req
- **depends:** WEB-HANDLER-VALIDATION-2, WEB-HANDLER-PAGEQUERY-1

Stage (1) is every path group. Stage (2) validates each interceptor's own query, header and cookie groups right before its own `before(...)` call, one collected list per interceptor. Stage (3) validates the route method's own groups after the last interceptor and before an `@Body` is parsed, one collected list into which the `PageQuery` range check merges (WEB-HANDLER-PAGEQUERY-1). An interceptor's group violation answers its own 422 without the interceptor running; an interceptor's refusal still wins over the route method's own violations.

### WEB-HANDLER-VALIDATION-4 — Validation is per stage, so an interceptor's refusal wins over a 422 and violations are reported per stage (known limitation)
- **kind:** info
- **depends:** WEB-HANDLER-VALIDATION-3

Validating per stage rather than in one list up front keeps an interceptor's refusal (a `401`, say) ahead of a bad route parameter: one list up front would answer `422` to an unauthenticated request. The price is that "every violation at once" holds per stage: the route method's parameters and one interceptor's `before(...)` parameters are never reported together.

### WEB-HANDLER-VALIDATION-5 — Every generated group implementation implements ValidatableGroup and generates collectViolations with one try per member
- **kind:** req
- **depends:** WEB-HANDLER-VALIDATION-1, WEB-HANDLER-GROUPS-1, WEB-GROUP-8

`GroupImplementationGenerator` makes the implementation implement `org.kekrop.web.core.parse.ValidatableGroup` beside the consumer's interface and generates `collectViolations(List)`: for each member, in the group's composed order, a `try { this.member(); } catch (KekropBadRequestException e) { violations.add(ParameterProblem.fromBindingFailure(e, "<source>")); }`. A failing member therefore never hides the ones after it. The source is the wire name (`"query"`, `"header"`, `"cookie"`), `null` for a path group whose entries carry no `in`, and never an enum reference.

### WEB-HANDLER-VALIDATION-6 — The consumer-visible accessors stay pure functions of the raw values, so a group that validated clean cannot fail later
- **kind:** info
- **depends:** WEB-HANDLER-VALIDATION-5

The consumer's interface and the accessors' contract (a value, or a throw) are unchanged. The catch is the `KekropBadRequestException` base and the conversion lives in one runtime method (`fromBindingFailure`, which rethrows anything it does not recognise), so the emitted shape does not change when the runtime learns another failure kind. Passing the source as a string means no enum has to be resolved into the model.

### WEB-HANDLER-VALIDATION-7 — A missing mandatory member throws KekropMissingValueException
- **kind:** req
- **depends:** WEB-HANDLER-VALIDATION-5, WEB-CORE-PARSE-6

The accessor throws `KekropMissingValueException` (WEB-CORE-PARSE-6) instead of a bare `KekropBadRequestException`, so `REQUIRED` is told from an unconvertible value structurally and never by parsing a message.

### WEB-HANDLER-VALIDATION-8 — An unknown enum code answers UNKNOWN_VALUE with in and the allowed codes
- **kind:** req
- **depends:** WEB-HANDLER-VALIDATION-1, WEB-HANDLER-BINDING-12, WEB-CORE-PARSE-10

The violation carries `in: query` (or `header`, `cookie`) and the codes of the enum's constants, in declaration order, under `allowed` (WEB-HANDLER-BINDING-12); the Java name of a constant whose code differs is such an unknown value, while for an enum without `@Code` the codes are the Java names; a non-numeric `int` is `INVALID_VALUE` without `allowed`.

### WEB-HANDLER-VALIDATION-9 — The dedicated parse catches are backstops for what a validated group cannot raise
- **kind:** info
- **depends:** WEB-HANDLER-VALIDATION-1, WEB-HANDLER-ERRORCODES-6

The `400 MALFORMED_REQUEST` catch for `KekropValueParseException` is still emitted but a bound group cannot reach it after validation. The JSON-body and multipart catches and the generic automatic-400 catch cover the `@Body`, which is outside the validation contract; the generic one also covers a `KekropBadRequestException` that a route or interceptor throws itself.

### WEB-HANDLER-VALIDATION-11 — A valid request still reaches the route method and keeps its optional defaults
- **kind:** req
- **depends:** WEB-HANDLER-VALIDATION-1

When no group has a violation the route method runs with the bound values; an optional member keeps its build-time default or binds `null`.
