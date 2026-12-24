# `kekrop-database`: PostgreSQL tables from plain Java classes

Put `@Table` on a class and `@Attribute` on its fields. At build time Kekrop writes `save()`, `delete()` and
`id()` into the class, with real `INSERT`, `UPDATE` and `DELETE` statements. At startup it creates the table, or
brings an existing one in step with the class. No reflection, no hand-written SQL, no XML.

It works with **PostgreSQL 18** only. On another major version the start is refused. The database and its user must
exist before the first start; Kekrop creates tables, not databases (a `docker run` that does it is in the
[root README](../README.md#how-to-connect)).

The feature is made of four modules. You add one of them:

| Module | What it is |
|---|---|
| `kekrop-database-postgres` | **Add this one.** The PostgreSQL dialect and the JDBC driver. It brings `kekrop-database-core` and `kekrop-database` with it. |
| `kekrop-database` | This module. The annotations, `KekropEntity`, `KekropCondition` and the other types you use in your code. |
| `kekrop-database-core` | The runtime: connection pool, transactions, queries, schema handling. Internal: arrives through the dialect. |
| `kekrop-database-handler` | Build-time code generator. Internal: found by the Maven plugin by itself, never added by you. |

## Add it to your build

```xml
<properties>
  <kekrop.version>0.46.0</kekrop.version>
  <maven.compiler.release>25</maven.compiler.release>
</properties>

<dependencies>
  <dependency>
    <groupId>org.kekrop.framework</groupId>
    <artifactId>kekrop-database-postgres</artifactId>
    <version>${kekrop.version}</version>
  </dependency>
</dependencies>

<build>
  <plugins>
    <plugin>
      <groupId>org.kekrop.framework</groupId>
      <artifactId>kekrop-maven-plugin</artifactId>
      <version>${kekrop.version}</version>
      <executions>
        <execution>
          <goals>
            <goal>generate</goal>
          </goals>
        </execution>
        <execution>
          <id>app</id>
          <goals>
            <goal>package-app</goal>            <!-- a runnable target/app/ -->
          </goals>
          <configuration>
            <mainClass>com.example.Main</mainClass>
          </configuration>
        </execution>
      </executions>
    </plugin>
  </plugins>
</build>
```

All Kekrop modules and the plugin must have the same version, or the build fails with `Kekrop version mismatch`.

Tell it where the database is, in `src/main/resources/kekrop.properties`:

```properties
database.url=jdbc:postgresql://localhost:5432/bookshop
database.user=bookshop
database.password=change-me
```

Keep real passwords out of the file: an environment variable wins over the file (`DATABASE_PASSWORD`,
`DATABASE_URL`, ...).

A complete `pom.xml` is in the [root README](../README.md#how-to-connect); the snippet above is only its dependencies and plugin.

## The shortest working example

Every class below is a file in `src/main/java/com/example/` and starts with `package com.example;`; the `mainClass` of the pom is `com.example.Main`.

```java
package com.example;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

@Table
public class Book implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 200, notNull = true)
    private String title;

    public Book() {
    }

    public Book(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
```

```java
package com.example;

import java.util.List;
import java.util.Optional;

import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.LikePattern;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;
import org.kekrop.paging.KekropPage;

public final class Main {

    public static void main(String[] args) {
        // Starts the Kekrop modules on the classpath; this opens the database and creates the table.
        KekropLifecycleHandle handle = KekropLifecycle.start();
        KekropDatabase db = KekropDatabase.get();
        KekropTableController<Book> books = db.table(Book.class);

        Book book = new Book("Dune");
        book.save();                                    // INSERT; the database assigns the id
        Optional<Book> found = books.get(book.id());    // empty when there is no such row

        List<Book> all = books.fetch();                 // every row, in no promised order

        List<Book> hits = books
                .where(KekropCondition.field("title").likeIgnoreCase(LikePattern.contains("dun")))
                .fetch();

        KekropPage<Book> page = books.sortedBy("title").fetchPage(0, 20);   // rows and total in one query

        db.transaction(() -> {                          // both saves commit together, or none
            new Book("Emma").save();
            new Book("Ulysses").save();
        });
        book.delete();
        handle.shutdown();
    }
}
```

Build and run: `mvn package`, then `cd target/app && java -jar *.jar` (the `package-app` execution in the plugin
snippet above makes `target/app/`).

What to know:

* **No `@Id`.** Every entity gets a `Long id` from the database. Read it with `id()`; it is `null` until the first
  `save()`. Declaring an attribute called `id` or `version` is a build error.
* **Only `@Attribute` fields are stored.** There is no automatic mapping of other fields. Use wrapper types
  (`Integer`, not `int`): a primitive field is a build error.
* **The table name** is the class name in snake_case with the prefix `kekrop_`: `Book` is stored in `kekrop_book`.
  Change the prefix with `database.table-name-prefix`.
* **Two programs on one database need two prefixes.** Every table with your prefix that your program has no class for
  counts as an orphan, and in `strict` mode the start is refused until you write a change-log entry that drops it. If
  the other program's tables carry the same prefix, they are the orphans: following the suggested entry would drop
  its data. Give each program its own, for example `database.table-name-prefix=signup_` in the second one.
* **A duplicate on a unique index** (`@Index(columns = {...}, unique = true)`) makes `save()` throw a
  `KekropDatabaseException` whose cause is the JDBC `SQLException` of PostgreSQL, with the SQL state `23505`. Tell it
  from other failures like this:

  ```java
  import java.sql.SQLException;

  import org.kekrop.database.KekropDatabaseException;

  try {
      customer.save();
  } catch (KekropDatabaseException e) {
      if (e.getCause() instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
          // this value is taken already
      } else {
          throw e;
      }
  }
  ```

  A web route turns it into a `409` by throwing `KekropConflictException`, see
  [`kekrop-web`](../kekrop-web/README.md#with-a-database-a-duplicate-is-a-409).
* **`save()` decides by the id.** No id yet: `INSERT`. Id present: `UPDATE` of the whole row. A `save()` of a row that
  somebody else changed meanwhile throws `KekropOptimisticLockException` (the table has a hidden `version` column).
* **`db.transaction(() -> ...)` rolls back on any exception.** Any exception thrown inside rolls back every write the
  block made and is rethrown unchanged, so the caller catches the exception itself.
* **Calling `save()` on a class the build did not process** (no `kekrop-maven-plugin` run) throws a
  `KekropDatabaseException` that names the class.
* **Schema safety.** At startup the framework makes the tables match your classes. In the default mode (`strict`) it
  never applies a change that could lose data: dropping or renaming a column or table, changing a type. Startup
  stops and tells you the change-log entry to write. See [Schema changes](SCHEMA-CHANGES.md).

## Annotations

All annotations are in the package `org.kekrop.database`.

| Annotation | What it does | Where | Example |
|---|---|---|---|
| `@Table` | Makes the class an entity with its own table. Members: `name` (table name, default derived from the class name), `schemaMode` (`MANAGED`, the default, or `MANUAL`: you own the DDL and only the CRUD is generated), `indexes`, `createdAt` / `updatedAt` (framework-owned `created_at` / `updated_at` columns, read with `createdAt()` / `updatedAt()`), `externalId` (an opaque UUIDv7 public id, generated once, read with `externalId()`, looked up with `getByExternalId`). | class | `@Table(createdAt = true, indexes = {@Index(columns = {"title"})})` |
| `@Attribute` | Declares a stored column. `type` is a `ColumnType`: `STRING`, `TEXT`, `INT`, `LONG`, `BOOL`, `DECIMAL`, `TIMESTAMP` (`Instant`), `DATE` (`LocalDate`), `ENUM`, `JSONB` (a JSON text), `UUID`, `BYTES`. Other members: `name` (column name), `length`, `precision`, `scale`, `notNull` (default `false`), `references` (a foreign key to another entity; the attribute type is `LONG`), `referencesParameter` (the same for a generic `@TableSuperclass`), `collation` (for `STRING` and `TEXT`). | field | `@Attribute(type = ColumnType.DECIMAL, precision = 10, scale = 2, notNull = true)` |
| `@Index` | Declares an index of a table. Members: `columns` (attribute names), `unique`, `where` (a partial-index condition, raw SQL), `method` (`BTREE`, the default, or `GIN`), `operatorClass` (for `GIN`), `nullsNotDistinct` (a unique index that treats NULLs as equal). It is only written inside `indexes = {...}`. | inside `@Table` or `@TableSuperclass` | `@Index(columns = {"email"}, unique = true)` |
| `@TableSuperclass` | Marks a base class whose `@Attribute` fields, indexes and hooks are copied into the table of every entity that extends it. It has no table of its own. Members: `indexes`, `createdAt`, `updatedAt`, `externalId`. | class | `@TableSuperclass(createdAt = true)` |
| `@BeforeInsert` | Instance method that runs just before the `INSERT` of this entity. No parameters. | method | `@BeforeInsert void stamp() {...}` |
| `@BeforeUpdate` | Instance method that runs just before the `UPDATE`. One parameter of the entity's own type: the state as it was last read or written. | method | `@BeforeUpdate void check(Book old) {...}` |
| `@BeforeDelete` | Instance method that runs just before the `DELETE`. No parameters. | method | `@BeforeDelete void audit() {...}` |

At most one hook of each kind per class. A hook of a `@TableSuperclass` runs for every entity below it.

## Settings

Put these in `kekrop.properties` or in environment variables (`database.pool-size` is `DATABASE_POOL_SIZE`). Only
`database.url` is required.

| Key | Default | Meaning |
|---|---|---|
| `database.url` | none, required | JDBC URL, for example `jdbc:postgresql://localhost:5432/bookshop`. Hidden in the startup log. |
| `database.user` | none | Database user. |
| `database.password` | none | Database password. Hidden in the startup log. |
| `database.schema-changes` | `strict` | `strict` refuses a change that could destroy data until you write a change-log entry. `auto` applies it without asking: only for a throwaway database. |
| `database.table-name-prefix` | `kekrop_` | Prefix of every table. Tables with this prefix that no entity claims are treated as orphans: two programs on one database need two prefixes. |
| `database.schema-drop-orphans` | `true` | Whether such orphan tables and columns are dropped (in `strict` mode only with a change-log entry). |
| `database.pool-size` | `10` | Size of the connection pool. |
| `database.name` | `default` | Name this database is registered under. `KekropDatabase.get()` returns the `default` one; use `get("name")` for another. |
| `database.dialect` | auto | Name of the dialect (`postgres`). Chosen by itself when exactly one dialect is on the classpath. |

`mvn kekrop:config-example` writes `target/kekrop.properties.example` listing every key of every Kekrop module on
your classpath.

If your application already has a connection pool, pass your `DataSource` with
`KekropDatabase.open(dataSource, config)` instead; see the [reference](REFERENCE.md#open-a-database).

## What it does not do

* **No other database than PostgreSQL 18.** The generated SQL is neutral, but only a PostgreSQL dialect exists.
* **No query language.** `KekropCondition` offers `eq`, `notEq`, `lt`, `lte`, `gt`, `gte`, `like`, `likeIgnoreCase`,
  `in`, `isNull`, `isNotNull`, the `jsonb` operators, and `and` / `or` / `not`. There are no queries derived from method
  names and no joins. For anything else use the raw lane (`db.query`, `db.execute`) with your own SQL.
* **No object graph.** A foreign key is a plain `Long` attribute. There are no lazy collections and no cascading.
* **No upsert by id.** `save()` decides by the id. Insert-or-ignore, insert-or-replace and insert-or-change by a
  unique key is `table.upsert(...).onConflict(...)`.
* **No manual begin, commit, rollback.** Group work with `db.transaction(() -> ...)`.
* **No partly loaded entities.** An entity is always a whole row. Keep large or sensitive data in a side table.
* **No automatic migration of data.** Renames, drops and type changes need a change-log entry, which you
  write; see [Schema changes](SCHEMA-CHANGES.md).

## More

* [Reference](REFERENCE.md): every column type, shared superclasses, opening a database by hand, queries, paging,
  lifecycle hooks, optimistic locking, transactions, the raw lane, readiness and metrics.
* [Schema changes](SCHEMA-CHANGES.md): `strict` and `auto`, the change log, releases.
* [`kekrop-database-testkit`](../kekrop-database-testkit/README.md): a clean database for your tests.
* The [Javadoc](https://javadoc.io/doc/org.kekrop.framework/kekrop-database) of the annotations in `org.kekrop.database` is the contract of each member.
