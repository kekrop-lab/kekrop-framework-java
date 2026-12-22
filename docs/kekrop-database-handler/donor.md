### DATABASE-HANDLER-DONOR-1 — A donor is not an entity: it holds shared attributes that an entity below it inherits
- **kind:** req

A class marked `@TableSuperclass` has no table, no `save()` and nothing to persist or find. `TableSuperclassHandler` validates it, and on zero violations weaves its own `protected` `kekropHydrateAttributes(ResultSet) throws SQLException` (an optional `super.kekropHydrateAttributes(row)` first, then one assignment per own `@Attribute` through the shared `buildJdbcReadCall`, target `this.field`), `kekropAttributeValue(String)` (own arms, then `return super.kekropAttributeValue(...)` or the unknown-name throw at the top of the chain) and `kekropCopySnapshotFields`. A violating donor is left byte-for-byte untouched.

### DATABASE-HANDLER-DONOR-2 — An entity under a donor hydrates the whole chain with one plain call and answers attributes through a protected override
- **kind:** req
- **depends:** DATABASE-HANDLER-DONOR-1

An entity's static `kekropFromRow` calls `entityLocal.kekropHydrateAttributes(row)` exactly once, a plain instance call and not `super`, when its immediate superclass is a donor; that call cascades up through each donor's `super` call. It is legal across a package boundary because the access sits inside the entity's own declared type (JLS 6.6.2). The entity's `kekropAttributeValue` is `PROTECTED`, never package-private, whenever a donor superclass exists (an override must not narrow access), and `PACKAGE_PRIVATE` otherwise; the class at the top of its chain throws, every other delegates.

### DATABASE-HANDLER-DONOR-3 — TableMeta for an entity is the donor chain's contribution first, then its own
- **kind:** req
- **depends:** DATABASE-HANDLER-DONOR-1, DATABASE-HANDLER-DONOR-9

`collectDonorChainAttributeInfos` walks up from the immediate superclass by single hops, never enumerating, collecting each visited donor's resolved `@Attribute` facts in top-down order (the topmost donor first); the baked attribute list takes that list first and the entity's own after, so schema reconciliation creates every column in the entity's own table. A donor attribute carrying `referencesParameter` is resolved against the entity at that point (DATABASE-HANDLER-DONOR-9). The thrown-away violations of the donor's own fields are that donor's own concern.

### DATABASE-HANDLER-DONOR-4 — A donor's own immediate superclass must not be @Table, and an unannotated class between a donor and a class is a build error
- **kind:** req
- **depends:** DATABASE-HANDLER-DONOR-1

Checks 1 and 2 of the four donor validations. A donor extending a `@Table` class is a violation (inheritance mapping, out of scope). The unannotated-gap walk starts at the immediate superclass and goes up only while each ancestor is unannotated; it fires only when the first annotated ancestor is a donor and at least one unannotated hop was crossed (a direct donor link is the ordinary case), and an unresolvable ancestor anywhere stops it with no violation and no WARN.

### DATABASE-HANDLER-DONOR-5 — Two attributes anywhere in the visible donor chain must not share a logical name, and a donor member must not use a reserved name
- **kind:** req
- **depends:** DATABASE-HANDLER-DONOR-1, DATABASE-HANDLER-VALIDATION-13

Checks 3 and 4. Both handlers check the visible chain: `TableHandler` seeds the name map from the entity's own fields before walking its donors, `TableSuperclassHandler` from the donor's own fields before walking that donor's ancestors, so a collision is caught at whichever build first has both ends visible; a field name shadowed in a donor with distinct logical names maps to two distinct columns, and shadowed names with no override collide on the default logical name. A donor member named like one of the reserved members (DATABASE-HANDLER-VALIDATION-13) is a violation.

### DATABASE-HANDLER-DONOR-6 — A donor's own fields get the same per-field rules as an entity's, validated only at the donor's own build
- **kind:** req
- **depends:** DATABASE-HANDLER-DONOR-1, DATABASE-HANDLER-VALIDATION-19

Primitive, final, id and version names, parameter applicability, references and `ENUM` checks reuse `TableHandler.validateAttribute`; the `referencesParameter` checks of DATABASE-HANDLER-VALIDATION-19 run at the donor's build too. An entity reading a donor's attributes for baking never re-reports the donor's violation against a different class. Two unrelated violations on the same entity are both reported together.

### DATABASE-HANDLER-DONOR-7 — Processing order is irrelevant: a reversed discovery order gives the same result, and entities sharing a donor are woven independently
- **kind:** req
- **depends:** DATABASE-HANDLER-CHAIN-1

A donor is woven entirely within its own module's build, and a chain call is resolved by name, so `after()` is empty. Two chains of different depth (two to four levels), two entities sharing one donor, and a donor and entity built in different orders all produce the same output.

### DATABASE-HANDLER-DONOR-8 — A donor must be a plain class
- **kind:** req
- **depends:** DATABASE-HANDLER-REPORTING-3

A `@TableSuperclass` on an interface, enum or record throws at once (DATABASE-HANDLER-REPORTING-3).

### DATABASE-HANDLER-DONOR-9 — A donor attribute's referencesParameter is resolved at each entity's own build through the generic superclass chain
- **kind:** req
- **depends:** DATABASE-HANDLER-DONOR-3, DATABASE-HANDLER-VALIDATION-21

For each donor attribute carrying `referencesParameter`, the entity substitutes the type variable through the generic superclass signatures from the entity up to the declaring donor, including a pass-through by an intermediate donor (`Mid<X> extends NameBase<X>`, `RaceName extends Mid<RaceEntry>`). The result is the attribute's reference target, after which the path of a fixed `references` applies unchanged. Resolution reads the class files and the generic signatures only, never loads a class; two entities sharing one donor with different bindings are resolved independently.
