### DATABASE-HOOKS-1 — The three lifecycle hooks are member-less METHOD annotations with CLASS retention
- **kind:** req
- **depends:** DATABASE-ANNOTATION-3

`@BeforeInsert`, `@BeforeUpdate` and `@BeforeDelete` target only `METHOD`, have `CLASS` retention (invisible at runtime on a real annotated method) and declare no members.

### DATABASE-HOOKS-5 — The hook annotations are declarations only and the handler and core do the rest
- **kind:** info
- **depends:** DATABASE-CORE-HOOKS-2, DATABASE-HANDLER-HOOK-1, DATABASE-HANDLER-HOOK-3, DATABASE-HANDLER-SNAPSHOT-1

Discovering the annotated methods, validating the signature (parameter count and type, at most one hook of a kind per class), generating the typed snapshot copy and the invocation glue are `kekrop-database-handler`'s build-time concern; calling the hooks from the write path and refreshing the snapshot are core's (DATABASE-CORE-HOOKS-2). `KekropEntities.changedAttributes` is core, because only core holds the values and the attribute names.
