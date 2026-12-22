### DATABASE-E2E-SAMPLE-1 — fetchPage returns the right rows and a non-negative total for an empty table, full and partial pages and a page past the end
- **kind:** req
- **depends:** DATABASE-E2E-SANDBOX-9, DATABASE-QUERY-15, DATABASE-CORE-QUERY-7, DATABASE-CORE-QUERY-8

Against a real PostgreSQL, `KekropQuery.fetchPage` on an empty table returns no items and a total of `0`; a full page, the last partial page, and a page past the end of the matching rows each return the right rows and the right, non-negative `countTotal`. A page past the end forces the fallback to a plain `COUNT(*)`, because the window function has no row to attach a total to (`KekropQuery#fetchPage`'s own contract).

### DATABASE-E2E-SAMPLE-2 — KekropPage.map reshapes the items without touching countTotal
- **kind:** req
- **depends:** DATABASE-E2E-SANDBOX-9

Mapping a fetched page leaves `countTotal` as it was and applies the function to `items`.

### DATABASE-E2E-SAMPLE-3 — and and or compose with all() and none() as specified
- **kind:** req
- **depends:** DATABASE-E2E-SANDBOX-9

`and(filter, all())` equals `filter`, `and(filter, none())` matches no row and `or(filter, none())` equals `filter`, evaluated against a real table.

### DATABASE-E2E-SAMPLE-4 — An in condition over an empty list matches no row
- **kind:** req
- **depends:** DATABASE-E2E-SANDBOX-9

`field(...).in(List.of())` matches no row.

### DATABASE-E2E-SAMPLE-5 — An in condition over 70 000 values succeeds and returns exactly the matching rows
- **kind:** req
- **depends:** DATABASE-E2E-SANDBOX-9, DATABASE-POSTGRES-WHERE-7

`field("id").in(...)` over a 70 000-element list, of which only three name a real row, succeeds and returns exactly those rows. This proves that the `= ANY(?)` single-array-parameter rendering of `PostgresDialect` clears the per-value bind-parameter cap that a one-`?`-per-value `IN (?, ?, ...)` would have hit.

### DATABASE-E2E-SAMPLE-6 — The paging suite is the end-to-end oracle for the paging and visibility slices and reuses Product
- **kind:** info
- **depends:** DATABASE-E2E-SAMPLE-1

The paging and conditions scenarios run against a real PostgreSQL in the sample app, because a unit test with a fake `Dialect` or `Connection` cannot prove them. They reuse the `Product` entity, since none of them needs a shape `Product` does not have.

### DATABASE-E2E-SAMPLE-7 — save stamps a canonical lowercase UUIDv7 external id that equals the stored column
- **kind:** req
- **depends:** DATABASE-E2E-SANDBOX-9, DATABASE-EXTERNALID-2, DATABASE-CORE-EXTERNALID-1

For an entity with `@Table(externalId = true)`, `save()` (the INSERT) sets `externalId()` to a canonical lowercase UUIDv7 that equals the value physically stored in the `external_id` column. The column is framework-owned: the entity declares no Java field, `@Attribute` or hook for it.

### DATABASE-E2E-SAMPLE-8 — A second save never changes the external id
- **kind:** req
- **depends:** DATABASE-E2E-SAMPLE-7

The UPDATE branch of `save()` leaves `external_id` unchanged, so the value is immutable after the INSERT.

### DATABASE-E2E-SAMPLE-9 — changedAttributes never reports the framework-owned external id column
- **kind:** req
- **depends:** DATABASE-E2E-SAMPLE-7

`ExternalIdEntity` carries an unrelated `@BeforeUpdate` hook, and `KekropEntities#changedAttributes(old, this)` inside it never reports `external_id`.

### DATABASE-E2E-SAMPLE-10 — getByExternalId finds a known value, returns empty for an unknown one and fails fast when the flag is off
- **kind:** req
- **depends:** DATABASE-E2E-SAMPLE-7, DATABASE-CONTROLLER-5, DATABASE-CORE-EXTERNALID-5

`KekropTableController#getByExternalId` returns the entity for a known value and `Optional.empty()` for an unknown one. On a table whose flag is off (`Product`) it fails fast with a `KekropDatabaseException` naming the entity class.

### DATABASE-E2E-SAMPLE-11 — The framework-owned unique index on external_id exists and PostgreSQL itself enforces it
- **kind:** req
- **depends:** DATABASE-E2E-SAMPLE-7

The index is present in `pg_indexes`, and a raw JDBC write that forces a second row's `external_id` to collide with an already persisted one is rejected by PostgreSQL. The framework never accepts a caller-supplied value, so no framework-level path could attempt the collision.

### DATABASE-E2E-SAMPLE-12 — Reconciling a populated pre-flag table backfills a distinct UUIDv7 into every row and ends NOT NULL with the unique index
- **kind:** req
- **depends:** DATABASE-E2E-SAMPLE-7

A table created and filled with raw SQL, with no `external_id` column (standing in for a pre-upgrade table), is reconciled through `KekropDatabase.open(...)` by an `ExternalIdEntity` whose flag is on: every pre-existing row gets a distinct valid UUIDv7 (asserted as a set of the expected cardinality, never merely non-null), the column ends `NOT NULL` and the unique index is present. This is the end-to-end counterpart of `SchemaReconciler`'s `AddColumn`, `BackfillGeneratedExternalId`, `SetNotNull` triple, driven through a real entity and not through the internal reconciler seam.

### DATABASE-E2E-SAMPLE-13 — A table-superclass donor with the external id flag gives the working column to its table subclass
- **kind:** req
- **depends:** DATABASE-E2E-SAMPLE-7

`ExternalIdDonor` (`@TableSuperclass(externalId = true)`, no `@Attribute` field) gives `ExternalIdGadgetEntity` (a plain `@Table` subclass leaving its own flag at the default) the column, stamped on INSERT, immutable and looked up, extending the monotone-OR donor composition already established for the two timestamp flags.

### DATABASE-E2E-SAMPLE-14 — An entity with the flag off has no external id column or index and externalId throws
- **kind:** req
- **depends:** DATABASE-E2E-SAMPLE-7

`Product` (every built-in flag at its default) has no `external_id` column, no unique index on it, and calling `externalId()` throws the addressed "flag not enabled" exception instead of returning `null`.

### DATABASE-E2E-SAMPLE-15 — The external id suite is the standing oracle of the built-in external id feature
- **kind:** info
- **depends:** DATABASE-E2E-SAMPLE-7

The external id scenarios cover the framework-owned, opaque public `external_id` column: a UUIDv7 generated once at INSERT, immutable, looked up through `getByExternalId` and backed by a framework-owned unique index, driven through the handler-generated glue and the `EntityAccess`/`CrudExecutor` write path against a real PostgreSQL. They mirror the built-in row timestamps scenarios for `createdAt` and `updatedAt`.

### DATABASE-E2E-SAMPLE-16 — A package-private table entity in its own package round-trips insert, find, update and delete through the public API
- **kind:** req
- **depends:** DATABASE-E2E-SANDBOX-9, MAVEN-PLUGIN-REGISTRAR-2

Insert, find, update and delete of the package-private `Crate` entity, in its own sub-package `org.kekrop.it.sample.crate`, work through `KekropDatabase`. If `KekropDatabase.open(...)` cannot discover and instantiate `CrateKekropRegistrar` through `ServiceLoader` (a missing or stale `META-INF/services` entry), or the per-entity registrar cannot reach `Crate`'s `Class` without a class literal, the suite fails at `open(...)` time before any CRUD assertion runs.

### DATABASE-E2E-SAMPLE-17 — Crate is the link-time oracle for package-private entities and its registrar is per entity in the entity's own package
- **kind:** info
- **depends:** DATABASE-E2E-SAMPLE-16

A class literal to a package-private type from a different package fails to link (`IllegalAccessError`) when the registrar loads. The generated registrar is per entity (`<Entity>KekropRegistrar`), lives in the same package as its entity and builds its class literal directly; `kekrop-maven-plugin` emits the `META-INF/services` resource after every `kekrop:generate` run. `Crate` has no `public` modifier and lives in its own sub-package, reproducing the reported consumer layout; it has two `@Attribute` fields, small on purpose.

### DATABASE-E2E-SAMPLE-18 — A generic donor bound by two table subclasses to different tables gives each subclass table its own foreign key to its own bound table
- **kind:** req
- **depends:** DATABASE-INHERITANCE-13

`DonorRefNameBase` (a generic `@TableSuperclass` whose `entryId` carries `referencesParameter`) is bound by `DonorRefEntryName` to `DonorRefEntry` and by `DonorRefShelfName` to `DonorRefShelf`. After `KekropDatabase.open(...)` the catalog (`pg_constraint`) holds exactly one foreign key on each subclass table, on the column `entry_id`: the `DonorRefEntryName` table references the `DonorRefEntry` table, the `DonorRefShelfName` table references the `DonorRefShelf` table.

### DATABASE-E2E-SAMPLE-19 — The self-reference shape gives the entity's own table a foreign key to itself
- **kind:** req
- **depends:** DATABASE-INHERITANCE-13

`DonorRefEntry` extends `DonorRefEntryBase<DonorRefEntry>` (the shape `EntryBase<S extends EntryBase<S>>`), whose `parentId` carries `referencesParameter`. After `open(...)` the `DonorRefEntry` table has exactly one foreign key, on `parent_id`, referencing the `DonorRefEntry` table itself.

### DATABASE-E2E-SAMPLE-20 — A reference to an existing bound row is accepted
- **kind:** req
- **depends:** DATABASE-E2E-SAMPLE-18, DATABASE-E2E-SAMPLE-19

Saving a `DonorRefEntryName` whose `entryId` is the id of a saved `DonorRefEntry`, and a `DonorRefEntry` whose `parentId` is the id of another saved `DonorRefEntry`, succeeds and stamps the id.

### DATABASE-E2E-SAMPLE-21 — A dangling bound reference is refused with a foreign key violation
- **kind:** req
- **depends:** DATABASE-E2E-SAMPLE-18

Saving a `DonorRefEntryName` whose `entryId` matches no `DonorRefEntry` row throws `KekropDatabaseException` whose cause is an `SQLException` with SQLSTATE `23503`. PostgreSQL itself enforces the constraint, so the foreign key is a working one and not catalog decoration.

### DATABASE-E2E-SAMPLE-22 — A bound reference is checked against the table its subclass binds and not against another bound table
- **kind:** req
- **depends:** DATABASE-E2E-SAMPLE-18

An id that exists only in the `DonorRefEntry` table, used as the `entryId` of a `DonorRefShelfName` (bound to `DonorRefShelf`), is refused with `KekropDatabaseException` whose cause carries SQLSTATE `23503`. One donor attribute therefore resolves to a different target per subclass, never to a shared one.

### DATABASE-E2E-SAMPLE-23 — A dangling self-reference is refused with a foreign key violation
- **kind:** req
- **depends:** DATABASE-E2E-SAMPLE-19

Saving a `DonorRefEntry` whose `parentId` matches no `DonorRefEntry` row throws `KekropDatabaseException` whose cause carries SQLSTATE `23503`.

### DATABASE-E2E-SAMPLE-24 — A second open leaves every foreign key of the donor reference entities with the same catalog oid
- **kind:** req
- **depends:** DATABASE-E2E-SAMPLE-18, DATABASE-E2E-SAMPLE-19, DATABASE-INHERITANCE-14

After a second `KekropDatabase.open(...)` over the converged schema, each of the three foreign keys (`DonorRefEntry.parent_id`, `DonorRefEntryName.entry_id`, `DonorRefShelfName.entry_id`) has the same `pg_constraint` oid as after the first: nothing was dropped or re-created.

### DATABASE-E2E-SAMPLE-25 — The donor reference suite is the standing oracle of the generic donor parameter reference
- **kind:** info
- **depends:** DATABASE-INHERITANCE-13

The donor reference scenarios cover a `referencesParameter` foreign key on a generic `@TableSuperclass`, resolved per `@Table` subclass from its `extends` clause by the real plugin and handler and driven against a real PostgreSQL: the catalog shape of the foreign keys, the database's own refusal of a dangling reference, and the stability of the constraints across a second reconciliation. The entities live in the `donorref` package of the sample sandbox under the `DonorRef` prefix, so no other suite shares their tables. They mirror the donor external id scenarios, which do the same for a flag contributed by a donor.
