### DATABASE-INHERITANCE-1 — A @TableSuperclass donor shares fields, hooks and index declarations but is not an entity
- **kind:** info
- **depends:** DATABASE-INHERITANCE-13

It donates `@Attribute` fields, lifecycle hooks and `@Index` declarations to every `@Table` class below it in its hierarchy. It has no table, no `save()` and cannot be found or persisted directly; it exists only to be extended, directly or through a chain of further donors, by a class that is itself `@Table`. A donor may declare type parameters, which a `@Table` subclass binds in its `extends` clause (DATABASE-INHERITANCE-13).

### DATABASE-INHERITANCE-2 — A donor's columns are copied into each subclass's own table, base-first
- **kind:** info
- **depends:** DATABASE-INHERITANCE-1

There is no table shared between a donor and its subclasses, no join and no discriminator column; two unrelated entities extending one donor each get an independent copy of its columns. An entity's persisted fields are the union of the whole chain, ordered base-first.

### DATABASE-INHERITANCE-3 — The marker annotation is needed because a donor is built before any subclass uses it
- **kind:** info

A donor is woven, and its attributes fixed, when its own module is compiled, not when a subclass is compiled. Only classes explicitly marked `@TableSuperclass` are therefore processed; a plain superclass without the marker contributes nothing and may live outside the Kekrop build entirely.

### DATABASE-INHERITANCE-4 — Generated code is private per class and a donor may live in another module
- **kind:** info
- **depends:** DATABASE-INHERITANCE-2

Every class in the chain, donor and `@Table` subclass alike, carries its own woven members operating only on its own fields, and a subclass's generated members call its parent's through `super`. Nothing reaches into another class's fields, so a donor's fields may stay `private`. The donor's already-built class carries its generated members, so the donor and the entity may be in different modules, like ordinary Java inheritance.

### DATABASE-INHERITANCE-5 — A @Table or donor class must not have a @Table parent or a plain class between it and its donor
- **kind:** info
- **depends:** DATABASE-INHERITANCE-3, DATABASE-HANDLER-BAN-1, DATABASE-HANDLER-DONOR-4

A `@Table` class's immediate superclass must not itself be `@Table`; a `@TableSuperclass` class's immediate superclass must not be `@Table`; and a plain, unannotated class must not sit between a donor and the `@Table` subclass that extends it. Either shape silently drops the donor's fields and hooks from the woven result.

### DATABASE-INHERITANCE-6 — The donor carries the trigger marker so that a missing handler is diagnosed
- **kind:** info
- **depends:** DATABASE-ANNOTATION-7

A donor is woven at build time like a `@Table` entity. Without the `@KekropTrigger` marker, a donor compiled while `kekrop-database-handler` is absent from the plugin classpath would fail silently, because the engine recognizes a Kekrop trigger only by that marker: its fields and hooks would vanish from every subclass with no diagnostic.

### DATABASE-INHERITANCE-7 — @TableSuperclass declares indexes and the three flags with fixed defaults
- **kind:** req
- **depends:** DATABASE-ANNOTATION-4

`@TableSuperclass` has exactly the members `indexes` (default `{}`), `createdAt`, `updatedAt` and `externalId` (each default `false`).

### DATABASE-INHERITANCE-8 — A donor's indexes are materialized on each subclass and the effective set is a union by definition
- **kind:** info
- **depends:** DATABASE-ANNOTATION-14, DATABASE-HANDLER-INDEXES-1, DATABASE-HANDLER-INDEXES-2

A donor's `indexes()` are materialized on each `@Table` subclass's own table, with no shared index object. This is safe because an index carries no name: reconciliation compares by definition, so a copy on every table never collides. An entity's effective index set is the union by definition of its donor chain's indexes and its own; a subclass re-declaring an index its donor contributes collapses to exactly one.

### DATABASE-INHERITANCE-9 — A donor's index columns are validated against the donor's own visible chain at the donor's build
- **kind:** info
- **depends:** DATABASE-INHERITANCE-8, DATABASE-HANDLER-INDEXES-1, DATABASE-HANDLER-INDEXES-2

Every `@Index.columns` entry of a donor is checked in `kekrop-database-handler` against that donor's own `@Attribute` fields plus its ancestor donors', never against some subclass's fields, since a donor must not be able to name a column that only one subclass has.

### DATABASE-INHERITANCE-10 — A donor's flags resolve by monotone OR up the chain and the donor contributes only the flag
- **kind:** info
- **depends:** DATABASE-HANDLER-FLAGS-1

A framework-column flag (`createdAt`, `updatedAt`, `externalId`) is on for a `@Table` entity iff it is on in the entity's own annotation or in any donor above it. A subclass may switch a flag on that its donor left off but can never switch a donor's flag off, because an inherited column cannot be un-declared without making the donor's contract depend on who extends it. The donor contributes only the flag: the generated column lands on the `@Table` entity, resolved against its effective flag value.

### DATABASE-INHERITANCE-11 — The reserved column name ban follows the effective flag value
- **kind:** info
- **depends:** DATABASE-INHERITANCE-10, DATABASE-HANDLER-TIMESTAMP-7, DATABASE-HANDLER-FLAGS-4

A user attribute named `created_at` or `updated_at` fails the build when the effective flag is on; a donor-contributed attribute with that name therefore fails when the chain switches the flag on anywhere above it.

### DATABASE-INHERITANCE-12 — Lifecycle hooks are collected from the whole chain, base-first, and an overridden hook runs once
- **kind:** info
- **depends:** DATABASE-HANDLER-HOOKCHAIN-2, DATABASE-HANDLER-HOOKCHAIN-5

A hook is collected from the entity class and every donor in its hierarchy, ordered base-first, mirroring how `@Attribute` fields are collected. If a subclass overrides a donor's annotated method, the hook runs exactly once. A donor contributes behaviour to every subclass's generated members, which compose through `super`.

### DATABASE-INHERITANCE-13 — A generic donor's parameter reference becomes a foreign key on each subclass's own table, to the table that subclass binds
- **kind:** req
- **depends:** DATABASE-INHERITANCE-2, DATABASE-INHERITANCE-4, DATABASE-ANNOTATION-20

A `@TableSuperclass` may be generic, and a donor attribute carrying `referencesParameter` (DATABASE-ANNOTATION-20) is copied into each `@Table` subclass's own table with a foreign key to the table of the class that subclass substitutes for the parameter. Two `@Table` classes extending the same donor with different bindings each get a foreign key to their own bound table; no foreign key lives on the donor. The donor and the entities binding it may be in different modules.

### DATABASE-INHERITANCE-14 — Binding a donor parameter reference changes nothing in reconciliation, and re-binding replaces only the foreign key
- **kind:** req
- **depends:** DATABASE-INHERITANCE-13, DATABASE-CORE-RECONCILE-4, DATABASE-CORE-RECONCILE-6

The foreign key of a parameter reference is created by `AddForeignKey` and compared by `(column, referencedTable)` exactly like one declared through `references`; DDL, foreign-key naming and strict-mode classification are the same. Re-binding a subclass to another target plans exactly one `DropForeignKey` and one `AddForeignKey`, and never recreates the column.
