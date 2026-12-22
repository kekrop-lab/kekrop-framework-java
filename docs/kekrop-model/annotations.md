### MODEL-ANNOTATIONS-1 — An annotation parameter is a value type with a list of values, and an enum value is a name
- **kind:** info
- **depends:** BYTECODE-ANNOTATIONS-4

An annotation parameter holds a value type and a list of values, so a scalar value and a one-element array are not distinguishable in the model. An enum value is a name-based `KekropEnumConstantRef` (enum type and constant name), not a live enum, because the live object cannot be reconstructed without classloading user code (BYTECODE-ANNOTATIONS-4). An annotation carries a flag telling whether it is visible at runtime.
