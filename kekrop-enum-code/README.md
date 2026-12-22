# `kekrop-enum-code`: the external name of an enum constant

`@Code("...")` on an enum constant gives it an external name that differs from its Java name. The web feature then
uses that name everywhere the enum meets the outside world: JSON bodies, path, query, header and cookie values,
examples, and the generated OpenAPI and AsyncAPI documents. A constant without `@Code` keeps its Java name, so an
enum without any `@Code` behaves as before.

The module has no dependencies and no build-time handler, so any module, also a domain module without a web
dependency, can use it.

## Add it to your build

```xml
<dependency>
  <groupId>org.kekrop.framework</groupId>
  <artifactId>kekrop-enum-code</artifactId>
  <version>${kekrop.version}</version>
</dependency>
```

`kekrop-web-core` already brings it, so a web application has it. Add it yourself only to a module that declares
`@Code` and has no web dependency. All Kekrop modules must have the same version.

## The shortest working example

```java
package com.example;

import org.kekrop.enum_.code.Code;

public enum Skill {
    @Code("sleightOfHand") SLEIGHT_OF_HAND,
    @Code("skill.athletics") ATHLETICS,
    STEALTH            // no @Code: its code is "STEALTH"
}
```

A JSON body `{"skill":"sleightOfHand"}` binds to `SLEIGHT_OF_HAND`, and `?skill=skill.athletics` binds to
`ATHLETICS`. The package is `org.kekrop.enum_.code` (the trailing `_` is there because `enum` is a Java keyword).

## Annotations

| Annotation | What it does | Where | Example |
|---|---|---|---|
| `@Code` | The code of the constant: its external name. Its one member, `value`, has no default. | enum constant (a field) | `@Code("skill.athletics") ATHLETICS` |

## Settings

None.

## What it does not do

* **No check of its own.** The annotation checks nothing; the feature that reads the enum reports a blank or
  duplicate code (the web feature: the build fails).
* **No effect outside an enum constant.** `@Code` on a field that is not an enum constant does nothing.
* **No match by Java name.** The Java name of a constant whose code differs is not accepted.

## Details

The code of a constant is its `@Code` value, or its Java name when it has none.

The web feature uses the code wherever it meets the enum: JSON bodies (written and read), path/query/header/
cookie parameters, `@Example` values, `@Query(def = "...")` defaults, and the `enum` list of the generated
OpenAPI and AsyncAPI schemas, in declaration order. Details and the HTTP answers:
[`kekrop-web` reference](../kekrop-web/REFERENCE.md#enum-codes-code).

## Rules

* A code is matched **exactly** (case-sensitive). The Java name of a constant whose code differs is **not**
  accepted: only the code is.
* Within one enum the codes must be **non-blank and distinct**. A blank code, or two constants with one code,
  fails the build, naming the enum, the constants and the code. A `@Code` value equal to the Java name of
  another, unannotated constant counts as a duplicate. The annotation itself checks nothing; the feature that
  reads the enum raises the error (the web feature: a `RouteTableException`).
* `@Code` on a field that is not an enum constant has no effect.
* `@Code` has one member, `String value()`, with no default, and targets fields only. It is retained at
  runtime so that the Jackson mapper of the web runtime sees it.
