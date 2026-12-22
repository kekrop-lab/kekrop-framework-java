### REFERENCE-HANDLER-HIERARCHY-1 — An interface reaching KekropReference through a sub-interface, or along a diamond, is accepted
- **kind:** req
- **depends:** REFERENCE-COLLECTION-1

The enum's interface hierarchy is walked upwards; any path to `KekropReference` through one or more application interfaces satisfies the rule, whatever the depth, and a diamond (two interfaces sharing a parent) is no problem.

### REFERENCE-HANDLER-HIERARCHY-2 — An interface staged in the build output and one found only on the compile classpath both resolve
- **kind:** req
- **depends:** ENGINE-NEIGHBOR-1, ENGINE-NEIGHBOR-12

Each interface is read as a neighbor from the build output first, otherwise from the compile classpath, so an enum whose application interface is in either place passes the rule.

### REFERENCE-HANDLER-HIERARCHY-6 — Reading an interface neither classloads user code nor edits the interface
- **kind:** info
- **depends:** REFERENCE-HANDLER-HIERARCHY-2, FRAMEWORK-MATCHING-2, ENGINE-NEIGHBOR-14, REFERENCE-HANDLER-GENERATION-5

An application interface living in another module's jar is seen exactly like an in-build one. The read is the engine's read-only neighbor read (no user class is classloaded, FRAMEWORK-MATCHING-2) and the handler edits nothing it reads; the enum itself stays untouched (REFERENCE-HANDLER-GENERATION-5).

### REFERENCE-HANDLER-HIERARCHY-3 — A diamond is walked once per interface
- **kind:** info
- **depends:** REFERENCE-HANDLER-HIERARCHY-1

The walk keeps a visited set, so an interface reachable along several paths is read and examined once.

### REFERENCE-HANDLER-HIERARCHY-4 — An interface that cannot be read is skipped, not fatal, and is named in the error only when no reference interface is found
- **kind:** req
- **depends:** REFERENCE-HANDLER-PLACEMENT-3

An unrelated unreadable interface never hides a valid reference interface beside it: the enum passes. When no reference interface is found at all, the `EngineException` lists the interfaces that could not be read from the build's output or compile classpath, beside the declared ones.
