### WEB-CORE-VIOLATION-1 — A path-tracking collector records REQUIRED, UNKNOWN_VALUE, INVALID_VALUE and UNKNOWN_MEMBER violations at the current body path while generated code descends
- **kind:** req
- **depends:** WEB-CORE-PROBLEM-19, WEB-CORE-PROBLEM-20

A runtime collector in this module is driven by generated validation code through plain calls. It tracks the current path while the validator descends: entering a member (by name), entering a list index and leaving, each leave undoing exactly one enter. Caller errors are refused: leaving, or recording a `REQUIRED`, `UNKNOWN_VALUE` or `INVALID_VALUE` violation, at the body root throws `IllegalStateException` (`UNKNOWN_MEMBER` is valid at the root); a negative index, a blank member name, or a name containing `.` (the path would be ambiguous) throws `IllegalArgumentException`. Recording a `REQUIRED` violation with `required()`, or an `INVALID_VALUE` violation with `invalidValue()`, uses the current path as `field`, in the form WEB-CORE-PROBLEM-20 defines (`address.city`, `items.2.name`). It yields every recorded violation, in encounter order, ready for the `INVALID_BODY` factory (WEB-CORE-PROBLEM-19); an empty result means the body is valid and no problem is built.

### WEB-CORE-VIOLATION-2 — Generated code of kekrop-web-handler references the body-violation members by name only, so changing one changes both modules
- **kind:** info
- **depends:** WEB-CORE-VIOLATION-1, WEB-CORE-PROBLEM-19, WEB-HANDLER-CLASSPATH-2

The handler cannot depend on this module (WEB-HANDLER-CLASSPATH-2), so the code it generates names `BodyProblem.invalidBody(List)`, the `BodyViolationCollector` methods `enter`, `enterIndex`, `leave`, `required`, `unknownValue`, `invalidValue`, `unknownMember` and `violations`, and `KekropViolation.code()` and `KekropViolation.field()` only as strings and descriptors. Renaming or re-signing any of them still compiles in both modules; only the bytecode-verify tests of the handler catch it. Such a change is therefore a change of both modules, made together.

### WEB-CORE-VIOLATION-3 — The collector records an UNKNOWN_MEMBER violation at the current path joined with the member name, which is never refused
- **kind:** req
- **depends:** WEB-CORE-PROBLEM-20, WEB-CORE-VIOLATION-1, WEB-CORE-VIOLATION-2

`BodyViolationCollector.unknownMember(String name)` records a violation with code `UNKNOWN_MEMBER` whose `field` is the current path joined with `name` by `.` (`nmae`, `address.nmae`, `items.2.nmae`), serialised with `code` and `field` only: no `in`, no `allowed`. Unlike `enter`, the name is client data and is never refused: a blank name or one containing `.` is recorded as sent, and the path may then read ambiguously (accepted). The entry keeps encounter order with `REQUIRED` and `UNKNOWN_VALUE` entries in the one `INVALID_BODY` result. The method name is part of the contract with generated code (WEB-CORE-VIOLATION-2).
