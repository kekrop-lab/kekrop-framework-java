### ENGINE-CHAIN-1 — The handler order must be deterministic and independent of ServiceLoader order
- **kind:** info

Reproducibility is the invariant: a shuffled discovery order must yield the same chain. `HandlerChain` is built eagerly from the discovered handler list, before any handler runs.

### ENGINE-CHAIN-2 — HandlerChain orders handlers by their after() declarations and breaks ties by annotation name
- **kind:** req
- **depends:** ENGINE-CHAIN-1

An edge G -> H ("G runs before H") exists whenever `H.after()` names an annotation owned by a loaded handler G, and the chain is the topological order of that graph. Among handlers with no relative constraint, the one whose handled-annotation fully-qualified name sorts first goes first, so any input order yields the same chain; an `after()` edge overrides the name tie-break, transitively across levels.

### ENGINE-CHAIN-4 — Two handlers owning the same annotation fail the chain before start
- **kind:** req
- **depends:** ENGINE-CHAIN-1

`HandlerChain.of` throws `EngineException` naming the annotation and both handler classes when two handlers return the same `handles()` type, before any ordering work. One annotation maps to exactly one handler.

### ENGINE-CHAIN-5 — A cycle in the after() graph fails the chain naming exactly the handlers on the cycle
- **kind:** req

`HandlerChain.of` throws `EngineException` before start whose message names exactly the handlers on the cycle (a self-referential `after()` included), not the downstream handlers that are merely blocked by it. The members are listed by handled-annotation name ascending, so the message is identical under any input (`ServiceLoader`) shuffle.

### ENGINE-CHAIN-7 — An after() target owned by no loaded handler is dropped with a warning, not a failure
- **kind:** req
- **depends:** ENGINE-CHAIN-2

`after()` expresses relative ordering only, not a presence requirement: a target no loaded handler owns is vacuously satisfied. The constraint is dropped and one WARN is logged through `EngineLog`, so a partial feature set keeps working.

### ENGINE-CHAIN-8 — A handler that breaks the SPI with a null fails the chain naming that handler
- **kind:** req
- **depends:** ENGINE-CHAIN-4

A handler returning `null` from `handles()`, or a `null` entry in its `after()` set, makes `HandlerChain.of` throw `EngineException` naming the offending handler class. The handler arrives through `ServiceLoader` from third-party code, so the contract is defended at that trust boundary instead of surfacing as a bare `NullPointerException`.

### ENGINE-CHAIN-9 — The returned chain is immutable and exposes the handled annotation names
- **kind:** req
- **depends:** ENGINE-CHAIN-2

`HandlerChain.handlers()` is an unmodifiable list in run order. `handledAnnotationNames()` is an immutable set holding one fully-qualified name per handler (the owner index key set), empty for an empty chain; an empty handler list yields an empty chain without a warning. `HandlerChain` is a final class.
