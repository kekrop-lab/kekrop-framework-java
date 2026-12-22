### WEB-HANDLER-CONSTRUCTORS-1 — A constructor parameter of a body class is named as the mapper names it, and a named parameter is one property with the member of that name
- **kind:** req
- **depends:** WEB-HANDLER-BODYVALIDATION-8

A parameter is named by the non-empty value of its `@JsonProperty`, else by its position's entry in the constructor's `@ConstructorProperties`; a `@JsonProperty` without a value and a class-file parameter name name nothing. A constructor is fully named when every parameter is. A named parameter and a member are one property when the name, or a `@JsonAlias` of the parameter, is the member's Java or JSON name (WEB-HANDLER-BODYVALIDATION-8); a record's canonical constructor parameter is also its component, by position. A `@JsonProperty` value is read and written. Where the member has another name of its own, or only a `@JsonAlias` of either links a member the mapper sees itself, the member's own name stays accepted, written and in the schema, the parameter's is accepted too, and either makes it present. A `@ConstructorProperties` entry is a Java name, which `@JsonNaming` translates. The parameter's `@JsonAlias` names are accepted; the member's annotations still decide nullability.

### WEB-HANDLER-CONSTRUCTORS-2 — A named parameter of the constructor the mapper uses that no member is one property with is a request body property of its own
- **kind:** req
- **depends:** WEB-HANDLER-CONSTRUCTORS-1, WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-RECORDS-11, BYTECODE-GENERICS-12

In a plain class of a JSON body or message it is bound under its JSON name, never written; another constructor's is no property. The mapper prefers a `@JsonCreator` or `@ConstructorProperties` constructor, private too, to one only `@JsonProperty` names; a `DISABLED` one is never used. It is required unless the parameter is `@Nullable` or a `PatchField`. In doubt (several of equal rank, a `@JsonCreator` factory or delegating constructor) each is accepted, not required. A name the mapper ignores is none: a `@JsonIgnore`d accessor's where only `@ConstructorProperties` gives it, or one `@JsonProperty(access)` or a class-level `@JsonIgnoreProperties` excludes. It is type-checked and descended into by its full generic type (WEB-HANDLER-BODYVALIDATION-12), erased where the model has no other (BYTECODE-GENERICS-12), accepted by a strict body, and in the DTO schema after the members, `required` as one is (WEB-HANDLER-RECORDS-11). A violation's path uses that name.

### WEB-HANDLER-CONSTRUCTORS-3 — Only the constructor the mapper uses takes members, and a fully named one binds only those its parameters are one property with
- **kind:** req
- **depends:** WEB-HANDLER-CONSTRUCTORS-1, WEB-HANDLER-BODYVALIDATION-2, WEB-HANDLER-CONSTRUCTORS-2

Only a parameter of the constructor the mapper uses (WEB-HANDLER-CONSTRUCTORS-2) takes a member: another constructor's gives it no name, alias, exclusion or type. Where the build cannot tell which one, each candidate's parameters take it, and a member stays bound and is not made to look ignored. A member that no parameter takes is bound only by what else the mapper reads (WEB-HANDLER-BODYVALIDATION-2), also when the constructor fills it from a parameter of another name. A `@JsonIgnore`d member is bound through a parameter only when a `@JsonProperty` names that parameter. A constructor none of whose parameters is named binds nothing beside a fully named one, as the mapper does not use it. Every member of a plain class is bound, in doubt, when the used or a candidate constructor names some of its parameters and not all, or when a constructor with parameters names none and no constructor is fully named.

### WEB-HANDLER-CONSTRUCTORS-4 — A member is not type-checked against its field where a constructor may read it as another type
- **kind:** req
- **depends:** WEB-HANDLER-CONSTRUCTORS-1, WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-CONSTRUCTORS-3

A member that a named parameter of another type takes (WEB-HANDLER-CONSTRUCTORS-3) is neither type-checked nor descended into, also beside a no-argument constructor; a box is its primitive. Generic arguments count: `List<String>` is another type than `List<Address>`, and the same generic type on both sides stays checked. A raw type, or a type variable that cannot be resolved, is in doubt and counts as another type unless the erasures agree and each argument known on either side is matched on the other. A member that no parameter of a fully named constructor takes keeps the type check and descent of its own type (WEB-HANDLER-BODYVALIDATION-12). Where no constructor is fully named and none is parameterless, a member with no visible field or setter whose type no parameter has is not type-checked either, as a constructor may convert it.

### WEB-HANDLER-CONSTRUCTORS-5 — Some rare names of a parameter or a member are judged otherwise than the mapper judges them
- **kind:** info
- **depends:** WEB-HANDLER-CONSTRUCTORS-1, WEB-HANDLER-STRICTBODY-2

A `@JsonProperty` that reaches a parameter through a `@JacksonAnnotationsInside` annotation names nothing for the build, so a strict body (WEB-HANDLER-STRICTBODY-2) may report a name the mapper reads as unknown. A parameter and a member that share only a `@JsonAlias`, neither one's name, are not one property, so the check may require both. A private field without an accessor that only its `@JsonAlias` links to a parameter is not read by the mapper under its own name, yet a strict body and the schema accept that name. A member whose getter is `@JsonIgnore`d and that another method names with `@JsonGetter` counts as ignored, though the mapper may read it under its Java name. These are known limitations.

### WEB-HANDLER-CONSTRUCTORS-6 — Of two names for one member the mapper gives the constructor its parameter's value and the field the member's
- **kind:** info
- **depends:** WEB-HANDLER-CONSTRUCTORS-1

Where a member and its parameter carry different `@JsonProperty` values and both are sent, the constructor receives the value under the parameter's name and the field is then set from the value under the member's name, whatever their order. A wrong-typed value under either name is refused. The mapper refuses such a class altogether when the member has a getter without a `@JsonProperty`. Where only the parameter's `@JsonAlias` is the member's name and both are sent, the mapper reads them when the parameter's name comes first and refuses the other order, which the check does not report.
