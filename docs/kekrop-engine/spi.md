### ENGINE-SPI-1 — A handler owns exactly one annotation and the engine reads only its name
- **kind:** info
- **depends:** ENGINE-CHAIN-4, FRAMEWORK-ORDERING-3

`Handler.handles()` returns the owned annotation type; ownership is exclusive (one annotation maps to exactly one handler, enforced by ENGINE-CHAIN-4). The engine reads only the name off the returned `Class` and never classloads the user's annotated classes, which it reads through the Class-File API. The annotation class itself is the handler's own build-time dependency.

### ENGINE-SPI-2 — Handler.after() defaults to no ordering constraint
- **kind:** req
- **depends:** FRAMEWORK-ORDERING-1, LIFECYCLE-MODULE-2

`Handler.after()` returns an empty set unless a handler overrides it, so by default a handler has no relative-order constraint. The module SPI follows the same default (LIFECYCLE-MODULE-2).

### ENGINE-SPI-3 — The Handler and Context SPI grows only through default methods
- **kind:** info

A new method on `Handler`, `Context` or `EngineLog` lands as a `default` method, so existing implementors keep compiling and behaving unchanged. `Context.log()`, `registerResource`, `registerBuildArtifact`, `readResource`, `listResourceNames` and `Handler.runComplete` follow this rule.

### ENGINE-SPI-4 — The Context defaults for resource capabilities throw UnsupportedOperationException
- **kind:** req
- **depends:** ENGINE-SPI-3

An implementor that does not override `registerResource`, `registerBuildArtifact`, `readResource` or `listResourceNames` gets a default that throws `UnsupportedOperationException` ("this Context implementation does not support ..."). It fails loud instead of silently answering "not found" or dropping a registration for a fixture that never wired the capability in.

### ENGINE-SPI-8 — Every Context default that throws UnsupportedOperationException exists to keep older and third-party implementors compiling
- **kind:** info
- **depends:** ENGINE-SPI-3, ENGINE-SPI-4

The throwing defaults of `Context` (`registerResource`, `registerBuildArtifact`, `readResource`, `listResourceNames`, `readClasspathResources` and `runState`) exist so an implementor written before a capability was added, or a third-party one, keeps compiling. The engine's own implementor overrides all of them.

### ENGINE-SPI-5 — Context.currentClass returns the read-only model of the handled class and editClass its builder
- **kind:** req

`Context.currentClass()` returns the read-only model of the class currently being handled, and `editClass()` returns a builder for editing that class. A handler reads the model and requests the builder through the context it is handed.

### ENGINE-SPI-7 — The rest of the Context surface is specified in the topic that owns each capability
- **kind:** info
- **depends:** ENGINE-SPI-5

`neighbor` and `editNeighbor` are in the `neighbor` topic, `createClass` in `creation`, `triggeringMethods` in `dispatch`, `relocateBodyToHelper` in `relocation`, `registerResource`, `readResource` and `listResourceNames` in `resource`, `registerBuildArtifact` in `artifact`, and `log()` in `logging`. When change tracking marks a requested builder as changed is in `tracking`.
