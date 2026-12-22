### DATABASE-HANDLER-BAN-1 — A @Table class with another @Table class anywhere in its superclass chain is a build error naming the offending ancestor
- **kind:** req

The violation is `extends <ancestor> (via its superclass chain), which is itself a @Table entity`, naming the concrete ancestor that carries `@Table`, not merely the immediate superclass. It covers `@Table Base <- plain Middle <- @Table Leaf` (a one-hop check would silently pass this shape) and joins the single per-entity report.

### DATABASE-HANDLER-BAN-2 — A plain, non-@Table superclass is accepted
- **kind:** req
- **depends:** DATABASE-HANDLER-BAN-1

Attribute and hook inheritance is supported from a plain or `@TableSuperclass` superclass only.

### DATABASE-HANDLER-BAN-3 — The walk goes one hop at a time and stops at Object, an unresolvable ancestor or a non-plain ancestor with no violation
- **kind:** req
- **depends:** DATABASE-HANDLER-BAN-1

`firstTableAncestorOrNull` starts at the immediate superclass and stops the instant it reaches `java.lang.Object` (no superclass type), an ancestor it cannot resolve, or a resolved ancestor that is not a plain class. A visited set guards a cyclic or self-referential compiled hierarchy so the walk terminates. "Not proven `@Table`" is never a violation.

### DATABASE-HANDLER-BAN-4 — An unresolvable ancestor is skipped silently and an ancestor further up, even a @Table one, is then never reached
- **kind:** info
- **depends:** DATABASE-HANDLER-BAN-3, DATABASE-HANDLER-HIERARCHY-9

Unlike the hierarchy check of DATABASE-HANDLER-HIERARCHY-9 this is deliberately not a WARN: an unresolvable ancestor is the common, legal cross-module case (a base entity's own module compiles it), not a residual worth flagging on every such build.

### DATABASE-HANDLER-BAN-5 — Inheritance between two @Table classes is not provided
- **kind:** info

A `@Table` class extending another `@Table` class is single-table or joined inheritance with a discriminator, which this framework does not provide; attributes and hooks are inherited only through `@TableSuperclass` donors.

### DATABASE-HANDLER-BAN-6 — A class implementing KekropEntity without @Table is not diagnosed at build time
- **kind:** info
- **depends:** ENGINE-PREFILTER-1

`KekropEngine.process`'s probe-first pre-filter never builds a model for a class carrying none of the annotations any loaded handler declares (ENGINE-PREFILTER-1), and `Context` offers no full-build class enumeration, so a class that implements `KekropEntity` without `@Table` is not diagnosed at build time. It never registers, and the user meets a clear runtime error, not corrupted data or silently wrong bytecode.
