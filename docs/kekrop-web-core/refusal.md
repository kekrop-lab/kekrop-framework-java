### WEB-CORE-REFUSAL-1 — The refusal body is status, title, detail, code and then one member per record component, with no errors
- **kind:** req
- **depends:** WEB-CORE-PROBLEM-18, WEB-CORE-JSON-1, WEB-REFUSAL-1, WEB-CORE-REFUSAL-5

`org.kekrop.web.core.problem.RefusalProblem` is a final class with static members only. Its `static byte[] body(KekropRefusal refusal, int status, String code)` is the entry point that the generated dispatcher reaches through `KekropWebResponse.writeRefusal` (WEB-CORE-REFUSAL-5); the status and the code are resolved at build time. It returns the finished JSON bytes of the refusal body. Its members, in this order, are `status`, `title` (the title that WEB-CORE-PROBLEM-18 gives for the status), `detail` (the value of the refusal's `detail()`, WEB-REFUSAL-1), `code`, then one member per component of the refusal record, in component declaration order, serialized by the module's JSON mapping, so a `null` component is omitted (WEB-CORE-JSON-1). There is no `errors` member. The status and the code are the given ones, never read from the value.

### WEB-CORE-REFUSAL-2 — A refusal status outside 400 to 499 and a blank code are refused with IllegalArgumentException
- **kind:** req
- **depends:** WEB-CORE-REFUSAL-1

The entry point of WEB-CORE-REFUSAL-1 throws `IllegalArgumentException` for a status below `400` or above `499` (so `399`, `500` and `200` are refused) and for a blank code. A refusal is a client-side problem answer and never a success or a server failure.

### WEB-CORE-REFUSAL-3 — A refusal whose detail is null or blank is a defect of the route and answers the generic 500
- **kind:** req
- **depends:** WEB-CORE-REFUSAL-1, WEB-CORE-DISPATCH-4

When `detail()` of the refusal returns `null` or a blank string, the entry point of WEB-CORE-REFUSAL-1 throws and builds no body. The exception escapes to the dispatcher, so the request answers the generic `500` of WEB-CORE-DISPATCH-4, logged in full.

### WEB-CORE-REFUSAL-4 — The refusal body's extra members are the closed set of the record's components, never an open map
- **kind:** info
- **depends:** WEB-CORE-REFUSAL-1, WEB-CORE-PROBLEM-1, WEB-ERROR-17, WEB-REFUSAL-2

The members beyond `status`, `title`, `detail` and `code` are known at build time, being the components of the refusal record, and the entry point of WEB-CORE-REFUSAL-1 may assume that none of them is named `status`, `title`, `detail`, `code` or `errors` (WEB-REFUSAL-2), and that the record does not write its own JSON in place of its components; the build-time rejection of either is not in this module. The body of a thrown exception stays the `ProblemDetails` of WEB-CORE-PROBLEM-1.

### WEB-CORE-REFUSAL-5 — KekropWebResponse.writeRefusal builds the body first, then sets the status and the problem content type, then writes
- **kind:** req
- **depends:** WEB-CORE-REFUSAL-1, WEB-CORE-REFUSAL-3, WEB-CORE-REQUEST-4, WEB-CORE-PROBLEM-5

`KekropWebResponse.writeRefusal(KekropRefusal refusal, int status, String code)` is the method the generated dispatcher calls for a returned refusal. It builds the body bytes through `RefusalProblem.body` (WEB-CORE-REFUSAL-1) first, so a throw (WEB-CORE-REFUSAL-3) records nothing on the response and the dispatcher's fallback `500` write stays possible. It then sets the given status and the same problem content type as `writeProblem` (WEB-CORE-REQUEST-4), `application/problem+json` (WEB-CORE-PROBLEM-5), and writes the bytes. The method name and the `RefusalProblem.body` name are the contract with the generated dispatcher and are not renamed.
