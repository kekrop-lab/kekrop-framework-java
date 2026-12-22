### WEB-HANDLER-ERRORHEADERS-1 — A caught KekropWebException's attached headers are copied onto the response before its status and problem body
- **kind:** req
- **depends:** WEB-HANDLER-ERRORCODES-1, WEB-ERROR-10

Every catch clause of `buildMappedErrorBlock` guards on `isSubtypeOf(qName, "org.kekrop.web.KekropWebException", resolver)`, the check `errorsExpressionFor` already applies. Where it passes, the caught local's `headers()` (a `Map<String, List<String>>`, the shape of `Response.headers()`) is copied name by name, a name may repeat, then the status and `writeProblem` follow. This holds for an exception thrown by the route method and for an interceptor's refusal, since both feed the same try block and the same catch loop (a `429` refusal setting `Retry-After` is the motivating case).

### WEB-HANDLER-ERRORHEADERS-2 — An exception that is not a KekropWebException contributes no header copy
- **kind:** req
- **depends:** WEB-HANDLER-ERRORHEADERS-1

A plain exception recognized through `@StatusCode` or `@ErrorCode` alone has no `headers()`, so its error response carries no header copy.

### WEB-HANDLER-ERRORHEADERS-3 — A KekropWebException resolving to 500, explicitly or by having no status, gets its own catch writing the generic 500 plus its headers
- **kind:** req
- **depends:** WEB-HANDLER-ERRORHEADERS-1, WEB-HANDLER-DISPATCHER-10, WEB-ERROR-10

The skip condition of the throwable loop is `(status == null || status == 500) && !isKekropWebException`. The body of this catch is byte-for-byte what `RequestDispatchHandler` produces for anything escaping uncaught: title `Internal Server Error`, the fixed non-leaking detail, and `INTERNAL_ERROR` absent an explicit `@ErrorCode`; the only addition is the header copy. The effective status is `500` whether `resolveStatusCode` returned `null` or `500`, since both mean an internal, unclassified failure.
