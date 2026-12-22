### MODEL-TESTING-1 — Model tests use real objects and no mocking framework
- **kind:** info

Zero-Mock Policy: model classes are a pure AST tree, so mocking frameworks (for example Mockito) are strictly prohibited. Tests verify the behaviour of real, instantiated objects.
