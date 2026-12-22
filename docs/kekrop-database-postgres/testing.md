### DATABASE-POSTGRES-TESTING-1 — The dialect suite asserts SQL text and bind slots with no live database
- **kind:** info
- **depends:** DATABASE-POSTGRES-STRUCTURE-7

The dialect's own suite asserts SQL text and bind slots against representative models with no live database: every DML method, every `SchemaOperation` rendering, the type mapping, name determinism, `NULLS LAST` and the exhaustive `WherePredicate` rendering. Real `ServiceLoader` discovery of the generated services file is exercised, and the classpath rule of DATABASE-POSTGRES-STRUCTURE-7 is asserted against the resolved classpath.

### DATABASE-POSTGRES-TESTING-2 — The introspect, id-state and convergence behaviour is covered against a live PostgreSQL in kekrop-database-it
- **kind:** info

Introspection, the id state and the reconciliation convergence need a live PostgreSQL, which this module's no-live-database boundary excludes by design; they are covered in `kekrop-database-it`, together with the change-log lock, the history table and the declarative operations.
