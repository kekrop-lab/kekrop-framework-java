### WEB-E2E-VARIANTS-1 — The variants-app sandbox is shaped like a consumer whose sheet changes are a tagged union with a nested union, taken as one body and as a list
- **kind:** info
- **depends:** WEB-E2E-MECHANISM-2, WEB-VARIANTS-1, WEB-VARIANTS-2, WEB-HANDLER-VARIANTS-1

`variants-app` declares a union `Change` (`@Variants(by = "type")`) with three variants: `"set.strength"` (an `int value`), `"set.name"` (a `String value`) and `"inventory.add"`, whose member `item` is itself a union (`@Variants(by = "kind")`) of `"existing"` (an `id`) and `"new"` (a `name` and a `locale`). Its controller has a `@Post` that takes a `@Body Change` and answers the applied change back as a `Change`, and a `@Post` that takes a `@Body List<Change>`. A route answers which record it received, so the suite sees the variant the body was bound to. The plugin execution weaves it, and its suite starts a real `KekropWeb` and talks to it over HTTP.

### WEB-E2E-VARIANTS-2 — Over HTTP each variant of a union body is bound to its own record, whether the tag stands first or last in the object
- **kind:** req
- **depends:** WEB-E2E-VARIANTS-1, WEB-CORE-JSON-14, WEB-CORE-JSON-15

A body of each of the three `Change` variants reaches the route as the record that its tag names, with that record's members bound, both when `type` is the first property of the JSON object and when it is the last.

### WEB-E2E-VARIANTS-3 — Over HTTP the nested item union is bound and a mixed list is bound in order
- **kind:** req
- **depends:** WEB-E2E-VARIANTS-1, WEB-CORE-JSON-14

An `inventory.add` body whose `item` has `kind` `existing` reaches the route with the `existing` record and its `id`, and one whose `item` has `kind` `new` reaches it with the `new` record, its `name` and its `locale`. A `List<Change>` body that mixes variants, among them an `inventory.add` with a nested `item`, reaches the route with every element bound to the record of its own tag, in the order of the list.

### WEB-E2E-VARIANTS-4 — Over HTTP a union response is written with its tag property first and then the members of the record
- **kind:** req
- **depends:** WEB-E2E-VARIANTS-1, WEB-CORE-JSON-17

The route that answers the applied change as a `Change` writes a JSON object whose first property is `type`, holding the tag of the record that was bound, followed by the members of that record. A nested `item` is written the same way, with `kind` first.

### WEB-E2E-VARIANTS-5 — Over HTTP a tag that no variant has answers 422 INVALID_BODY with an UNKNOWN_VALUE entry at type listing the three tags
- **kind:** req
- **depends:** WEB-E2E-VARIANTS-1, WEB-HANDLER-VARIANTS-6, WEB-HANDLER-BODYVALIDATION-4, WEB-CORE-PROBLEM-20

A body with `type` `dexterity` answers `422` with the code `INVALID_BODY` and one `UNKNOWN_VALUE` entry whose `field` is `type` and whose `allowed` is `set.strength`, `set.name` and `inventory.add`, in the permits order of `Change`. The route method is not run.

### WEB-E2E-VARIANTS-6 — Over HTTP a missing tag answers 422 INVALID_BODY with a REQUIRED entry, for the body and for the nested item
- **kind:** req
- **depends:** WEB-E2E-VARIANTS-1, WEB-HANDLER-VARIANTS-6, WEB-HANDLER-VARIANTS-7, WEB-HANDLER-BODYVALIDATION-4

A `Change` body without `type` answers `422` `INVALID_BODY` with a `REQUIRED` entry whose `field` is `type`. An `inventory.add` body whose `item` has no `kind` answers `422` `INVALID_BODY` with a `REQUIRED` entry whose `field` is `item.kind`.

### WEB-E2E-VARIANTS-7 — Over HTTP a list with one bad element names the index of that element in the path of the entry
- **kind:** req
- **depends:** WEB-E2E-VARIANTS-1, WEB-HANDLER-VARIANTS-6, WEB-HANDLER-BODYVALIDATION-3, WEB-CORE-PROBLEM-20

A `List<Change>` body in which one element has an unknown or a missing `type` answers `422` `INVALID_BODY` with an entry whose `field` starts with the zero-based index of that element, followed by the member path inside it; the elements that are valid add no entry.

### WEB-E2E-VARIANTS-8 — The OpenAPI document served by the running server describes both unions with oneOf, a discriminator and a complete mapping
- **kind:** req
- **depends:** WEB-E2E-VARIANTS-1, WEB-HANDLER-VARIANTS-8, WEB-HANDLER-VARIANTS-9, WEB-HANDLER-VARIANTS-10

In the document served by the running server, the component schema of `Change` has a `oneOf` of the schemas of its three variants and a `discriminator` whose `propertyName` is `type` and whose `mapping` holds all three tags. The component schema of the item union has a `oneOf` of its two variants and a `discriminator` whose `propertyName` is `kind` and whose `mapping` holds both tags. The two routes list a `422` response.
