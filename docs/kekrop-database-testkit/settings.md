### DATABASE-TESTKIT-SETTINGS-1 — ConnectionSettings is an immutable record of JDBC URL, user and password that refuses a blank URL
- **kind:** req

`ConnectionSettings` is a Java record. A blank `jdbcUrl` is refused with a `KekropTestkitException`. `user` and `password` may be `null`; a `null` user means the connect call omits credentials, and `password` is meaningless when `user` is `null`.

### DATABASE-TESTKIT-SETTINGS-2 — The record's toString masks the password
- **kind:** req
- **depends:** DATABASE-CORE-CONFIG-5

`toString()` prints `ConnectionSettings[jdbcUrl=<url>, user=<user>, password=***]` when a password is present and `password=null` when it is `null`, so a log line or a failed-assertion message never carries the password in plain text, while an absent password stays distinguishable from a masked one. `KekropDatabaseConfig#toString()` uses the same shape.

### DATABASE-TESTKIT-SETTINGS-3 — openConnection sends credentials to DriverManager only together with a user
- **kind:** req
- **depends:** DATABASE-TESTKIT-SETTINGS-5

`openConnection()` calls `DriverManager.getConnection(jdbcUrl, user, password)` when `user` is non-`null`, and `DriverManager.getConnection(jdbcUrl)` when it is `null`. A user with a `null` password goes through the three-argument call; a `null` user with a non-`null` password sends the driver no credentials at all, so the connect call agrees with the record's own contract that the password is meaningless without a user.

### DATABASE-TESTKIT-SETTINGS-4 — openConnection returns a fresh open connection and propagates the driver's SQLException unchanged
- **kind:** req
- **depends:** DATABASE-TESTKIT-SETTINGS-5

`openConnection` gives the caller a fresh, open JDBC connection that the caller owns and must close. A failure, including a missing driver, surfaces as the driver's own `SQLException` and is never wrapped in a testkit exception: a caller asking for a raw JDBC connection is better served by the driver's own diagnostic.

### DATABASE-TESTKIT-SETTINGS-5 — openConnection is published on ConnectionSettings and is unpooled
- **kind:** info

A consumer whose tests assert directly against the database needs a plain connection beside the framework path. It sits on `ConnectionSettings` because the consumer already holds one (`KekropDatabaseExtension.settings()` returns it); a separate static helper would add a type for no benefit, and hanging it off the extension would tie a plain JDBC concern to JUnit. The connection is a short-lived `DriverManager` connection used in try-with-resources, never one borrowed from `kekrop-database-core`'s `ConnectionPool`: pooling belongs to `KekropDatabase`'s lifecycle, a test wants a connection it controls, and the schema reset needs one before any `KekropDatabase` exists.

### DATABASE-TESTKIT-SETTINGS-8 — Every connect path in the main sources goes through openConnection
- **kind:** info
- **depends:** DATABASE-TESTKIT-SETTINGS-5

`ConnectionSettings.openConnection()` is the only place in the module's main sources that calls `DriverManager.getConnection`, and `SchemaReset.resetPublicSchema(ConnectionSettings)` calls it and keeps no private copy of the branch, so a future change to how a connection is opened (`java.util.Properties`, timeouts, an `ApplicationName`) lands in one place.
