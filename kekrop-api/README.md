# `kekrop-api`: the marker of a build-time annotation

One annotation, `@KekropTrigger` (package `org.kekrop.api`). You put it on **your own** annotation to say: a
build-time handler reacts to this annotation. This is the first step when you write your own feature (an annotation
plus a handler that says what to do with whatever it marks). If you only use the ready-made features, you never
touch it: their annotation modules bring it.

The module has no dependencies. The engine recognises the marker by its name in the bytecode, so nothing in the
build depends on this jar.

## Add it to your build

Only for your own annotation module:

```xml
<dependency>
  <groupId>org.kekrop.framework</groupId>
  <artifactId>kekrop-api</artifactId>
  <version>${kekrop.version}</version>
</dependency>
```

All Kekrop modules must have the same version.

## The shortest working example

```java
@KekropTrigger                        // "a build-time handler reacts to me"
@Target(ElementType.TYPE)             // class, method or field: your choice
@Retention(RetentionPolicy.CLASS)     // readable at build time, invisible at run time
public @interface MakeBuilder {}
```

The handler that serves it is described in [`HANDLERS.md`](../HANDLERS.md).

## Annotations

| Annotation | What it does | Where | Example |
|---|---|---|---|
| `@KekropTrigger` | Marks an annotation as a build-time trigger. When no handler is loaded for it, the build reports it instead of silently ignoring the annotation. | annotation | `@KekropTrigger @interface MakeBuilder {}` |

## Settings

None.

## What it does not do

* **No behaviour.** The marker does nothing by itself: without a handler for your annotation, nothing is generated
  and the build tells you so.
* **No run-time effect.** It holds no code that runs in your application.
