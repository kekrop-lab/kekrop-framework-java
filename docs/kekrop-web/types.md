### WEB-TYPES-1 — The parameter type set is closed to String, int, long, boolean, BigDecimal, LocalDate, Instant, enums and lists of them
- **kind:** info
- **depends:** WEB-CORE-PARSE-1, WEB-CORE-PARSE-2, WEB-HANDLER-BINDING-4

`String`, `int` and `Integer`, `long` and `Long`, `boolean` and `Boolean`, `BigDecimal`, `LocalDate`, `Instant`, any enum, plus `List<T>` of those for repeated query keys and for comma-separated header items (WEB-HANDLER-BINDING-4). The runtime parsers of this set are WEB-CORE-PARSE-1 and WEB-CORE-PARSE-2.

### WEB-TYPES-2 — Dates are ISO-8601 and the format is deliberately not configurable
- **kind:** info
- **depends:** WEB-CORE-JSON-1

A URL is a machine address, not a human input field. The same ISO-8601 text is used in JSON bodies (WEB-CORE-JSON-1).

### WEB-TYPES-3 — LocalDateTime is not in the parameter type set because a zone-less wall clock in a public API is a design error
- **kind:** info
- **depends:** WEB-CORE-JSON-6

The exclusion is kept real for JSON bodies too (WEB-CORE-JSON-6).

### WEB-TYPES-4 — UUID is not in the parameter type set because an entity's identity is a long
- **kind:** info
- **depends:** DATABASE-TYPE-1

The type universe is derived from what the persistence half can represent (DATABASE-TYPE-1), not invented independently for the web half.

### WEB-TYPES-5 — The type set is a convention shared with the database feature, not a code dependency between the two features
- **kind:** info
- **depends:** DATABASE-TYPE-1, WEB-CORE-STRUCTURE-3

It follows the closed logical type set of the database feature (DATABASE-TYPE-1) by convention only; `kekrop-web` and `kekrop-database` stay mutually ignorant of each other (WEB-CORE-STRUCTURE-3).
