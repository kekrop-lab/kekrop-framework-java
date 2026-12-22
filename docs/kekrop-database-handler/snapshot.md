### DATABASE-HANDLER-SNAPSHOT-1 — An entity with a @BeforeUpdate hook in its visible chain gets a typed snapshot field, two accessors and two shell methods
- **kind:** req

Generated if and only if a `@BeforeUpdate` hook is present anywhere in the visible chain, the entity's own or a donor's: a hidden `private <Entity> kekropSnapshot` field, package-private `kekropSnapshotValue()` (returns that field) and `kekropRefreshSnapshot()`, and the shell's `snapshot(entity)` and `refreshSnapshot(entity)` overrides, which cast and delegate into them. An entity with no `@BeforeUpdate` carries none of this.

### DATABASE-HANDLER-SNAPSHOT-2 — kekropRefreshSnapshot allocates a fresh instance and copies the current values instance to instance with no JDBC
- **kind:** req
- **depends:** DATABASE-HANDLER-SNAPSHOT-1

The copy is allocated through the entity's own no-arg constructor (the guarantee `kekropFromRow` also relies on), receives every own `@Attribute` field's current value and the framework-owned id, and, when the matching effective flag is set, the hidden `kekropCreatedAt`, `kekropUpdatedAt` and `kekropExternalId` fields; it is then stored into `kekropSnapshot`.

### DATABASE-HANDLER-SNAPSHOT-3 — The snapshot is an independent instance that a later mutation of the entity never reaches
- **kind:** req
- **depends:** DATABASE-HANDLER-SNAPSHOT-2

`refreshSnapshot` then `snapshot` returns a typed copy unaffected by a later change of the entity it was copied from. Nothing generated here reads back from the copy.

### DATABASE-HANDLER-SNAPSHOT-4 — No setter guard defends against a caller mutating the returned old instance
- **kind:** info
- **depends:** DATABASE-HANDLER-SNAPSHOT-3

A caller that mutates the returned `old` changes nothing, because nothing downstream reads `old` back. Generating a setter guard into every attribute field would be real machinery protecting against something nobody does, so the Javadoc of `EntityAccess#snapshot` states the rule instead.

### DATABASE-HANDLER-SNAPSHOT-5 — Copying the hidden framework fields keeps changedAttributes silent on created_at, updated_at and external_id
- **kind:** req
- **depends:** DATABASE-HANDLER-SNAPSHOT-2

The snapshot copies the hidden `kekropCreatedAt`, `kekropUpdatedAt` and `kekropExternalId` fields too, so `KekropEntities.changedAttributes(old, this)` stays silent on `created_at`, `updated_at` and `external_id` (the latter's value is immutable after INSERT, `Table#externalId()`'s contract). A donor-inherited flag, a `createdAt`-only entity and an `updatedAt`-only entity each copy exactly the fields that exist.

### DATABASE-HANDLER-SNAPSHOT-6 — A donor carries a protected kekropCopySnapshotFields member, generated unconditionally and chained to its parent donor first
- **kind:** req

`protected void kekropCopySnapshotFields(<Donor> target)` copies this donor's own `@Attribute` fields from `this` into `target`, after `super.kekropCopySnapshotFields(target)` when the donor's immediate superclass is itself a donor. It is generated whether or not any entity below declares `@BeforeUpdate`, because the donor cannot know in advance.

### DATABASE-HANDLER-SNAPSHOT-7 — An entity under a donor calls the donor chain's copy on this before copying its own fields
- **kind:** req
- **depends:** DATABASE-HANDLER-SNAPSHOT-6

When its immediate superclass is a donor, `kekropRefreshSnapshot` first runs `this.kekropCopySnapshotFields(kekropCopy)`. The call is on `this` and not `super`, because the entity never overrides the inherited donor member, so ordinary virtual dispatch reaches the nearest donor's implementation, which cascades up. An entity with no donor superclass is unaffected.

### DATABASE-HANDLER-SNAPSHOT-8 — The copy reports exactly the changed attributes, a hook sees the last-synchronised donor value, and it works across packages and chain depths
- **kind:** req
- **depends:** DATABASE-HANDLER-SNAPSHOT-7

`KekropEntities.changedAttributes(snapshot, entity)` is empty when nothing changed and exactly the changed subset otherwise, never a spurious donor-attribute report; a `@BeforeUpdate` hook reading its `old` parameter's donor-declared field sees the last-synchronised value and not a default, even when the hook mutates its own donor attribute. Two-, three- and four-level chains, a donor and entity in different packages (no `IllegalAccessError`), a mixed-type copy preserving each type's semantics including null, and two entities sharing one donor each keeping an independent snapshot all work.

### DATABASE-HANDLER-SNAPSHOT-10 — kekropCopySnapshotFields is not an override chain, and the donor still never gets the snapshot field and accessors
- **kind:** info
- **depends:** DATABASE-HANDLER-SNAPSHOT-6, DATABASE-HANDLER-CHAIN-1

Each declaring donor types `target` to its own qualified name, mirroring `kekropBeforeUpdate`'s `old` parameter, so two donors' members never share a descriptor and the chain call is resolved by name (DATABASE-HANDLER-CHAIN-1). The member is `PROTECTED` unconditionally so a donor at the top of its chain is still a legal `super` target from another package. `kekropSnapshot`, `kekropSnapshotValue` and `kekropRefreshSnapshot` stay entity-only, because only the leaf entity has a shell for `CrudExecutor` to drive.

### DATABASE-HANDLER-SNAPSHOT-11 — The snapshot copy clones a BYTES value into a new array, in an entity and in every donor
- **kind:** req
- **depends:** DATABASE-HANDLER-SNAPSHOT-2, DATABASE-HANDLER-SNAPSHOT-3, DATABASE-HANDLER-SNAPSHOT-6, DATABASE-TYPE-23, DATABASE-CORE-VALUES-11

`kekropRefreshSnapshot` and `kekropCopySnapshotFields` copy a `BYTES` attribute through `JdbcValues.copyBytes` (DATABASE-CORE-VALUES-11) into a new array of the same content, and a `null` stays `null`, while the entity itself keeps the caller's array (DATABASE-TYPE-23). So a later in-place change of the entity's array never reaches the snapshot (DATABASE-HANDLER-SNAPSHOT-3), where every other attribute is copied by assigning the value.
