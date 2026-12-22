### MAIL-TESTKIT-STRUCTURE-1 — kekrop-mail-testkit is an ordinary published jar for a consumer's test scope, with the root package org.kekrop.mail.testkit
- **kind:** info
- **depends:** DATABASE-TESTKIT-STRUCTURE-1, DATABASE-TESTKIT-STRUCTURE-5, MAIL-STRUCTURE-1

The module follows the precedent of `kekrop-database-testkit`: a published `jar` with its own `src/main/java` that belongs in the test scope of an application using `kekrop-mail` and is on no application's runtime path. Its root package is `org.kekrop.mail.testkit`. Like the database test kit it is not a `test-jar` of another module.

### MAIL-TESTKIT-STRUCTURE-2 — The dependencies are kekrop-mail and kekrop-database-testkit at compile scope; JUnit 5 API and the annotations are provided
- **kind:** info
- **depends:** MAIL-TESTKIT-STRUCTURE-1, DATABASE-TESTKIT-STRUCTURE-3, DATABASE-TESTKIT-STRUCTURE-4

`kekrop-mail` and `kekrop-database-testkit` are compile scope, so a consumer that names `kekrop-mail-testkit` gets the test database fixture with it. The JUnit 5 API is `provided`: the consumer brings its own version, as with the database test kit. `org.jetbrains:annotations` is `provided` (nullability contracts only). The module declares no SMTP client and no JDBC driver of its own: the consumer's dialect module owns the driver (DATABASE-TESTKIT-STRUCTURE-4).

### MAIL-TESTKIT-STRUCTURE-3 — The test kit modifies no other module and adds no production wiring
- **kind:** info
- **depends:** MAIL-TESTKIT-STRUCTURE-1, MAIL-TESTKIT-CONNECTOR-2, MAIL-SENDER-14

The test kit drives `kekrop-mail` through the module's synchronous entry point (MAIL-SENDER-14) and its lifecycle module. The production module gains no test setting, no switch that selects a fake and no class of the test kit (MAIL-TESTKIT-CONNECTOR-2).
