### DATABASE-HANDLER-NAMING-1 — An attribute's logical name is the explicit @Attribute name when non-empty, else the snake_case of the Java field name
- **kind:** req

The logical name (the column name) feeds the `id` and `version` name checks, the duplicate-name check, the `@Index.columns` existence check and the baked `AttributeMeta`. An empty `name()` counts as absent. A stored `name()` that is not a `String` (a malformed compiled annotation) throws an addressed `KekropDatabaseException` instead of a raw `ClassCastException`.

### DATABASE-HANDLER-NAMING-2 — toSnakeCase lower-cases, splits at camelCase boundaries, keeps an acronym run together and splits a capital after a digit
- **kind:** req

Every character is lower-cased and an underscore is inserted at each camelCase word boundary; a run of consecutive capitals is one acronym word, split only before the last capital when a lowercase letter follows (`userID` gives `user_id`, `URLPath` gives `url_path`); digits pass through unchanged, but a capital directly after a digit starts a new word (`order2Date` gives `order2_date`).

### DATABASE-HANDLER-NAMING-3 — A table's logical name is the explicit @Table name when non-empty, else the snake_case of the entity's simple name
- **kind:** req

The simple name is the substring after the last `.`. The same resolution names a `references` target's table in the baked `referenceTable`.
