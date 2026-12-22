### DATABASE-CORE-CONFIG-1 — KekropDatabaseConfig is one immutable record whose constructor only validates
- **kind:** info

The connection and configuration carrier is a Java 21 record. The compact constructor validates only and never fills in a default for an omitted value; the `DEFAULT_*` constants exist so a caller building the record directly can opt into the defaults the loader applies. Configuration is external, with no hardcoded credentials: the loader reads it from a `.properties` file or the shared config source, and `tableNamePrefix`, `poolSize` and the dialect key are plain components.

### DATABASE-CORE-CONFIG-2 — The record rejects a blank url or name and a pool size below 1 and accepts a missing user, password and dialect
- **kind:** req
- **depends:** DATABASE-CORE-CONFIG-1, DATABASE-CORE-DIALECT-7

A blank `url` or `name` and a `poolSize` below 1 throw `KekropDatabaseException` naming the component. `user`, `password` (meaningless when `user` is missing) and `dialect` (a missing dialect means auto-select, DATABASE-CORE-DIALECT-7) may be omitted. Equality is by value; an empty `tableNamePrefix` is legal.

### DATABASE-CORE-CONFIG-3 — The default constants are name default, prefix kekrop_, pool size 10, drop orphans true and schema changes STRICT
- **kind:** req
- **depends:** DATABASE-CORE-CONFIG-1

`DEFAULT_NAME` is `"default"`, `DEFAULT_TABLE_NAME_PREFIX` is `"kekrop_"`, `DEFAULT_POOL_SIZE` is 10, `DEFAULT_SCHEMA_DROP_ORPHANS` is `true` and `DEFAULT_SCHEMA_CHANGES` is `SchemaChangesMode.STRICT`; a caller using them directly gets the same behaviour as a loaded config.

### DATABASE-CORE-CONFIG-4 — A configuration that does not name schemaChanges keeps AUTO and only the loader applies the STRICT default
- **kind:** req
- **depends:** DATABASE-CORE-STRICT-7

A configuration built without naming `schemaChanges` keeps `SchemaChangesMode.AUTO`, deliberately not `DEFAULT_SCHEMA_CHANGES`, so no existing caller's reconciliation silently flips to the production default; only `KekropDatabaseConfigLoader` applies `DEFAULT_SCHEMA_CHANGES`. That construction path is deprecated, so a build that fails on deprecation must name `schemaChanges`; a downstream build that does not is covered by the per-open warning (DATABASE-CORE-STRICT-7).

### DATABASE-CORE-CONFIG-5 — toString prints the password as three asterisks and every other component as is
- **kind:** req
- **depends:** DATABASE-CORE-CONFIG-16

A non-null password prints as `***`, a null one as `null`; `schemaDropOrphans` and `schemaChanges` are printed too.

### DATABASE-CORE-CONFIG-7 — The loader reads nine keys with fixed defaults
- **kind:** req
- **depends:** DATABASE-CORE-CONFIG-3

Keys: `url` (required), `user`, `password`, `dialect` (optional, omitted is `null`), `name` (default `"default"`), `table-name-prefix` (default `"kekrop_"`), `pool-size` (integer, default 10), `schema-drop-orphans` (exactly `true` or `false`, case-insensitive, default `true`) and `schema-changes` (exactly `strict` or `auto`, case-insensitive, default `strict`). The numeric and enumerated values are trimmed before parsing; every other invariant is the record's own.

### DATABASE-CORE-CONFIG-8 — A missing url or an unparseable value fails fast with an addressed exception
- **kind:** req
- **depends:** DATABASE-CORE-CONFIG-7

`KekropDatabaseException` for a missing `url`, a `pool-size` that is not an integer, a `schema-drop-orphans` that is neither `true` nor `false`, and a `schema-changes` that is neither `strict` nor `auto` (naming the allowed values); the `pool-size` fail-fast is the precedent the other two follow.

### DATABASE-CORE-CONFIG-9 — load(Path) reads a real properties file and fails when it cannot be read
- **kind:** req
- **depends:** DATABASE-CORE-CONFIG-7

`KekropDatabaseConfigLoader.load(path)` reads the file with JDK `Properties` and delegates to the same defaulting and validation; an unreadable or missing file throws `KekropDatabaseException` with the I/O error as the cause.

### DATABASE-CORE-CONFIG-10 — tryLoad reads the shared config source at prefix database and returns empty when no url is supplied
- **kind:** req
- **depends:** DATABASE-CORE-CONFIG-7, DATABASE-CORE-CONFIG-8, LIFECYCLE-CONFIG-1

`tryLoad(classLoader)` reads the same keys through the `kekrop-lifecycle` `KekropConfigSource` at prefix `database`, whose precedence is environment over file (for example `DATABASE_URL`, `DATABASE_SCHEMA_CHANGES`). When the source supplies no `url` it returns `Optional.empty()`, never a config half-filled with a placeholder URL; present but unparseable values fail as in DATABASE-CORE-CONFIG-8.

### DATABASE-CORE-CONFIG-11 — A database URL has no sensible default
- **kind:** info
- **depends:** DATABASE-CORE-CONFIG-10

That is why `url` is the one key whose absence makes the config source supply nothing at all.

### DATABASE-CORE-CONFIG-12 — The loader uses plain JDK Properties and no configuration library
- **kind:** info
- **depends:** DATABASE-CORE-CONFIG-1

Core depends on the api only; `tryLoad` additionally reads through the shared config source of `kekrop-lifecycle`.

### DATABASE-CORE-CONFIG-13 — The config-key descriptor declares exactly the keys the loader reads
- **kind:** req
- **depends:** DATABASE-CORE-CONFIG-7

`META-INF/kekrop/config-descriptor.properties` (read by `KekropConfigDescriptorReader`) declares every `database.*` key the loader reads, no other, each with a non-blank type and description; every default with a `DEFAULT_*` constant equals it; a key with no compiled-in default (`url`, `user`, `password`, `dialect`) declares a blank default; only `database.url` and `database.password` are secret, since a JDBC URL may embed credentials.

### DATABASE-CORE-CONFIG-14 — The prefix defaults to kekrop_ instead of empty so that the ownership marker exists out of the box
- **kind:** info
- **depends:** DATABASE-CORE-ORPHAN-3

The default `tableNamePrefix` is `kekrop_`, not empty, so that the ownership marker exists out of the box. An application that wants no prefix configures `""` explicitly and thereby opts out of orphan-table dropping (DATABASE-CORE-ORPHAN-3); orphan-column dropping inside a registered table is unaffected either way.

### DATABASE-CORE-CONFIG-16 — The text form masks the password so a log line or assertion message cannot leak it
- **kind:** info

The record-generated `toString()` would print the password in plain text into any log line or failed AssertJ message (which prints `actual` in full); no credential leaks through the object's text form.
