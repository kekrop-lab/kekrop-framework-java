# `kekrop-database`: reference

The details behind the [`kekrop-database` README](README.md). Read the README first: it shows the shortest working
example and lists every annotation. Schema evolution has its own page: [Schema changes](SCHEMA-CHANGES.md).

## Contents

1. [Declare an entity](#declare-an-entity)
2. [Shared entity superclasses](#shared-entity-superclasses-tablesuperclass)
3. [Open a database](#open-a-database)
4. [CRUD through the entity and the table controller](#crud-through-the-entity-and-the-table-controller)
5. [Entity lifecycle hooks](#entity-lifecycle-hooks)
6. [Optimistic locking](#optimistic-locking)
7. [Transactions](#transactions)
8. [The raw lane](#the-raw-lane)
9. [Dialect specificity](#dialect-specificity)
10. [What is not supported](#what-is-not-supported)
11. [What fails the build](#what-fails-the-build)
12. [Readiness and metrics](#readiness-and-metrics)

---

## Declare an entity

A `@Table`-annotated class implements `KekropEntity` and declares its persisted columns with
`@Attribute` — only annotated fields are persisted, there is no auto-mapping:

```java
import java.math.BigDecimal;
import org.kekrop.database.Attribute;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Table;

@Table
public class Product implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 100, notNull = true)
    private String name;

    @Attribute(type = ColumnType.DECIMAL, precision = 10, scale = 2, notNull = true)
    private BigDecimal price;

    @Attribute(type = ColumnType.BOOL, notNull = true)
    private Boolean active;

    public Product() {
    }

    // ... constructor, getters/setters for your own fields ...

    // Deliberately NO id()/save()/delete() override: the handler generates all three at build time.
}
```

* **No `@Id`.** Every entity gets an implicit, framework-owned surrogate `id` (`Long`, DB-generated).
  Declaring an `@Attribute` named `id` is a build-time error.
* **The closed `ColumnType` set** — `STRING`/`TEXT` (`String`), `INT` (`Integer`), `LONG` (`Long`),
  `BOOL` (`Boolean`), `DECIMAL` (`java.math.BigDecimal`), `TIMESTAMP` (`java.time.Instant`), `DATE`
  (`java.time.LocalDate`), `ENUM` (any `Enum` type — see below), `JSONB` (a JSON document held as a
  `String` — see below), `UUID` (`java.util.UUID`, a native PostgreSQL `uuid` — see below), `BYTES` (`byte[]`, a PostgreSQL `bytea` — see below) — is the only vocabulary annotations
  speak; there is no raw SQL/DDL escape hatch on `@Attribute` itself. Entity fields use wrapper/reference
  types only (never a primitive); nullability is governed solely by `notNull` — a `null` written into a
  `notNull` attribute fails at save time with `KekropConstraintViolationException`, not at the annotation
  level.
* **UUID attributes** — `@Attribute(type = ColumnType.UUID)` on a `java.util.UUID` field stores a native
  PostgreSQL `uuid` value. The value travels as the `UUID` object itself, saved and loaded without any
  text step; a `String` is never accepted in its place, and the framework neither parses nor renders UUID
  text. A `UUID` attribute takes no `length`, `precision` or `scale`, and the type and the Java field must
  agree both ways (a `UUID` attribute on a non-`UUID` field, or a `java.util.UUID` field with another
  type, fails the build). It works in `@Index` columns (B-tree) and in conditions: `eq`, `notEq`, `in`,
  `isNull`, `isNotNull` and the ordering operators take `java.util.UUID` values (a `String` is refused,
  never parsed); `like`/`likeIgnoreCase` on a `UUID` attribute throw `KekropDatabaseException`, as on any
  non-text attribute. Changing a column from or to `UUID` is an ordinary type mismatch: no automatic cast
  or data conversion.
* **JSON documents** — `@Attribute(type = ColumnType.JSONB)` on a `String` field stores a PostgreSQL
  `jsonb` value. The framework takes no JSON library dependency: the application owns the text, and the
  value is written and read whole. A Java `null` is SQL `NULL`, while the string `"null"` is an ordinary
  JSON value. PostgreSQL normalizes a stored `jsonb` (whitespace, key order, duplicate keys), so the text
  read back may differ from the text written; compare JSON values, not texts. Declaring `JSONB` on a
  field that is not a `String` fails the build. `KekropCondition.field(name)` on such an attribute also
  offers `contains`, `containedBy`, `hasKey`, `hasAnyKey` and `hasAllKeys`, and `path(...)` compares the
  text found at a path with the usual string operators; a `null`, an empty key or an empty path is
  refused at construction. There is no jsonpath operator and no `jsonb`-returning accessor.
* **Binary data** — `@Attribute(type = ColumnType.BYTES)` on a `byte[]` field stores a PostgreSQL `bytea`
  value, written and read whole (no streaming, no large object). `length` is the optional maximum size in
  **bytes**; with no `length` there is no limit. A value over the limit is refused before any SQL with
  `KekropConstraintViolationException` (naming entity, attribute, size and limit); on an upsert the
  candidate is checked before the transaction, so a `@BeforeInsert` hook cannot shorten it. The limit is a
  framework check, not a column property, so it takes no part in schema reconciliation. `null` is SQL `NULL`;
  an empty array is a stored non-null value. The entity keeps the caller's array (no copy), and change
  detection compares by content. A `BYTES` attribute cannot be an index key, a unique key or a `references`
  target (the build fails), and `sortedBy` or a condition over it is refused at the call, before any SQL,
  like `JSONB`. Declaring `BYTES` on a field that is not `byte[]` fails the build.
* **Collation** — `@Attribute(collation = "ru-x-icu")` on a `STRING` or `TEXT` attribute creates the column
  with that collation (PostgreSQL `COLLATE`), and an index on the column and `sortedBy` over it follow it,
  ascending and descending, with no per-query `COLLATE`. The default `""` declares none: the database's own
  default applies and the collation is never compared. A declared collation is reconciled like any other
  column property — a difference is applied, in strict mode too, as a non-destructive `ALTER COLUMN ... TYPE
  ... COLLATE` — and a collation the database lacks for its encoding fails `open` before any DDL (on
  PostgreSQL the ICU ones, such as `ru-x-icu` and `en-x-icu`, must exist in the database). A collation on
  any other column type fails the build. There is no per-index or per-sort collation.
* **Enum-valued attributes** — `@Attribute(type = ColumnType.ENUM, length = 10)` on a plain Java `enum`
  field — accept **any** `Enum` type, unlike every other `ColumnType`, whose Java-type set is a fixed
  1:1 table:

  ```java
  @Attribute(type = ColumnType.ENUM, length = 10)
  private Status status;

  enum Status { ACTIVE, SUSPENDED, DELETED }
  ```

  Stored as `varchar(length)` — byte-for-byte the same physical rendering as `STRING` (default length
  255) — via `Enum#name()`, never `Enum#ordinal()`, so reordering the enum's constants never breaks
  already-stored rows; adding a new constant moves no DDL. There is no database-level enum type and no
  `CHECK` constraint. On every `open(...)`, alongside schema reconciliation, the framework runs one
  `SELECT DISTINCT` per enum column against the real stored values and fails the open with an addressed
  exception naming the table, the column, and every offending value if any stored value is not one of
  the enum's current constants — a corrupted or since-renamed enum value is caught once at boot, not
  later, row by row, by whichever request happens to read it first.
* **`save()`/`delete()`/`id()` are `default` methods on `KekropEntity`** with a diagnostic throw —
  calling any of them on a class the kekrop build never processed fails fast with a
  `KekropDatabaseException` naming the concrete class, never a silent no-op.
* **`isPersisted()`/`requireId()`** round out the entity's id-derived API: `isPersisted()` answers "has
  this entity been persisted yet" — `true` once `id()` returns non-`null`, `false` while it is still
  `null` — so application code never re-derives the check as a raw `id() == null` comparison.
  `requireId()` hands back the unboxed `long` id for a caller that already knows the entity is
  persisted (typically because it checked `isPersisted()` first), and throws `IllegalStateException`
  if it turns out not to be. Both are `default` methods like `save()`/`delete()`/`id()` above, so the
  same `KekropDatabaseException` diagnostic fires if the implementing class was never processed by the
  kekrop build.
* **Foreign keys** are an attribute *property* (`@Attribute(references = Other.class)`), never a
  distinct type; the referencing attribute's `type` must be `LONG`.
* **Indexes** are declared on `@Table(indexes = {@Index(columns = {"name"})})` — see
  [Dialect specificity](#dialect-specificity) for the one dialect-specific
  escape hatch, `@Index.where`. `@Index(columns = {"doc"}, method = IndexMethod.GIN)` declares a GIN
  index over a `JSONB` column, with `operatorClass` set to `GinOperatorClass.JSONB_OPS` (the default) or
  `JSONB_PATH_OPS`; a unique GIN index fails the build.
  A GIN **trigram** index over `STRING`/`TEXT` columns — the index that backs `like`/`likeIgnoreCase`
  searches — states both members explicitly: `@Index(columns = {"name"}, method = IndexMethod.GIN,
  operatorClass = GinOperatorClass.TRGM_OPS)`. The build infers neither member from the other or from the
  column types: `TRGM_OPS` without `method = GIN`, `GIN` over `STRING`/`TEXT` without `TRGM_OPS`, and
  `TRGM_OPS` over a column that is neither `STRING` nor `TEXT` all fail the build. When reconciliation of
  a `MANAGED` table meets a `TRGM_OPS` index it first creates the `pg_trgm` extension (before any table,
  column or index change, in strict and auto mode alike); the framework never drops it, even after the
  last trigram index is removed. The database user therefore needs the `CREATE` privilege on the database,
  or an administrator installs it once beforehand (`CREATE EXTENSION pg_trgm`); otherwise `open` fails
  with a `KekropDatabaseException` whose SQL names `pg_trgm`, and nothing else is created or changed.
  `@Index(columns = {"email"}, unique = true, nullsNotDistinct = true)` declares a unique B-tree index in
  which NULLs are equal (PostgreSQL `NULLS NOT DISTINCT`): a second row equal to an existing
  one in every indexed column, NULLs included, is refused, and a save surfaces it as a
  `KekropDatabaseException` wrapping the JDBC failure. Without the flag two NULLs are distinct. The flag is
  legal only with `unique = true` and only on a B-tree index; `nullsNotDistinct = true` without `unique`
  or on a GIN index fails the build.
  Changing `method`, `operatorClass` or `nullsNotDistinct` is an index definition change like any other. A `@Table` entity may also inherit indexes from `@TableSuperclass`
  donors in its hierarchy; the effective set is the union-by-definition of all indexes in the chain.
* **Schema ownership** — `@Table(schemaMode = SchemaMode.MANAGED)` (the default): the framework reconciles
  this table to match the model exactly on every `open(...)`, including dropping orphan
  tables/columns under its configured table-name prefix unless `schemaDropOrphans = false`.
  `SchemaMode.MANUAL` hands DDL entirely to you; the framework generates CRUD only and never touches
  that table's schema.
* **Built-in row timestamps** — `@Table(createdAt = true, updatedAt = true)` (both default `false`): opt
  an entity into framework-owned `created_at` and `updated_at` columns. These are stamped automatically
  at `INSERT` (both) and `UPDATE` (`updated_at` only), exactly like the implicit `id` and `version`
  columns — there is no corresponding `@Attribute` field and the user's code cannot write them. Timestamps
  are read via `createdAt()`/`updatedAt()` accessors generated on `KekropEntity`. A `@TableSuperclass`
  donor can carry the same flags; the effective value is resolved by monotone OR up the inheritance chain
  (a subclass may turn a flag ON that its donor left off, but cannot turn a donor's flag OFF). Timestamps
  are truncated to microseconds (the PostgreSQL `timestamp` resolution) so the in-memory value read back
  equals the database value.
* **Built-in external id** (declared here) — `@Table(externalId = true)` (default `false`): opts an entity into a framework-owned, opaque
  `external_id` column — a UUIDv7 (RFC 9562), rendered as the canonical 36-char lowercase hyphenated
  string, generated once by the framework at `INSERT` and never written again. Exactly like `id`/
  `version`/`created_at`/`updated_at`, there is no corresponding `@Attribute` field, no setter, and the
  column name is not configurable — the framework never accepts a caller-supplied value at all. Read via
  the `externalId()` accessor on `KekropEntity`, and looked up via
  `KekropTableController.getByExternalId(String)`, the counterpart of `get(long id)`. A `@TableSuperclass`
  donor can carry the same flag, resolved by the same monotone-OR rule as the timestamp flags. Calling
  `externalId()` on an entity whose effective flag is `false` fails fast with a `KekropDatabaseException`
  naming the entity class and the flag, exactly like `createdAt()`/`updatedAt()`'s own flag-off contract —
  never a silent `null`.

## Shared entity superclasses (`@TableSuperclass`)

A `@TableSuperclass`-annotated class is a donor of shared columns, indexes, and lifecycle hooks to
every `@Table` entity below it in the class hierarchy — without having a table of its own:

```java
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.TableSuperclass;
import org.kekrop.database.BeforeInsert;
import org.kekrop.database.BeforeUpdate;
import java.time.Instant;

@TableSuperclass(
    createdAt = true,
    updatedAt = true,
    indexes = {@Index(columns = {"active"})}
)
public abstract class AuditedEntity {
    @Attribute(type = ColumnType.TIMESTAMP, notNull = true)
    private Instant createdOn;

    @Attribute(type = ColumnType.STRING, length = 50)
    private String modifiedBy;

    @Attribute(type = ColumnType.BOOL, notNull = true)
    private Boolean active;

    @BeforeInsert
    void stampCreation() {
        this.createdOn = Instant.now();
        this.active = true;
    }

    @BeforeUpdate
    void stampUpdate(AuditedEntity oldState) {
        this.modifiedBy = "system";  // in real code, get the actual user
    }
}

@Table
public class Order extends AuditedEntity implements KekropEntity {
    @Attribute(type = ColumnType.DECIMAL, precision = 10, scale = 2, notNull = true)
    private BigDecimal total;

    // ... constructor, getters/setters ...
}
```

**Key points:**

* **Inheritance chain.** A donor extends an unannotated superclass or `java.lang.Object`. An entity
  (`@Table`) may extend a donor (`@TableSuperclass`), or a chain of donors ending in a `@Table`. No
  unannotated class may sit between a `@TableSuperclass` and a `@Table` in the same hierarchy — it
  silently drops the donor's fields and hooks.
* **Column copying.** A donor's `@Attribute` fields are **copied** into each entity's own table — there
  is no shared table, no join, no discriminator column. Two unrelated entities extending the same donor
  each get independent copies of the donor's columns.
* **Generic donors and foreign keys.** A donor may declare a type parameter, and one of its `LONG`
  attributes may name it with `@Attribute(referencesParameter = "E")`. Each `@Table` subclass binds the
  parameter in its `extends` clause, and the attribute becomes a real foreign key to the table of the
  bound class, one per subclass (no foreign key lives on the donor). It is the per-subclass counterpart of
  `references`; the two are never set together. The value is a plain string, so a wrong name fails the
  donor's build, not javac:

  ```java
  @TableSuperclass
  public abstract class NameBase<E> {
      @Attribute(type = ColumnType.LONG, notNull = true, referencesParameter = "E")
      private Long entryId;                    // FK to the table of whatever E is bound to
  }

  @Table
  public class RaceName extends NameBase<RaceEntry> implements KekropEntity { }   // FK to RaceEntry's table

  // Self-reference: the subclass binds itself.
  @TableSuperclass
  public abstract class EntryBase<S extends EntryBase<S>> {
      @Attribute(type = ColumnType.LONG, referencesParameter = "S")
      private Long parentId;
  }

  @Table
  public class RaceEntry extends EntryBase<RaceEntry> implements KekropEntity { }
  ```

  The build fails for: `referencesParameter` together with `references`, a name that is not a type
  parameter of that donor, a non-`LONG` attribute, the member on a field a `@Table` class declares itself,
  and a binding that is raw, still a type variable, or not a `@Table` class. The foreign key is created
  and compared like one declared through `references`; re-binding a subclass to another class replaces
  only the foreign key and never recreates the column.
* **Hooks and indexes** work the same way: a donor's `@BeforeInsert`/`@BeforeUpdate`/`@BeforeDelete`
  hooks (at most one of each kind per class) and its declared `@Index`es are materialized on each
  entity's table. An entity may override a hook its donor contributes; the overridden hook fires exactly
  once, not twice.
* **Timestamp flags** — `@TableSuperclass(createdAt = true, updatedAt = true)` — let a donor opt
  multiple entities into the same framework-owned timestamp columns. The effective value is a monotone
  OR up the chain: a flag is ON for an entity iff it is ON in the entity's own `@Table` annotation OR
  in any `@TableSuperclass` donor above it. An entity cannot turn a donor's flag OFF.
* **Cross-module.** A donor and the entity extending it may live in different modules, with the entity's
  module depending on the donor's. The donor is woven when its own module is built; when a dependent
  module compiles against it, the donor's already-generated members are there, and the entity's
  generated code simply calls `super`.

## Open a database

`KekropDatabase` is the single entry point — `open(...)`, `get(...)`, `close()`, `table(...)`,
`transaction(...)`, and the raw lane all live here, no extra facade:

```java
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;

KekropDatabaseConfig config = new KekropDatabaseConfig(
        "jdbc:postgresql://localhost:5432/my_app",
        "my_user", "my_password",
        null,                                              // dialect: null = auto-select the one on the classpath
        KekropDatabaseConfig.DEFAULT_NAME,                 // registry name ("default")
        KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX,    // "kekrop_" — also the orphan-table ownership marker
        KekropDatabaseConfig.DEFAULT_POOL_SIZE,            // 10
        KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS,  // true
        KekropDatabaseConfig.DEFAULT_SCHEMA_CHANGES);      // STRICT — refuses an uncovered destructive
                                                            // schema change instead of executing it

try (KekropDatabase db = KekropDatabase.open(config)) {
    // ... use db ...
} // close() releases the core-owned connection pool
```

`open(...)` resolves the configured `Dialect` (auto-selecting the sole one on your classpath when
`dialect` is `null`), runs schema reconciliation against every registered `@Table`, and registers the
resulting `KekropDatabase` under `name()` (`get(name)`/`get()` retrieve it elsewhere in your app without
threading the instance through every layer by hand). An app that already owns a production-grade pool
(e.g. HikariCP) injects its own `javax.sql.DataSource` via `KekropDatabase.open(dataSource, config)`
instead — `close()` never closes an injected `DataSource`.

## CRUD through the entity and the table controller

Persistence methods are called directly on the entity (generated by the handler); lookups that have no
instance to dispatch on (`get(id)`, listing, counting) go through `KekropTableController`, obtained via
`db.table(EntityClass.class)`:

```java
KekropTableController<Product> products = db.table(Product.class);

Product product = new Product(/* ... */);
product.save();                      // generated: !isPersisted() -> INSERT, assigns the new id
Long id = product.id();

Optional<Product> found = products.get(id);   // empty = not found, never an exception
product.save();                               // isPersisted() -> UPDATE (full row)
product.delete();                             // generated: DELETE by id; throws KekropRowNotFoundException
                                               // if no row with this id exists

boolean deleted = product.deleteIfExists();   // generated: same DELETE, but reports absence via the
                                               // return value (false) instead of throwing — the
                                               // idempotent counterpart of delete()

long total = products.count();
List<Product> every = products.fetch();       // every row: fetch() on the bare table; add sortedBy(...) for an order

// Case-insensitive "contains" search (PostgreSQL ILIKE) on a STRING or TEXT attribute.
// LikePattern.contains(raw) builds "%" + escaped raw + "%", so the user's own %, _ and \ match
// literally, never as wildcards; it also works with like(...). A null argument throws
// KekropDatabaseException.
List<Product> found = products
        .where(KekropCondition.field("name").likeIgnoreCase(LikePattern.contains(userInput)))
        .fetch();

List<Product> page = products
        .sortedBy("name")
        .where(KekropCondition.field("active").eq(true))
        .page(0, 20)
        .fetch();

// Rows and the total count in ONE round trip — the page and its total can never disagree
// with each other, unlike two separate fetch()/count() calls against a concurrently written table.
// import org.kekrop.paging.KekropPage;  (kekrop-paging comes transitively with kekrop-database)
KekropPage<Product> firstPage = products.sortedBy("name").fetchPage(0, 20);
List<Product> items = firstPage.items();   // never null; empty once a page lies past the end
long matching = firstPage.countTotal();    // the WHERE-filtered total, independent of items().size()
```

`KekropQuery` (extended by `KekropTableController`) is an immutable chain: `sortedBy`/`page`/`where` each
return a *new* spec, and `fetch()`/`count()`/`fetchPage(page, size)` are its read terminals (`delete()`, below, is the fourth). The
framework always appends `id ASC` as the final sort key unless you already sorted by `id`, so paging is
deterministic even with duplicate sort values. `fetchPage(page, size)` takes its page/size directly
(never combine it with a preceding `.page(...)` step — that fails fast, since the two would conflict) and
is the one call worth reaching for whenever a caller needs the matching total alongside the page, since it
never risks a rows/total mismatch a page and a separate `count()` legitimately could.

> **Where the types live.** `KekropEntity`, `KekropTableController`, `KekropQuery`, `KekropCondition`, `LikePattern`,
> the annotations and the exceptions (`KekropDatabaseException`, `KekropConstraintViolationException`,
> `KekropOptimisticLockException`, `KekropRowNotFoundException`) are in `org.kekrop.database`. `KekropDatabase` is in
> `org.kekrop.database.core`, `KekropLifecycle` and `KekropLifecycleHandle` in `org.kekrop.lifecycle`.

**What `save()` throws.** A `null` in a `notNull` attribute: `KekropConstraintViolationException`, before any SQL. A row
changed by somebody else meanwhile: `KekropOptimisticLockException`. Any other failure of the database, such as a
duplicate value on a unique index, is a plain `KekropDatabaseException` whose `getCause()` is the PostgreSQL
`SQLException`; its `getSQLState()` is `23505` for a unique violation:

```java
try {
    product.save();
} catch (KekropDatabaseException e) {
    if (e.getCause() instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
        // a unique index refused the row
    } else {
        throw e;
    }
}
```

> **Where the paging types live.** `KekropPage` is in `org.kekrop.paging` (module
> [`kekrop-paging`](../kekrop-paging/README.md), brought in by `kekrop-database`). A bad `page` / `size`
> (`page < 0`, `size < 1`) passed to `page(...)` or `fetchPage(...)` throws
> `org.kekrop.paging.KekropPagingException`.

**`KekropCondition.all()`/`none()`** are standalone, stateless conditions — `all()` matches every row (an
unrestricted visibility filter), `none()` matches none (an empty permitted-id grant) — composable with
`and`/`or`/`not` like any other condition and simplified away before the query ever runs (e.g.
`and(all(), c)` collapses to `c`; any `none()` operand of an `and(...)` short-circuits the whole
conjunction to `none()`). **`KekropCondition.field(...).in(List<Object>)` accepts an empty list**,
matching no row — the same outcome as `none()`. **A non-empty `IN`
list is rendered as a single array bind parameter** (`= ANY(?)`) rather than one `?` per value, so a large
`in(...)` list never runs into the driver's own per-statement bind-parameter limit.

**Filter values are bound with their column's SQL type**, so a `where(...)` value compares against the column in
its own type (for example an `Instant` against a `TIMESTAMP` column), not as an untyped parameter.

**Delete by condition.** `fetch()`, `count()` and `fetchPage(...)` are joined by a fourth terminal,
`delete()`: `products.where(KekropCondition.field("active").eq(false)).delete()` removes every row the
`where(...)` matches and returns how many it deleted. It is refused, with no SQL issued, on a chain
without `where(...)` (deleting every row needs an explicit `where(KekropCondition.all())`) and on a chain
with `sortedBy(...)` or `page(...)`. The entity's `@BeforeDelete` hook runs once per deleted row ([Entity lifecycle hooks](#entity-lifecycle-hooks)); the
whole call is all or nothing, in the caller's transaction or one it opens itself; the version column is
not checked, as for `delete()` below.

**Upsert by a unique key.** `table.upsert(candidate).onConflict("field", ...)` names the entity fields
that form the unique key and ends in one of three terminals: `ignore()` inserts the candidate when no
row with that key exists and returns `true` (`false` when the row existed and nothing changed);
`replace()` inserts, or overwrites every user attribute of the existing row with the candidate's values,
and returns the entity as written; `update(change)` inserts, or locks the existing row, runs the `change`
(plain Java on the entity, never called on the insert path, and not allowed to alter the id or a conflict
field) and writes the result. A unique violation on the key never reaches the caller, and the
`@BeforeInsert`/`@BeforeUpdate` hooks run on the path taken. Like `delete()`, it runs in the caller's
transaction or one it opens itself.

**`delete()` vs. `deleteIfExists()`.** Both resolve the row by `id()` and run the identical `DELETE`;
they differ only in how they report "no row with this id existed" (someone else already deleted it, or
it was never there): `delete()` throws `KekropRowNotFoundException` (exposing `entityClass()`/`id()` as
typed accessors, not only in the message text), while `deleteIfExists()` reports the same outcome as a
`false` return and never constructs an exception for it. Both throw a plain `KekropDatabaseException`
instead — never `KekropRowNotFoundException` — when `id()` is `null`: an entity that was never
persisted has no row to look for in the first place, which is a call-site programming error, not the
ordinary "the row is gone" outcome.

## Entity lifecycle hooks

**Hook types:** an entity can declare `@BeforeInsert`, `@BeforeUpdate`, and `@BeforeDelete`
methods to run custom logic immediately before a database write:

* **`@BeforeInsert`** — runs before `INSERT` — no parameters; `this` is the new entity about to be
  inserted. Typical use: stamping a creation timestamp or initializing default tracking fields before
  the row is written.

* **`@BeforeUpdate`** — runs before `UPDATE` — takes one parameter of the declaring entity's
  own type (a typed snapshot of this entity's state from the last synchronisation with the database).
  `this` is the new state about to be written, and the parameter is what was read. Typical use:
  detecting which fields changed, stamping an update timestamp, or auditing the delta.

* **`@BeforeDelete`** — runs before `DELETE` — no parameters; `this` is the entity about to be deleted.
  Typical use: cascading deletes to related data, audit logging, or validating that deletion is permitted.

**Signatures and discovery:** hooks are declared on plain instance methods with no other decorations.
The handler discovers methods from the entity class itself plus every `@TableSuperclass` donor up the
inheritance chain, base-first order; `@Attribute` fields are collected the same way. An overridden hook
fires exactly once. At most one hook of each kind per class. The handler validates signatures and
generates the invocation glue at build time; a build error results if a hook signature is malformed
(wrong parameter count or type).

```java
@Table
public class Order implements KekropEntity {
    @Attribute(type = ColumnType.TIMESTAMP, notNull = true)
    private Instant createdAt;

    @Attribute(type = ColumnType.TIMESTAMP)
    private Instant updatedAt;

    @BeforeInsert
    void stampCreation() {
        this.createdAt = Instant.now();
    }

    @BeforeUpdate
    void stampUpdate(Order oldState) {
        this.updatedAt = Instant.now();
        // can inspect oldState to detect what changed
    }

    @BeforeDelete
    void beforeDelete() {
        // cascade-delete related OrderLines, audit, etc.
    }
}
```

---

## Optimistic locking

**Every entity has an implicit, framework-owned `version` column** — a `LONG`, managed by the framework,
to detect concurrent modifications. When a row changes, its version increments; a `save()` that finds the
version unchanged commits normally; a `save()` that finds the version has moved since this entity was
last read throws `KekropOptimisticLockException` carrying the entity class and id, so your code can
reload and retry or report the conflict to the user.

**The version in SQL:** `UPDATE ... SET ..., version = N+1 WHERE id = ? AND version = N`. If zero rows
match (the version has changed), the framework throws `KekropOptimisticLockException` rather than
silently losing the write. On successful update, the in-memory version is advanced, so a second `save()`
in the same transaction sees the new version and does not re-check the database.

**Rows with no version:** a row whose `version` is `NULL` (for example one written by hand into a table you
brought under management) is saved with `WHERE ... AND version IS NULL`, which sets `version = 1`. Later saves
use the normal `version = N+1` form.

**Important:** `DELETE` does **not** check the version — a delete always succeeds if the id is found.
This avoids double-delete race-condition surprises and is consistent with the semantic that a delete is
"remove this id" rather than "remove this exact version".

**Reserved logical names:** an attribute whose logical name resolves to `version` is a build error, like one
named `id`. Both are framework-owned and cannot be declared by you.

**`changedAttributes()` behavior:** the implicit version is **not** reported in
`KekropEntities.changedAttributes()`, so a `@BeforeUpdate(old)` hook is not told "version changed" on
every save — it sees only the actual user-declared attributes that changed.

**Schema seeding on existing tables:** the version column starts `NULL` on tables that already exist
when the feature is enabled. The framework seeds existing rows through a non-destructive migration:
`ADD COLUMN version BIGINT NULL`, then `UPDATE table SET version = 1` (all rows get the same sequence
start point), then `ALTER COLUMN version SET NOT NULL`. This strategy works on populated tables and
can run in a single deployment without downtime — no explicit migration step is needed.

---

## Transactions

**Default mode: one call is one committed action.** Every generated `save()`/`delete()` call — and every
raw-lane call — runs in its own auto-commit connection when no transaction is bound to the calling
thread. There is no ceremony for the common case:

```java
product.save();   // an atomic, immediately committed INSERT/UPDATE — no db.transaction(...) needed
```

**Grouping several actions into one atomic unit is `db.transaction(...)`** — a callback-based primitive,
not manual begin/commit/rollback. Normal return commits everything the callback did; any exception rolls
the whole group back and rethrows the original exception unchanged:

```java
// Value-returning overload: db.transaction(Supplier<T>) hands back whatever the callback returns.
Long orderId = db.transaction(() -> {
    Order order = new Order(customer);
    order.save();                       // grouped — nothing is committed yet
    for (LineItem item : items) {
        item.setOrderId(order.id());
        item.save();                    // grouped with the order save above
    }
    return order.id();
});
// Both the order and every line item are committed together, exactly here, on normal return.

// No-result overload: db.transaction(Runnable).
db.transaction(() -> {
    account.debit(amount);
    account.save();
    ledger.recordDebit(amount);
    ledger.save();
});

// Any exception rolls back EVERY write the callback made, and is rethrown unchanged:
try {
    db.transaction(() -> {
        account.debit(amount);
        account.save();
        throw new InsufficientFundsException();   // nothing above is persisted
    });
} catch (InsufficientFundsException e) {
    // account.save() above never committed
}
```

The transaction is **thread-bound** (a plain `ThreadLocal`), not propagated across threads, and does not
nest: calling `db.transaction(...)` again while one is already bound to the calling thread fails fast
with `KekropDatabaseException`. This is the feature's headline concurrency-safety guarantee — group
related writes with `db.transaction(...)` whenever "all of this or none of this" matters, and reach for
nothing more exotic for the common case.

**Joining a transaction.** A transaction opened by `db.joinableTransaction(...)` (a `Supplier` and a
`Runnable` overload, behaving like `db.transaction(...)` otherwise) can be joined: a `db.transaction(...)` or
`db.joinableTransaction(...)` made on the same thread and the same `KekropDatabase` inside it, at any depth, runs on the outer connection and commits
nothing itself, and only the outer transaction commits or rolls back. The join is flat (no savepoint): an
exception escaping the joined call marks the outer transaction rollback-only, so it rolls back even when
the caller swallowed that exception, and its completion throws `KekropDatabaseException`. A nested call joins exactly
when the outer transaction is joinable; inside an ordinary `db.transaction(...)` both nested calls fail
fast, and another `KekropDatabase` is never joined. `db.isTransactionBound()` reports, without opening or
joining anything, whether a transaction of this `KekropDatabase` (ordinary or joinable) is bound to the
calling thread.

## The raw lane

For SQL the generated path does not cover, `KekropDatabase` exposes a bind-parameter-only raw lane —
never string interpolation:

```java
// Untyped rows.
List<KekropRow> rows = db.query("SELECT count(*) AS total FROM kekrop_product WHERE active = ?", true);
long total = rows.get(0).getLong("total");

// Entity-typed rows, reusing the SAME row->entity mapper the generated select-by-id path uses.
// The SELECT must carry every entity column (typically SELECT * or a full column list).
List<Product> activeProducts =
        db.queryAs(Product.class, "SELECT * FROM kekrop_product WHERE active = ?", true);

// Update/DDL, returning affected-row count. Unlike the generated update/delete paths, 0 rows is normal.
int updated = db.execute("UPDATE kekrop_product SET active = ? WHERE price < ?", false, BigDecimal.ZERO);
```

`KekropRow` is a fully materialized, JDBC-detached row: case-insensitive by-name getters
(`getString`/`getLong`/`getInteger`/`getBoolean`/`getDecimal`/`getInstant`/`getLocalDate`, plus a generic
`get(String)`), and a duplicate column label across the row fails fast at construction (alias the
duplicate in your `SELECT` list). A raw-lane call inside `db.transaction(...)` rides the bound
connection — it is not a second, separate execution path.

## Dialect specificity

Read this before you write raw SQL or `@Index.where`.

Two escape hatches in this feature deliberately leave the framework's dialect-neutrality guarantee
behind, and the framework never tries to translate or verify them:

* **The raw lane** (`db.query`/`db.queryAs`/`db.execute`, [The raw lane](#the-raw-lane)) runs *exactly* the SQL text you wrote. It
  is knowingly dialect-specific: a query written against `kekrop-database-postgres` may not run
  unchanged against a future dialect module. The neutrality guarantee (generated SQL is portable across
  dialects) covers only the generated CRUD path, never hand-written SQL.
* **`@Index.where`** (the partial-index predicate) is an opaque, compile-time-constant DDL fragment —
  "the raw lane of DDL". The framework never parses, translates, or compares its text; it is emitted
  verbatim into the dialect's `CREATE INDEX ... WHERE ...` syntax. Portability of that text across
  dialects is your responsibility, exactly like raw-lane SQL.

Everything else — the generated `save`/`delete`/`id`/select-by-id/`count` SQL, and the `@Table`/
`@Attribute`/`@Index` model without `where` — is dialect-neutral by construction: switching the
`Dialect` module never requires touching your entity classes.

## What is not supported

These are design boundaries, not unfinished work:

* No query DSL/criteria builder beyond `KekropCondition`'s closed operator set (`eq`, `notEq`, `lt`,
  `lte`, `gt`, `gte`, `like`, `likeIgnoreCase`, `in`, `isNull`, `isNotNull`, plus the `jsonb` operators, see [Declare an entity](#declare-an-entity)); no derived queries parsed from method names.
* No upsert by id — under the DB-generated id policy there is no consumer for insert-or-update-by-id; `save()`
  branches on whether `id()` is already assigned instead. Insert-or-ignore / insert-or-replace / insert-or-change by a
  declared unique key is `table.upsert(entity).onConflict(...).ignore()/replace()/update(change)` (the change is
  plain Java on the locked row; no expression language, no atomic single-statement increment).
* No manual begin/commit/rollback lane — `db.transaction(...)` and `db.joinableTransaction(...)` ([Transactions](#transactions)) are
  the only grouping primitives.
* No hidden/partially-loaded entity columns — an entity is always a full row; sensitive or heavy data
  goes in a side table, and point reads/writes of individual columns go through the raw lane ([Entity lifecycle hooks](#entity-lifecycle-hooks)).

## What fails the build

The build checks every entity and reports **all** mistakes of one entity in a single message that names the class,
so you do not fix one and then find the next. It fails for:

* a field of a primitive type, an attribute called `id` or `version`, a duplicate attribute or column name, a name
  that collides with a name the framework reserves, a nested entity class, a missing no-argument constructor, or an
  entity class that does not implement `KekropEntity`;
* `references` that is not valid or an unknown column in `@Index(columns = ...)`;
* a `ColumnType.ENUM` attribute whose field is not an enum, or whose constant name is longer than the column's
  `length`;
* a `UUID` attribute on a field that is not a `java.util.UUID` (or the reverse), or one that carries `length`,
  `precision` or `scale`;
* `referencesParameter` together with `references`, naming no type parameter of its donor, on a non-`LONG` attribute
  or on a field of a `@Table` class; a binding of a donor's parameter that is raw, still a type variable, or not a
  `@Table` class;
* an `@Index` with `nullsNotDistinct = true` that is not `unique` or that is a GIN index; a `TRGM_OPS` index over a
  column that is neither `STRING` nor `TEXT`; a trigram index that does not state both `method = GIN` and
  `operatorClass = TRGM_OPS`;
* a malformed lifecycle hook (wrong number or type of parameters).

The change-log parser also checks the constant of a `fill` at build time; see [Schema changes](SCHEMA-CHANGES.md).

Each entity module writes `META-INF/kekrop/database-tables.yaml` (its tables, columns, indexes and foreign keys)
into its jar. The module that holds the change log of a database reads those descriptions of all its dependency
modules, so the forgotten-entry check and `mvn kekrop:seal-schema-changes` also cover entities from other
modules. Two modules declaring the same physical table fail the build and name both. A dependency that has
entities but no such description (built by an older Kekrop version) fails the build and names the artifact: rebuild
it with the current version.

## Readiness and metrics

`kekrop-database-core` ships `KekropDatabaseModule`, an ordinary `KekropModule` participant
([`kekrop-lifecycle/README.md`](../kekrop-lifecycle/README.md)) whose `ready()` pings a pooled connection
(`Connection.isValid(1)`, a fixed 1-second timeout) rather than merely reporting "started" — `false`
before `open(...)` has completed, on any ping failure, and again from the moment `shutdown()` begins.
Polled by [`kekrop-monitor`](../kekrop-monitor/README.md)'s `GET /health/ready`.

Connection-pool and query metrics are emitted through [`kekrop-metrics`](../kekrop-metrics/README.md)
whenever the core-owned pool is in use (never for an injected `DataSource` — that pool's metrics are your
own concern): four gauges tagged `pool=<registry name>` (`db.pool.connections.active`/`.idle`/`.pending`/
`.max`), a borrow timer (`db.pool.borrow`) and a borrow-timeout counter (`db.pool.borrow.timeouts`); plus
one query timer, `db.client.operations`, tagged `operation` (`insert`/`update`/`delete`/`select`),
`table` and `outcome`, wrapping every generated CRUD call (never the raw lane or schema-reconciliation
DDL). Scraped at `GET /metrics` via `kekrop-monitor`.

