### WEB-HANDLER-GENERICS-1 — A parameterized DTO reference becomes one named schema per distinct parameterization
- **kind:** req
- **depends:** WEB-HANDLER-SCHEMAS-1

`ReturnInfo` carries the return's full generic type node beside its erased `typeName`, and a `@Body` parameter's full type is read straight off the `KekropMethodParameter`, so class resolution stays on class-file generic signatures only, with no classloading. The schema is keyed in `components.schemas` by the name formed from every type argument's simple name, in declaration order, followed by the raw type's simple name with one leading `Kekrop` dropped: `KekropPage<UserResponse>` becomes `UserResponsePage` and `Envelope<A, B>` becomes `ABEnvelope`. It applies only to a genuinely parameterized reference (the DTO has type parameters and the reference carries at least one argument); a non-generic DTO and a raw reference to a generic one are keyed by the fully qualified name as in WEB-HANDLER-SCHEMAS-1.

### WEB-HANDLER-GENERICS-2 — Type-variable substitution is scoped per dtoSchemaRef call and an unbound variable stays an empty schema
- **kind:** req
- **depends:** WEB-HANDLER-GENERICS-1

Entering a parameterized DTO's field set builds a fresh map from its declared type parameters to the caller's already-grounded arguments (`Map.of()` at every top-level call, since a route's return or body type has no enclosing generic context). A field typed `T`, and `List<T>` through the list-unwrap path, resolve through it; a nested generic argument still carrying a variable of the enclosing scope is grounded through the enclosing substitution first, a real type-tree rewrite and not a top-level lookup. A variable absent from the substitution (a raw reference, or another scope) yields the honest empty schema, "contributes nothing further, never a guess".

### WEB-HANDLER-GENERICS-3 — Two different types generating the same schema name fail the build naming both
- **kind:** req
- **depends:** WEB-HANDLER-GENERICS-1

A second map holding each key's canonical identity (the DTO's qualified name plus its grounded argument identities, shared for the whole `generate()` call like `schemas`) tells the ordinary case of one parameterization reached twice, which deduplicates, from a genuine collision of two types or argument combinations, which is a `RouteTableException` and never a silent overwrite or a guessed suffix.

### WEB-HANDLER-GENERICS-4 — The generated name and the canonical identity are derived recursively into each type argument's own arguments
- **kind:** req
- **depends:** WEB-HANDLER-GENERICS-3

`argumentNameComponent` builds the display name and `canonicalTypeId` the identity from the full argument tree, so `KekropPage<List<UserResponse>>` generates `UserResponseListPage` and `KekropPage<List<OrderResponse>>` generates `OrderResponseListPage`, never one shared name for both.

### WEB-HANDLER-GENERICS-5 — The AsyncAPI generator tracks schema-name collisions per call only, a smaller guarantee (known limitation)
- **kind:** info
- **depends:** WEB-HANDLER-GENERICS-3

The AsyncAPI generator tracks schema-name collisions per call only, with an empty substitution. That is weaker than the whole-fragment collision tracking of the OpenAPI half and is not exercised by any socket message: a collision of two generic-DTO parameterizations in an AsyncAPI fragment is a known limitation.

### WEB-HANDLER-GENERICS-6 — Inherited @QueryGroup members are documented as parameters and PageQuery is one of them
- **kind:** req
- **depends:** WEB-HANDLER-BINDING-3

`RouteTableBuilder.gatherGroupMembers` is source-generic and flattens inherited members of any group, `PageQuery`'s `page` and `size` included, and `OpenApiFragmentGenerator` reaches it through `buildParameters`, so a direct use and an extension of `PageQuery` both document the inherited parameters and the `422`.
