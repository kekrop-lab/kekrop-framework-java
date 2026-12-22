### DATABASE-POSTGRES-DEPENDENCY-1 — The module owns the PgJDBC driver at runtime scope and its pinned version, and other modules consume it transitively
- **kind:** info

`org.postgresql:postgresql` is declared with `runtime` scope: it ships transitively with this dialect into every consuming app because `DriverManager` needs it at run time, and it is never needed at this module's compile time. The quad split exists so the driver never leaks into the api or core modules or into an app that merely uses the annotations. `kekrop-database-it` takes the driver transitively and does not pin its own. `org.jetbrains:annotations` and `auto-service-annotations` are `provided`; JUnit 5 and AssertJ are test scope only.
