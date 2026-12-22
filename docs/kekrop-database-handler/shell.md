### DATABASE-HANDLER-SHELL-1 — Each entity gets a public <Entity>KekropAccess class in its own package implementing EntityAccess
- **kind:** req

Created through `Context.createClass` (public by default), declared `implements org.kekrop.database.core.metadata.EntityAccess` (the raw type, since kekrop-model interface declarations carry no generic argument and JVM generics erase), with a public no-arg constructor calling `super()`.

### DATABASE-HANDLER-SHELL-2 — The shell delegates one line each into the entity's generated members
- **kind:** req
- **depends:** DATABASE-HANDLER-SHELL-1

`attributeValue`, `writeId`, `versionValue` and `writeVersion` cast the erased `KekropEntity` parameter to the concrete entity and call `kekropAttributeValue`, `kekropWriteId`, `kekropVersionValue` and `kekropWriteVersion`; `fromRow` returns the entity's static `kekropFromRow` result directly, without a cast. The version pair is generated unconditionally, unlike the flag and hook overrides.

### DATABASE-HANDLER-SHELL-3 — The shell's methods use the erased EntityAccess shapes so they are the actual overrides
- **kind:** req
- **depends:** DATABASE-HANDLER-SHELL-2

The parameter and return types are `KekropEntity`, never the concrete entity type: `Class.getMethod` and `invokeinterface` resolution need the interface's erased descriptor, and no javac-style covariant-return bridge method is generated, so matching it exactly is what makes these the override and not an unrelated overload.

### DATABASE-HANDLER-SHELL-4 — The shell declares a public static kekropEntityType returning the entity's class literal, which the registrar does not call
- **kind:** req
- **depends:** DATABASE-HANDLER-SHELL-1

A fourth generated member, not part of `EntityAccess`: its single statement returns `Entity.class`. It is kept unchanged and generated unconditionally.

### DATABASE-HANDLER-SHELL-5 — kekropEntityType exists because a foreign-package class literal of a package-private entity fails to link
- **kind:** info
- **depends:** DATABASE-HANDLER-SHELL-4, DATABASE-HANDLER-REGISTRAR-3

A class literal is subject to the JVM's link-time access check at the site where it is emitted, so one naming a package-private entity inside a foreign package fails with `IllegalAccessError` although generation stays green. The shell sits in the entity's own package and is public, so its literal always links. The registrar sits in the entity's package too, so it builds its own literal and does not use this indirection (DATABASE-HANDLER-REGISTRAR-3).

### DATABASE-HANDLER-SHELL-6 — The flag write overrides exist only when the matching flag is on, otherwise the EntityAccess no-op defaults answer
- **kind:** req
- **depends:** DATABASE-HANDLER-SHELL-1, DATABASE-HANDLER-HOOK-7

`writeCreatedAt`, `writeUpdatedAt` and `writeExternalId` are generated only when the matching effective flag created the hidden field and writer; otherwise the interface's own no-op defaults answer, exactly as the hook overrides rely on theirs (DATABASE-HANDLER-HOOK-7).

### DATABASE-HANDLER-SHELL-7 — The shell calls the entity's members through the same method objects the handler just built
- **kind:** info
- **depends:** DATABASE-HANDLER-SHELL-2

Each delegation is a `MethodInvocationExpression` referencing the same `KekropPlainMethod` object added to the entity, resolved by that method's own `ownClass` at the write side, so a call sitting in a different class still targets the entity.
