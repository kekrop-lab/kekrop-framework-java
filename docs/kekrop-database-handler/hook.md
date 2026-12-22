### DATABASE-HANDLER-HOOK-1 — A method carrying @BeforeInsert, @BeforeUpdate or @BeforeDelete is the entity's hook of that kind, from the entity's own declared methods only
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOKCHAIN-1

`handle()` walks `entity.getDeclaredMethods()` and records each annotated method as the hook of the matching kind; a donor is discovered the same way from its own declared methods (DATABASE-HANDLER-HOOKCHAIN-1). One method may carry more than one hook annotation, and the three checks of this file run independently per kind. An entity declaring all three valid hooks passes the sweep.

### DATABASE-HANDLER-HOOK-2 — A @BeforeInsert or @BeforeDelete hook declared with a parameter is a build error
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOK-1

Both are no-argument hooks: `this` is the entity and nothing else is ever forwarded. The violation names the method and its parameter count.

### DATABASE-HANDLER-HOOK-3 — A @BeforeUpdate hook must take exactly one parameter of the declaring class's own type
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOK-1

A parameter count other than one, or a parameter whose `KekropType.getName()` differs from the declaring entity's qualified name, is a violation. The comparison is a plain qualified-name string comparison, because the entity's own `KekropComplexType` is not built yet at validation time.

### DATABASE-HANDLER-HOOK-4 — More than one hook of one kind in one class is a build error naming both methods
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOK-1, DATABASE-HANDLER-HOOKCHAIN-1

The first discovered method of a kind is kept as the hook; every later one is reported, addressed by both method names, as `declares more than one @<Kind> method ('a' and 'b'); expected: at most one @<Kind> method per entity`. The rule is per class, not per entity (DATABASE-HANDLER-HOOKCHAIN-1).

### DATABASE-HANDLER-HOOK-5 — A hook declared on a static method is a build error
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOK-1

A constructor, initializer, field or parameter can never carry these annotations by their `@Target`; the one member kind that still lets a `this`-less member through is a `static` method (checked through `KekropPlainMethod.isStatic()` independently of the parameter checks).

### DATABASE-HANDLER-HOOK-6 — A static hook is rejected because the engine dispatches plain instance methods only
- **kind:** info
- **depends:** DATABASE-HANDLER-HOOK-5, ENGINE-DISPATCH-4

A hook body reads `this`, and the engine's member-dispatch scope covers plain instance methods (ENGINE-DISPATCH-4).

### DATABASE-HANDLER-HOOK-7 — Each hook-glue method is generated independently, only for a declared kind or one visible in the donor chain
- **kind:** req

Never all-or-nothing: `kekropBeforeInsert`, `kekropBeforeUpdate` and `kekropBeforeDelete` are each generated if and only if the entity declares the matching hook or its visible donor chain already declares one. An entity or chain declaring none carries none of the six hook members and its shell inherits all five default methods of `EntityAccess`; an entity declaring only `@BeforeInsert` gets `kekropBeforeInsert()` and its shell override but neither the snapshot machinery nor `kekropBeforeDelete()`.

### DATABASE-HANDLER-HOOK-8 — The entity-side glue is a package-private method whose single statement calls the hook, so the hook may be private
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOK-7

`void kekrop<Kind>([Entity old])` is package-private and its statement is `this.<hook>([old]);`, a same-class call referencing the discovered method object. Because the call site is generated inside the entity's own class, the hook can have any access level including `private`, and `kekrop-bytecode` derives the correct invoke opcode (`INVOKESPECIAL` for a private instance callee) from the modelled callee, as the `@Loggable` helper-call machinery already does.

### DATABASE-HANDLER-HOOK-9 — The shell overrides are public, take erased KekropEntity parameters and cast down before forwarding
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOK-7

`beforeInsert(entity)` and `beforeDelete(entity)` cast the erased parameter to the entity and call the glue; `beforeUpdate(entity, snapshot)` additionally casts and forwards the second erased `snapshot` parameter as the hook's `old`. Each is generated in lockstep with its glue method.

### DATABASE-HANDLER-HOOK-10 — beforeUpdate forwards a null snapshot to the hook without throwing
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOK-9

The `null` "no snapshot captured yet" case reaches the hook as a `null` `old` parameter.

### DATABASE-HANDLER-HOOK-11 — The shell of every entity reports which hook kinds the entity declares
- **kind:** req
- **depends:** DATABASE-HANDLER-HOOK-7, DATABASE-HANDLER-SHELL-1, DATABASE-CORE-ACCESS-6

The shell overrides `declaresBeforeInsert()`, `declaresBeforeUpdate()` and `declaresBeforeDelete()` (DATABASE-CORE-ACCESS-6), each returning `true` when the entity declares the hook of that kind in its own class or in a donor above it (the rule of DATABASE-HANDLER-HOOK-7) and `false` otherwise. The three overrides are generated for every entity, also one with no hook at all, so a generated access never answers with the `true` default of a hand-written one.
