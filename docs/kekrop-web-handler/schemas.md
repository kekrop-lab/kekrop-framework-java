### WEB-HANDLER-SCHEMAS-1 — A DTO schema is emitted once per fragment into components.schemas and every reference to it is a $ref
- **kind:** req
- **depends:** WEB-HANDLER-RECORDS-11

`dtoSchemaRef` builds a DTO's schema (its `required` array: WEB-HANDLER-RECORDS-11) once into a `Map<String, Object> schemas` shared by every operation that one `generate` call builds for a (controller, verb) fragment, keyed by the DTO's fully qualified class name (structural uniqueness beats derived uniqueness); the first reference is also a `$ref`. A DTO reached from two operations of the fragment gets one definition and two `$ref`s, and `FragmentMerger` of `kekrop-web-core` unions `components.schemas` by key across fragments, collapsing identical content.

### WEB-HANDLER-SCHEMAS-2 — A self-referencing DTO is expressed by a $ref because the schemas map itself is the cycle guard, and one that grows fails the build
- **kind:** req
- **depends:** WEB-HANDLER-SCHEMAS-1, WEB-HANDLER-BODYVALIDATION-10

The key is reserved with an empty placeholder before recursing over the DTO's declared fields, so a field whose type is this DTO, directly or through a `List<T>`, finds the key present and returns the identical `$ref` instead of recursing again. A tree node, a comment with replies and a category with sub-categories are therefore documented correctly. A generic DTO that refers to itself with ever larger type arguments has no finite set of schemas. In the OpenAPI and the AsyncAPI fragment alike it fails the build, past the depth limit of WEB-HANDLER-BODYVALIDATION-10, with a `RouteTableException` naming the route (for a socket, the class and method) and the type, never with a `StackOverflowError`. That rule refuses a checked request body or incoming message first, naming the host class and the type; this one covers what the check does not walk: a response, a refusal, an outgoing message and an unchecked body.

### WEB-HANDLER-SCHEMAS-3 — A field with its own @Doc whose type is a DTO is wrapped in allOf so that the description survives
- **kind:** req
- **depends:** WEB-HANDLER-SCHEMAS-1

The property is `allOf: [{"$ref": ...}]` plus `"description"`, because a `$ref` sibling is not honoured by OpenAPI's JSON Schema base and a bare `$ref` with a sibling `description` key would be silently dropped by a validator.

### WEB-HANDLER-SCHEMAS-4 — The @Example specimen stays inline with its own cycle guard
- **kind:** info
- **depends:** WEB-HANDLER-SCHEMAS-1, WEB-HANDLER-OPENAPI-3

An example is a value tree and has no `$ref` mechanism to lean on, so it is assembled apart from the schema half and bounds itself (WEB-HANDLER-OPENAPI-3).

### WEB-HANDLER-SCHEMAS-5 — The problem schema stays inline and is not a component
- **kind:** info
- **depends:** WEB-HANDLER-SCHEMAS-1, WEB-HANDLER-OPENAPI-7

`ProblemDetails` has no `KekropClass` or qualified name to key on here (the module reads its shape structurally, not from a dependency), so it is rebuilt per failure response.
