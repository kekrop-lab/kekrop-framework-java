# `kekrop-database-postgres`: the PostgreSQL dialect

The one dependency you add for the database feature. It brings the PostgreSQL JDBC driver and the PostgreSQL
`Dialect`, which turns the neutral model of your entities into PostgreSQL types, DDL and queries and reads the
existing schema back. It brings `kekrop-database-core` and `kekrop-database` with it.

## Add it to your build

```xml
<dependency>
  <groupId>org.kekrop.framework</groupId>
  <artifactId>kekrop-database-postgres</artifactId>
  <version>${kekrop.version}</version>
</dependency>
```

Together with `kekrop-maven-plugin` and the settings described in the
[`kekrop-database` README](../kekrop-database/README.md#add-it-to-your-build). All Kekrop modules and the plugin
must have the same version.

## The shortest working example

You write no code against this module. It is chosen by being on the classpath: with exactly one dialect there,
`database.dialect` can stay empty. To pick one by name, set `database.dialect=postgres`.

## Annotations

None. The annotations are in [`kekrop-database`](../kekrop-database/README.md#annotations).

## Settings

None of its own. See the `database.*` keys in the [`kekrop-database` README](../kekrop-database/README.md#settings).

## What it does not do

* **No other database, and no other major version.** PostgreSQL 18 only: on another major the start is refused, naming both versions.
* **No translation of your own SQL.** The raw lane and `@Index.where` run exactly the text you wrote.

## Reference: how the column types map

| `ColumnType` | PostgreSQL type | Notes |
|---|---|---|
| `STRING`, `ENUM` | `varchar(length)` | An enum is stored by name. |
| `TEXT` | `text` | |
| `INT`, `LONG` | `integer`, `bigint` | |
| `BOOL` | `boolean` | |
| `DECIMAL` | `numeric(precision, scale)` | |
| `TIMESTAMP`, `DATE` | `timestamptz`, `date` | A timestamp is an `Instant`, kept to microseconds. |
| `JSONB` | `jsonb` | The text is held as a `String`. |
| `UUID` | `uuid` | Bound and read as `java.util.UUID`, with no text step. |
| `BYTES` | `bytea` | |

* **Collation.** A declared collation is rendered as `COLLATE "<name>"` on the column. A collation that PostgreSQL
  does not list for the encoding of the connected database fails the start before any DDL.
* **Indexes.** `nullsNotDistinct` is rendered as `NULLS NOT DISTINCT`. A GIN index with `TRGM_OPS` is a `pg_trgm`
  trigram index over `STRING` and `TEXT` columns, and `likeIgnoreCase` is rendered as `ILIKE`.
* **Change-log constants.** A `fill` constant is rendered for `LONG`, `INT`, `BOOL`, `STRING`, `TEXT` and `UUID`
  columns. A text containing NUL, or a constant on a type that has no literal, is refused with a
  `KekropDatabaseException` naming the column, before any statement runs.
