### WEB-HANDLER-ENUMCODE-1 — The code of an enum constant is its @Code value matched by qualified name, else its Java name, for every enum the build reaches
- **kind:** req
- **depends:** ENUM-CODE-CONTRACT-1, ENUM-CODE-CONTRACT-3, BYTECODE-ENUMS-9, WEB-HANDLER-ENUMCODE-4, ENGINE-NEIGHBOR-12

For each enum the build reaches, whether a type of this build or a compile-classpath neighbour (ENGINE-NEIGHBOR-12), the code of a constant is the `value` of its annotation `org.kekrop.enum_.code.Code` read from the model of the enum (BYTECODE-ENUMS-9), and the constant's Java name when it carries none. The annotation is matched by its qualified name only, so an annotation of another package with the simple name `Code` is ignored. The codes are taken in declaration order. A code is matched exactly and case-sensitively, and the Java name of a constant whose code differs is not a code of the enum (ENUM-CODE-CONTRACT-3). The same enum gives the same codes whether it is read as a type of this build or as a neighbour.

### WEB-HANDLER-ENUMCODE-2 — A blank code or two constants of one enum with one code fail the build with a RouteTableException naming the enum, the constants and the code
- **kind:** req
- **depends:** WEB-HANDLER-ENUMCODE-1, ENUM-CODE-CONTRACT-2, WEB-HANDLER-ROUTETABLE-1

An enum whose code is blank, or in which two constants have one code, fails with a `RouteTableException` that names the enum, the constants involved and the offending code. A `@Code` value equal to the Java name of another, unannotated constant counts as a duplicate. The check runs for every enum the build reaches through a route, a group member (a parameter or a `List` element), a DTO (a field, a record component or a `List` element) or a socket message, in OpenAPI and AsyncAPI generation and in binding alike, so the build never emits a document or a binding for such an enum. An enum without any `@Code` has the Java names as codes, which are distinct and non-blank, and so never fails.

### WEB-HANDLER-ENUMCODE-3 — An enum schema lists the codes in declaration order, in OpenAPI and AsyncAPI alike, and an enum without @Code yields a plain Java-name list
- **kind:** req
- **depends:** WEB-HANDLER-ENUMCODE-1, WEB-HANDLER-OPENAPI-12, WEB-HANDLER-ASYNCAPI-5

The schema of an enum, for a DTO field or record component, a query, header, cookie or path parameter and a socket message alike, is a `string` whose `enum` list holds the codes of the constants (WEB-HANDLER-ENUMCODE-1) in declaration order, in every OpenAPI fragment and every AsyncAPI fragment. For an enum without any `@Code` the list holds the Java names, and the fragment is byte-for-byte the one an enum-name list produces.

### WEB-HANDLER-ENUMCODE-4 — The main sources reference @Code by qualified name only and take no dependency on kekrop-enum-code
- **kind:** info
- **depends:** WEB-HANDLER-CLASSPATH-4, ENUM-CODE-STRUCTURE-2

The generators name the annotation by a string constant, the shape WEB-HANDLER-CLASSPATH-4 states for the runtime types of `kekrop-web-core`, and read its `value` from the enum's model. `kekrop-enum-code` is not a dependency of the module's main sources, so the codegen classpath does not carry it; a test that needs the annotation may take it in test scope.
