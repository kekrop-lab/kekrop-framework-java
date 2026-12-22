### FRAMEWORK-TESTING-1 — A fail-fast test passes its deliberate null through a private nothing() helper
- **kind:** info
- **depends:** INFRA-SUPPRESS-9

A test that asserts a method's fail-fast rejection of `null` can pass the `null` through a private test helper named `nothing()`, a generic method that returns `null` in a way data-flow analysis cannot see through. A literal `null` for a `@NotNull` parameter is reported by the `DataFlowIssue` inspection as a violated parameter contract; the helper keeps the intent visible in the test and needs no suppression. The helper is local to the test class, never shared test infrastructure. A test that passes a literal `null` instead carries the point suppression of INFRA-SUPPRESS-9.
