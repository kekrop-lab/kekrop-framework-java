### WEB-HANDLER-VARIANTS-1 — A @Variants union is recognised wherever the build meets a DTO type, in this build or in a compile-classpath neighbour
- **kind:** req
- **depends:** WEB-VARIANTS-1, WEB-HANDLER-RECORDS-1

An interface carrying `org.kekrop.web.Variants`, matched by qualified name, is a union. It is recognised in every place where the build handles a DTO type: a request body, a response, a field or record component, a `List` element, a member of a variant record and the message DTO of a socket callback, whether the interface is declared in this build or in a compile-classpath neighbour. Its variants are its permitted subtypes, read from the interface.

### WEB-HANDLER-VARIANTS-2 — A @Variants type that is not a sealed interface, or has a blank discriminator name, fails the build
- **kind:** req
- **depends:** WEB-VARIANTS-1, WEB-HANDLER-VARIANTS-1, WEB-HANDLER-CLASSES-2

The build fails with a `RouteTableException` that names the annotated type when `@Variants` is put on a type that is not a `sealed` interface (a class, a record, an enum or a non-sealed interface), and likewise when `by` is blank.

### WEB-HANDLER-VARIANTS-3 — A permitted subtype that is not a record, has no @Variant or has a blank or repeated tag fails the build
- **kind:** req
- **depends:** WEB-VARIANTS-2, WEB-VARIANTS-5, WEB-HANDLER-VARIANTS-1, WEB-HANDLER-CLASSES-2

The build fails with a `RouteTableException` that names the union and the offending subtype when a permitted subtype of a union is not a record (a sealed sub-interface included, so a variant is never itself a union), when it carries no `@Variant`, when its tag is blank, or when two permitted subtypes of the one union carry the same tag.

### WEB-HANDLER-VARIANTS-4 — A variant record with a member named like the discriminator fails the build
- **kind:** req
- **depends:** WEB-VARIANTS-4, WEB-HANDLER-VARIANTS-1, WEB-HANDLER-BODYVALIDATION-8, WEB-HANDLER-CLASSES-2

The build fails with a `RouteTableException` that names the union, the variant and the member when a variant record declares a member whose JSON name equals the discriminator name `by`. The JSON name of a member is the one WEB-HANDLER-BODYVALIDATION-8 matches, so a rename or an alias that yields the discriminator name is refused too.

### WEB-HANDLER-VARIANTS-5 — A record permitted by two @Variants interfaces fails the build
- **kind:** req
- **depends:** WEB-VARIANTS-3, WEB-HANDLER-VARIANTS-1, WEB-HANDLER-CLASSES-2

The build fails with a `RouteTableException` that names the record and both interfaces when one record is a permitted subtype of two `@Variants` interfaces, since its tag and discriminator would be ambiguous.

### WEB-HANDLER-VARIANTS-6 — A union value without its discriminator is a REQUIRED violation and one with an unknown tag is an UNKNOWN_VALUE violation listing the tags
- **kind:** req
- **depends:** WEB-HANDLER-VARIANTS-1, WEB-HANDLER-BODYVALIDATION-4, WEB-HANDLER-VALIDATION-8

Where the body check meets a union value that is a present JSON object, at the body root, in a member, in a `List` element or in a variant, a missing discriminator, or one that is JSON `null` like a required member present as `null`, is a `REQUIRED` entry whose `field` is `<path>.<by>` (just `<by>` at the body root). A discriminator that is present and not a JSON string, or whose string equals no tag, is an `UNKNOWN_VALUE` entry at that same `field`, with `allowed` holding the tags in the permits order of the interface. Both answer within the one `422` `INVALID_BODY` of WEB-HANDLER-BODYVALIDATION-4, together with the other violations, and the entry has no `in`; a tag that matches is not a violation. In a strict body the discriminator is a declared member of the variant it selects, never an unknown one.

### WEB-HANDLER-VARIANTS-7 — The check descends into the variant a tag selects like into any DTO, and a union body is never skipped
- **kind:** req
- **depends:** WEB-HANDLER-VARIANTS-6, WEB-HANDLER-BODYVALIDATION-3, WEB-HANDLER-BODYVALIDATION-9

When the tag selects a variant, the check goes on into that variant record exactly as into any DTO (WEB-HANDLER-BODYVALIDATION-3): its required members, its nested DTOs, its `List` elements and its nested unions, with paths from the body root through list indices. A variant that the skipped DTOs of WEB-HANDLER-BODYVALIDATION-9 cover is not descended into, though its tag is still checked. A body or member of a union type is never skipped as unmodellable; the skipped DTOs of WEB-HANDLER-BODYVALIDATION-9, `@JsonTypeInfo` among them, are unchanged.

### WEB-HANDLER-VARIANTS-8 — A union is documented in OpenAPI as a oneOf of the variant schemas with a discriminator and a complete mapping
- **kind:** req
- **depends:** WEB-HANDLER-VARIANTS-1, WEB-HANDLER-OPENAPI-12, WEB-HANDLER-SCHEMAS-1

A union, as a body, a response, a member or a `List` element, is a `$ref` into `components.schemas` (WEB-HANDLER-SCHEMAS-1) keyed by the qualified name of the interface. That schema is an object with `oneOf`, one `$ref` to the component schema of each variant, and a `discriminator` whose `propertyName` is the `by` of the interface and whose `mapping` sends every tag, with none left out, to the `$ref` of its variant.

### WEB-HANDLER-VARIANTS-9 — The schema of a variant lists its tag property as a required string restricted to the one tag
- **kind:** req
- **depends:** WEB-HANDLER-VARIANTS-8, WEB-HANDLER-RECORDS-11

In the component schema of each variant, `properties` holds the discriminator name with `type: string` and an `enum` of the single tag of that variant, and `required` lists the discriminator name besides the members of WEB-HANDLER-RECORDS-11. A DTO that holds no union keeps its fragment as it was.

### WEB-HANDLER-VARIANTS-10 — A route whose body is or holds a union lists INVALID_BODY and a 422 response like any checked body
- **kind:** req
- **depends:** WEB-HANDLER-VARIANTS-7, WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-4

A route whose JSON body is a union, a `List` of a union, or a DTO that holds a union at any depth, lists `INVALID_BODY` among its failure codes and a `422` response in its OpenAPI operation, as a route with any other checked body does.

### WEB-HANDLER-VARIANTS-11 — A socket message DTO that holds a union is documented in AsyncAPI with the same schema shape as in OpenAPI
- **kind:** req
- **depends:** WEB-HANDLER-VARIANTS-8, WEB-HANDLER-VARIANTS-9, WEB-HANDLER-ASYNCAPI-9, WEB-HANDLER-SOCKET-9

The message DTO of a socket callback (WEB-HANDLER-SOCKET-9) that is a union or holds one has the `oneOf`, `discriminator`, `mapping` and variant schemas of WEB-HANDLER-VARIANTS-8 and WEB-HANDLER-VARIANTS-9 in the schema of the message. The type label of the message stays prose (WEB-HANDLER-ASYNCAPI-9).
