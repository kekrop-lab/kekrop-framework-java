### DATABASE-HANDLER-FLAGS-1 — A createdAt, updatedAt or externalId flag is on for an entity if it is on in its own @Table or in any @TableSuperclass donor above it
- **kind:** req
- **depends:** DATABASE-INHERITANCE-10

A subclass may switch a flag on that its donor left off, and can never switch a donor's flag off (monotone OR). A donor-on subclass-off entity, a donor-off subclass-on entity and a donor-on subclass-on entity each generate exactly one member set for the flag; a donor-off subclass-off one generates none; a three-level chain propagates the grandparent donor's flag. An entity with no donor superclass computes effective flags identical to its own annotation values.

### DATABASE-HANDLER-FLAGS-2 — The flags are resolved by one walk over immediate super-links, tolerant of unresolvable and non-donor ancestors
- **kind:** req
- **depends:** DATABASE-HANDLER-FLAGS-1

`TableHandler.resolveDonorChainTimestampFlags` collects each visited donor's `createdAt()`, `updatedAt()` and `externalId()` by single hops (the walk `collectDonorChainAttributeInfos` and `collectDonorChainIndexInfos` also use) and halts at a class that is not a donor or at no superclass; an unresolvable or non-donor ancestor contributes nothing.

### DATABASE-HANDLER-FLAGS-3 — A donor contributes only the flag and never the column
- **kind:** req
- **depends:** DATABASE-HANDLER-FLAGS-1

A donor has no table, so the hidden field, accessor, write accessor and the baked `AttributeMeta` and `IndexMeta` entries land on the `@Table` entity itself, resolved against its effective flag. The resolution happens at codegen time and is baked, never deferred to a run-time lookup, the way the donor chain's indexes are merged.

### DATABASE-HANDLER-FLAGS-4 — A reserved column name is checked against the subject entity's effective flag at the build of the entity that extends the donor
- **kind:** req
- **depends:** DATABASE-HANDLER-FLAGS-1

A donor-contributed `@Attribute` named `created_at`, `updated_at` or `external_id`, and the entity's own, fail the build at the extending entity's dispatch whichever flag source turned the flag on, with an addressed message naming the field and the donor. The donor's own build never reports it: `TableSuperclassHandler` passes all-`false` flags for its own fields, because a donor validated at its own dispatch is not a subject entity with an effective flag.

### DATABASE-HANDLER-FLAGS-5 — A donor with no extending entity never triggers the reserved-name check
- **kind:** info
- **depends:** DATABASE-HANDLER-FLAGS-4

A colliding field of a donor is caught only downstream, at whichever `@Table` entity eventually extends it.

### DATABASE-HANDLER-FLAGS-6 — The OR is monotone because an inherited column cannot be un-declared without making the donor's contract depend on who extends it
- **kind:** info

The donor's own build stays independent of its subclasses, and the same rule applies to the third flag `externalId`.
