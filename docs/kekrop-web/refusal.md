### WEB-REFUSAL-1 — KekropRefusal is the interface of a returned refusal and declares one mandatory detail text
- **kind:** req
- **depends:** WEB-ERROR-1, WEB-ERROR-2

`KekropRefusal` is a public interface in `org.kekrop.web` with one abstract method, `String detail()`: the problem `detail` text of the refusal. The text is the refusal's own, never a fixed text taken from an annotation, so every refusal states its own detail. The interface declares no other member and carries neither `@StatusCode` nor `@ErrorCode` (WEB-ERROR-1, WEB-ERROR-2); those sit on each refusal type.

### WEB-REFUSAL-2 — A refusal is a record implementing KekropRefusal and carrying @StatusCode and @ErrorCode like a thrown exception class
- **kind:** info
- **depends:** WEB-REFUSAL-1, WEB-ERROR-1, WEB-ERROR-2, WEB-ERROR-17

A consumer's refusal is a record implementing `KekropRefusal` (WEB-REFUSAL-1), directly or through the consumer's own sealed interface extending it, whose permitted records are the closed set of refusals of a route. Each refusal record carries `@StatusCode` and `@ErrorCode` on its type exactly as an exception class does (WEB-ERROR-1, WEB-ERROR-2). The record components are the extra members of the refusal's problem body (WEB-ERROR-17); a component named `status`, `title`, `detail`, `code` or `errors` is not allowed, and the build-time check belongs to `kekrop-web-handler`, not to this module. A component named `detail` is therefore a build error even though it would implement `detail()` (WEB-REFUSAL-1): a refusal record implements `detail()` as an explicit method, never as a component.
