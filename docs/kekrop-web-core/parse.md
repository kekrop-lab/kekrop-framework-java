### WEB-CORE-PARSE-1 — ValueParsers has one static entry point per accepted type plus a list variant of each, and no runtime type switch
- **kind:** req

`ValueParsers` has `parseString`, `parseInt`, `parseLong`, `parseBoolean`, `parseBigDecimal`, `parseLocalDate`, `parseInstant` and `parseEnum(name, raw, Class)`, each taking the parameter name and the raw text, and a `parse<Type>List` variant of each taking the parameter name and a `List<String>` (`parseEnumList` also takes the enum class). There is no runtime type switch anywhere: generated code calls the entry point for the type it was built against.

### WEB-CORE-PARSE-2 — Each parser accepts exactly its own textual form and reports any other as a KekropValueParseException
- **kind:** req

`parseString` returns the raw text unchanged. `parseInt` and `parseLong` accept what `Integer.parseInt` and `Long.parseLong` accept. `parseBoolean` accepts `true` and `false` ignoring case and nothing else. `parseBigDecimal` accepts what `new BigDecimal(String)` accepts. `parseLocalDate` and `parseInstant` accept the ISO-8601 forms of `LocalDate.parse` and `Instant.parse`. `parseEnum` accepts the exact constant name, case-sensitively. Any other value throws `KekropValueParseException` with expected type `int`, `long`, `boolean`, `BigDecimal`, `LocalDate`, `Instant`, or the enum class's simple name.

### WEB-CORE-PARSE-4 — A list variant parses every element in order and the first failing element names itself
- **kind:** req
- **depends:** WEB-CORE-PARSE-1

The result is a new list in input order (empty for an empty input); an element that fails to parse throws the same `KekropValueParseException` the single-value parser would, naming the parameter and the offending raw value, and later elements are not parsed.

### WEB-CORE-PARSE-5 — A parse failure says why: UNKNOWN_VALUE with the allowed codes for an enum, INVALID_VALUE for everything else
- **kind:** req
- **depends:** ENUM-CODE-CONTRACT-1

`KekropValueParseException` extends `KekropBadRequestException`, carries `@ErrorCode("MALFORMED_REQUEST")`, has the message `Parameter '<name>' must be a valid <type>, got '<raw>'.` and exposes `parameterName()`, `expectedType()`, `reason()` and `allowedValues()`. `reason()` is `Reason.UNKNOWN_VALUE` for an enum value that matched nothing (then `allowedValues()` lists the enum's codes in declaration order: the codes of ENUM-CODE-CONTRACT-1, which for the name-based `parseEnum` and `parseEnumList` are the constants' Java names) and `Reason.INVALID_VALUE` for every other failure (then `allowedValues()` is empty). `allowedValues()` is unmodifiable. The public constructors `(name, type, raw)` and `(name, type, raw, cause)` produce `INVALID_VALUE`; the enum case is built through the static `unknownValue(...)`.

### WEB-CORE-PARSE-6 — A mandatory group member the request did not supply throws KekropMissingValueException
- **kind:** req

`KekropMissingValueException(parameterName, source)` is final, extends `KekropBadRequestException`, has the message `Missing required <source> parameter '<name>'`, exposes `parameterName()` and carries no `@ErrorCode` of its own.

### WEB-CORE-PARSE-7 — A missing value is told from an unconvertible one structurally and is indistinguishable to older catch clauses
- **kind:** info
- **depends:** WEB-CORE-PARSE-6

A mandatory group member's accessor throws this subtype instead of a bare `KekropBadRequestException`, so `REQUIRED` is told from an unconvertible value without parsing a message. It deliberately carries no `@ErrorCode`, so every catch clause and code resolution that handles a `KekropBadRequestException` treats it identically (the socket connect path relies on that).

### WEB-CORE-PARSE-8 — ValidatableGroup is the seam a generated group implementation implements so a dispatcher can collect every violation eagerly
- **kind:** info
- **depends:** WEB-HANDLER-VALIDATION-1

`ValidatableGroup.collectViolations(List<KekropViolation>)` is implemented by generated group implementations only, never by consumer code. It lives in this module because the handler can reference this module only by qualified name, exactly like `ValueParsers`. How generated code uses it is WEB-HANDLER-VALIDATION-1.

### WEB-CORE-PARSE-9 — KekropValueParseException stays a 400 MALFORMED_REQUEST KekropBadRequestException because it is still the backstop
- **kind:** info
- **depends:** WEB-CORE-PARSE-5

A generated dispatcher does not answer it for a bound value, but it remains the backstop for an accessor called outside the eager validation and for the catch retained in generated code; changing its code or base would silently change that backstop and every catch clause written against the hierarchy.

### WEB-CORE-PARSE-10 — The by-code enum parsers match the raw text exactly against the enum's codes, which the generated code supplies in declaration order
- **kind:** req
- **depends:** WEB-CORE-PARSE-1, WEB-CORE-PARSE-4, WEB-CORE-PARSE-5, ENUM-CODE-CONTRACT-1, ENUM-CODE-CONTRACT-3

`ValueParsers` has a by-code counterpart of `parseEnum` and of `parseEnumList`. Each takes the enum class and the enum's codes in declaration order, read by the build and passed by generated code, so request-time parsing reads no annotation and does no reflection beyond the enum class's own constants. The raw text is matched exactly (case-sensitive) against the codes and yields the constant at the matching position; a constant without `@Code` is matched by its Java name, and the Java name of a constant whose code differs is not accepted. A miss throws `KekropValueParseException` with `Reason.UNKNOWN_VALUE`, the enum class's simple name as expected type and `allowedValues()` equal to the codes in declaration order. The list counterpart parses every element in order and the first miss names itself (WEB-CORE-PARSE-4). The name-based `parseEnum` and `parseEnumList` stay, unchanged, for generated code that passes no codes.

### WEB-CORE-PARSE-11 — A by-code enum parser refuses a code array that does not fit the enum as a programming error
- **kind:** req
- **depends:** WEB-CORE-PARSE-10

A by-code enum parser (single and list) throws `IllegalArgumentException` when the number of codes differs from the number of constants of the enum class, or when the codes contain a `null`. This is a defect in the generated code, not a bad request, so it is never a `KekropValueParseException` and never reaches the client as a 400.

### WEB-CORE-PARSE-12 — The by-code enum parsers use the code array as given, without copying it, because generated code passes a fresh literal per call
- **kind:** info
- **depends:** WEB-CORE-PARSE-10, WEB-CORE-PARSE-11

The by-code parsers neither copy nor modify the code array they receive; they check it against the enum on every call (WEB-CORE-PARSE-11) and read it as the list of allowed values on a miss. They are written for generated code, which builds the array literal inside the call, so a defensive copy would only add an allocation per request. A caller outside generated code must not change an array it has passed while a parse is running.
