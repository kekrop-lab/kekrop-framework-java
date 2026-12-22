### WEB-E2E-ENUMCODE-1 — The enum-code-app sandbox is shaped like a consumer whose enums live in a domain module that has no web dependency
- **kind:** req
- **depends:** WEB-E2E-MULTIMODULE-1, WEB-E2E-MECHANISM-2, ENUM-CODE-STRUCTURE-2

`enum-code-app` is a nested reactor of `domain` and `app`. `domain` has `kekrop-enum-code` as its only framework dependency and holds `Skill` (`@Code("sleightOfHand")` on `SLEIGHT_OF_HAND`, `@Code("skill.athletics")` on `ATHLETICS`, `STEALTH` with no `@Code`) and `Level`, an enum with no `@Code`. `app` depends on `domain`, has one controller that uses both enums in a JSON DTO, a path group, a query group (a single value, a `List` and a default given by code) and runs the plugin execution; its suite starts a real `KekropWeb` and talks to it over HTTP.

### WEB-E2E-ENUMCODE-2 — Over HTTP a coded enum is bound and written by code in a body, a path and a query, and the Java name of a coded constant is refused in each place
- **kind:** req
- **depends:** WEB-E2E-ENUMCODE-1, WEB-CORE-JSON-12, WEB-HANDLER-BINDING-12, WEB-HANDLER-VALIDATION-8, WEB-HANDLER-ERRORSCHEMA-7, WEB-CORE-PARSE-5, WEB-HANDLER-BODYVALIDATION-11

A body round-trips `Skill` by code (a field and a `List` element) and `Level` by name. A path value given by code binds. A single query value and every element of a `List` query value given by code bind, and a `@Query(def)` given by code binds to its constant while an explicit value overrides it. The Java name of a coded constant is refused, never accepted: in a path it answers the standard 404, in a query value or a `List` query element it answers 422 `INVALID_PARAMETER` with an `UNKNOWN_VALUE` violation on the member whose `allowed` is exactly the codes in declaration order, and in a body (a field or a `List` element) it answers 422 `INVALID_BODY` with an `UNKNOWN_VALUE` violation on the member path whose `allowed` is exactly the codes in declaration order. An unknown code answers the same in a body, while malformed JSON still answers 400.

### WEB-E2E-ENUMCODE-3 — An enum without @Code works by name through the same build, and its refusal lists the names
- **kind:** req
- **depends:** WEB-E2E-ENUMCODE-1, WEB-HANDLER-ENUMCODE-1

`Level` binds by Java name in a path, a query and a body exactly as before the feature, and an unknown or differently cased value in a query answers `UNKNOWN_VALUE` whose `allowed` is the Java names.

### WEB-E2E-ENUMCODE-4 — The generated OpenAPI document lists exactly the codes of the coded enum and the names of the other
- **kind:** req
- **depends:** WEB-E2E-ENUMCODE-1, WEB-HANDLER-ENUMCODE-3

In the document served by the running server, every schema of `Skill` (a DTO field, a `List` element, a path parameter, a query parameter and a `List` query element) has an `enum` equal to `sleightOfHand`, `skill.athletics`, `STEALTH`, in declaration order and without any Java name of a coded constant, and every schema of `Level` has `LOW`, `MID`, `HIGH`.

### WEB-E2E-ENUMCODE-5 — A non-string value in a body field of a coded or an uncoded enum is refused as UNKNOWN_VALUE and the route is not run
- **kind:** req
- **depends:** WEB-E2E-ENUMCODE-1, WEB-E2E-ENUMCODE-2, WEB-E2E-ENUMCODE-3, WEB-CORE-JSON-21, WEB-HANDLER-BODYVALIDATION-11

In a body field of `Skill` (coded) and of `Level` (uncoded), each of `0`, `1`, `true`, `{}`, `[]` and `1.5` answers 422 `INVALID_BODY` with an `UNKNOWN_VALUE` violation on the member path whose `allowed` is exactly the codes of `Skill` and the names of `Level`, in declaration order. No value binds by ordinal, and the route is not run.
