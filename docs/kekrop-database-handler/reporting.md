### DATABASE-HANDLER-REPORTING-1 — All violations of one entity are thrown as one addressed KekropDatabaseException
- **kind:** req

The message is `database validation failed for entity <qualified name> (<n> violation(s)):` followed by one line `\n  - <location>: <reason>; expected: <expectation>` per violation. Each violation names its field, method, class or index location, the reason and what was expected (everything in one pass).

### DATABASE-HANDLER-REPORTING-2 — Every check runs even when an earlier one fails, across attributes, references, indexes, hooks and hierarchy
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-1

A violation never stops the sweep of the rest of the entity: the per-field checks, the `references` and `ENUM` checks, the method and hook checks, the `KekropEntity` requirement, the constructor and nested-class checks, the table-inheritance ban, the donor-chain checks and the `@Index.columns` check all contribute to the same single exception.

### DATABASE-HANDLER-REPORTING-3 — A @Table or @TableSuperclass on a class that is not a plain class throws at once instead of being collected
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-1

`TableHandler` throws `@Table is only supported on a plain class; <qName> is not a plain class (interface/enum/record @Table entities are unsupported).` and `TableSuperclassHandler` throws `@TableSuperclass is only supported on a plain class; <qName> is not a plain class (interface/enum/record donors are unsupported).`, both as a `KekropDatabaseException`. A `@Table` entity implements `KekropEntity`, which only a class can do meaningfully, so this is structurally out of contract rather than one more per-field violation.

### DATABASE-HANDLER-REPORTING-4 — Reporting is complete per entity and not across the build, so the first invalid entity the engine reaches ends the run
- **kind:** info
- **depends:** ENGINE-RUNCOMPLETE-1

A build with several invalid entities fails on the first one the engine's class walk reaches, with a complete report for that one entity: not a silent partial report and not one report spanning every entity. `Handler.runComplete` (ENGINE-RUNCOMPLETE-1) is used for the change-log check only; entity violations are reported per entity.
