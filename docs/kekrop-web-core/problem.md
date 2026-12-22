### WEB-CORE-PROBLEM-1 — ProblemDetails is a validated record of status, title, detail, code and errors whose errors are omitted from the body when empty
- **kind:** req
- **depends:** WEB-CORE-REFUSAL-1

This is the body of a thrown exception and of the framework's own problems; the body of a returned refusal is a different one, with one member per record component and no `errors` (WEB-CORE-REFUSAL-1). A `status` outside `100..599` and a blank `title`, `detail` or `code` are refused with `IllegalArgumentException`; `errors` is stored as an immutable copy. Serialized with exactly the members `status`, `title`, `detail`, `code` and `errors`; `errors` is omitted when empty (`@JsonInclude(NON_EMPTY)` on that one component, because the module-wide `NON_NULL` omits only `null`), and an absent or `null` `errors` on read becomes an empty list. `code` is always present.

### WEB-CORE-PROBLEM-2 — Each named factory produces a fixed status, title and framework code
- **kind:** req

`badRequest(detail)`: `400`, `Bad Request`, `MALFORMED_REQUEST`. `notFound(detail)`: `404`, `Not Found`, `NOT_FOUND`. `methodNotAllowed(detail)`: `405`, `Method Not Allowed`, `METHOD_NOT_ALLOWED`. `unsupportedMediaType(detail)`: `415`, `Unsupported Media Type`, `UNSUPPORTED_MEDIA_TYPE`. `internalServerError()`: `500`, `Internal Server Error`, detail `An unexpected error occurred.` (the constant `GENERIC_INTERNAL_SERVER_ERROR_DETAIL`), `INTERNAL_ERROR`. The code is fixed per factory and never derived from the status at call time.

### WEB-CORE-PROBLEM-3 — The general factories take an explicit code and no factory derives a code from a status
- **kind:** req
- **depends:** WEB-HANDLER-ERRORCODES-3

`of(status, title, detail, code)` and `of(status, title, detail, code, errors)` take `code` from the caller, because every instance must carry one; `ProblemDetails` never derives one on a caller's behalf. They are the entry points `kekrop-web-handler`'s dispatcher calls once it resolves a consumer exception's `@ErrorCode` (with the status-derived fallback of WEB-HANDLER-ERRORCODES-3 when none is declared).

### WEB-CORE-PROBLEM-5 — The body follows RFC 7807 member names and omits type and instance
- **kind:** info

`status`, `title` and `detail` are named exactly per RFC 7807 section 3.1. `type` and `instance` are optional under the RFC and omitted, since the framework names no per-problem-type URI and no per-occurrence instance URI. `KekropViolation` is `kekrop-web`'s own type, so no duplicate violation shape exists in this module.

### WEB-CORE-PROBLEM-6 — The framework's fixed error codes are a closed list and 431 is Jetty's own response without a body or code
- **kind:** info
- **depends:** WEB-CORE-PROBLEM-8, WEB-CORE-PROBLEM-19, WEB-CORE-CORS-10, WEB-CORE-SERVER-9, WEB-CORE-EXCEPTION-4, WEB-CORE-EXCEPTION-5, WEB-CORE-BODY-6

`MALFORMED_REQUEST`, `NOT_FOUND`, `METHOD_NOT_ALLOWED`, `UNSUPPORTED_MEDIA_TYPE`, `CONTENT_TOO_LARGE`, `REQUEST_TIMEOUT` (`408`, a request body read below the minimum data rate, WEB-CORE-BODY-6), `INTERNAL_ERROR`, `INVALID_PARAMETER` (`422`, WEB-CORE-PROBLEM-8), `INVALID_BODY` (`422`, WEB-CORE-PROBLEM-19) and `FORBIDDEN` (the socket-origin refusal, which reuses the code `KekropForbiddenException` already carries, WEB-CORE-CORS-10). `431` (request header fields too large) is Jetty's own response, produced before routing, with no `ProblemDetails` body and no code (WEB-CORE-SERVER-9). The web-core exceptions on the `@StatusCode` path carry explicit codes (WEB-CORE-EXCEPTION-4, WEB-CORE-EXCEPTION-5).

### WEB-CORE-PROBLEM-8 — ParameterProblem is the one home of the INVALID_PARAMETER code, the five violation codes and the 422 factory
- **kind:** req

Constants: `CODE_INVALID_PARAMETER` (`INVALID_PARAMETER`) and the violation codes `VIOLATION_CODE_REQUIRED` (`REQUIRED`), `VIOLATION_CODE_INVALID_VALUE` (`INVALID_VALUE`), `VIOLATION_CODE_UNKNOWN_VALUE` (`UNKNOWN_VALUE`), `VIOLATION_CODE_OUT_OF_RANGE` (`OUT_OF_RANGE`) and `VIOLATION_CODE_UNKNOWN_MEMBER` (`UNKNOWN_MEMBER`, a body member the body type does not declare); `VIOLATION_CODE_OUT_OF_RANGE` is `PageQueryValidator.VIOLATION_CODE_OUT_OF_RANGE`, re-exposed and not defined twice. The fixed 422 detail is the constant `DETAIL`. `invalidParameter(violations)` answers `422` with title `Unprocessable Entity`, the fixed detail `One or more request parameters are missing or invalid.`, code `INVALID_PARAMETER` and the violations as `errors`; an empty list is refused with `IllegalArgumentException` (a problem with nothing to report).

### WEB-CORE-PROBLEM-9 — The violation builders and the standard 404 for an unresolvable path
- **kind:** req

`required(field, in)` and `outOfRange(field, in)` build a violation with code `REQUIRED` or `OUT_OF_RANGE`, the field and the (non-null) source. `unresolvablePath(path)` returns `ProblemDetails.notFound("No route matches '<path>'.")`, the very body the router answers for an unmatched path: a path value that will not convert answers like an unmatched path, with no hint.

### WEB-CORE-PROBLEM-10 — fromBindingFailure converts a bad-request kind into one violation and rethrows anything else untouched
- **kind:** req
- **depends:** WEB-CORE-PARSE-5

`fromBindingFailure(KekropBadRequestException, @Nullable String in)`, the one conversion generated `collectViolations` calls per failed member: `KekropMissingValueException` becomes `REQUIRED` (field the parameter name); `KekropValueParseException` becomes `UNKNOWN_VALUE` with its allowed values (the enum's codes, WEB-CORE-PARSE-5) or `INVALID_VALUE` by `reason()`; any other failure is rethrown untouched. `in` is the source's wire name (`query`, `header`, `cookie`), so generated code never references the `ParameterSource` enum; `null` builds a violation with no `in` (a path group, whose entries are only counted); any other string throws `IllegalArgumentException`. It and `fromParseFailure` delegate to one private mapping, so the two cannot drift apart.

### WEB-CORE-PROBLEM-11 — fromParseFailure converts a parse failure with a non-null typed source for hand-written callers
- **kind:** req
- **depends:** WEB-CORE-PARSE-5

It maps `reason()` to `UNKNOWN_VALUE` (with the allowed values, the enum's codes, WEB-CORE-PARSE-5) or `INVALID_VALUE` for the given source. Unlike `fromBindingFailure` it takes the typed enum and only a parse failure.

### WEB-CORE-PROBLEM-14 — A page query out of range is a 422 naming each offending field
- **kind:** req

A page query is valid when `page >= 0` and `1 <= size <= maxSize`. Otherwise the problem is `ParameterProblem.invalidParameter` with one `OUT_OF_RANGE` violation per offending field (`page` first, then `size`; both reported together when both are out of range), each with field `page` or `size` and `in: query`.

### WEB-CORE-PROBLEM-15 — collectViolations appends the same violations to a request's shared list and skips only a member that did not parse
- **kind:** req

`collectViolations(PageQuery, maxSize, List<KekropViolation>)` appends to the list without replacing earlier entries, nothing for a valid query. If reading `page()` or `size()` throws a `KekropValueParseException` (that member is already reported as `INVALID_VALUE` and has nothing to range-check) that member is skipped and the other is still checked; any other failure of an accessor propagates. The precondition that the group's members were validated into the shared list first is documented on the method and not asserted at runtime, since the only caller is generated code that always runs the member validation first.

### WEB-CORE-PROBLEM-17 — validate takes the maximum as a plain int so the check has no coupling to the configuration type
- **kind:** info
- **depends:** WEB-CORE-ROUTE-10, WEB-CORE-REQUEST-9, WEB-CORE-CONFIG-3

It is exercisable directly with no config object to build, for the same reason `RouteTable<H>` stays generic over its handler type (WEB-CORE-ROUTE-10). The caller, generated code, is expected to pass `KekropWebRequest#config().pageSizeMax()` (WEB-CORE-REQUEST-9). `KekropWebConfig#pageSizeMax` is the config half (WEB-CORE-CONFIG-3).

### WEB-CORE-PROBLEM-18 — The problem title for a status is its standard reason phrase, except 500, and Error for a status that has none
- **kind:** req
- **depends:** WEB-CORE-PROBLEM-1

A public lookup in this module returns the title of a `ProblemDetails` for a given status: the standard reason phrase for a status the runtime's HTTP status table knows (404 `Not Found`, 422 `Unprocessable Entity`, 429 `Too Many Requests`, 503 `Service Unavailable`), except 500, which is `Internal Server Error` (the status table words it `Server Error`; the exception keeps the title already sent, and `ProblemDetails.internalServerError()` uses the same constant), and `Error` for any other status, such as 499. It checks whether the status is known and never relies on the status table's own fallback text for an unknown one. It is the one place a title is chosen for a status the caller does not hard-code, so generated code reaches the table through this module's own class and never calls the third-party library itself.

### WEB-CORE-PROBLEM-19 — One class is the home of the INVALID_BODY code and the 422 factory for a request body with violations of any body code
- **kind:** req
- **depends:** WEB-CORE-PROBLEM-8, WEB-CORE-PROBLEM-18

It mirrors `ParameterProblem` (WEB-CORE-PROBLEM-8) for the request body: it owns the problem code `INVALID_BODY` and a factory that answers `422` with the title WEB-CORE-PROBLEM-18 gives for 422, code `INVALID_BODY`, the fixed detail `The request body failed validation.` (the per-member information lives only in `errors`, never in the detail) and `errors` equal to the given violations, in the given order. An empty violation list is refused with `IllegalArgumentException`, exactly as the `ParameterProblem` factory refuses one. The class is the only place the text `INVALID_BODY` is spelled.

### WEB-CORE-PROBLEM-20 — A body violation is REQUIRED, UNKNOWN_VALUE, INVALID_VALUE or UNKNOWN_MEMBER, names the member by its path from the body root and never carries in
- **kind:** req
- **depends:** WEB-CORE-PROBLEM-8, WEB-CORE-PROBLEM-19, WEB-CORE-PROBLEM-21

A body violation is `REQUIRED`, `INVALID_VALUE` (a member whose JSON value has the wrong type) or `UNKNOWN_MEMBER`, each serialised with `code` and `field` only, or `UNKNOWN_VALUE`, serialised with `code`, `field` and `allowed` (WEB-CORE-PROBLEM-21). The codes are `ParameterProblem.VIOLATION_CODE_REQUIRED`, `ParameterProblem.VIOLATION_CODE_UNKNOWN_VALUE`, `ParameterProblem.VIOLATION_CODE_INVALID_VALUE` and `ParameterProblem.VIOLATION_CODE_UNKNOWN_MEMBER`, never spelled a second time. `field` is the path from the body root: member names joined by `.`, a list element's zero-based index as a numeric segment, a top-level member just its name (`name`, `address.city`, `items.2.name`). For `UNKNOWN_MEMBER` the `field` is the path of the offending member, named as the client sent it. `in` is absent in all four, since a body is not a parameter source. An `INVALID_BODY` answer lists every violation found, of any code, in encounter order within the one answer, not just the first.

### WEB-CORE-PROBLEM-22 — ParameterProblem stays the single home of every violation code, UNKNOWN_MEMBER included, and the codes are not split into a separate holder
- **kind:** info
- **depends:** WEB-CORE-PROBLEM-8, WEB-CORE-PROBLEM-20

`ParameterProblem` holds all the violation codes, including `VIOLATION_CODE_UNKNOWN_MEMBER`, which only the request-body check uses; `BodyProblem` and `BodyViolationCollector` take their codes from it and spell none themselves. The codes are not moved into a holder of their own or split by source. The reason is one home: the body and the parameter paths then cannot drift apart on the spelling of a code.

### WEB-CORE-PROBLEM-21 — The body collector records an UNKNOWN_VALUE violation at the current path, carrying the allowed tags in the given order
- **kind:** req
- **depends:** WEB-CORE-PROBLEM-8, WEB-CORE-PROBLEM-20, WEB-HANDLER-BODYVALIDATION-11

`BodyViolationCollector` has a method that records, at the collector's current path, a violation with code `UNKNOWN_VALUE` and `allowed` equal to the given tags, in the given order; `in` stays absent. Generated body checks call it for a tagged-union discriminator whose tag names no variant and for an enum member whose value names no constant (WEB-HANDLER-BODYVALIDATION-11).
