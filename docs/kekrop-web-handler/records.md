### WEB-HANDLER-RECORDS-1 — A record DTO is recognised by schema derivation exactly like a plain class
- **kind:** req
- **depends:** WEB-HANDLER-SCHEMAS-1

Every DTO check of the schema derivation (`typeSchema` in both overloads, `dtoSchemaRef`, `isMultipart`, `specimenForType`) goes through `isDtoLike(KekropClass<?>)`, which is true for a `KekropPlainClass` or a `KekropRecord`. A record neighbour resolves into a component schema with a `$ref` as a response type, as a request `@Body` and as a generic type argument (`KekropPage<ItemResponse>` becomes `ItemResponsePage`), with the dedup, self-reference and naming rules unchanged.

### WEB-HANDLER-RECORDS-3 — Type parameters of the two DTO kinds are reconciled in one place
- **kind:** info
- **depends:** WEB-HANDLER-RECORDS-1

`KekropPlainClass.getTypeParameterList()` and `KekropRecord.getTypeParameterList()` are structurally identical but share no supertype in the model, so `typeParametersOf(KekropClass<?>)` branches on the concrete kind once, and `dtoSchemaRef`, `generatedSchemaName` and `canonicalParameterizationId` take `KekropClass<?>`. A record's own type parameters (`record Box<T>(T value)`) are handled by construction.

### WEB-HANDLER-RECORDS-6 — SocketAsyncApiGenerator recognises records through the shared entry points
- **kind:** info
- **depends:** WEB-HANDLER-RECORDS-1, WEB-HANDLER-GENERICS-5

The generator calls only `kekropTypeSchema` and `specimenForType`, so it gains the recognition unchanged, with the generic-DTO naming limitation of WEB-HANDLER-GENERICS-5.

### WEB-HANDLER-RECORDS-7 — A record multipart body is built through its canonical constructor, one argument per component in declaration order
- **kind:** req
- **depends:** WEB-HANDLER-MULTIPART-3, WEB-HANDLER-MULTIPART-7

`buildMultipartBodyArgument` branches on the DTO kind: `buildMultipartPlainBodyArgument` for a plain class, `buildMultipartRecordBodyArgument` for a record. The record's components are always `final` and cannot be assigned after construction, so the no-argument-constructor and `final`-field rules of WEB-HANDLER-MULTIPART-3 never apply. It passes one argument per `KekropRecordComponent` in `getRecordComponents()` order, which is the canonical constructor's parameter order and types (JLS 8.10.4) whether it is generated or explicit, so no constructor search is needed. Each part is parsed and a non-nullable component null-checked into the same 400 as WEB-HANDLER-MULTIPART-7, before the constructor call. A component type other than `UploadedFile` and `String` fails the build naming the route and the component.

### WEB-HANDLER-RECORDS-9 — A record with an UploadedFile component renders multipart/form-data
- **kind:** req
- **depends:** WEB-HANDLER-OPENAPI-5, WEB-HANDLER-RECORDS-1

`isMultipart` recognises a `KekropRecord`, so a record body with an `UploadedFile` component documents `multipart/form-data` and not `application/json`.

### WEB-HANDLER-RECORDS-10 — @Doc and @Example placed on a record component reach the generated document
- **kind:** req
- **depends:** WEB-HANDLER-RECORDS-1, WEB-HANDLER-OPENAPI-3

`org.kekrop.web.Example` and `org.kekrop.web.Doc` declare `ElementType.RECORD_COMPONENT` in their `@Target` beside their other placements. The component-attribute annotations that `kekrop-bytecode` reads (`KekropRecordComponent.getAnnotationMap()`) therefore carry them, and the generator's `specimenValueForField` and `docTextOf` read uniformly off the field annotation map, so the component schema gets the `@Doc` text as `description` and the response specimen the `@Example` value, while an undocumented sibling gets neither. javac propagates the annotation to other copies too, but only the `RECORD_COMPONENT` copy is read.

### WEB-HANDLER-RECORDS-11 — A DTO object schema lists every handled member that is not @Nullable in required, for records and plain classes alike
- **kind:** req
- **depends:** WEB-HANDLER-RECORDS-1, WEB-HANDLER-RECORDS-12, WEB-HANDLER-SCHEMAS-1, WEB-HANDLER-SCHEMAS-5, WEB-HANDLER-NULLABILITY-1, WEB-HANDLER-NULLABILITY-3, WEB-HANDLER-NULLABILITY-4, WEB-HANDLER-PATCHFIELD-6, WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-CONSTRUCTORS-2

The object schema of a DTO, a record or a plain class, carries a `required` array naming every non-static member the mapper handles (WEB-HANDLER-BODYVALIDATION-2) that is not `@Nullable` or `PatchField` (WEB-HANDLER-PATCHFIELD-6), in declaration order, and then each parameter property (WEB-HANDLER-CONSTRUCTORS-2), each under the name, and with the exclusions, of WEB-HANDLER-RECORDS-12 (a JSON body only). A primitive member is always listed, and so is a reference member with no annotation, the default a parameter has. Nullability is read as for a parameter (WEB-HANDLER-NULLABILITY-1; for a record component, from its accessor method, WEB-HANDLER-NULLABILITY-4), so a `TYPE_USE`-only annotation stays invisible (WEB-HANDLER-NULLABILITY-3). When no member qualifies the schema has no `required` key, never an empty array. The inline problem schema (WEB-HANDLER-SCHEMAS-5) and the choice of `@Example` values are unchanged.

### WEB-HANDLER-RECORDS-12 — A DTO object schema and its example body name each property, and the schema lists it in required, by its Jackson name
- **kind:** req
- **depends:** WEB-HANDLER-RECORDS-11, WEB-HANDLER-BODYVALIDATION-8, WEB-HANDLER-SCHEMAS-1, WEB-HANDLER-OPENAPI-12, WEB-HANDLER-MULTIPART-3, WEB-HANDLER-BODYVALIDATION-2

For a JSON body, `properties` and `required` of a DTO object schema, OpenAPI and AsyncAPI alike, name a member by the Jackson name under which body validation matches it (WEB-HANDLER-BODYVALIDATION-8): an explicit one, the member's before its constructor parameter's (never replacing the member's own where only an alias links them), or otherwise its Java name transformed by a class-level `@JsonNaming` strategy. A `@JsonAlias` is accepted, yet is neither a property nor an entry of `required`. Neither is an ignored member (WEB-HANDLER-BODYVALIDATION-8), or one the mapper neither reads nor writes (WEB-HANDLER-BODYVALIDATION-2); one handled in one direction only stays. Membership and order are those of WEB-HANDLER-RECORDS-11. The `example` body (WEB-HANDLER-OPENAPI-12) keys each entry by the same Jackson name and omits what the properties omit. A multipart body ignores `@JsonProperty`, `@JsonNaming` and `@JsonIgnore`: its parts bind by field name (WEB-HANDLER-MULTIPART-3).

### WEB-HANDLER-RECORDS-13 — A DTO used as a JSON body and as a multipart body gets one component key per distinct schema, independent of route order
- **kind:** req
- **depends:** WEB-HANDLER-RECORDS-12, WEB-HANDLER-SCHEMAS-1, WEB-HANDLER-GENERICS-1, WEB-HANDLER-MULTIPART-3, WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-CONSTRUCTORS-2

The JSON-mode schema of a DTO always owns the plain component key, as WEB-HANDLER-SCHEMAS-1 and WEB-HANDLER-GENERICS-1 define it. The multipart-mode schema of the same DTO shares that key when it is identical to the JSON-mode one, which holds when the DTO has no `@JsonIgnore`d or unhandled member (WEB-HANDLER-BODYVALIDATION-2), no parameter property (WEB-HANDLER-CONSTRUCTORS-2) and each member's primary Jackson name equals its Java name (WEB-HANDLER-RECORDS-12). When the two differ, the multipart-mode schema is emitted under that same key with `Multipart` appended, and the multipart body references that key. The keys, and so the document, do not depend on the order in which the routes are processed.

### WEB-HANDLER-RECORDS-14 — The required array applies to a parameterised DTO, a self-referencing DTO and the AsyncAPI document as it does to any DTO
- **kind:** info
- **depends:** WEB-HANDLER-RECORDS-11, WEB-HANDLER-RECORDS-6, WEB-HANDLER-SCHEMAS-2

A parameterised DTO applies the rule of WEB-HANDLER-RECORDS-11 to its substituted members, and a self-referencing DTO only gains the array (WEB-HANDLER-SCHEMAS-2). The AsyncAPI document gets the same through the shared entry point (WEB-HANDLER-RECORDS-6).
