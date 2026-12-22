### DATABASE-CORE-TESTING-1 — Core tests use hand-written fakes and never a real JDBC driver or Mockito
- **kind:** info

Core tests use hand-written fakes of `Connection`, `PreparedStatement` and `ResultSet` and never a real JDBC driver or Mockito; `EntityAccess` is hand-written because no handler runs in this module.
