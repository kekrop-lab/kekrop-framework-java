### MODEL-RECORDS-2 — A record carries constructors, static initializers, static fields and type parameters beyond its components
- **kind:** info
- **depends:** MODEL-RECORDS-3, MODEL-RECORDS-5

Every compiled record has at least one constructor (the canonical or compact one), may declare `static` fields (JLS §8.10.3 forbids only an extra instance field), may carry a static initializer and may declare its own type parameters (`record Box<T>(T value)`). `KekropRecordBuilder` and `KekropRecord` hold all four with the same shape as `KekropPlainClassBuilder`, reusing the same `KekropConstructor`, `KekropTypeParameter` and `KekropTypeParameterList` nodes. Behaviour: MODEL-RECORDS-3 to MODEL-RECORDS-5.

### MODEL-RECORDS-3 — A record holds constructors and static initializers
- **kind:** req
- **depends:** MODEL-RECORDS-2

`withConstructor` and `withStaticInitializer` add to the lists returned by `getConstructorList()` (`ReadOnlyKekropMethodList<KekropConstructor>`, opaque-body or generated-body alike) and `getStaticInitializerList()` (`ReadOnlyKekropMethodList<KekropStaticInitializer>`). A duplicate constructor is rejected with `KekropDuplicateException`.

### MODEL-RECORDS-4 — A record holds static fields in a map separate from its component-derived field map
- **kind:** req
- **depends:** MODEL-RECORDS-2

`withStaticField` adds to `getStaticFieldMap()` (`ReadOnlyKekropFieldMap<KekropClassField>`); a second static field with the same name is rejected with `KekropDuplicateException`. `getFieldMap()` keeps its narrower meaning, the record-component-derived map, which is why static fields use `withStaticField` and not `withField`.

### MODEL-RECORDS-5 — A record holds type parameters and rejects a duplicate name
- **kind:** req
- **depends:** MODEL-RECORDS-2

`withTypeParameter` adds to `getTypeParameterList()` (`ReadOnlyKekropTypeParameterList`), same shape and mutator name as `KekropPlainClassBuilder`'s. A duplicate type-parameter name is rejected with `KekropDuplicateException`.

### MODEL-RECORDS-7 — A record rejects a field that is not static
- **kind:** req
- **depends:** MODEL-RECORDS-4

`withStaticField` throws `KekropStructureException` unless the field carries `KekropModifier.STATIC`: JLS §8.10.3 forbids an extra instance field on a record. It is enforced at the model boundary, so no caller (the `kekrop-bytecode` read side included) can bypass it.

### MODEL-RECORDS-8 — A record component and a static field never share a name in either add order
- **kind:** req
- **depends:** MODEL-RECORDS-4

`withRecordComponent` throws `KekropStructureException` when a static field with that name already exists, and `withStaticField` throws `KekropStructureException` when a component with that name already exists: whichever is added second sees the collision (JLS §8.10.3). A duplicate component name is a `KekropDuplicateException`.
