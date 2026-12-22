### WEB-HANDLER-CLASSES-2 — RouteTableException is a bare, build-time-internal exception for every route-table violation
- **kind:** info
- **depends:** FRAMEWORK-EXCEPTIONS-1

The naming split of FRAMEWORK-EXCEPTIONS-1 applies: the `Kekrop`-prefixed names are reserved for the app-facing runtime surface, and this module is build-time-only codegen, so its exception is bare. Every message names the offending site (class and method, both sites for a duplicate).

### WEB-HANDLER-CLASSES-5 — kekrop-web-handler is the codegen of the boxed web feature, with the single production package org.kekrop.web.handler.route
- **kind:** info
- **depends:** WEB-HANDLER-CLASSPATH-1

Root package `org.kekrop.web.handler`; every production class sits in `org.kekrop.web.handler.route`. The module reads the route and parameter annotations of `kekrop-web`, builds the route table, runs every build-time consistency check, generates the group-interface implementations, and emits a separate dispatcher class per controller route method plus its `ServiceLoader` registration, and the OpenAPI and AsyncAPI fragments. It is build-time only (WEB-HANDLER-CLASSPATH-1).
