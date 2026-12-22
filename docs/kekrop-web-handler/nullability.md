### WEB-HANDLER-NULLABILITY-1 — Nullability is read from the annotation on the member or method declaration, never from its return type
- **kind:** req
- **depends:** WEB-HANDLER-ROUTETABLE-9

`GroupImplementationGenerator.describeMember`, `RouteTableBuilder.bindMember` and `RouteTableBuilder.resolveReturnInfo` read `org.jetbrains.annotations.Nullable` from `member.getAnnotationMap()` or `method.getAnnotationMap()`. Consequences: an optional group member (`@Query`, `@Header` or `@Cookie` with no `def`) binds `null` when its key is absent; a `@Nullable` controller return that is `null` at runtime answers 404 instead of reaching an unconditional write; `Void` and `Response<Void>` returns marked `@Nullable` pass the build check (WEB-HANDLER-ROUTETABLE-9).

### WEB-HANDLER-NULLABILITY-2 — The annotation is read from the declaration because kekrop-bytecode never populates a return type's annotation map
- **kind:** info
- **depends:** WEB-HANDLER-NULLABILITY-1, BYTECODE-PROBES-3

`@Nullable` targets both `METHOD` and `TYPE_USE`, so javac emits it twice: on the declaration (read onto the method's annotation map, the same map the `@Query`/`@Header`/`@Cookie` binding uses) and as a type annotation on the return type. The `kekrop-bytecode` read side deliberately skips type annotations (BYTECODE-PROBES-3), so the type's map is always empty and `nullableAnnotated` is always `false` for classes read from bytecode; the generators therefore read the declaration's map.

### WEB-HANDLER-NULLABILITY-3 — A nullability annotation targeting only TYPE_USE stays invisible to this module (known limitation)
- **kind:** info
- **depends:** WEB-HANDLER-NULLABILITY-2

Reading the declaration copy works only because `@Nullable` also targets `METHOD`. An annotation with `TYPE_USE` as its only target leaves no declaration copy and is unreadable until `kekrop-bytecode` reads type annotations; the module covers `org.jetbrains.annotations.Nullable` and any other `METHOD`-targeting nullability annotation, not type annotations in general.

### WEB-HANDLER-NULLABILITY-4 — The nullability of a record component is read from its accessor method
- **kind:** info
- **depends:** WEB-HANDLER-NULLABILITY-1, WEB-HANDLER-NULLABILITY-2, WEB-HANDLER-RECORDS-11, WEB-HANDLER-RECORDS-7, WEB-HANDLER-BODYVALIDATION-2

`org.jetbrains.annotations.Nullable` targets `METHOD`, `FIELD`, `PARAMETER`, `LOCAL_VARIABLE` and `TYPE_USE`, but not `RECORD_COMPONENT`, so javac never places it on the record component itself. It does propagate it to the component's zero-argument accessor method, which is therefore the declaration the generator reads for a record component. Every reader of a record component's nullability uses this one shared reading, never a copy of its own: the DTO schema's `required` array (WEB-HANDLER-RECORDS-11), the multipart record binding (WEB-HANDLER-RECORDS-7) and the JSON body check (WEB-HANDLER-BODYVALIDATION-2).
