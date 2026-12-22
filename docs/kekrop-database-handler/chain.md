### DATABASE-HANDLER-CHAIN-1 — A chain call is a by-name bytecode reference and never a read of an already-generated member
- **kind:** req
- **depends:** BYTECODE-CALLS-5, BYTECODE-CALLS-11

`buildChainReferenceMethod` builds a reference-only `KekropPlainMethod` (no body, no membership in any class this run touches); the write side derives the invoke owner, name and descriptor from that object's own `ownClass`, name, parameter and return types (BYTECODE-CALLS-5, BYTECODE-CALLS-11). The reference stays valid whether or not the ancestor donor's own dispatch has already run in this engine pass, which is what makes "processing order is irrelevant" literal.

### DATABASE-HANDLER-CHAIN-2 — Every donor chain member is protected so a super call from a subclass in another package links
- **kind:** req
- **depends:** DATABASE-HANDLER-CHAIN-1

`kekropHydrateAttributes`, `kekropAttributeValue`, `kekropCopySnapshotFields` and the donor hook glue are `PROTECTED` unconditionally, including for a donor at the top of its own chain, because `hasImmediateDonorSuperclass` and `collectDonorChainHookNames` never restrict a donor and its subclass to one package. A same-package fixture alone would never catch a package-private default, since a same-package `super` call links regardless.

### DATABASE-HANDLER-CHAIN-3 — A chain call needs the ancestor's member to exist and nothing in the build checks that it does
- **kind:** info
- **depends:** DATABASE-HANDLER-CHAIN-1

All chain calls (attributes, hooks, snapshot copy) are emitted by name and descriptor alone and never read the ancestor's actual member list.

### DATABASE-HANDLER-CHAIN-4 — A donor jar built by an older framework version leads to a run-time NoSuchMethodError and this is accepted
- **kind:** info

A donor built before a chain member existed carries no such member while an entity compiled against a newer framework version still emits the call; the failure surfaces as a `NoSuchMethodError` in the application, not as a build diagnostic. A version bump implies rebuilding every module of the reactor, so such a pair is out of contract and no guard or diagnostic exists.
