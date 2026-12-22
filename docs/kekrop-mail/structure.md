### MAIL-STRUCTURE-1 — kekrop-mail is a runtime module with the root package org.kekrop.mail and no handler module
- **kind:** info
- **depends:** FRAMEWORK-LOGGING-1, MAIL-OUTBOX-1

`kekrop-mail` ships into the application like the other runtime modules; its root package is `org.kekrop.mail`. Mail has no annotation, so there is no `kekrop-mail-handler`. The module is built with `kekrop-maven-plugin` for one reason: the outbox entity (MAIL-OUTBOX-1) needs the database codegen. Where the module logs, it logs only through `KekropLogger` (FRAMEWORK-LOGGING-1).

### MAIL-STRUCTURE-2 — kekrop-mail depends on the database, lifecycle, metrics and logger modules and on Angus Mail
- **kind:** info
- **depends:** MAIL-STRUCTURE-1, MAIL-MESSAGE-3, MAIL-CONNECTOR-1

Direct dependencies: `kekrop-database` and `kekrop-database-core`, `kekrop-lifecycle`, `kekrop-metrics`, `kekrop-logger` and Angus Mail (the Jakarta Mail implementation), which the module uses for strict address parsing (MAIL-MESSAGE-3) and as the SMTP client of the connector (MAIL-CONNECTOR-1). Mail without a database is not supported.

### MAIL-STRUCTURE-3 — The module's lifecycle module is discovered through the ServiceLoader file like the other runtime modules
- **kind:** req
- **depends:** MAIL-MODULE-1, LIFECYCLE-MODULE-1

The module registers its lifecycle module in `META-INF/services/org.kekrop.lifecycle.KekropModule`, so the lifecycle loader finds it with no application code naming it.
