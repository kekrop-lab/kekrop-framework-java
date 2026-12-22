### API-TRIGGER-1 — @KekropTrigger is declared with a @Target of ANNOTATION_TYPE only
- **kind:** req

The `@Target` meta-annotation on `org.kekrop.api.KekropTrigger` lists exactly `ElementType.ANNOTATION_TYPE`. The marker is therefore placeable only on an annotation declaration, and the Java compiler rejects it on any other declaration (class, method, field, parameter and so on). A trigger marker is only meaningful on another annotation. The engine throws nothing about placement: the limit is enforced at the author's compile time.

### API-TRIGGER-2 — @KekropTrigger has CLASS retention
- **kind:** req

The `@Retention` meta-annotation on `KekropTrigger` is `RetentionPolicy.CLASS`. The marker is present in the compiled `.class` file as a RuntimeInvisible annotation, so the build-time Class-File API probe can read it by name. It leaves no runtime footprint: it is not visible to runtime reflection and adds nothing to the shipped application's reflective surface.

### API-TRIGGER-3 — @KekropTrigger is @Documented
- **kind:** req

`KekropTrigger` carries the `@Documented` meta-annotation, so the marker shows up in the generated API documentation of every annotation that carries it. Consumers can see there that the annotation drives Kekrop codegen.

### API-TRIGGER-4 — @KekropTrigger declares no members
- **kind:** req

`KekropTrigger` is a pure marker with no members (no annotation elements, no defaults): a trigger annotation is marked by presence alone. Adding a member is a public API break for every annotation author who already places the marker.

### API-TRIGGER-6 — An annotation author opts a feature annotation in as a build-time trigger by placing @KekropTrigger once on it; the three meta-annotations are the whole contract
- **kind:** info
- **depends:** API-TRIGGER-1, API-TRIGGER-2, API-TRIGGER-3, API-TRIGGER-4, FRAMEWORK-MATCHING-4, FRAMEWORK-MATCHING-8, FRAMEWORK-MODULES-4, ENGINE-DIAGNOSTIC-1

`@KekropTrigger` is the single explicit opt-in that declares a feature annotation to be a Kekrop trigger, an annotation that expects a build-time handler to react to it; the end developer using the feature annotation writes nothing extra. The engine tells a trigger apart from any other annotation by the marker's fully-qualified name `org.kekrop.api.KekropTrigger`, read straight from bytecode via the Class-File API, and never classloads it (ENGINE-DIAGNOSTIC-1). The meta-annotation surface is therefore the entire contract: `CLASS` retention keeps the marker readable by the scan without a runtime footprint, `ANNOTATION_TYPE` restricts placement to where the marker has a meaning, `@Documented` surfaces it to consumers, and there are no members because presence alone is the signal. A marked annotation that no loaded handler serves is reported by the engine (FRAMEWORK-MATCHING-8), never by this module.
