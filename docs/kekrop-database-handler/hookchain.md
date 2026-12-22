### DATABASE-HANDLER-HOOKCHAIN-1 — A donor's own hooks are discovered and validated like an entity's, with at most one per kind in each class
- **kind:** req

`TableSuperclassHandler` runs the same discovery loop and the same validators (a donor's `@BeforeUpdate` parameter must be of the donor's own type). The limit narrows from per entity to per class: a donor and the entity may each contribute one `@BeforeInsert`, `@BeforeUpdate` or `@BeforeDelete`, while two in the same class remain the violation `at most one @BeforeInsert method per class`, addressed by the donor's class name and both method names.

### DATABASE-HANDLER-HOOKCHAIN-2 — Every hook in the visible chain fires, base class first and the subject class's own last
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOKCHAIN-3, DATABASE-INHERITANCE-12

For all three kinds in a three-level chain (two donors, one entity, each contributing one hook of every kind). The base-first order falls out of the glue's body: the topmost donor's explicit call runs first, nested inside every `super` call beneath it.

### DATABASE-HANDLER-HOOKCHAIN-3 — The hook glue is generated when the class declares the hook or the ancestor chain does, relays through a hookless middle class, and is protected when it chains or for any donor
- **kind:** req

`TableHandler.buildKekropHookGlue` builds `[super.kekrop<Kind>([old]);]` then `[this.<ownHook>([old]);]`. A class with neither pays nothing; a donor that declares no hook still generates a relay-only glue forwarding the base donor's call, and a leaf entity with no hook still fires every inherited one. Access is `PROTECTED` whenever it chains into an ancestor's glue and always for a donor, `PACKAGE_PRIVATE` otherwise. For `@BeforeUpdate` the chain reference's parameter type is the immediate superclass, since the ancestor's `old` is typed to the ancestor's own name.

### DATABASE-HANDLER-HOOKCHAIN-4 — collectDonorChainHookNames returns the nearest ancestor's own hook per kind by immediate super-links
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOKCHAIN-3

The walk is the one-hop, tri-state-tolerant walk the attribute chain uses; the nearest ancestor wins when several declare a hook of the same kind, `null` meaning the chain carries none, and each result carries the hook's name, access level and declaring class name.

### DATABASE-HANDLER-HOOKCHAIN-5 — A hook that genuinely overrides the ancestor's hook fires exactly once and its own call is suppressed
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOKCHAIN-3, DATABASE-INHERITANCE-12

`isGenuineHookOverride` follows JLS 8.4.8.1: a same-named hook overrides a `protected` or `public` ancestor hook regardless of package, and a package-private ancestor hook only when the declaring class is in the exact same package as the donor that declares it (derived from qualified names, never by classloading). The ancestor's own `this.<hook>()` is an `INVOKEVIRTUAL` (`ExpressionEmitter#emitInstanceInvoke`) and already dispatches to the most derived override, so a second explicit call would fire it twice. It is used for `@BeforeInsert` and `@BeforeDelete` only.

### DATABASE-HANDLER-HOOKCHAIN-6 — A same-named hook that is not an override fires in addition to the ancestor's
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOKCHAIN-5

A `private` ancestor hook is never overridden (the ancestor's call is `invokespecial` to its own body), so a donor and an entity in different packages each firing their own same-named private hook both fire; a package-private ancestor hook in a different package is likewise not overridden and both fire. When the ancestor method cannot be determined (`null`), the answer is "not an override", the direction that keeps both hooks firing and never silently drops the subclass's.

### DATABASE-HANDLER-HOOKCHAIN-7 — @BeforeUpdate never uses the override suppression because its parameter is typed to the declaring class
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOKCHAIN-3

Two classes' own `@BeforeUpdate` hooks can never share a descriptor, so a same-name match alone would be an overload mistaken for an override. Donor and entity `@BeforeUpdate` hooks under the same method name both fire.

### DATABASE-HANDLER-HOOKCHAIN-9 — A donor's own hook stamping its own attribute reaches the attribute read chain
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOKCHAIN-2

A donor `@BeforeInsert` hook that sets a donor-declared private attribute is observed through the entity's `kekropAttributeValue` chain.
