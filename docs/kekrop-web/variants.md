### WEB-VARIANTS-1 — @Variants marks a sealed interface as a tagged union and names its discriminator property
- **kind:** req

`@Variants` (package `org.kekrop.web`) targets only `TYPE`, has `RetentionPolicy.RUNTIME`, is `@Documented`, and declares one member `String by()` with no default: the JSON name of the discriminator property. Put on a `sealed` interface, it declares that interface a tagged union of its permitted subtypes.

### WEB-VARIANTS-2 — @Variant gives one record its tag within a tagged union
- **kind:** req
- **depends:** WEB-VARIANTS-1

`@Variant` (package `org.kekrop.web`) targets only `TYPE`, has `RetentionPolicy.RUNTIME`, is `@Documented`, and declares one member `String value()` with no default: the tag of this variant. It is put on each record permitted by a `@Variants` interface.

### WEB-VARIANTS-3 — The closed set of a union is exactly the permitted subtypes of its interface, and a payload never names a class
- **kind:** info
- **depends:** WEB-VARIANTS-1, WEB-VARIANTS-2

The variants of a tagged union are exactly the permitted subtypes of the `@Variants` interface; no other type is a variant and the set cannot be extended at run time. A payload selects a variant only through its tag, never through a class name.

### WEB-VARIANTS-4 — A union has one discriminator, a string property of the same JSON object as the variant's members
- **kind:** info
- **depends:** WEB-VARIANTS-1

The discriminator named by `@Variants.by` is a JSON string property that sits in the same JSON object as the members of the selected variant. There is one discriminator per JSON object; a consumer that needs two keys joins them into one tag.

### WEB-VARIANTS-5 — Tags are non-blank, distinct within one union and matched exactly
- **kind:** info
- **depends:** WEB-VARIANTS-2

A tag is an arbitrary non-blank string (a dotted code is allowed). Tags are distinct within one union and are matched exactly, case-sensitively.

### WEB-VARIANTS-6 — The build-time refusals and the run-time binding of a union belong to kekrop-web-handler and kekrop-web-core
- **kind:** info
- **depends:** WEB-VARIANTS-3, WEB-VARIANTS-4, WEB-VARIANTS-5

`kekrop-web` only declares the two annotations and their contract. The build-time refusal of a union that breaks WEB-VARIANTS-3 to WEB-VARIANTS-5 is the work of `kekrop-web-handler`, and the run-time binding of a payload to a variant is the work of `kekrop-web-core`.
