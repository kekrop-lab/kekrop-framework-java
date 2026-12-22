### DATABASE-HANDLER-HIERARCHY-1 — The handled class must implement KekropEntity directly or through its superclass chain or superinterfaces
- **kind:** req

A class whose reachable hierarchy resolves completely within the build and does not contain `org.kekrop.database.KekropEntity` is a violation: `class <qName>: does not implement org.kekrop.database.KekropEntity; expected: must implement org.kekrop.database.KekropEntity — every @Table entity is a KekropEntity, directly or transitively via its superclass chain / superinterfaces`. It joins the single per-entity report.

### DATABASE-HANDLER-HIERARCHY-2 — The walk follows own interfaces, the superclass chain hop by hop, and each interface's extended interfaces recursively
- **kind:** req
- **depends:** DATABASE-HANDLER-HIERARCHY-1

Hops go through `Context.neighbor(String)`. A visited qualified-name set guards a diamond interface hierarchy and a cyclic one: a cycle that never reaches `KekropEntity` terminates with one violation and no `StackOverflowError`. An `enum`, `record` or annotation-type ancestor is never walked further, because none of them can extend `KekropEntity`.

### DATABASE-HANDLER-HIERARCHY-3 — The violation is reported only when the reach is DOES_NOT_IMPLEMENT, and any unresolvable ancestor makes the whole walk UNRESOLVED and silent
- **kind:** req
- **depends:** DATABASE-HANDLER-HIERARCHY-1

The walk is tri-state: `IMPLEMENTS`, `DOES_NOT_IMPLEMENT` (every reachable ancestor resolved within this build and none is or extends `KekropEntity`), `UNRESOLVED` (some ancestor sits outside this build's compiled-output folder or is unreadable). An `UNRESOLVED` entity gets no violation, so a legal multi-module hierarchy never fails the build; an unresolved arm kept next to a disproven arm keeps the whole walk `UNRESOLVED`, and an unresolved ancestor propagates through a resolved intermediate hop.

### DATABASE-HANDLER-HIERARCHY-4 — An IMPLEMENTS result short-circuits ahead of an unresolved sibling arm
- **kind:** req
- **depends:** DATABASE-HANDLER-HIERARCHY-3

Once any interface or superclass arm proves `KekropEntity`, the walk returns `IMPLEMENTS` and abandons the arms it has not walked, so an unresolved sibling emits neither a violation nor a WARN.

### DATABASE-HANDLER-HIERARCHY-5 — A flat entity with no superclass and no interface is a hard DOES_NOT_IMPLEMENT
- **kind:** req
- **depends:** DATABASE-HANDLER-HIERARCHY-3

There is nothing to walk and nothing left unresolved: `ClassModelVisitor` (`kekrop-bytecode`) never populates `getSuperClassType()` with `java.lang.Object`, so "implements nothing at all" is never mistaken for an unresolvable `Object` lookup.

### DATABASE-HANDLER-HIERARCHY-6 — Why the check exists: a missing implements KekropEntity would otherwise surface as undefined runtime behaviour
- **kind:** info

Without the check an entity lacking `implements KekropEntity` passes the whole sweep and receives the generated `save()` and `delete()` overrides, whose bodies pass `this` into `KekropDatabase.save(KekropEntity)`, a call `javac` never sees. The JVM verifier defers interface checks (JVMS section 4.10.1.2), so the one-word omission would surface at run time, not as a build error.

### DATABASE-HANDLER-HIERARCHY-7 — The posture is tri-state because a boolean prove-or-fail walk would fail legal multi-module code
- **kind:** info
- **depends:** DATABASE-HANDLER-HIERARCHY-3

A `common` module's `public abstract class BaseEntity implements KekropEntity`, consumed by `app` as a jar, makes `Context.neighbor(...BaseEntity)` throw in `app`'s build although `User extends BaseEntity` satisfies the contract, so a boolean walk would report a build-breaking false positive with no workaround. This is deliberately not the posture of the `references` check, where an out-of-build target is a contract violation by construction.

### DATABASE-HANDLER-HIERARCHY-8 — An entity whose only path to KekropEntity is unresolvable is indistinguishable from an omission, and the runtime diagnostic is the backstop
- **kind:** info
- **depends:** DATABASE-HANDLER-HIERARCHY-3, DATABASE-HANDLER-HIERARCHY-9

This accepted residual means the walk can still miss a genuine omission hidden behind an out-of-build hierarchy. The build never fails on `UNRESOLVED`; the WARN of DATABASE-HANDLER-HIERARCHY-9 tells the user the check could not be completed, and the runtime NPE-free diagnostic on the actual `KekropDatabase.save` and `delete` calls remains the backstop.

### DATABASE-HANDLER-HIERARCHY-9 — An UNRESOLVED entity gets exactly one WARN naming it, the first unresolvable ancestor and the skipped check
- **kind:** req

One `ctx.log().warn(...)` line per such entity: `KekropEntity check skipped for <entity>: its hierarchy walk could not resolve ancestor '<qName>' (outside this build's compiled-output folder, or its .class file is present but unreadable)`, with ` — cause: <text>` appended when a cause was captured. Both an out-of-build superclass and an out-of-build superinterface ancestor produce it.

### DATABASE-HANDLER-HIERARCHY-10 — No other outcome touches the log, and the WARN never fails the build
- **kind:** req
- **depends:** DATABASE-HANDLER-HIERARCHY-9

`IMPLEMENTS` and `DOES_NOT_IMPLEMENT` write no WARN, and the violation message is byte-for-byte unchanged. An `UNRESOLVED` entity that also carries an unrelated violation still warns and still fails on that violation.

### DATABASE-HANDLER-HIERARCHY-11 — The WARN names the first unresolvable ancestor of the walk and later failures stay unrecorded
- **kind:** req
- **depends:** DATABASE-HANDLER-HIERARCHY-9

A one-slot box threaded through the whole recursion is filled by the first resolution failure only, in depth-first order with interfaces before the superclass. When both an interface and the superclass are unresolvable, the interface ancestor is named, deterministically.

### DATABASE-HANDLER-HIERARCHY-12 — Each UNRESOLVED entity of a run gets its own single WARN
- **kind:** req
- **depends:** DATABASE-HANDLER-HIERARCHY-9

Two independently unresolved entities in one run each log one line, neither deduplicated away nor repeated.

### DATABASE-HANDLER-HIERARCHY-13 — The WARN's cause is the Throwable.toString of the swallowed exception's cause
- **kind:** req
- **depends:** DATABASE-HANDLER-HIERARCHY-9, FRAMEWORK-MATCHING-5

The captured text is type plus message, for example `java.nio.file.NoSuchFileException: <path>` or an `org.kekrop.bytecode.BytecodeException` message, not the bare message: for the dominant absent-`.class` cause the message alone is a file path with no word about the kind of failure. A present-but-corrupt ancestor's WARN therefore carries a cause and differs from the plain absent-ancestor WARN. Only an ancestor outside the build's scanned compiled-output folder, read in full from the compile classpath, reaches that WARN; a corrupt ancestor inside the folder fails the build at the scan (FRAMEWORK-MATCHING-5) before any walk can report it. Both documented failure causes wrap a non-null cause; the `null` fallback stays defensive.
