### REFERENCE-CONTRACT-1 — KekropReference is the element contract and the application interface extending it identifies the collection
- **kind:** info

`KekropReference<K extends Comparable<? super K>>` declares `@NotNull K key()`. An application declares its own interface extending it (for example `Permission extends KekropReference<String>`); every `@ReferenceData` enum implementing that interface, from any module on the class path, joins the one collection `References` serves under that interface type. Nothing else names a collection.

### REFERENCE-CONTRACT-2 — key() must be non-null, stable for the process and unique by natural ordering across the collection
- **kind:** info
- **depends:** REFERENCE-CONTRACT-1, REFERENCE-FAILURE-1, REFERENCE-FAILURE-3, REFERENCE-LOADING-1

Every enum contributing to one collection must use the same key type. A `null` key or a duplicate fails the load (REFERENCE-FAILURE-1, REFERENCE-FAILURE-3). The framework reads `key()` once per constant, when the collections are built, and never again (REFERENCE-LOADING-1).

### REFERENCE-CONTRACT-3 — @ReferenceData applies to types only, is retained at CLASS and has no members
- **kind:** req

`@Target(ElementType.TYPE)`, `@Retention(RetentionPolicy.CLASS)`, declared explicitly. The annotation declares no member.

### REFERENCE-CONTRACT-4 — @ReferenceData carries @KekropTrigger so a missing handler is diagnosed
- **kind:** req
- **depends:** REFERENCE-CONTRACT-3, FRAMEWORK-MATCHING-4, FRAMEWORK-MATCHING-8, ENGINE-DIAGNOSTIC-2

The annotation is meta-annotated with `org.kekrop.api.KekropTrigger`, so the engine's forgotten-handler WARN (ENGINE-DIAGNOSTIC-2) fires for a `@ReferenceData` class when `kekrop-reference-handler` is not among the handlers the plugin loads.

### REFERENCE-CONTRACT-5 — @ReferenceData has no runtime behaviour and the runtime validates only what it can observe
- **kind:** info
- **depends:** REFERENCE-HANDLER-PLACEMENT-2, REFERENCE-FAILURE-5, REFERENCE-FAILURE-6

Nothing is served for an enum the handler never processed. The handler is what validates the usage of the annotation (REFERENCE-HANDLER-PLACEMENT-2); the runtime checks only enum-ness and `KekropReference` ancestry of what a registration names (REFERENCE-FAILURE-5, REFERENCE-FAILURE-6).

### REFERENCE-CONTRACT-6 — ReferenceRegistration is the generated ServiceLoader SPI naming exactly one enum class
- **kind:** info
- **depends:** REFERENCE-HANDLER-GENERATION-4

One implementation names one `@ReferenceData` enum through `@NotNull Class<? extends Enum<?>> enumClass()`. The handler generates it together with its `META-INF/services` entry, so a consumer never writes either; it is public only because `ServiceLoader` must instantiate classes generated into the consumer's own packages. The generated class returns the raw `Class`, which is the identical descriptor, so no bridge method exists and the SPI keeps the precise type for hand-written readers (REFERENCE-HANDLER-GENERATION-4).
