### MODEL-LAMBDA-1 — The model has no lambda node
- **kind:** info
- **depends:** BYTECODE-OPACITY-1, ENGINE-DESUGAR-1

The model has no lambda node and none is reintroduced. A lambda is sugar over the anonymous-class desugaring that already exists (ENGINE-DESUGAR-1), and reading bytecode builds no expression AST, since an existing method body is an opaque block (BYTECODE-OPACITY-1).
