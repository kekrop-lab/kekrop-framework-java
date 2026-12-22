### DATABASE-CONTROLLER-1 — Static-shaped lookups are served by a controller object obtained from the database
- **kind:** info
- **depends:** DATABASE-CORE-CRUD-15

`get(id)`-style lookups cannot be expressed through an implemented interface, because there is no instance to dispatch on. `KekropTableController<T extends KekropEntity>` is obtained through the database object (`db.table(User.class)`) or the static registry entry point. `kekrop-database-core` therefore sits on the application's compile classpath, not just the api module: a deliberate widening of the api-only-at-compile-time default for this one need. It is implemented by hand-written core Java, never handler-generated against this interface, so its type parameter never meets the engine's generic-signature restrictions.

### DATABASE-CONTROLLER-2 — KekropTableController is an interface with one type parameter bounded by KekropEntity that extends KekropQuery
- **kind:** req
- **depends:** DATABASE-CONTROLLER-1, DATABASE-QUERY-1, DATABASE-UPSERT-1

It declares exactly the own members `get(long)`, `getByExternalId(String)` and `upsert(T)` (DATABASE-UPSERT-1); `sortedBy`, `page`, `where`, `fetch`, `count` and `fetchPage` are inherited from `KekropQuery`, so the chain starts directly on the controller. Hand-written core Java can implement it.

### DATABASE-CONTROLLER-3 — get yields an empty result when no row has the id
- **kind:** req
- **depends:** DATABASE-CONTROLLER-2, DATABASE-CONTROLLER-4

A lookup by id yields an empty result, not an error, when no row has the id (DATABASE-CONTROLLER-4).

### DATABASE-CONTROLLER-4 — Not found is Optional.empty and the api has no checked not-found exception
- **kind:** info

Absence is part of the type: an empty `Optional` is an ordinary lookup outcome. The api declares no checked not-found exception, since it would force try/catch ceremony on every call and contradict the unchecked error contract of the whole surface.

### DATABASE-CONTROLLER-5 — getByExternalId is rejected by a controller without external-id support and provided by core
- **kind:** req
- **depends:** DATABASE-CONTROLLER-2, DATABASE-CORE-EXTERNALID-5

An external-id lookup is available on a controller whose table has the external-id flag on; a controller implementation without external-id support rejects the lookup, and core's controller provides it (DATABASE-CORE-EXTERNALID-5).
