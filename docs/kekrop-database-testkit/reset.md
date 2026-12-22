### DATABASE-TESTKIT-RESET-1 — resetPublicSchema drops and recreates the public schema as two separate statements
- **kind:** req

`SchemaReset.resetPublicSchema` executes `DROP SCHEMA IF EXISTS public CASCADE` and then `CREATE SCHEMA public`, each through its own `Statement.execute` call, in that order.

### DATABASE-TESTKIT-RESET-2 — The connection overload closes its statement, never the caller's connection, and propagates the driver's exception
- **kind:** req
- **depends:** DATABASE-TESTKIT-RESET-1

The connection overload of the reset leaves the caller's connection open, and a failure is propagated as the driver's own `SQLException`, because a caller holding its own connection is already in JDBC's world.

### DATABASE-TESTKIT-RESET-3 — The settings overload opens, resets and closes its own connection and names the JDBC URL on failure
- **kind:** req
- **depends:** DATABASE-TESTKIT-RESET-1, DATABASE-TESTKIT-SETTINGS-4

The settings overload of the reset opens, uses and closes its own connection for a caller that has none. When the database cannot be reached or the reset fails it throws a testkit exception that names the JDBC URL and carries the `SQLException` as cause; the URL is named because "connection refused" with no address in it is the least useful diagnostic in the path.

### DATABASE-TESTKIT-RESET-4 — The reset uses two statements because multi-statement text depends on driver behaviour
- **kind:** info
- **depends:** DATABASE-TESTKIT-RESET-1

A single semicolon-joined string works only where the driver supports the simple query protocol for multi-statement text, which is a driver behaviour rather than anything SQL or JDBC promises. `IF EXISTS` is what makes the pair safe to interrupt: under autocommit the two statements commit independently, so a failure between them must not leave the database permanently without a `public` schema; the next run drops nothing and recreates.

### DATABASE-TESTKIT-RESET-5 — The reset is intentionally destructive, unconditional and PostgreSQL-shaped
- **kind:** info
- **depends:** DATABASE-TESTKIT-RESET-1

Everything in the `public` schema is gone after it. It is only ever pointed at a database the test run owns outright, a property of how the caller configures the testkit that nothing in the code can check, which is why the operation is named plainly (`resetPublicSchema`) instead of being hidden inside a `setUp`. The SQL matches the framework's only dialect today; a second dialect would need its own reset, and `SchemaReset` is where that fork would go.
