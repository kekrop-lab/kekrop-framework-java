package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.enum_.KekropEnumBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstantBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/**
 * {@link OpenApiFragmentGenerator}'s own oracle: every route the generator must
 * derive, proven against a hand-built model universe and a {@link FakeContext} test double — the same
 * "build model fixtures directly" style {@link RouteTableBuilderTest} already uses, since this
 * generator, like {@link RouteTableBuilder} itself, never needs a live {@code KekropEngine} run to be
 * tested (only its own per-verb {@code Handler}s do, and those are thin one-line delegations).
 */
class OpenApiFragmentGeneratorTest {

    private static final String STRING_TYPE = "java.lang.String";

    // Pins WEB-HANDLER-OPENAPI-1, WEB-HANDLER-FAILURECODES-3.
    @Test
    @DisplayName("a simple GET route with a path parameter produces one path-item operation")
    void simpleGetRoute() {
        KekropInterfaceLike idGroup =
                pathGroup("com.example.IdPath", method("id", primType(SimpleTypeEnum.LONG)));
        KekropPlainMethod getUser =
                routeMethod(
                        "getUser",
                        "org.kekrop.web.Get",
                        "/{id}",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("path", idGroup.qName()));
        KekropPlainClass controller = controller("com.example.UserController", getUser);

        FakeContext ctx = new FakeContext(controller, idGroup.asClass());
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> paths = asMap(fragment.get("paths"));
        Map<String, Object> pathItem = asMap(paths.get("/{id}"));
        Map<String, Object> operation = asMap(pathItem.get("get"));
        assertThat(operation.get("tags")).isEqualTo(List.of("UserController"));

        List<?> parameters = (List<?>) operation.get("parameters");
        assertThat(parameters).hasSize(1);
        Map<String, Object> idParam = asMap(parameters.getFirst());
        assertThat(idParam.get("name")).isEqualTo("id");
        assertThat(idParam.get("in")).isEqualTo("path");
        assertThat(idParam.get("required")).isEqualTo(true);
        assertThat(asMap(idParam.get("schema")).get("type")).isEqualTo("integer");

        Map<String, Object> responses = asMap(operation.get("responses"));
        assertThat(responses).containsKey("204");
        // a long path value that does not convert answers the standard 404, never a 400.
        assertThat(responses).containsKey("404").doesNotContainKey("400").doesNotContainKey("422");
        assertThat(responses).containsKey("500");

        assertThat(ctx.registeredPath())
                .isEqualTo("META-INF/kekrop/openapi/com/example/UserController.get.json");
    }

    // Pins WEB-HANDLER-OPENAPI-3.
    @Test
    @DisplayName("a @PathGroup member's own @Doc becomes the parameter's own description")
    void groupMemberDocBecomesParameterDescription() {
        KekropAnnotation doc =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Doc"))
                        .withParameter("value", complexType(STRING_TYPE), "the user's own id")
                        .build();
        KekropPlainMethod idMember =
                methodBuilder("id", primType(SimpleTypeEnum.LONG)).withAnnotation(doc).build();
        KekropInterfaceLike idGroup = pathGroup("com.example.IdPath", idMember);
        KekropPlainMethod getUser =
                routeMethod(
                        "getUser",
                        "org.kekrop.web.Get",
                        "/{id}",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("path", idGroup.qName()));
        KekropPlainClass controller = controller("com.example.UserController", getUser);

        FakeContext ctx = new FakeContext(controller, idGroup.asClass());
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/{id}", "get");
        Map<String, Object> idParam = asMap(((List<?>) operation.get("parameters")).getFirst());
        assertThat(idParam.get("description")).isEqualTo("the user's own id");
    }

    // Pins WEB-HANDLER-OPENAPI-3.
    @Test
    @DisplayName(
            "a @PathGroup member with no @Doc emits a parameter object carrying no \"description\" key at all")
    void groupMemberWithNoDocOmitsDescriptionKey() {
        KekropInterfaceLike idGroup =
                pathGroup("com.example.PlainIdPath", method("id", primType(SimpleTypeEnum.LONG)));
        KekropPlainMethod getUser =
                routeMethod(
                        "getUser",
                        "org.kekrop.web.Get",
                        "/{id}",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("path", idGroup.qName()));
        KekropPlainClass controller = controller("com.example.PlainUserController", getUser);

        FakeContext ctx = new FakeContext(controller, idGroup.asClass());
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/{id}", "get");
        Map<String, Object> idParam = asMap(((List<?>) operation.get("parameters")).getFirst());
        assertThat(idParam).doesNotContainKey("description");
    }

    // Pins WEB-HANDLER-FAILURECODES-2.
    @Test
    @DisplayName(
            "a query parameter with a default carries the parsed default and the failure codes stay derived")
    void queryDefaultAndFailureCodes() {
        KekropInterfaceLike pageGroup =
                queryGroup(
                        "com.example.PageQuery",
                        queryMethodWithDefault("page", primType(SimpleTypeEnum.INT), "20"));
        KekropPlainMethod list =
                routeMethod(
                        "list",
                        "org.kekrop.web.Get",
                        "",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("page", pageGroup.qName()));
        KekropPlainClass controller = controller("com.example.ItemController", list);

        FakeContext ctx = new FakeContext(controller, pageGroup.asClass());
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> operation = operationOf(fragment, "/", "get");
        Map<String, Object> pageParam = asMap(((List<?>) operation.get("parameters")).getFirst());
        assertThat(pageParam.get("required")).isEqualTo(false);
        Map<String, Object> schema = asMap(pageParam.get("schema"));
        assertThat(schema.get("type")).isEqualTo("integer");
        assertThat(schema.get("default")).isEqualTo(20);

        Map<String, Object> responses = asMap(operation.get("responses"));
        // any route binding a query value documents the ONE 422 for it — and no 400, which
        // can no longer occur without a @Body.
        assertThat(responses).containsKey("204").containsKey("422").containsKey("500");
        assertThat(responses)
                .doesNotContainKey("400")
                .doesNotContainKey("415")
                .doesNotContainKey("404");
    }

    // Pins WEB-HANDLER-FAILURECODES-2, WEB-HANDLER-ERRORSCHEMA-7, WEB-HANDLER-ERRORSCHEMA-3.
    @Test
    @DisplayName(
            "a route binding a query, header or cookie value documents the ONE "
                    + "422 with code INVALID_PARAMETER and no 400; the same route with a @Body documents the 400 "
                    + "the body can still produce, next to the 422")
    void valueRoutesDocument422InvalidParameterAndOnlyBodyRoutesKeepA400() {
        KekropInterfaceLike headers =
                groupInterface(
                        "com.example.TraceHeaders577",
                        "org.kekrop.web.HeaderGroup",
                        methodBuilder("xTraceId", primType2(STRING_TYPE))
                                .withAnnotation(annotation("org.kekrop.web.Header"))
                                .build());
        KekropInterfaceLike cookies =
                groupInterface(
                        "com.example.SessionCookies577",
                        "org.kekrop.web.CookieGroup",
                        methodBuilder("session", primType2(STRING_TYPE))
                                .withAnnotation(annotation("org.kekrop.web.Cookie"))
                                .build());
        KekropPlainMethod read =
                routeMethod(
                        "read",
                        "org.kekrop.web.Get",
                        "/read",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("headers", headers.qName()));
        KekropPlainMethod readCookie =
                routeMethod(
                        "readCookie",
                        "org.kekrop.web.Get",
                        "/cookie",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("cookies", cookies.qName()));
        KekropPlainClass payload =
                new KekropPlainClassBuilder("com.example.Payload577")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();
        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(payload.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod write =
                new KekropPlainMethodBuilder("write")
                        .withReturnType(primType(SimpleTypeEnum.VOID))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/write"))
                        .withParameter(bodyParam)
                        .withParameter(groupParam("headers", headers.qName()))
                        .build();
        KekropPlainClass controller =
                controller("com.example.ValueController577", read, readCookie, write);

        FakeContext getCtx =
                new FakeContext(controller, headers.asClass(), cookies.asClass(), payload);
        OpenApiFragmentGenerator.generate(getCtx, HttpVerb.GET);
        Map<String, Object> fragment = getCtx.singleFragmentJson();
        for (String path : List.of("/read", "/cookie")) {
            Map<String, Object> responses =
                    asMap(operationOf(fragment, path, "get").get("responses"));
            assertThat(responses).containsKey("422").doesNotContainKey("400");
            assertThat(
                            asStringList(
                                    asMap(
                                                    asMap(
                                                                    schemaOf(responses, "422")
                                                                            .get("properties"))
                                                            .get("code"))
                                            .get("enum")))
                    .containsExactly("INVALID_PARAMETER");
        }

        FakeContext postCtx =
                new FakeContext(controller, headers.asClass(), cookies.asClass(), payload);
        OpenApiFragmentGenerator.generate(postCtx, HttpVerb.POST);
        Map<String, Object> postResponses =
                asMap(operationOf(postCtx.singleFragmentJson(), "/write", "post").get("responses"));
        assertThat(postResponses).containsKey("422").containsKey("400");
        assertThat(
                        asStringList(
                                asMap(
                                                asMap(
                                                                schemaOf(postResponses, "400")
                                                                        .get("properties"))
                                                        .get("code"))
                                        .get("enum")))
                .containsExactlyInAnyOrder("MALFORMED_REQUEST", "BAD_REQUEST");
    }

    // Pins WEB-HANDLER-OPENAPI-5, WEB-HANDLER-OPENAPI-3, WEB-HANDLER-FAILURECODES-4.
    @Test
    @DisplayName(
            "a @Body DTO without UploadedFile fields renders application/json; response schema derives from the DTO")
    void jsonBodyAndResponseSchema() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.CreateRequest")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                field(
                                        "name",
                                        primType2(STRING_TYPE),
                                        "org.kekrop.web.Example",
                                        "Ada"))
                        .withField(
                                field(
                                        "age",
                                        primType(SimpleTypeEnum.INT),
                                        "org.kekrop.web.Example",
                                        "30"))
                        .build();

        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(dto.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Doc"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE), "the payload")
                                        .build())
                        .build();
        KekropPlainMethodBuilder createBuilder =
                new KekropPlainMethodBuilder("create")
                        .withReturnType(complexType(dto.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", ""))
                        .withParameter(bodyParam);
        KekropPlainMethod create = createBuilder.build();
        KekropPlainClass controller = controller("com.example.ItemController", create);

        FakeContext ctx = new FakeContext(controller, dto);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> operation = operationOf(fragment, "/", "post");

        Map<String, Object> requestBody = asMap(operation.get("requestBody"));
        assertThat(requestBody.get("description")).isEqualTo("the payload");
        Map<String, Object> requestContent = asMap(requestBody.get("content"));
        assertThat(requestContent).containsKey("application/json");
        Map<String, Object> requestMediaType = asMap(requestContent.get("application/json"));
        Map<String, Object> requestSchema = asMap(requestMediaType.get("schema"));
        assertThat(requestSchema)
                .containsEntry("$ref", "#/components/schemas/com.example.CreateRequest");
        Map<String, Object> requestExample = asMap(requestMediaType.get("example"));
        assertThat(requestExample.get("name")).isEqualTo("Ada");
        assertThat(requestExample.get("age")).isEqualTo(30);

        Map<String, Object> componentsSchemas =
                asMap(asMap(fragment.get("components")).get("schemas"));
        assertThat(componentsSchemas).containsKey("com.example.CreateRequest");
        Map<String, Object> createRequestSchema =
                asMap(componentsSchemas.get("com.example.CreateRequest"));
        assertThat(createRequestSchema.get("type")).isEqualTo("object");
        Map<String, Object> requestProperties = asMap(createRequestSchema.get("properties"));
        assertThat(requestProperties).containsKeys("name", "age");

        Map<String, Object> responses = asMap(operation.get("responses"));
        Map<String, Object> successResponse = asMap(responses.get("200"));
        Map<String, Object> responseContent = asMap(successResponse.get("content"));
        Map<String, Object> responseSchema =
                asMap(asMap(responseContent.get("application/json")).get("schema"));
        // The route returns the SAME DTO it accepts as a body — one components.schemas definition,
        // and
        // the response's own schema is a second $ref at the identical key, never a second copy.
        assertThat(responseSchema)
                .containsEntry("$ref", "#/components/schemas/com.example.CreateRequest");

        assertThat(responses).containsKey("415");
        Map<String, Object> problem =
                asMap(
                        asMap(
                                        asMap(asMap(responses.get("415")).get("content"))
                                                .get("application/json"))
                                .get("schema"));
        assertThat(asMap(problem.get("properties"))).containsKeys("status", "title", "detail");
    }

    // Pins WEB-HANDLER-OPENAPI-5.
    @Test
    @DisplayName("a @Body DTO carrying an UploadedFile field renders multipart/form-data")
    void multipartBody() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.UploadRequest")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                field(
                                        "file",
                                        complexType("org.kekrop.web.UploadedFile"),
                                        null,
                                        null))
                        .build();
        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(dto.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod upload =
                new KekropPlainMethodBuilder("upload")
                        .withReturnType(primType(SimpleTypeEnum.VOID))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                        .withParameter(bodyParam)
                        .build();
        KekropPlainClass controller = controller("com.example.FileController", upload);

        FakeContext ctx = new FakeContext(controller, dto);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> operation = operationOf(fragment, "/upload", "post");
        Map<String, Object> content = asMap(asMap(operation.get("requestBody")).get("content"));
        assertThat(content).containsKey("multipart/form-data");
        Map<String, Object> schema = asMap(asMap(content.get("multipart/form-data")).get("schema"));
        assertThat(schema).containsEntry("$ref", "#/components/schemas/com.example.UploadRequest");

        Map<String, Object> componentsSchemas =
                asMap(asMap(fragment.get("components")).get("schemas"));
        Map<String, Object> uploadRequestSchema =
                asMap(componentsSchemas.get("com.example.UploadRequest"));
        Map<String, Object> fileSchema =
                asMap(asMap(uploadRequestSchema.get("properties")).get("file"));
        assertThat(fileSchema.get("type")).isEqualTo("string");
        assertThat(fileSchema.get("format")).isEqualTo("binary");
    }

    // Pins WEB-HANDLER-FAILURECODES-7, WEB-HANDLER-ERRORSCHEMA-7.
    @Test
    @DisplayName(
            "a route with a JSON @Body documents a 408 whose ProblemDetails code enum includes REQUEST_TIMEOUT")
    void jsonBodyRouteDocuments408RequestTimeout() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.TimeoutJsonRequest")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("name", primType2(STRING_TYPE), null, null))
                        .build();
        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(dto.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod create =
                new KekropPlainMethodBuilder("create")
                        .withReturnType(primType(SimpleTypeEnum.VOID))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/create"))
                        .withParameter(bodyParam)
                        .build();
        KekropPlainClass controller = controller("com.example.TimeoutJsonController", create);

        FakeContext ctx = new FakeContext(controller, dto);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> responses =
                asMap(operationOf(ctx.singleFragmentJson(), "/create", "post").get("responses"));
        assertThat(responses).containsKey("408");
        assertThat(asStringList(codeSchemaOf(responses, "408").get("enum")))
                .contains("REQUEST_TIMEOUT");
    }

    // Pins WEB-HANDLER-FAILURECODES-7, WEB-HANDLER-ERRORSCHEMA-7.
    @Test
    @DisplayName(
            "a route with a multipart @Body documents a 408 whose ProblemDetails code enum includes REQUEST_TIMEOUT")
    void multipartBodyRouteDocuments408RequestTimeout() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.TimeoutUploadRequest")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                field(
                                        "file",
                                        complexType("org.kekrop.web.UploadedFile"),
                                        null,
                                        null))
                        .build();
        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(dto.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod upload =
                new KekropPlainMethodBuilder("upload")
                        .withReturnType(primType(SimpleTypeEnum.VOID))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                        .withParameter(bodyParam)
                        .build();
        KekropPlainClass controller = controller("com.example.TimeoutUploadController", upload);

        FakeContext ctx = new FakeContext(controller, dto);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/upload", "post");
        assertThat(asMap(asMap(operation.get("requestBody")).get("content")))
                .containsKey("multipart/form-data");
        Map<String, Object> responses = asMap(operation.get("responses"));
        assertThat(responses).containsKey("408");
        assertThat(asStringList(codeSchemaOf(responses, "408").get("enum")))
                .contains("REQUEST_TIMEOUT");
    }

    // Pins WEB-HANDLER-FAILURECODES-7.
    @Test
    @DisplayName("a route without a @Body documents no 408 response")
    void bodylessRouteDocumentsNo408() {
        KekropPlainMethod read =
                routeMethod("read", "org.kekrop.web.Get", "/read", primType(SimpleTypeEnum.VOID));
        KekropPlainClass controller = controller("com.example.NoBodyController", read);

        FakeContext ctx = new FakeContext(controller);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> responses =
                asMap(operationOf(ctx.singleFragmentJson(), "/read", "get").get("responses"));
        assertThat(responses).doesNotContainKey("408");
    }

    // Pins WEB-HANDLER-SCHEMAS-2.
    @Test
    @DisplayName(
            "a self-referencing DTO is described via components.schemas + $ref, never a cycle cut with an empty object")
    void selfReferencingDtoUsesComponentsSchemaAndRef() {
        // A tree node whose own "children" field is a List<TreeNode> of itself — the exact shape
        // the
        // old inline builder could not express at all (it cut the cycle with a bare
        // {"type":"object"}).
        KekropPlainClass treeNode =
                new KekropPlainClassBuilder("com.example.TreeNode")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("name", primType2(STRING_TYPE), null, null))
                        .withField(
                                new KekropClassFieldBuilder(
                                                "children",
                                                listOf(complexType("com.example.TreeNode")))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .build())
                        .build();

        KekropPlainMethod getRoot =
                new KekropPlainMethodBuilder("getRoot")
                        .withReturnType(complexType(treeNode.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", ""))
                        .build();
        KekropPlainClass controller = controller("com.example.TreeController", getRoot);

        FakeContext ctx = new FakeContext(controller, treeNode);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> operation = operationOf(fragment, "/", "get");
        Map<String, Object> responses = asMap(operation.get("responses"));
        Map<String, Object> successResponse = asMap(responses.get("200"));
        Map<String, Object> content = asMap(successResponse.get("content"));
        Map<String, Object> schema = asMap(asMap(content.get("application/json")).get("schema"));
        assertThat(schema).containsEntry("$ref", "#/components/schemas/com.example.TreeNode");

        Map<String, Object> componentsSchemas =
                asMap(asMap(fragment.get("components")).get("schemas"));
        assertThat(componentsSchemas).hasSize(1).containsKey("com.example.TreeNode");
        Map<String, Object> treeNodeSchema = asMap(componentsSchemas.get("com.example.TreeNode"));
        assertThat(treeNodeSchema.get("type")).isEqualTo("object");
        Map<String, Object> properties = asMap(treeNodeSchema.get("properties"));
        assertThat(properties).containsKeys("name", "children");
        Map<String, Object> childrenSchema = asMap(properties.get("children"));
        assertThat(childrenSchema.get("type")).isEqualTo("array");
        Map<String, Object> itemsSchema = asMap(childrenSchema.get("items"));
        // The cycle: "children"'s own items schema is a $ref back to the SAME schema being built,
        // never
        // an inline copy and never a bare, property-less object cutting the recursion short.
        assertThat(itemsSchema).containsEntry("$ref", "#/components/schemas/com.example.TreeNode");
    }

    // Pins WEB-HANDLER-SCHEMAS-1.
    @Test
    @DisplayName(
            "a DTO reachable from two operations in the same fragment gets one schema definition and two $refs")
    void sharedDtoAcrossOperationsDedupesIntoOneSchemaDefinition() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.SharedItem")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("name", primType2(STRING_TYPE), null, null))
                        .build();

        KekropPlainMethod getOne =
                new KekropPlainMethodBuilder("getOne")
                        .withReturnType(complexType(dto.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/one"))
                        .build();
        KekropPlainMethod getTwo =
                new KekropPlainMethodBuilder("getTwo")
                        .withReturnType(complexType(dto.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/two"))
                        .build();
        KekropPlainClass controller = controller("com.example.SharedController", getOne, getTwo);

        FakeContext ctx = new FakeContext(controller, dto);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> componentsSchemas =
                asMap(asMap(fragment.get("components")).get("schemas"));
        assertThat(componentsSchemas).hasSize(1).containsKey("com.example.SharedItem");

        for (String path : List.of("/one", "/two")) {
            Map<String, Object> operation = operationOf(fragment, path, "get");
            Map<String, Object> responses = asMap(operation.get("responses"));
            Map<String, Object> successResponse = asMap(responses.get("200"));
            Map<String, Object> content = asMap(successResponse.get("content"));
            Map<String, Object> schema =
                    asMap(asMap(content.get("application/json")).get("schema"));
            assertThat(schema).containsEntry("$ref", "#/components/schemas/com.example.SharedItem");
        }
    }

    // Pins WEB-HANDLER-OPENAPI-1.
    @Test
    @DisplayName(
            "only the dispatched verb's own routes reach the fragment; other verbs on the same controller do not")
    void perVerbIsolation() {
        KekropPlainMethod get =
                routeMethod("get", "org.kekrop.web.Get", "/x", primType(SimpleTypeEnum.VOID));
        KekropPlainMethod post =
                routeMethod("post", "org.kekrop.web.Post", "/y", primType(SimpleTypeEnum.VOID));
        KekropPlainClass controller = controller("com.example.MixedController", get, post);

        FakeContext getCtx = new FakeContext(controller);
        OpenApiFragmentGenerator.generate(getCtx, HttpVerb.GET);
        Map<String, Object> getFragment = getCtx.singleFragmentJson();
        Map<String, Object> getPaths = asMap(getFragment.get("paths"));
        assertThat(getPaths).containsOnlyKeys("/x");
        assertThat(getCtx.registeredPath())
                .isEqualTo("META-INF/kekrop/openapi/com/example/MixedController.get.json");

        FakeContext postCtx = new FakeContext(controller);
        OpenApiFragmentGenerator.generate(postCtx, HttpVerb.POST);
        Map<String, Object> postFragment = postCtx.singleFragmentJson();
        Map<String, Object> postPaths = asMap(postFragment.get("paths"));
        assertThat(postPaths).containsOnlyKeys("/y");
        assertThat(postCtx.registeredPath())
                .isEqualTo("META-INF/kekrop/openapi/com/example/MixedController.post.json");

        FakeContext deleteCtx = new FakeContext(controller);
        OpenApiFragmentGenerator.generate(deleteCtx, HttpVerb.DELETE);
        assertThat(deleteCtx.registeredResources()).isEmpty();
    }

    // Pins WEB-HANDLER-OPENAPI-1, WEB-HANDLER-OPENAPI-3.
    @Test
    @DisplayName("class-level @Doc becomes the fragment's own tag description")
    void classLevelDocBecomesTagDescription() {
        KekropPlainMethod get =
                routeMethod("index", "org.kekrop.web.Get", "", primType(SimpleTypeEnum.VOID));
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.DocumentedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Doc"))
                                        .withParameter(
                                                "value",
                                                complexType(STRING_TYPE),
                                                "the documented controller")
                                        .build())
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withMethod(get)
                        .build();

        FakeContext ctx = new FakeContext(controller);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        List<?> tags = (List<?>) fragment.get("tags");
        assertThat(tags).hasSize(1);
        assertThat(asMap(tags.getFirst()))
                .containsEntry("name", "DocumentedController")
                .containsEntry("description", "the documented controller");
    }

    @Test
    @DisplayName(
            "an enum @QueryGroup default renders a string enum schema with a validated default value")
    void enumQueryDefault() {
        KekropEnum colorEnum =
                new KekropEnumBuilder("com.example.Color")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withEnumConstant(new KekropEnumConstantBuilder().withName("RED").build())
                        .withEnumConstant(new KekropEnumConstantBuilder().withName("GREEN").build())
                        .build();
        KekropInterfaceLike colorGroup =
                queryGroup(
                        "com.example.ColorQuery",
                        queryMethodWithDefault("color", complexType(colorEnum.getQName()), "RED"));
        KekropPlainMethod list =
                routeMethod(
                        "list",
                        "org.kekrop.web.Get",
                        "",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("color", colorGroup.qName()));
        KekropPlainClass controller = controller("com.example.ColorController", list);

        FakeContext ctx = new FakeContext(controller, colorGroup.asClass(), colorEnum);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<?, ?> operation = operationOf(fragment, "/", "get");
        Map<?, ?> colorParam = (Map<?, ?>) ((List<?>) operation.get("parameters")).getFirst();
        Map<?, ?> schema = (Map<?, ?>) colorParam.get("schema");
        assertThat(schema.get("type")).isEqualTo("string");
        assertThat(schema.get("enum")).isEqualTo(List.of("RED", "GREEN"));
        assertThat(schema.get("default")).isEqualTo("RED");
    }

    // Pins WEB-HANDLER-OPENAPI-4.
    @Test
    @DisplayName(
            "an unparseable @Example is a build-time RouteTableException, not a silently wrong specimen")
    void unparseableExampleIsBuildError() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.BadExampleRequest")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                field(
                                        "age",
                                        primType(SimpleTypeEnum.INT),
                                        "org.kekrop.web.Example",
                                        "not-a-number"))
                        .build();
        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(dto.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod create =
                new KekropPlainMethodBuilder("create")
                        .withReturnType(primType(SimpleTypeEnum.VOID))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", ""))
                        .withParameter(bodyParam)
                        .build();
        KekropPlainClass controller = controller("com.example.BadController", create);

        FakeContext ctx = new FakeContext(controller, dto);

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("age")
                .hasMessageContaining("not-a-number");
    }

    // === error schema: code/errors (WEB-HANDLER-ERRORSCHEMA-1) ==================================

    // Pins WEB-HANDLER-ERRORSCHEMA-1, WEB-HANDLER-ERRORSCHEMA-2, WEB-HANDLER-ERRORSCHEMA-3,
    // WEB-HANDLER-ERRORSCHEMA-4.
    @Test
    @DisplayName(
            "the error schema gains code/errors, code carrying the framework's own "
                    + "mechanically-derived enum, 500 pinned to INTERNAL_ERROR with no errors member")
    void errorSchemaGainsCodeAndErrorsMembers() {
        KekropInterfaceLike idGroup =
                pathGroup("com.example.IdPath490", method("id", primType(SimpleTypeEnum.LONG)));
        KekropPlainMethod getUser =
                routeMethod(
                        "getUser",
                        "org.kekrop.web.Get",
                        "/{id}",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("path", idGroup.qName()));
        KekropPlainClass controller = controller("com.example.CodedUserController", getUser);

        FakeContext ctx = new FakeContext(controller, idGroup.asClass());
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/{id}", "get");
        Map<String, Object> responses = asMap(operation.get("responses"));

        // 404: reachable because the route binds a long @PathGroup member
        // (WEB-HANDLER-FAILURECODES-1)
        // — a path value that does not convert answers the router's own not-found problem.
        assertThat(responses).doesNotContainKey("400");
        Map<String, Object> badRequestSchema = schemaOf(responses, "404");
        Map<String, Object> badRequestProperties = asMap(badRequestSchema.get("properties"));
        assertThat(badRequestProperties)
                .containsKeys("status", "title", "detail", "code", "errors");
        Map<String, Object> badRequestCode = asMap(badRequestProperties.get("code"));
        assertThat(badRequestCode.get("type")).isEqualTo("string");
        assertThat(asStringList(badRequestCode.get("enum"))).containsExactly("NOT_FOUND");
        Map<String, Object> badRequestErrors = asMap(badRequestProperties.get("errors"));
        assertThat(badRequestErrors.get("type")).isEqualTo("array");
        Map<String, Object> violationItem = asMap(badRequestErrors.get("items"));
        assertThat(violationItem.get("type")).isEqualTo("object");
        assertThat(violationItem)
                .as("every violation member is optional")
                .doesNotContainKey("required");
        Map<String, Object> violationProperties = asMap(violationItem.get("properties"));
        assertThat(asMap(violationProperties.get("code")).get("type")).isEqualTo("string");
        assertThat(asMap(violationProperties.get("code"))).doesNotContainKey("enum");
        assertThat(asMap(violationProperties.get("field")).get("type")).isEqualTo("string");
        // `in` (the request source) and `allowed` (an unknown enum value's
        // accepted constants) are documented members of every violation entry.
        Map<String, Object> inSchema = asMap(violationProperties.get("in"));
        assertThat(inSchema.get("type")).isEqualTo("string");
        assertThat(asStringList(inSchema.get("enum"))).containsExactly("query", "header", "cookie");
        Map<String, Object> allowedSchema = asMap(violationProperties.get("allowed"));
        assertThat(allowedSchema.get("type")).isEqualTo("array");
        assertThat(asMap(allowedSchema.get("items")).get("type")).isEqualTo("string");

        // 500 (always reachable, WEB-HANDLER-FAILURECODES-1): pinned to exactly INTERNAL_ERROR, and
        // never carries "errors"
        // — no throwable is declared here, so nothing else could ever surface.
        Map<String, Object> serverErrorSchema = schemaOf(responses, "500");
        Map<String, Object> serverErrorProperties = asMap(serverErrorSchema.get("properties"));
        assertThat(serverErrorProperties).doesNotContainKey("errors");
        assertThat(asStringList(asMap(serverErrorProperties.get("code")).get("enum")))
                .containsExactly("INTERNAL_ERROR");
    }

    // Pins WEB-HANDLER-ERRORSCHEMA-3.
    @Test
    @DisplayName(
            "two distinct 409 exceptions on the same operation both appear in the 409 "
                    + "response's own code enum")
    void twoDistinct409ExceptionsBothAppearInTheCodeEnum() {
        KekropPlainClass conflictA =
                customStatusException("com.example.ConflictAException409", 409, "CONFLICT_A");
        KekropPlainClass conflictB =
                customStatusException("com.example.ConflictBException409", 409, "CONFLICT_B");
        KekropPlainMethod createItem =
                methodBuilder("create", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", ""))
                        .withThrowable(complexType(conflictA.getQName()))
                        .withThrowable(complexType(conflictB.getQName()))
                        .build();
        KekropPlainClass controller = controller("com.example.ConflictController409", createItem);

        FakeContext ctx = new FakeContext(controller, conflictA, conflictB);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/", "post");
        Map<String, Object> responses = asMap(operation.get("responses"));
        Map<String, Object> conflictSchema = schemaOf(responses, "409");
        Map<String, Object> conflictCode =
                asMap(asMap(conflictSchema.get("properties")).get("code"));
        assertThat(asStringList(conflictCode.get("enum")))
                .containsExactlyInAnyOrder("CONFLICT_A", "CONFLICT_B");
    }

    // Pins WEB-HANDLER-ERRORSCHEMA-5.
    @Test
    @DisplayName(
            "a 5xx OTHER than exactly 500 documents code only (INTERNAL_ERROR plus any "
                    + "explicit @ErrorCode), never errors")
    void otherFiveXxDocumentsCodeOnlyNeverErrors() {
        KekropPlainClass maintenance =
                customStatusException("com.example.MaintenanceException503", 503, "MAINTENANCE");
        KekropPlainMethod list =
                methodBuilder("list", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", ""))
                        .withThrowable(complexType(maintenance.getQName()))
                        .build();
        KekropPlainClass controller = controller("com.example.MaintenanceController503", list);

        FakeContext ctx = new FakeContext(controller, maintenance);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/", "get");
        Map<String, Object> responses = asMap(operation.get("responses"));
        Map<String, Object> maintenanceSchema = schemaOf(responses, "503");
        Map<String, Object> maintenanceProperties = asMap(maintenanceSchema.get("properties"));
        assertThat(maintenanceProperties).doesNotContainKey("errors");
        assertThat(asStringList(asMap(maintenanceProperties.get("code")).get("enum")))
                .containsExactlyInAnyOrder("INTERNAL_ERROR", "MAINTENANCE");
    }

    // Pins WEB-HANDLER-ERRORSCHEMA-6, WEB-HANDLER-FAILURECODES-3.
    @Test
    @DisplayName(
            "where no code is derivable, code stays a plain string with no enum — never a "
                    + "wrong one")
    void underivableCodeStaysAPlainString() {
        KekropPlainMethod maybeGetItem =
                methodBuilder("maybeGet", complexType(STRING_TYPE))
                        .withAnnotation(annotation("org.jetbrains.annotations.Nullable"))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", ""))
                        .build();
        KekropPlainClass controller =
                controller("com.example.MaybeItemController490", maybeGetItem);

        FakeContext ctx = new FakeContext(controller);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/", "get");
        Map<String, Object> responses = asMap(operation.get("responses"));
        // The nullable-return 404 (WEB-HANDLER-FAILURECODES-1) has no declared throwable mapped
        // there and no
        // mechanically-thrown framework code either — nothing derivable, so "code" stays a bare
        // {"type": "string"}.
        Map<String, Object> notFoundSchema = schemaOf(responses, "404");
        Map<String, Object> notFoundProperties = asMap(notFoundSchema.get("properties"));
        Map<String, Object> notFoundCode = asMap(notFoundProperties.get("code"));
        assertThat(notFoundCode.get("type")).isEqualTo("string");
        assertThat(notFoundCode).doesNotContainKey("enum");
        // Still non-5xx, so "errors" stays part of the shape even though nothing narrows "code".
        assertThat(notFoundProperties).containsKey("errors");
    }

    // === generic type arguments resolved into named schemas ===================

    // Pins WEB-HANDLER-GENERICS-1.
    @Test
    @DisplayName(
            "KekropPage<UserResponse> resolves into a named UserResponsePage schema, "
                    + "items being an array of a $ref to UserResponse")
    void parameterizedReturnResolvesIntoNamedSchema() {
        KekropPlainClass pageDto = genericPageDto("org.kekrop.paging.KekropPage");
        KekropPlainClass userResponse =
                new KekropPlainClassBuilder("com.example.UserResponse")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("login", primType2(STRING_TYPE), null, null))
                        .build();

        KekropType pageOfUser =
                genericComplexType(pageDto.getQName(), complexType(userResponse.getQName()));
        KekropPlainMethod listUsers =
                new KekropPlainMethodBuilder("listUsers")
                        .withReturnType(pageOfUser)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/users"))
                        .build();
        KekropPlainClass controller = controller("com.example.UserPageController", listUsers);

        FakeContext ctx = new FakeContext(controller, pageDto, userResponse);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> operation = operationOf(fragment, "/users", "get");
        Map<String, Object> responses = asMap(operation.get("responses"));
        Map<String, Object> successResponse = asMap(responses.get("200"));
        Map<String, Object> content = asMap(successResponse.get("content"));
        Map<String, Object> schema = asMap(asMap(content.get("application/json")).get("schema"));
        assertThat(schema).containsEntry("$ref", "#/components/schemas/UserResponsePage");

        Map<String, Object> componentsSchemas =
                asMap(asMap(fragment.get("components")).get("schemas"));
        assertThat(componentsSchemas)
                .containsKey("UserResponsePage")
                .containsKey("com.example.UserResponse");
        Map<String, Object> pageSchema = asMap(componentsSchemas.get("UserResponsePage"));
        assertThat(pageSchema.get("type")).isEqualTo("object");
        Map<String, Object> pageProperties = asMap(pageSchema.get("properties"));
        assertThat(pageProperties).containsKeys("items", "countTotal");
        Map<String, Object> itemsSchema = asMap(pageProperties.get("items"));
        assertThat(itemsSchema.get("type")).isEqualTo("array");
        Map<String, Object> itemsElementSchema = asMap(itemsSchema.get("items"));
        assertThat(itemsElementSchema)
                .containsEntry("$ref", "#/components/schemas/com.example.UserResponse");
        assertThat(asMap(pageProperties.get("countTotal")).get("type")).isEqualTo("integer");
    }

    // Pins WEB-HANDLER-GENERICS-1.
    @Test
    @DisplayName("two distinct parameterizations of the same generic DTO produce two named schemas")
    void twoDistinctParameterizationsProduceTwoSchemas() {
        KekropPlainClass pageDto = genericPageDto("org.kekrop.paging.KekropPage");
        KekropPlainClass userResponse =
                new KekropPlainClassBuilder("com.example.UserResponse497")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("login", primType2(STRING_TYPE), null, null))
                        .build();
        KekropPlainClass orderResponse =
                new KekropPlainClassBuilder("com.example.OrderResponse497")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("total", primType(SimpleTypeEnum.INT), null, null))
                        .build();

        KekropPlainMethod listUsers =
                new KekropPlainMethodBuilder("listUsers")
                        .withReturnType(
                                genericComplexType(
                                        pageDto.getQName(), complexType(userResponse.getQName())))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/users"))
                        .build();
        KekropPlainMethod listOrders =
                new KekropPlainMethodBuilder("listOrders")
                        .withReturnType(
                                genericComplexType(
                                        pageDto.getQName(), complexType(orderResponse.getQName())))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/orders"))
                        .build();
        KekropPlainClass controller =
                controller("com.example.TwoPagesController497", listUsers, listOrders);

        FakeContext ctx = new FakeContext(controller, pageDto, userResponse, orderResponse);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> componentsSchemas =
                asMap(asMap(ctx.singleFragmentJson().get("components")).get("schemas"));
        assertThat(componentsSchemas)
                .containsKeys("UserResponse497Page", "OrderResponse497Page")
                .containsKeys("com.example.UserResponse497", "com.example.OrderResponse497");
        assertThat(asMap(componentsSchemas.get("UserResponse497Page")))
                .isNotEqualTo(componentsSchemas.get("OrderResponse497Page"));
    }

    // Pins WEB-HANDLER-GENERICS-4.
    @Test
    @DisplayName(
            "a type argument that is ITSELF parameterized "
                    + "(e.g. Envelope<UserResponse> passed as KekropPage's own T) is never flattened to its own "
                    + "erased name — two distinct nested parameterizations produce two distinct outer AND inner "
                    + "schemas, never a silent collision")
    void nestedGenericTypeArgumentProducesDistinctSchemas() {
        KekropPlainClass pageDto = genericPageDto("org.kekrop.paging.KekropPage");
        KekropPlainClass envelopeDto = genericWrapperDto("com.example.Envelope");
        KekropPlainClass userResponse =
                new KekropPlainClassBuilder("com.example.UserResponse497n")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .build();
        KekropPlainClass orderResponse =
                new KekropPlainClassBuilder("com.example.OrderResponse497n")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .build();

        // KekropPage<Envelope<UserResponse>> and KekropPage<Envelope<OrderResponse>> — the SAME raw
        // Envelope class parameterizes KekropPage's own T differently in each route. Before the
        // fix, the generated name/canonical id read only Envelope's own bare (erased) FQN as
        // KekropPage's
        // argument component, ignoring Envelope's OWN argument — both routes generated the
        // identical
        // "Envelope497nPage" name and the identical canonical id, so dtoSchemaRef read the second
        // one as
        // the ordinary dedup case and silently reused the first route's $ref for the second
        // response.
        KekropPlainMethod listUsers =
                new KekropPlainMethodBuilder("listUserEnvelopes")
                        .withReturnType(
                                genericComplexType(
                                        pageDto.getQName(),
                                        genericComplexType(
                                                envelopeDto.getQName(),
                                                complexType(userResponse.getQName()))))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/user-envelopes"))
                        .build();
        KekropPlainMethod listOrders =
                new KekropPlainMethodBuilder("listOrderEnvelopes")
                        .withReturnType(
                                genericComplexType(
                                        pageDto.getQName(),
                                        genericComplexType(
                                                envelopeDto.getQName(),
                                                complexType(orderResponse.getQName()))))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/order-envelopes"))
                        .build();
        KekropPlainClass controller =
                controller("com.example.NestedGenericController497", listUsers, listOrders);

        FakeContext ctx =
                new FakeContext(controller, pageDto, envelopeDto, userResponse, orderResponse);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> componentsSchemas =
                asMap(asMap(fragment.get("components")).get("schemas"));
        // Four DISTINCT schemas: the two outer pages, the two inner envelopes — never collapsed
        // into one.
        assertThat(componentsSchemas)
                .containsKeys(
                        "UserResponse497nEnvelopePage",
                        "OrderResponse497nEnvelopePage",
                        "UserResponse497nEnvelope",
                        "OrderResponse497nEnvelope",
                        "com.example.UserResponse497n",
                        "com.example.OrderResponse497n");

        Map<String, Object> userOperation = operationOf(fragment, "/user-envelopes", "get");
        Map<String, Object> userResponseSchema =
                schemaOf(asMap(userOperation.get("responses")), "200");
        assertThat(userResponseSchema)
                .containsEntry("$ref", "#/components/schemas/UserResponse497nEnvelopePage");

        Map<String, Object> orderOperation = operationOf(fragment, "/order-envelopes", "get");
        Map<String, Object> orderResponseSchema =
                schemaOf(asMap(orderOperation.get("responses")), "200");
        assertThat(orderResponseSchema)
                .containsEntry("$ref", "#/components/schemas/OrderResponse497nEnvelopePage");

        // The outer page's own "items" (List<T>, T = Envelope<...>) is an array of a $ref to the
        // CORRECT, distinct inner envelope schema — never the other route's envelope.
        Map<String, Object> userPageProperties =
                asMap(
                        asMap(componentsSchemas.get("UserResponse497nEnvelopePage"))
                                .get("properties"));
        assertThat(asMap(asMap(userPageProperties.get("items")).get("items")))
                .containsEntry("$ref", "#/components/schemas/UserResponse497nEnvelope");
        Map<String, Object> orderPageProperties =
                asMap(
                        asMap(componentsSchemas.get("OrderResponse497nEnvelopePage"))
                                .get("properties"));
        assertThat(asMap(asMap(orderPageProperties.get("items")).get("items")))
                .containsEntry("$ref", "#/components/schemas/OrderResponse497nEnvelope");

        // Each inner envelope schema's own "value" $refs the CORRECT DTO — the two are genuinely
        // distinct definitions, not the same schema reused under two different-looking $refs.
        Map<String, Object> userEnvelopeProperties =
                asMap(asMap(componentsSchemas.get("UserResponse497nEnvelope")).get("properties"));
        assertThat(asMap(userEnvelopeProperties.get("value")))
                .containsEntry("$ref", "#/components/schemas/com.example.UserResponse497n");
        Map<String, Object> orderEnvelopeProperties =
                asMap(asMap(componentsSchemas.get("OrderResponse497nEnvelope")).get("properties"));
        assertThat(asMap(orderEnvelopeProperties.get("value")))
                .containsEntry("$ref", "#/components/schemas/com.example.OrderResponse497n");
    }

    // Pins WEB-HANDLER-GENERICS-3.
    @Test
    @DisplayName("the same parameterization reached from two routes is one schema, not a collision")
    void theSameParameterizationReachedTwiceIsOneSchema() {
        KekropPlainClass pageDto = genericPageDto("org.kekrop.paging.KekropPage");
        KekropPlainClass userResponse =
                new KekropPlainClassBuilder("com.example.UserResponse607")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .build();
        KekropPlainMethod first =
                new KekropPlainMethodBuilder("first")
                        .withReturnType(
                                genericComplexType(
                                        pageDto.getQName(), complexType(userResponse.getQName())))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/first"))
                        .build();
        KekropPlainMethod second =
                new KekropPlainMethodBuilder("second")
                        .withReturnType(
                                genericComplexType(
                                        pageDto.getQName(), complexType(userResponse.getQName())))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/second"))
                        .build();
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.TwicePageController607", first, second),
                        pageDto,
                        userResponse);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> schemas =
                asMap(asMap(ctx.singleFragmentJson().get("components")).get("schemas"));
        assertThat(schemas).containsOnlyKeys("UserResponse607Page", "com.example.UserResponse607");
    }

    @Test
    @DisplayName(
            "two distinct generic DTOs colliding on the SAME generated schema name fail the "
                    + "build, naming both")
    void collidingGeneratedSchemaNamesFailTheBuild() {
        KekropPlainClass pageDtoA = genericPageDto("com.example.a.KekropPage");
        KekropPlainClass pageDtoB = genericPageDto("com.example.b.KekropPage");
        KekropPlainClass userResponse =
                new KekropPlainClassBuilder("com.example.UserResponse497b")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .build();

        KekropPlainMethod listA =
                new KekropPlainMethodBuilder("listA")
                        .withReturnType(
                                genericComplexType(
                                        pageDtoA.getQName(), complexType(userResponse.getQName())))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/a"))
                        .build();
        KekropPlainMethod listB =
                new KekropPlainMethodBuilder("listB")
                        .withReturnType(
                                genericComplexType(
                                        pageDtoB.getQName(), complexType(userResponse.getQName())))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/b"))
                        .build();
        KekropPlainClass controller =
                controller("com.example.CollidingController497", listA, listB);

        FakeContext ctx = new FakeContext(controller, pageDtoA, pageDtoB, userResponse);

        // Both "com.example.a.KekropPage" and "com.example.b.KekropPage" generate the identical
        // "UserResponse497bPage" name once parameterized by the same argument — a genuine collision
        // between two DIFFERENT types, never a silent overwrite or a guessed suffix.
        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("UserResponse497bPage")
                .hasMessageContaining("com.example.a.KekropPage")
                .hasMessageContaining("com.example.b.KekropPage");
    }

    // === Java records recognised like plain classes =======================================

    // Pins WEB-HANDLER-RECORDS-1.
    @Test
    @DisplayName(
            "a Java record DTO — read from REAL compiled bytecode (kekrop-bytecode), "
                    + "never a hand-built plain-class stand-in — resolves into a named component schema (one "
                    + "property per record component) with a $ref at the response, instead of the empty-object "
                    + "fallback a KekropRecord neighbour used to get")
    void recordNeighbourResolvesIntoComponentSchemaWithRef() {
        KekropRecord itemResponse =
                compileRecord(
                        "com.example.ItemResponse541",
                        """
                        package com.example;
                        public record ItemResponse541(String name, int quantity) {
                        }
                        """);

        KekropPlainMethod getItem =
                new KekropPlainMethodBuilder("getItem")
                        .withReturnType(complexType(itemResponse.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/item"))
                        .build();
        KekropPlainClass controller = controller("com.example.ItemController541", getItem);

        FakeContext ctx = new FakeContext(controller, itemResponse);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> operation = operationOf(fragment, "/item", "get");
        Map<String, Object> successSchema = schemaOf(asMap(operation.get("responses")), "200");
        assertThat(successSchema)
                .containsEntry("$ref", "#/components/schemas/com.example.ItemResponse541");

        Map<String, Object> componentsSchemas =
                asMap(asMap(fragment.get("components")).get("schemas"));
        Map<String, Object> itemSchema =
                asMap(componentsSchemas.get("com.example.ItemResponse541"));
        assertThat(itemSchema.get("type")).isEqualTo("object");
        Map<String, Object> properties = asMap(itemSchema.get("properties"));
        assertThat(properties).containsKeys("name", "quantity");
        assertThat(asMap(properties.get("name")).get("type")).isEqualTo("string");
        Map<String, Object> quantitySchema = asMap(properties.get("quantity"));
        assertThat(quantitySchema.get("type")).isEqualTo("integer");
        assertThat(quantitySchema.get("format")).isEqualTo("int32");
    }

    // Pins WEB-HANDLER-RECORDS-1.
    @Test
    @DisplayName(
            "a real compiled record used as a @Body request DTO resolves into the same "
                    + "named component schema with a $ref at the request side, exactly like a plain-class DTO")
    void recordNeighbourAsRequestBodyResolvesIntoComponentSchemaWithRef() {
        KekropRecord createRequest =
                compileRecord(
                        "com.example.CreateRequest541",
                        """
                        package com.example;
                        public record CreateRequest541(String name) {
                        }
                        """);

        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(createRequest.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod create =
                new KekropPlainMethodBuilder("create")
                        .withReturnType(primType(SimpleTypeEnum.VOID))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", ""))
                        .withParameter(bodyParam)
                        .build();
        KekropPlainClass controller = controller("com.example.CreateController541", create);

        FakeContext ctx = new FakeContext(controller, createRequest);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> operation = operationOf(fragment, "/", "post");
        Map<String, Object> requestBody = asMap(operation.get("requestBody"));
        Map<String, Object> requestContent = asMap(requestBody.get("content"));
        // A record with no UploadedFile-typed component is JSON, exactly like a plain-class DTO
        // (isMultipart recognises a record's own components identically).
        assertThat(requestContent).containsKey("application/json");
        Map<String, Object> requestSchema =
                asMap(asMap(requestContent.get("application/json")).get("schema"));
        assertThat(requestSchema)
                .containsEntry("$ref", "#/components/schemas/com.example.CreateRequest541");

        Map<String, Object> componentsSchemas =
                asMap(asMap(fragment.get("components")).get("schemas"));
        Map<String, Object> createRequestSchema =
                asMap(componentsSchemas.get("com.example.CreateRequest541"));
        assertThat(createRequestSchema.get("type")).isEqualTo("object");
        assertThat(asMap(createRequestSchema.get("properties"))).containsKey("name");
    }

    // Pins WEB-HANDLER-RECORDS-9.
    @Test
    @DisplayName(
            "a "
                    + "real compiled record's own UploadedFile component is recognised by isMultipart exactly like "
                    + "a plain-class field — the request renders multipart/form-data, never application/json")
    void recordWithUploadedFileComponentRendersMultipartFormData() {
        KekropRecord uploadRecord =
                compileRecord(
                        "com.example.UploadRecord541b",
                        """
                        package com.example;
                        public record UploadRecord541b(String note, org.kekrop.web.UploadedFile file) {
                        }
                        """);

        KekropMethodParameter bodyParam =
                new KekropMethodParameterBuilder("body", complexType(uploadRecord.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod create =
                new KekropPlainMethodBuilder("upload")
                        .withReturnType(primType(SimpleTypeEnum.VOID))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                        .withParameter(bodyParam)
                        .build();
        KekropPlainClass controller =
                controller("com.example.UploadRecordMultipartController541", create);

        FakeContext ctx = new FakeContext(controller, uploadRecord);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> operation = operationOf(fragment, "/upload", "post");
        Map<String, Object> requestContent =
                asMap(asMap(operation.get("requestBody")).get("content"));
        assertThat(requestContent)
                .containsKey("multipart/form-data")
                .doesNotContainKey("application/json");
    }

    // Pins WEB-HANDLER-RECORDS-1.
    @Test
    @DisplayName(
            "a real compiled record used as KekropPage's own type argument resolves into "
                    + "the SAME generated-name schema a plain-class argument would (KekropPage<SomeRecord> -> "
                    + "SomeRecordPage), items being an array of a $ref to the record's own component schema")
    void recordAsGenericTypeArgumentResolvesIntoNamedPageSchema() {
        KekropPlainClass pageDto = genericPageDto("org.kekrop.paging.KekropPage");
        KekropRecord orderResponse =
                compileRecord(
                        "com.example.OrderResponse541",
                        """
                        package com.example;
                        public record OrderResponse541(String sku) {
                        }
                        """);

        KekropType pageOfOrder =
                genericComplexType(pageDto.getQName(), complexType(orderResponse.getQName()));
        KekropPlainMethod listOrders =
                new KekropPlainMethodBuilder("listOrders")
                        .withReturnType(pageOfOrder)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/orders"))
                        .build();
        KekropPlainClass controller = controller("com.example.OrderPageController541", listOrders);

        FakeContext ctx = new FakeContext(controller, pageDto, orderResponse);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> operation = operationOf(fragment, "/orders", "get");
        Map<String, Object> successSchema = schemaOf(asMap(operation.get("responses")), "200");
        assertThat(successSchema)
                .containsEntry("$ref", "#/components/schemas/OrderResponse541Page");

        Map<String, Object> componentsSchemas =
                asMap(asMap(fragment.get("components")).get("schemas"));
        assertThat(componentsSchemas)
                .containsKeys("OrderResponse541Page", "com.example.OrderResponse541");
        Map<String, Object> pageSchema = asMap(componentsSchemas.get("OrderResponse541Page"));
        Map<String, Object> pageProperties = asMap(pageSchema.get("properties"));
        Map<String, Object> itemsSchema = asMap(pageProperties.get("items"));
        assertThat(itemsSchema.get("type")).isEqualTo("array");
        assertThat(asMap(itemsSchema.get("items")))
                .containsEntry("$ref", "#/components/schemas/com.example.OrderResponse541");

        Map<String, Object> orderSchema =
                asMap(componentsSchemas.get("com.example.OrderResponse541"));
        assertThat(asMap(orderSchema.get("properties")).get("sku")).isNotNull();
    }

    // === required on a DTO object schema ===================================================

    // Pins WEB-HANDLER-RECORDS-11.
    @Test
    @DisplayName(
            "a record DTO's schema lists its non-@Nullable components in required, in declaration order "
                    + "(a primitive always, a @Nullable one never)")
    void recordSchemaListsNonNullableComponentsInRequired() {
        KekropRecord authResponse =
                compileRecord(
                        "com.example.AuthResponse810",
                        """
                        package com.example;
                        public record AuthResponse810(
                            @org.jetbrains.annotations.NotNull String accessToken,
                            long expiresIn,
                            @org.jetbrains.annotations.Nullable String refreshToken) {
                        }
                        """);
        KekropPlainMethod login =
                new KekropPlainMethodBuilder("login")
                        .withReturnType(complexType(authResponse.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/login"))
                        .build();
        KekropPlainClass controller = controller("com.example.AuthRecordController810", login);

        FakeContext ctx = new FakeContext(controller, authResponse);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> schema = componentSchema(ctx, "com.example.AuthResponse810");
        assertThat(schema).containsEntry("required", List.of("accessToken", "expiresIn"));
        assertThat(asMap(schema.get("properties")))
                .containsKeys("accessToken", "expiresIn", "refreshToken");
    }

    // Pins WEB-HANDLER-RECORDS-11.
    @Test
    @DisplayName(
            "a plain-class DTO with the same fields gets the same required list; an unannotated "
                    + "reference field counts as required")
    void plainClassSchemaListsNonNullableFieldsInRequired() {
        KekropPlainClass authResponse =
                new KekropPlainClassBuilder("com.example.AuthResponse810b")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(
                                new KekropClassFieldBuilder("accessToken", complexType(STRING_TYPE))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withAnnotation(
                                                annotation("org.jetbrains.annotations.NotNull"))
                                        .build())
                        .withField(
                                new KekropClassFieldBuilder(
                                                "expiresIn", primType(SimpleTypeEnum.LONG))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .build())
                        .withField(
                                new KekropClassFieldBuilder(
                                                "refreshToken", complexType(STRING_TYPE))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withAnnotation(
                                                annotation("org.jetbrains.annotations.Nullable"))
                                        .build())
                        .withField(
                                new KekropClassFieldBuilder("scope", complexType(STRING_TYPE))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .build())
                        .build();
        KekropPlainMethod login =
                new KekropPlainMethodBuilder("login")
                        .withReturnType(complexType(authResponse.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/login"))
                        .build();
        KekropPlainClass controller = controller("com.example.AuthClassController810", login);

        FakeContext ctx = new FakeContext(controller, authResponse);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> schema = componentSchema(ctx, "com.example.AuthResponse810b");
        assertThat(schema).containsEntry("required", List.of("accessToken", "expiresIn", "scope"));
    }

    // Pins WEB-HANDLER-RECORDS-11.
    @Test
    @DisplayName(
            "a DTO whose members are all @Nullable has no required key at all, never an empty array")
    void allNullableDtoHasNoRequiredKey() {
        KekropPlainClass patch =
                new KekropPlainClassBuilder("com.example.PatchResponse810")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(
                                new KekropClassFieldBuilder("name", complexType(STRING_TYPE))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withAnnotation(
                                                annotation("org.jetbrains.annotations.Nullable"))
                                        .build())
                        .withField(
                                new KekropClassFieldBuilder("note", complexType(STRING_TYPE))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withAnnotation(
                                                annotation("org.jetbrains.annotations.Nullable"))
                                        .build())
                        .build();
        KekropPlainMethod get =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(complexType(patch.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/patch"))
                        .build();
        KekropPlainClass controller = controller("com.example.PatchController810", get);

        FakeContext ctx = new FakeContext(controller, patch);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> schema = componentSchema(ctx, "com.example.PatchResponse810");
        assertThat(schema).doesNotContainKey("required");
        assertThat(asMap(schema.get("properties"))).containsKeys("name", "note");
    }

    // Pins WEB-HANDLER-RECORDS-11.
    @Test
    @DisplayName("a static field is never listed in required")
    void staticFieldIsNotListedInRequired() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.StaticFieldResponse810")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(
                                new KekropClassFieldBuilder("id", primType(SimpleTypeEnum.LONG))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .build())
                        .withField(
                                new KekropClassFieldBuilder("VERSION", primType(SimpleTypeEnum.INT))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withModifier(
                                                org.kekrop.model.ast.modifier.KekropModifier.STATIC)
                                        .build())
                        .build();
        KekropPlainMethod get =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(complexType(dto.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/static"))
                        .build();
        KekropPlainClass controller = controller("com.example.StaticFieldController810", get);

        FakeContext ctx = new FakeContext(controller, dto);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(componentSchema(ctx, "com.example.StaticFieldResponse810"))
                .containsEntry("required", List.of("id"));
    }

    // Pins WEB-HANDLER-RECORDS-11.
    @Test
    @DisplayName(
            "a parameterised DTO applies the rule to its substituted members, and the type argument's own "
                    + "schema gets its own required list")
    void parameterisedDtoListsSubstitutedMembersInRequired() {
        KekropPlainClass pageDto = genericPageDto("org.kekrop.paging.KekropPage");
        KekropPlainClass userResponse =
                new KekropPlainClassBuilder("com.example.UserResponse810")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(field("login", primType2(STRING_TYPE), null, null))
                        .build();
        KekropPlainMethod list =
                new KekropPlainMethodBuilder("list")
                        .withReturnType(
                                genericComplexType(
                                        pageDto.getQName(), complexType(userResponse.getQName())))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/users"))
                        .build();
        KekropPlainClass controller = controller("com.example.UserPageController810", list);

        FakeContext ctx = new FakeContext(controller, pageDto, userResponse);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(componentSchema(ctx, "UserResponse810Page"))
                .containsEntry("required", List.of("items", "countTotal"));
        assertThat(componentSchema(ctx, "com.example.UserResponse810"))
                .containsEntry("required", List.of("login"));
    }

    // Pins WEB-HANDLER-RECORDS-11.
    @Test
    @DisplayName(
            "the problem schema and its violation item keep their shape: no required key on either")
    void problemSchemaIsUnchangedByRequired() {
        KekropInterfaceLike idGroup =
                pathGroup("com.example.IdPath810", method("id", primType(SimpleTypeEnum.LONG)));
        KekropPlainMethod getUser =
                routeMethod(
                        "getUser",
                        "org.kekrop.web.Get",
                        "/{id}",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("path", idGroup.qName()));
        KekropPlainClass controller = controller("com.example.ProblemShapeController810", getUser);

        FakeContext ctx = new FakeContext(controller, idGroup.asClass());
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/{id}", "get");
        Map<String, Object> problem = schemaOf(asMap(operation.get("responses")), "404");
        assertThat(problem).doesNotContainKey("required");
        Map<String, Object> violationItem =
                asMap(asMap(asMap(problem.get("properties")).get("errors")).get("items"));
        assertThat(violationItem).doesNotContainKey("required");
    }

    @NotNull
    private static Map<String, Object> componentSchema(
            @NotNull FakeContext ctx, @NotNull String key) {
        Map<String, Object> schemas =
                asMap(asMap(ctx.singleFragmentJson().get("components")).get("schemas"));
        return asMap(schemas.get(key));
    }

    // === @Doc/@Example on a record component reach the generated OpenAPI ==================

    // Pins WEB-HANDLER-RECORDS-10, WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName(
            "a real compiled record's own @Doc/@Example on a component — now reachable "
                    + "through the RECORD_COMPONENT bytecode metadata @Target adds, read by kekrop-bytecode's "
                    + "own RecordComponentModelVisitor — surface as that property's schema description and the "
                    + "response's assembled example, exactly like a plain-class field's @Doc/@Example already do")
    void recordComponentDocAndExampleReachGeneratedOpenApi() {
        KekropRecord itemResponse =
                compileRecord(
                        "com.example.DocumentedItemResponse546",
                        """
                        package com.example;
                        public record DocumentedItemResponse546(
                            @org.kekrop.web.Doc("the item's display name")
                            @org.kekrop.web.Example("Widget")
                            String name,
                            int quantity
                        ) {
                        }
                        """);

        KekropPlainMethod getItem =
                new KekropPlainMethodBuilder("getItem")
                        .withReturnType(complexType(itemResponse.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/item"))
                        .build();
        KekropPlainClass controller =
                controller("com.example.DocumentedItemController546", getItem);

        FakeContext ctx = new FakeContext(controller, itemResponse);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();

        Map<String, Object> componentsSchemas =
                asMap(asMap(fragment.get("components")).get("schemas"));
        Map<String, Object> itemSchema =
                asMap(componentsSchemas.get("com.example.DocumentedItemResponse546"));
        Map<String, Object> properties = asMap(itemSchema.get("properties"));
        // @Doc on the record component: read via kekrop-bytecode's RECORD_COMPONENT annotation
        // metadata, not
        // the propagated backing-field copy — proves the RECORD_COMPONENT target, not FIELD alone,
        // is
        // what actually reaches OpenApiFragmentGenerator#docTextOf here.
        assertThat(asMap(properties.get("name")).get("description"))
                .isEqualTo("the item's display name");
        // "quantity" carries neither annotation - no description leaks onto an undocumented
        // component.
        assertThat(asMap(properties.get("quantity"))).doesNotContainKey("description");

        Map<String, Object> operation = operationOf(fragment, "/item", "get");
        Map<String, Object> successResponse = asMap(asMap(operation.get("responses")).get("200"));
        Map<String, Object> successContent = asMap(successResponse.get("content"));
        Map<String, Object> successMediaType = asMap(successContent.get("application/json"));
        // @Example on the record component: assembled into the response's own specimen object by
        // OpenApiFragmentGenerator#specimenForType, exactly like a plain-class field's @Example.
        Map<String, Object> example = asMap(successMediaType.get("example"));
        assertThat(example).containsEntry("name", "Widget");
        // A required component is in the example even without @Example (Task #1081).
        assertThat(example).containsKey("quantity");
    }

    // Pins WEB-HANDLER-GENERICS-6, WEB-HANDLER-ERRORSCHEMA-7.
    @Test
    @DisplayName(
            "a route whose @QueryGroup extends org.kekrop.web.PageQuery documents the "
                    + "inherited page/size parameters and the 422 INVALID_PARAMETER response; direct use documents the "
                    + "same 422")
    void pageQueryDirectAndExtendedBothDocumentInheritedParametersAnd422() {
        KekropInterfaceLike pageQuery =
                queryGroup(
                        "org.kekrop.web.PageQuery",
                        queryMethodWithDefault("page", primType(SimpleTypeEnum.INT), "0"),
                        queryMethodWithDefault("size", primType(SimpleTypeEnum.INT), "25"));
        org.kekrop.model.ast.class_.interface_.KekropInterface userListQuery =
                new org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder(
                                "com.example.UserListQuery497")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("org.kekrop.web.QueryGroup"))
                        .withInterface(complexType("org.kekrop.web.PageQuery"))
                        .withMethod(method("login", primType2(STRING_TYPE)))
                        .build();

        KekropPlainMethod direct =
                routeMethod(
                        "direct",
                        "org.kekrop.web.Get",
                        "/direct",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("page", pageQuery.qName()));
        KekropPlainMethod extended =
                routeMethod(
                        "extended",
                        "org.kekrop.web.Get",
                        "/extended",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("query", userListQuery.getQName()));
        KekropPlainClass controller =
                controller("com.example.PageQueryController497", direct, extended);

        FakeContext ctx = new FakeContext(controller, pageQuery.asClass(), userListQuery);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();

        Map<String, Object> directOperation = operationOf(fragment, "/direct", "get");
        assertThat(asMap(directOperation.get("responses"))).containsKey("422");
        List<String> directParamNames =
                ((List<?>) directOperation.get("parameters"))
                        .stream().map(p -> (String) asMap(p).get("name")).toList();
        assertThat(directParamNames).containsExactlyInAnyOrder("page", "size");

        Map<String, Object> extendedOperation = operationOf(fragment, "/extended", "get");
        Map<String, Object> extendedResponses = asMap(extendedOperation.get("responses"));
        assertThat(extendedResponses).containsKey("422");
        Map<String, Object> invalidQuerySchema = schemaOf(extendedResponses, "422");
        assertThat(invalidQuerySchema.get("type")).isEqualTo("object");
        assertThat(
                        asStringList(
                                asMap(asMap(invalidQuerySchema.get("properties")).get("code"))
                                        .get("enum")))
                .containsExactly("INVALID_PARAMETER");
        List<String> extendedParamNames =
                ((List<?>) extendedOperation.get("parameters"))
                        .stream().map(p -> (String) asMap(p).get("name")).toList();
        // "page"/"size" are INHERITED through the @QueryGroup extends chain (RouteTableBuilder's
        // own
        // gatherGroupMembers, reused verbatim — never re-derived), "login" is UserListQuery's own
        // member.
        assertThat(extendedParamNames).containsExactlyInAnyOrder("page", "size", "login");
    }

    // === fact-corpus coverage: rules of docs/kekrop-web-handler no test pinned before ======

    @NotNull
    private static KekropAnnotation docAnnotation(@NotNull String text) {
        return new KekropAnnotationBuilder(complexType("org.kekrop.web.Doc"))
                .withParameter("value", complexType(STRING_TYPE), text)
                .build();
    }

    /** The parameter object named {@code name} of {@code operation}, failing the test when absent. */
    @NotNull
    private static Map<String, Object> parameterNamed(
            @NotNull Map<String, Object> operation, @NotNull String name) {
        return ((List<?>) operation.get("parameters"))
                .stream()
                        .map(OpenApiFragmentGeneratorTest::asMap)
                        .filter(p -> name.equals(p.get("name")))
                        .findFirst()
                        .orElseThrow(() ->
                                new AssertionError(
                                        "no parameter named " + name + " in " + operation));
    }

    // Pins WEB-HANDLER-OPENAPI-11.
    @Test
    @DisplayName(
            "an operation carries its operation id, the controller's simple name as tag, the @Doc summary, and "
                    + "one parameter per path/query/header/cookie member - never the body, the client address or an "
                    + "interceptor value - with required, schema, default and array exactly as the route model says")
    void operationDocumentsIdTagSummaryAndParametersFromTheRouteModel() {
        KekropInterfaceLike path =
                pathGroup("com.example.IdPath11", method("id", primType(SimpleTypeEnum.LONG)));
        KekropInterfaceLike query =
                queryGroup(
                        "com.example.ListQuery11",
                        queryMethodWithDefault("page", primType(SimpleTypeEnum.INT), "20"),
                        methodBuilder("tags", listOf(primType2(STRING_TYPE)))
                                .withAnnotation(annotation("org.kekrop.web.Query"))
                                .build(),
                        methodBuilder("term", primType2(STRING_TYPE))
                                .withAnnotation(annotation("org.kekrop.web.Query"))
                                .build(),
                        methodBuilder("filter", primType2(STRING_TYPE))
                                .withAnnotation(annotation("org.kekrop.web.Query"))
                                .withAnnotation(annotation("org.jetbrains.annotations.Nullable"))
                                .build());
        KekropInterfaceLike headers =
                groupInterface(
                        "com.example.TraceHeaders11",
                        "org.kekrop.web.HeaderGroup",
                        methodBuilder("xTraceId", primType2(STRING_TYPE))
                                .withAnnotation(annotation("org.kekrop.web.Header"))
                                .build(),
                        methodBuilder("xHint", primType2(STRING_TYPE))
                                .withAnnotation(annotation("org.kekrop.web.Header"))
                                .withAnnotation(annotation("org.jetbrains.annotations.Nullable"))
                                .build());
        KekropInterfaceLike cookies =
                groupInterface(
                        "com.example.SessionCookies11",
                        "org.kekrop.web.CookieGroup",
                        methodBuilder("session", primType2(STRING_TYPE))
                                .withAnnotation(annotation("org.kekrop.web.Cookie"))
                                .build());
        KekropAnnotationClass tenantMarker =
                markerAnnotationDeclaration(
                        "com.example.Tenant11", "com.example.TenantInterceptor11");
        KekropPlainClass tenantInterceptor =
                interceptorClass("com.example.TenantInterceptor11", STRING_TYPE);
        KekropPlainMethod search =
                methodBuilder("search", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/{id}"))
                        .withAnnotation(docAnnotation("Searches the items"))
                        .withParameter(groupParam("path", path.qName()))
                        .withParameter(groupParam("query", query.qName()))
                        .withParameter(groupParam("headers", headers.qName()))
                        .withParameter(groupParam("cookies", cookies.qName()))
                        .withParameter(
                                new KekropMethodParameterBuilder("ip", complexType(STRING_TYPE))
                                        .withAnnotation(annotation("org.kekrop.web.ClientIp"))
                                        .build())
                        .withParameter(
                                new KekropMethodParameterBuilder("tenant", complexType(STRING_TYPE))
                                        .withAnnotation(annotation("com.example.Tenant11"))
                                        .build())
                        .build();
        KekropPlainClass controller = controller("com.example.OperationController11", search);

        FakeContext ctx =
                new FakeContext(
                        controller,
                        path.asClass(),
                        query.asClass(),
                        headers.asClass(),
                        cookies.asClass(),
                        tenantMarker,
                        tenantInterceptor);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/{id}", "get");
        assertThat(operation.get("operationId"))
                .isEqualTo("com.example.OperationController11#search(GET /{id})");
        assertThat(operation.get("tags")).isEqualTo(List.of("OperationController11"));
        assertThat(operation.get("summary")).isEqualTo("Searches the items");
        assertThat(
                        ((List<?>) operation.get("parameters"))
                                .stream().map(p -> asMap(p).get("name")).toList())
                .as("no parameter for the client address, the interceptor value or a body")
                .containsExactlyInAnyOrder(
                        "id", "page", "tags", "term", "filter", "X-Trace-Id", "X-Hint", "session");
        assertThat(parameterNamed(operation, "id"))
                .containsEntry("in", "path")
                .containsEntry("required", true);
        assertThat(parameterNamed(operation, "term"))
                .containsEntry("in", "query")
                .containsEntry("required", true);
        assertThat(parameterNamed(operation, "filter"))
                .containsEntry("in", "query")
                .containsEntry("required", false);
        assertThat(parameterNamed(operation, "X-Trace-Id"))
                .containsEntry("in", "header")
                .containsEntry("required", true);
        assertThat(parameterNamed(operation, "X-Hint"))
                .containsEntry("in", "header")
                .containsEntry("required", false);
        assertThat(parameterNamed(operation, "session"))
                .containsEntry("in", "cookie")
                .containsEntry("required", true);
        Map<String, Object> page = parameterNamed(operation, "page");
        assertThat(page).containsEntry("required", false);
        assertThat(asMap(page.get("schema")))
                .containsEntry("type", "integer")
                .containsEntry("default", 20);
        Map<String, Object> tags = parameterNamed(operation, "tags");
        assertThat(asMap(tags.get("schema"))).containsEntry("type", "array");
        assertThat(asMap(asMap(tags.get("schema")).get("items"))).containsEntry("type", "string");
    }

    // Pins WEB-HANDLER-OPENAPI-11.
    @Test
    @DisplayName(
            "a List<T> header member is a header parameter whose schema is an array of the element schema "
                    + "with style simple; a plain String header member stays a scalar schema without a style")
    void listHeaderMemberIsAnArrayHeaderParameterWithStyleSimple() {
        KekropInterfaceLike headers =
                groupInterface(
                        "com.example.ListHeaders11",
                        "org.kekrop.web.HeaderGroup",
                        methodBuilder("languages", listOf(primType2(STRING_TYPE)))
                                .withAnnotation(
                                        new KekropAnnotationBuilder(
                                                        complexType("org.kekrop.web.Header"))
                                                .withParameter(
                                                        "value",
                                                        complexType(STRING_TYPE),
                                                        "Accept-Language")
                                                .build())
                                .build(),
                        methodBuilder("xIds", listOf(primType2("java.lang.Integer")))
                                .withAnnotation(annotation("org.kekrop.web.Header"))
                                .withAnnotation(annotation("org.jetbrains.annotations.Nullable"))
                                .build(),
                        methodBuilder("xTraceId", primType2(STRING_TYPE))
                                .withAnnotation(annotation("org.kekrop.web.Header"))
                                .build());
        KekropPlainMethod search =
                methodBuilder("search", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/lists"))
                        .withParameter(groupParam("headers", headers.qName()))
                        .build();
        KekropPlainClass controller = controller("com.example.ListHeaderController11", search);

        FakeContext ctx = new FakeContext(controller, headers.asClass());
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/lists", "get");
        Map<String, Object> languages = parameterNamed(operation, "Accept-Language");
        assertThat(languages)
                .containsEntry("in", "header")
                .containsEntry("required", false)
                .containsEntry("style", "simple");
        assertThat(asMap(languages.get("schema"))).containsEntry("type", "array");
        assertThat(asMap(asMap(languages.get("schema")).get("items")))
                .containsEntry("type", "string");
        Map<String, Object> ids = parameterNamed(operation, "X-Ids");
        assertThat(ids)
                .containsEntry("in", "header")
                .containsEntry("required", false)
                .containsEntry("style", "simple");
        assertThat(asMap(ids.get("schema"))).containsEntry("type", "array");
        assertThat(asMap(asMap(ids.get("schema")).get("items"))).containsEntry("type", "integer");
        Map<String, Object> trace = parameterNamed(operation, "X-Trace-Id");
        assertThat(asMap(trace.get("schema"))).containsEntry("type", "string");
        assertThat(trace).doesNotContainKey("style");
    }

    // Pins WEB-HANDLER-OPENAPI-11.
    @Test
    @DisplayName(
            "a List<T> query or header member is not required without @Nullable and carries no default "
                    + "anywhere in its schema; a scalar member without a default stays required")
    void repeatedMemberIsOptionalAndHasNoDefault() {
        KekropInterfaceLike query =
                queryGroup(
                        "com.example.RepeatedQuery11",
                        methodBuilder("tags", listOf(primType2(STRING_TYPE)))
                                .withAnnotation(annotation("org.kekrop.web.Query"))
                                .build(),
                        queryMethodWithDefault(
                                "sizes", listOf(primType2("java.lang.Integer")), "5"),
                        methodBuilder("term", primType2(STRING_TYPE))
                                .withAnnotation(annotation("org.kekrop.web.Query"))
                                .build());
        KekropInterfaceLike headers =
                groupInterface(
                        "com.example.RepeatedHeaders11",
                        "org.kekrop.web.HeaderGroup",
                        methodBuilder("xTags", listOf(primType2(STRING_TYPE)))
                                .withAnnotation(annotation("org.kekrop.web.Header"))
                                .build());
        KekropPlainMethod search =
                methodBuilder("search", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/repeated"))
                        .withParameter(groupParam("query", query.qName()))
                        .withParameter(groupParam("headers", headers.qName()))
                        .build();
        KekropPlainClass controller = controller("com.example.RepeatedController11", search);

        FakeContext ctx = new FakeContext(controller, query.asClass(), headers.asClass());
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/repeated", "get");
        assertThat(parameterNamed(operation, "tags")).containsEntry("required", false);
        assertThat(parameterNamed(operation, "X-Tags")).containsEntry("required", false);
        Map<String, Object> sizes = parameterNamed(operation, "sizes");
        assertThat(sizes).containsEntry("required", false);
        assertThat(sizes.get("schema"))
                .isEqualTo(
                        Map.of(
                                "type",
                                "array",
                                "items",
                                Map.of("type", "integer", "format", "int32")));
        assertThat(parameterNamed(operation, "term")).containsEntry("required", true);
    }

    // Pins WEB-HANDLER-OPENAPI-11.
    @Test
    @DisplayName(
            "requestBody.required is true unless the body parameter is nullable, and the success response is "
                    + "keyed by the success code with application/json schema and example unless the route is void")
    void requestBodyRequirednessAndSuccessResponseFollowTheRouteModel() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.Widget11")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                field(
                                        "name",
                                        primType2(STRING_TYPE),
                                        "org.kekrop.web.Example",
                                        "Ada"))
                        .build();
        KekropAnnotation created =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Status"))
                        .withParameter("value", primType(SimpleTypeEnum.INT), 201)
                        .build();
        KekropPlainMethod required =
                methodBuilder("create", complexType(dto.getQName()))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/required"))
                        .withAnnotation(created)
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "body", complexType(dto.getQName()))
                                        .withAnnotation(annotation("org.kekrop.web.Body"))
                                        .build())
                        .build();
        KekropPlainMethod optional =
                methodBuilder("replace", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/optional"))
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "body", complexType(dto.getQName()))
                                        .withAnnotation(annotation("org.kekrop.web.Body"))
                                        .withAnnotation(
                                                annotation("org.jetbrains.annotations.Nullable"))
                                        .build())
                        .build();
        KekropPlainClass controller =
                controller("com.example.BodyController11", required, optional);

        FakeContext ctx = new FakeContext(controller, dto);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> requiredOperation = operationOf(fragment, "/required", "post");
        Map<String, Object> optionalOperation = operationOf(fragment, "/optional", "post");
        assertThat(asMap(requiredOperation.get("requestBody"))).containsEntry("required", true);
        assertThat(asMap(optionalOperation.get("requestBody"))).containsEntry("required", false);
        Map<String, Object> requiredResponses = asMap(requiredOperation.get("responses"));
        assertThat(requiredResponses).containsKey("201").doesNotContainKey("200");
        Map<String, Object> json =
                asMap(
                        asMap(asMap(requiredResponses.get("201")).get("content"))
                                .get("application/json"));
        assertThat(asMap(json.get("schema")))
                .containsEntry("$ref", "#/components/schemas/com.example.Widget11");
        assertThat(asMap(json.get("example"))).containsEntry("name", "Ada");
        Map<String, Object> optionalResponses = asMap(optionalOperation.get("responses"));
        assertThat(optionalResponses).containsKey("204");
        assertThat(asMap(optionalResponses.get("204"))).doesNotContainKey("content");
    }

    // Pins WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName(
            "a Java type becomes its fixed JSON Schema fragment: numbers with their formats, boolean, String, "
                    + "BigDecimal, LocalDate, Instant, an enum with its constants, UploadedFile as binary, a DTO as a $ref")
    void javaTypesMapToTheirFixedSchemaFragments() {
        KekropEnum colour =
                new KekropEnumBuilder("com.example.Colour12")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withEnumConstant(new KekropEnumConstantBuilder().withName("RED").build())
                        .withEnumConstant(new KekropEnumConstantBuilder().withName("GREEN").build())
                        .build();
        KekropPlainClass inner =
                new KekropPlainClassBuilder("com.example.Inner12")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(field("label", primType2(STRING_TYPE), null, null))
                        .build();
        KekropPlainClassBuilder dtoBuilder =
                new KekropPlainClassBuilder("com.example.Kitchen12")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("primitiveInt", primType(SimpleTypeEnum.INT), null, null))
                        .withField(field("boxedInt", primType2("java.lang.Integer"), null, null))
                        .withField(
                                field("primitiveLong", primType(SimpleTypeEnum.LONG), null, null))
                        .withField(field("boxedLong", primType2("java.lang.Long"), null, null))
                        .withField(
                                field(
                                        "primitiveDouble",
                                        primType(SimpleTypeEnum.DOUBLE),
                                        null,
                                        null))
                        .withField(field("boxedDouble", primType2("java.lang.Double"), null, null))
                        .withField(
                                field("primitiveFloat", primType(SimpleTypeEnum.FLOAT), null, null))
                        .withField(field("boxedFloat", primType2("java.lang.Float"), null, null))
                        .withField(
                                field(
                                        "primitiveBoolean",
                                        primType(SimpleTypeEnum.BOOLEAN),
                                        null,
                                        null))
                        .withField(
                                field("boxedBoolean", primType2("java.lang.Boolean"), null, null))
                        .withField(field("text", primType2(STRING_TYPE), null, null))
                        .withField(field("amount", primType2("java.math.BigDecimal"), null, null))
                        .withField(field("day", primType2("java.time.LocalDate"), null, null))
                        .withField(field("moment", primType2("java.time.Instant"), null, null))
                        .withField(field("colour", primType2(colour.getQName()), null, null))
                        .withField(field("inner", primType2(inner.getQName()), null, null));
        KekropPlainClass kitchen = dtoBuilder.build();
        KekropPlainClass upload =
                new KekropPlainClassBuilder("com.example.Upload12")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                field("file", primType2("org.kekrop.web.UploadedFile"), null, null))
                        .build();
        KekropPlainMethod read =
                methodBuilder("read", complexType(kitchen.getQName()))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/kitchen"))
                        .build();
        KekropPlainMethod send =
                methodBuilder("send", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/upload"))
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "body", complexType(upload.getQName()))
                                        .withAnnotation(annotation("org.kekrop.web.Body"))
                                        .build())
                        .build();
        KekropPlainClass controller = controller("com.example.TypeController12", read, send);

        FakeContext getCtx = new FakeContext(controller, kitchen, inner, colour, upload);
        OpenApiFragmentGenerator.generate(getCtx, HttpVerb.GET);
        FakeContext postCtx = new FakeContext(controller, kitchen, inner, colour, upload);
        OpenApiFragmentGenerator.generate(postCtx, HttpVerb.POST);

        Map<String, Object> properties =
                asMap(
                        asMap(
                                        asMap(
                                                        asMap(
                                                                        getCtx.singleFragmentJson()
                                                                                .get("components"))
                                                                .get("schemas"))
                                                .get("com.example.Kitchen12"))
                                .get("properties"));
        assertThat(asMap(properties.get("primitiveInt")))
                .containsEntry("type", "integer")
                .containsEntry("format", "int32");
        assertThat(asMap(properties.get("boxedInt")))
                .containsEntry("type", "integer")
                .containsEntry("format", "int32");
        assertThat(asMap(properties.get("primitiveLong")))
                .containsEntry("type", "integer")
                .containsEntry("format", "int64");
        assertThat(asMap(properties.get("boxedLong")))
                .containsEntry("type", "integer")
                .containsEntry("format", "int64");
        assertThat(asMap(properties.get("primitiveDouble")))
                .containsEntry("type", "number")
                .containsEntry("format", "double");
        assertThat(asMap(properties.get("boxedDouble")))
                .containsEntry("type", "number")
                .containsEntry("format", "double");
        assertThat(asMap(properties.get("primitiveFloat")))
                .containsEntry("type", "number")
                .containsEntry("format", "float");
        assertThat(asMap(properties.get("boxedFloat")))
                .containsEntry("type", "number")
                .containsEntry("format", "float");
        assertThat(asMap(properties.get("primitiveBoolean")))
                .containsOnly(Map.entry("type", "boolean"));
        assertThat(asMap(properties.get("boxedBoolean")))
                .containsOnly(Map.entry("type", "boolean"));
        assertThat(asMap(properties.get("text"))).containsOnly(Map.entry("type", "string"));
        assertThat(asMap(properties.get("amount"))).containsEntry("type", "number");
        assertThat(asMap(properties.get("day")))
                .containsEntry("type", "string")
                .containsEntry("format", "date");
        assertThat(asMap(properties.get("moment")))
                .containsEntry("type", "string")
                .containsEntry("format", "date-time");
        assertThat(asMap(properties.get("colour")))
                .containsEntry("type", "string")
                .containsEntry("enum", List.of("RED", "GREEN"));
        assertThat(asMap(properties.get("inner")))
                .containsEntry("$ref", "#/components/schemas/com.example.Inner12");
        Map<String, Object> uploadProperties =
                asMap(
                        asMap(
                                        asMap(
                                                        asMap(
                                                                        postCtx.singleFragmentJson()
                                                                                .get("components"))
                                                                .get("schemas"))
                                                .get("com.example.Upload12"))
                                .get("properties"));
        assertThat(asMap(uploadProperties.get("file")))
                .containsEntry("type", "string")
                .containsEntry("format", "binary");
    }

    // Pins WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName(
            "the example of a body or response is a specimen assembled recursively from the @Example values of "
                    + "the DTO's fields, and is omitted when the type carries none")
    void exampleIsAssembledRecursivelyFromExampleValuesAndOmittedWhenThereAreNone() {
        KekropPlainClass inner =
                new KekropPlainClassBuilder("com.example.Inner12b")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(
                                field(
                                        "label",
                                        primType2(STRING_TYPE),
                                        "org.kekrop.web.Example",
                                        "deep"))
                        .build();
        KekropPlainClass outer =
                new KekropPlainClassBuilder("com.example.Outer12b")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                field(
                                        "count",
                                        primType(SimpleTypeEnum.INT),
                                        "org.kekrop.web.Example",
                                        "3"))
                        .withField(field("inner", primType2(inner.getQName()), null, null))
                        .withField(field("unexampled", primType2(STRING_TYPE), null, null))
                        .build();
        KekropPlainClass bare =
                new KekropPlainClassBuilder("com.example.Bare12b")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("name", primType2(STRING_TYPE), null, null))
                        .build();
        KekropPlainMethod withExample =
                methodBuilder("outer", complexType(outer.getQName()))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/outer"))
                        .build();
        KekropPlainMethod withoutExample =
                methodBuilder("bare", complexType(bare.getQName()))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/bare"))
                        .build();
        KekropPlainClass controller =
                controller("com.example.ExampleController12b", withExample, withoutExample);

        FakeContext ctx = new FakeContext(controller, outer, inner, bare);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> outerJson =
                asMap(
                        asMap(
                                        asMap(
                                                asMap(
                                                                asMap(
                                                                                operationOf(
                                                                                                fragment,
                                                                                                "/outer",
                                                                                                "get")
                                                                                        .get(
                                                                                                "responses"))
                                                                        .get("200"))
                                                        .get("content")))
                                .get("application/json"));
        Map<String, Object> bareJson =
                asMap(
                        asMap(
                                        asMap(
                                                asMap(
                                                                asMap(
                                                                                operationOf(
                                                                                                fragment,
                                                                                                "/bare",
                                                                                                "get")
                                                                                        .get(
                                                                                                "responses"))
                                                                        .get("200"))
                                                        .get("content")))
                                .get("application/json"));
        assertThat(asMap(outerJson.get("example")))
                .containsOnlyKeys("count", "inner", "unexampled")
                .containsEntry("count", 3);
        assertThat(asMap(asMap(outerJson.get("example")).get("inner")))
                .containsOnly(Map.entry("label", "deep"));
        assertThat(bareJson).containsKey("schema").doesNotContainKey("example");
    }

    // === interceptor fixtures for the operation tests above ================================

    @NotNull
    private static org.kekrop.model.ast.class_.annotation.KekropAnnotationClass
            markerAnnotationDeclaration(
                    @NotNull String markerQName, @NotNull String interceptorQName) {
        KekropAnnotation intercepts =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Intercepts"))
                        .withParameter(
                                "value",
                                complexType("java.lang.Class"),
                                complexType(interceptorQName))
                        .build();
        return new org.kekrop.model.ast.class_.annotation.KekropAnnotationClassBuilder(markerQName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withAnnotation(intercepts)
                .build();
    }

    @NotNull
    private static KekropPlainClass interceptorClass(
            @NotNull String qName, @NotNull String producedTypeQName) {
        KekropPlainMethod before = methodBuilder("before", complexType(producedTypeQName)).build();
        KekropComplexType interceptorInterface =
                new KekropComplexTypeBuilder()
                        .withQName("org.kekrop.web.Interceptor")
                        .withArgumentList(
                                KekropTypeArgumentList.of(
                                        new KekropTypeArgumentBuilder(
                                                        complexType(producedTypeQName))
                                                .build()))
                        .build();
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withOwnClass(dummyOwner())
                                .build())
                .withInterface(interceptorInterface)
                .withMethod(before)
                .build();
    }

    // Pins WEB-HANDLER-ROUTETABLE-4.
    @Test
    @DisplayName(
            "two methods of one controller declaring the same verb and path fail the build at the second one")
    void twoMethodsOfOneControllerOnTheSameVerbAndPathFailTheBuild() {
        KekropPlainMethod first =
                routeMethod("first", "org.kekrop.web.Get", "/dup", primType(SimpleTypeEnum.VOID));
        KekropPlainMethod second =
                routeMethod("second", "org.kekrop.web.Get", "/dup", primType(SimpleTypeEnum.VOID));
        KekropPlainClass controller = controller("com.example.DuplicateController", first, second);
        FakeContext ctx = new FakeContext(controller);

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("duplicate route GET /dup: declared twice by")
                .hasMessageContaining("DuplicateController#second()");
    }

    // Pins WEB-HANDLER-OPENAPI-3.
    @Test
    @DisplayName(
            "prose comes only from @Doc: the route method becomes the summary, a DTO field the property "
                    + "description, and anything undocumented carries no description key at all")
    void proseOnTheRouteMethodAndOnDtoFieldsIsReadVerbatimAndAbsentWhenUndocumented() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.DocumentedDto")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                new KekropClassFieldBuilder("name", primType2(STRING_TYPE))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withAnnotation(docAnnotation("the display name"))
                                        .build())
                        .withField(field("plain", primType2(STRING_TYPE), null, null))
                        .build();
        KekropPlainMethod documented =
                methodBuilder("documented", complexType(dto.getQName()))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/documented"))
                        .withAnnotation(docAnnotation("Reads the documented thing"))
                        .build();
        KekropPlainMethod undocumented =
                methodBuilder("undocumented", complexType(dto.getQName()))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/undocumented"))
                        .build();
        KekropPlainClass controller =
                controller("com.example.ProseController", documented, undocumented);

        FakeContext ctx = new FakeContext(controller, dto);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        assertThat(operationOf(fragment, "/documented", "get"))
                .containsEntry("summary", "Reads the documented thing");
        assertThat(operationOf(fragment, "/undocumented", "get")).doesNotContainKey("summary");
        Map<String, Object> properties =
                asMap(
                        asMap(
                                        asMap(asMap(fragment.get("components")).get("schemas"))
                                                .get("com.example.DocumentedDto"))
                                .get("properties"));
        assertThat(asMap(properties.get("name"))).containsEntry("description", "the display name");
        assertThat(asMap(properties.get("plain"))).doesNotContainKey("description");
    }

    // Pins WEB-HANDLER-SCHEMAS-3, WEB-HANDLER-OPENAPI-3.
    @Test
    @DisplayName(
            "a DTO field with its own @Doc whose type is a DTO is wrapped in allOf so the description survives; "
                    + "an undocumented one stays a bare $ref")
    void aDocumentedDtoFieldIsWrappedInAllOfSoItsDescriptionSurvives() {
        KekropPlainClass owner =
                new KekropPlainClassBuilder("com.example.OwnerDto")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("login", primType2(STRING_TYPE), null, null))
                        .build();
        KekropPlainClass account =
                new KekropPlainClassBuilder("com.example.AccountDto")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                new KekropClassFieldBuilder("owner", complexType(owner.getQName()))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withAnnotation(docAnnotation("the account owner"))
                                        .build())
                        .withField(field("backup", complexType(owner.getQName()), null, null))
                        .build();
        KekropPlainMethod get =
                methodBuilder("get", complexType(account.getQName()))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/account"))
                        .build();
        KekropPlainClass controller = controller("com.example.AccountController", get);

        FakeContext ctx = new FakeContext(controller, account, owner);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> properties =
                asMap(
                        asMap(
                                        asMap(
                                                        asMap(
                                                                        ctx.singleFragmentJson()
                                                                                .get("components"))
                                                                .get("schemas"))
                                                .get("com.example.AccountDto"))
                                .get("properties"));
        Map<String, Object> ownerProperty = asMap(properties.get("owner"));
        assertThat(ownerProperty)
                .doesNotContainKey("$ref")
                .containsEntry("description", "the account owner");
        assertThat((List<?>) ownerProperty.get("allOf")).hasSize(1);
        assertThat(asMap(((List<?>) ownerProperty.get("allOf")).getFirst()))
                .containsEntry("$ref", "#/components/schemas/com.example.OwnerDto");
        assertThat(asMap(properties.get("backup")))
                .containsEntry("$ref", "#/components/schemas/com.example.OwnerDto")
                .doesNotContainKey("allOf");
    }

    // Pins WEB-HANDLER-ERRORSCHEMA-3, WEB-HANDLER-ERRORSCHEMA-6, WEB-HANDLER-FAILURECODES-4,
    // WEB-HANDLER-OPENAPI-5.
    @Test
    @DisplayName(
            "a body route documents 400 MALFORMED_REQUEST/BAD_REQUEST (JSON only), 415 UNSUPPORTED_MEDIA_TYPE "
                    + "(JSON and multipart alike) and a 413 whose code stays a plain string")
    void bodyRoutesDocumentTheirDerivedBodyCodesAndAPlainStringFor413() {
        KekropPlainClass json =
                new KekropPlainClassBuilder("com.example.JsonBodyDto")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("name", primType2(STRING_TYPE), null, null))
                        .build();
        KekropPlainClass multipart =
                new KekropPlainClassBuilder("com.example.MultipartBodyDto")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                field(
                                        "file",
                                        complexType("org.kekrop.web.UploadedFile"),
                                        null,
                                        null))
                        .build();
        KekropPlainMethod postJson =
                methodBuilder("postJson", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/json"))
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "body", complexType(json.getQName()))
                                        .withAnnotation(annotation("org.kekrop.web.Body"))
                                        .build())
                        .build();
        KekropPlainMethod postMultipart =
                methodBuilder("postMultipart", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/multipart"))
                        .withParameter(
                                new KekropMethodParameterBuilder(
                                                "body", complexType(multipart.getQName()))
                                        .withAnnotation(annotation("org.kekrop.web.Body"))
                                        .build())
                        .build();
        KekropPlainClass controller =
                controller("com.example.BodyCodesController", postJson, postMultipart);

        FakeContext ctx = new FakeContext(controller, json, multipart);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> jsonResponses =
                asMap(operationOf(fragment, "/json", "post").get("responses"));
        Map<String, Object> multipartResponses =
                asMap(operationOf(fragment, "/multipart", "post").get("responses"));
        assertThat(asStringList(codeSchemaOf(jsonResponses, "400").get("enum")))
                .containsExactlyInAnyOrder("MALFORMED_REQUEST", "BAD_REQUEST");
        assertThat(asStringList(codeSchemaOf(jsonResponses, "415").get("enum")))
                .containsExactly("UNSUPPORTED_MEDIA_TYPE");
        assertThat(asStringList(codeSchemaOf(multipartResponses, "415").get("enum")))
                .containsExactly("UNSUPPORTED_MEDIA_TYPE");
        for (Map<String, Object> responses : List.of(jsonResponses, multipartResponses)) {
            Map<String, Object> tooLarge = codeSchemaOf(responses, "413");
            assertThat(tooLarge.get("type")).isEqualTo("string");
            assertThat(tooLarge).doesNotContainKey("enum");
        }
        // WEB-HANDLER-FAILURECODES-4: a JSON DTO body can also answer 422 INVALID_BODY; a multipart
        // one cannot.
        assertThat(asStringList(codeSchemaOf(jsonResponses, "422").get("enum")))
                .containsExactly("INVALID_BODY");
        assertThat(multipartResponses).doesNotContainKey("422");
    }

    // Pins WEB-HANDLER-FAILURECODES-2, WEB-HANDLER-FAILURECODES-4, WEB-HANDLER-OPENAPI-7,
    // WEB-HANDLER-ERRORSCHEMA-3,
    // WEB-HANDLER-ERRORSCHEMA-7.
    @Test
    @DisplayName(
            "a JSON DTO or List body lists a 422 whose code set carries INVALID_BODY, next to INVALID_PARAMETER "
                    + "when the route also binds a query value; a scalar body adds no 422")
    void jsonBodyRoutesDocument422InvalidBodyAlongsideInvalidParameter() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.SignupBody")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("name", primType2(STRING_TYPE), null, null))
                        .build();
        KekropInterfaceLike query =
                queryGroup(
                        "com.example.SignupQuery",
                        queryMethodWithDefault("page", primType(SimpleTypeEnum.INT), "1"));
        KekropMethodParameter dtoBody =
                new KekropMethodParameterBuilder("body", complexType(dto.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropMethodParameter listBody =
                new KekropMethodParameterBuilder("body", listOf(complexType(dto.getQName())))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropMethodParameter scalarBody =
                new KekropMethodParameterBuilder("body", complexType(STRING_TYPE))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod dtoOnly =
                methodBuilder("dtoOnly", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/dto"))
                        .withParameter(dtoBody)
                        .build();
        KekropPlainMethod dtoAndQuery =
                methodBuilder("dtoAndQuery", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/dto-query"))
                        .withParameter(groupParam("query", query.qName()))
                        .withParameter(dtoBody)
                        .build();
        KekropPlainMethod listOnly =
                methodBuilder("listOnly", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/list"))
                        .withParameter(listBody)
                        .build();
        KekropPlainMethod scalarOnly =
                methodBuilder("scalarOnly", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/scalar"))
                        .withParameter(scalarBody)
                        .build();
        KekropPlainClass controller =
                controller(
                        "com.example.BodyValidationCodesController",
                        dtoOnly,
                        dtoAndQuery,
                        listOnly,
                        scalarOnly);

        FakeContext ctx = new FakeContext(controller, dto, query.asClass());
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> dtoResponses =
                asMap(operationOf(fragment, "/dto", "post").get("responses"));
        Map<String, Object> dtoQueryResponses =
                asMap(operationOf(fragment, "/dto-query", "post").get("responses"));
        Map<String, Object> listResponses =
                asMap(operationOf(fragment, "/list", "post").get("responses"));
        Map<String, Object> scalarResponses =
                asMap(operationOf(fragment, "/scalar", "post").get("responses"));
        assertThat(asStringList(codeSchemaOf(dtoResponses, "422").get("enum")))
                .containsExactly("INVALID_BODY");
        assertThat(asStringList(codeSchemaOf(dtoQueryResponses, "422").get("enum")))
                .containsExactlyInAnyOrder("INVALID_BODY", "INVALID_PARAMETER");
        assertThat(asStringList(codeSchemaOf(listResponses, "422").get("enum")))
                .containsExactly("INVALID_BODY");
        assertThat(scalarResponses).doesNotContainKey("422");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-FAILURECODES-4, WEB-HANDLER-OPENAPI-7,
    // WEB-HANDLER-ERRORSCHEMA-3,
    // WEB-HANDLER-ERRORSCHEMA-7.
    @Test
    @DisplayName(
            "a route whose root body DTO, or whose List element DTO, the check skips lists no INVALID_BODY and no "
                    + "422 at all; next to a query value it lists INVALID_PARAMETER alone")
    void skippedBodyDtoDocumentsNoInvalidBody() {
        KekropPlainClass skipped =
                new KekropPlainClassBuilder("com.example.SkippedBody")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.fasterxml.jackson.annotation.JsonTypeInfo"))
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("name", primType2(STRING_TYPE), null, null))
                        .build();
        KekropInterfaceLike query =
                queryGroup(
                        "com.example.SkippedQuery",
                        queryMethodWithDefault("page", primType(SimpleTypeEnum.INT), "1"));
        KekropMethodParameter dtoBody =
                new KekropMethodParameterBuilder("body", complexType(skipped.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropMethodParameter listBody =
                new KekropMethodParameterBuilder("body", listOf(complexType(skipped.getQName())))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod dtoOnly =
                methodBuilder("dtoOnly", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/dto"))
                        .withParameter(dtoBody)
                        .build();
        KekropPlainMethod listOnly =
                methodBuilder("listOnly", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/list"))
                        .withParameter(listBody)
                        .build();
        KekropPlainMethod dtoAndQuery =
                methodBuilder("dtoAndQuery", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/dto-query"))
                        .withParameter(groupParam("query", query.qName()))
                        .withParameter(dtoBody)
                        .build();
        KekropPlainClass controller =
                controller(
                        "com.example.SkippedBodyCodesController", dtoOnly, listOnly, dtoAndQuery);

        FakeContext ctx = new FakeContext(controller, skipped, query.asClass());
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> dtoResponses =
                asMap(operationOf(fragment, "/dto", "post").get("responses"));
        Map<String, Object> listResponses =
                asMap(operationOf(fragment, "/list", "post").get("responses"));
        Map<String, Object> dtoQueryResponses =
                asMap(operationOf(fragment, "/dto-query", "post").get("responses"));
        assertThat(dtoResponses).doesNotContainKey("422");
        assertThat(listResponses).doesNotContainKey("422");
        assertThat(asStringList(codeSchemaOf(dtoQueryResponses, "422").get("enum")))
                .containsExactly("INVALID_PARAMETER");
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-FAILURECODES-4, WEB-HANDLER-OPENAPI-7.
    @Test
    @DisplayName(
            "a body DTO with a @JsonCreator constructor beside a no-argument constructor lists no INVALID_BODY and no "
                    + "422; a plain DTO with no no-argument constructor and no @JsonCreator lists INVALID_BODY")
    void jsonCreatorConstructorDocumentsNoInvalidBodyAndOtherwiseItIsDocumented() {
        KekropPlainClass creator =
                new KekropPlainClassBuilder("com.example.CreatorBody")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .withAnnotation(
                                                annotation(
                                                        "com.fasterxml.jackson.annotation.JsonCreator"))
                                        .withParameter(
                                                new KekropMethodParameterBuilder(
                                                                "name", complexType(STRING_TYPE))
                                                        .build())
                                        .build())
                        .withField(field("name", primType2(STRING_TYPE), null, null))
                        .build();
        KekropPlainClass plain =
                new KekropPlainClassBuilder("com.example.ParameterOnlyBody")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .withParameter(
                                                new KekropMethodParameterBuilder(
                                                                "name", complexType(STRING_TYPE))
                                                        .build())
                                        .build())
                        .withField(field("name", primType2(STRING_TYPE), null, null))
                        .build();
        KekropMethodParameter creatorBody =
                new KekropMethodParameterBuilder("body", complexType(creator.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropMethodParameter plainBody =
                new KekropMethodParameterBuilder("body", complexType(plain.getQName()))
                        .withAnnotation(annotation("org.kekrop.web.Body"))
                        .build();
        KekropPlainMethod creatorRoute =
                methodBuilder("creatorRoute", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/creator"))
                        .withParameter(creatorBody)
                        .build();
        KekropPlainMethod plainRoute =
                methodBuilder("plainRoute", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/plain"))
                        .withParameter(plainBody)
                        .build();
        KekropPlainClass controller =
                controller("com.example.CreatorBodyCodesController", creatorRoute, plainRoute);

        FakeContext ctx = new FakeContext(controller, creator, plain);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> fragment = ctx.singleFragmentJson();
        Map<String, Object> creatorResponses =
                asMap(operationOf(fragment, "/creator", "post").get("responses"));
        Map<String, Object> plainResponses =
                asMap(operationOf(fragment, "/plain", "post").get("responses"));
        assertThat(creatorResponses).doesNotContainKey("422");
        assertThat(asStringList(codeSchemaOf(plainResponses, "422").get("enum")))
                .containsExactly("INVALID_BODY");
    }

    // Pins WEB-HANDLER-FAILURECODES-3.
    @Test
    @DisplayName("a String path member can never fail to convert, so the route documents no 404")
    void aStringPathMemberDocumentsNo404() {
        KekropInterfaceLike slugGroup =
                pathGroup("com.example.SlugPath", method("slug", primType2(STRING_TYPE)));
        KekropPlainMethod get =
                routeMethod(
                        "get",
                        "org.kekrop.web.Get",
                        "/{slug}",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("path", slugGroup.qName()));
        KekropPlainClass controller = controller("com.example.SlugController", get);

        FakeContext ctx = new FakeContext(controller, slugGroup.asClass());
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> responses =
                asMap(operationOf(ctx.singleFragmentJson(), "/{slug}", "get").get("responses"));
        assertThat(responses).doesNotContainKey("404").containsKey("500");
    }

    // Pins WEB-HANDLER-ERRORSCHEMA-4.
    @Test
    @DisplayName(
            "the 500 response documents exactly INTERNAL_ERROR even when a non-KekropWebException throwable "
                    + "declares its own code")
    void theFiveHundredResponseDocumentsExactlyInternalErrorWhateverAMappedThrowableDeclares() {
        KekropPlainClass boom = customStatusException("com.example.BoomException500", 500, "BOOM");
        KekropPlainMethod get =
                methodBuilder("get", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/boom"))
                        .withThrowable(complexType(boom.getQName()))
                        .build();
        KekropPlainClass controller = controller("com.example.BoomController", get);

        FakeContext ctx = new FakeContext(controller, boom);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> responses =
                asMap(operationOf(ctx.singleFragmentJson(), "/boom", "get").get("responses"));
        assertThat(asStringList(codeSchemaOf(responses, "500").get("enum")))
                .containsExactly("INTERNAL_ERROR");
    }

    // Pins WEB-HANDLER-ERRORSCHEMA-9.
    @Test
    @DisplayName(
            "the 500 response adds the explicit @ErrorCode of a declared KekropWebException with @StatusCode(500)")
    void theFiveHundredResponseListsTheExplicitCodeOfAKekropWebExceptionWithStatus500() {
        KekropPlainClass gatewayDown =
                kekropWebException(
                        "com.example.GatewayDownException500", 500, "PAYMENT_GATEWAY_DOWN");

        assertThat(fiveHundredCodes(gatewayDown))
                .containsExactly("INTERNAL_ERROR", "PAYMENT_GATEWAY_DOWN");
    }

    // Pins WEB-HANDLER-ERRORSCHEMA-9.
    @Test
    @DisplayName(
            "the 500 response adds the explicit @ErrorCode of a declared KekropWebException with no status at all")
    void theFiveHundredResponseListsTheExplicitCodeOfAKekropWebExceptionWithNoStatus() {
        KekropPlainClass gatewayDown =
                kekropWebException("com.example.GatewayDownNoStatus", null, "PAYMENT_GATEWAY_DOWN");

        assertThat(fiveHundredCodes(gatewayDown))
                .containsExactly("INTERNAL_ERROR", "PAYMENT_GATEWAY_DOWN");
    }

    // Pins WEB-HANDLER-ERRORSCHEMA-9.
    @Test
    @DisplayName(
            "the 500 response lists only INTERNAL_ERROR for a non-KekropWebException with @StatusCode(500) and @ErrorCode")
    void theFiveHundredResponseIgnoresANonKekropWebExceptionWithStatus500() {
        KekropPlainClass plain =
                customStatusException(
                        "com.example.PlainGatewayDown500", 500, "PAYMENT_GATEWAY_DOWN");

        assertThat(fiveHundredCodes(plain)).containsExactly("INTERNAL_ERROR");
    }

    @NotNull
    private static List<String> fiveHundredCodes(@NotNull KekropPlainClass exception) {
        KekropPlainMethod get =
                methodBuilder("get", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/pay"))
                        .withThrowable(complexType(exception.getQName()))
                        .build();
        KekropPlainClass controller = controller("com.example.PayController", get);

        FakeContext ctx = new FakeContext(controller, exception);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> responses =
                asMap(operationOf(ctx.singleFragmentJson(), "/pay", "get").get("responses"));
        return asStringList(codeSchemaOf(responses, "500").get("enum"));
    }

    /** A subclass of {@code org.kekrop.web.KekropWebException}; a {@code null} status leaves it unannotated. */
    @NotNull
    private static KekropPlainClass kekropWebException(
            @NotNull String qName, @Nullable Integer status, @NotNull String errorCode) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType("org.kekrop.web.KekropWebException"));
        if (status != null) {
            builder.withAnnotation(
                    new KekropAnnotationBuilder(complexType("org.kekrop.web.StatusCode"))
                            .withParameter("value", primType(SimpleTypeEnum.INT), status)
                            .build());
        }
        return builder.withAnnotation(
                        new KekropAnnotationBuilder(complexType("org.kekrop.web.ErrorCode"))
                                .withParameter("value", complexType(STRING_TYPE), errorCode)
                                .build())
                .build();
    }

    // Pins WEB-HANDLER-OPENAPI-4.
    @Test
    @DisplayName(
            "an @Example on a double is accepted, and one on an unparseable float, a collection or a nested "
                    + "object is a build error")
    void exampleIsCheckedAgainstTheAcceptedSetPlusDoubleAndFloat() {
        KekropPlainClass accepted =
                new KekropPlainClassBuilder("com.example.ScoreDto")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                field(
                                        "score",
                                        primType(SimpleTypeEnum.DOUBLE),
                                        "org.kekrop.web.Example",
                                        "1.5"))
                        .withField(
                                field(
                                        "ratio",
                                        primType(SimpleTypeEnum.FLOAT),
                                        "org.kekrop.web.Example",
                                        "0.25"))
                        .build();
        KekropPlainMethod getScore =
                methodBuilder("get", complexType(accepted.getQName()))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/score"))
                        .build();
        FakeContext acceptedCtx =
                new FakeContext(controller("com.example.ScoreController", getScore), accepted);

        OpenApiFragmentGenerator.generate(acceptedCtx, HttpVerb.GET);

        Map<String, Object> responses =
                asMap(
                        operationOf(acceptedCtx.singleFragmentJson(), "/score", "get")
                                .get("responses"));
        Map<String, Object> example =
                asMap(
                        asMap(
                                        asMap(asMap(responses.get("200")).get("content"))
                                                .get("application/json"))
                                .get("example"));
        assertThat(example).containsEntry("score", 1.5).containsEntry("ratio", 0.25);

        KekropPlainClass nested =
                new KekropPlainClassBuilder("com.example.NestedPart")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .build();
        List<KekropType> badTypes =
                List.of(
                        primType(SimpleTypeEnum.FLOAT),
                        listOf(primType2(STRING_TYPE)),
                        complexType(nested.getQName()));
        for (KekropType type : badTypes) {
            KekropPlainClass bad =
                    new KekropPlainClassBuilder("com.example.BadExampleDto")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withConstructor(
                                    new KekropConstructorBuilder()
                                            .withAccessLevel(AccessLevel.PUBLIC)
                                            .withOwnClass(dummyOwner())
                                            .build())
                            .withField(field("value", type, "org.kekrop.web.Example", "abc"))
                            .build();
            KekropPlainMethod get =
                    methodBuilder("get", complexType(bad.getQName()))
                            .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/bad"))
                            .build();
            FakeContext ctx =
                    new FakeContext(
                            controller("com.example.BadExampleController", get), bad, nested);

            assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                    .as(type.getName())
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining("value");
        }
    }

    // Pins WEB-HANDLER-GENERICS-2.
    @Test
    @DisplayName(
            "a type variable resolves through the substitution of its own parameterized reference; an unbound "
                    + "one (a raw reference) stays an empty schema, never a guess")
    void aTypeVariableIsSubstitutedWhenBoundAndStaysAnEmptySchemaWhenUnbound() {
        KekropPlainClass envelope = genericWrapperDtoWithList("com.example.Envelope602");
        KekropPlainClass userResponse =
                new KekropPlainClassBuilder("com.example.UserResponse602")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("login", primType2(STRING_TYPE), null, null))
                        .build();
        KekropPlainMethod bound =
                new KekropPlainMethodBuilder("bound")
                        .withReturnType(
                                genericComplexType(
                                        envelope.getQName(), complexType(userResponse.getQName())))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/bound"))
                        .build();
        KekropPlainMethod raw =
                new KekropPlainMethodBuilder("raw")
                        .withReturnType(complexType(envelope.getQName()))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/raw"))
                        .build();
        KekropPlainClass controller =
                controller("com.example.SubstitutionController602", bound, raw);

        FakeContext ctx = new FakeContext(controller, envelope, userResponse);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> schemas =
                asMap(asMap(ctx.singleFragmentJson().get("components")).get("schemas"));
        Map<String, Object> boundProperties =
                asMap(asMap(schemas.get("UserResponse602Envelope602")).get("properties"));
        assertThat(asMap(boundProperties.get("value")))
                .containsEntry("$ref", "#/components/schemas/com.example.UserResponse602");
        assertThat(asMap(asMap(boundProperties.get("values")).get("items")))
                .containsEntry("$ref", "#/components/schemas/com.example.UserResponse602");
        Map<String, Object> rawProperties =
                asMap(asMap(schemas.get("com.example.Envelope602")).get("properties"));
        assertThat(asMap(rawProperties.get("value"))).isEmpty();
        assertThat(asMap(asMap(rawProperties.get("values")).get("items"))).isEmpty();
    }

    // Pins WEB-HANDLER-GENERICS-2.
    @Test
    @DisplayName(
            "a nested generic argument still carrying a variable of the enclosing scope is grounded through the "
                    + "enclosing substitution first")
    void
            aNestedGenericArgumentCarryingTheEnclosingVariableIsGroundedThroughTheEnclosingSubstitution() {
        KekropPlainClass envelope = genericWrapperDto("com.example.Envelope603");
        KekropTypeParameter holderParameter = new KekropTypeParameterBuilder("T").build();
        KekropType holderVariable =
                new KekropTypeVariableBuilder().withParameter(holderParameter).build();
        KekropPlainClass holder =
                new KekropPlainClassBuilder("com.example.Holder603")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withTypeParameter(holderParameter)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                field(
                                        "inner",
                                        genericComplexType(envelope.getQName(), holderVariable),
                                        null,
                                        null))
                        .build();
        KekropPlainClass userResponse =
                new KekropPlainClassBuilder("com.example.UserResponse603")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("login", primType2(STRING_TYPE), null, null))
                        .build();
        KekropPlainMethod get =
                new KekropPlainMethodBuilder("get")
                        .withReturnType(
                                genericComplexType(
                                        holder.getQName(), complexType(userResponse.getQName())))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/holder"))
                        .build();
        KekropPlainClass controller = controller("com.example.HolderController603", get);

        FakeContext ctx = new FakeContext(controller, envelope, holder, userResponse);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> schemas =
                asMap(asMap(ctx.singleFragmentJson().get("components")).get("schemas"));
        Map<String, Object> holderProperties =
                asMap(asMap(schemas.get("UserResponse603Holder603")).get("properties"));
        assertThat(asMap(holderProperties.get("inner")))
                .containsEntry("$ref", "#/components/schemas/UserResponse603Envelope603");
        Map<String, Object> envelopeProperties =
                asMap(asMap(schemas.get("UserResponse603Envelope603")).get("properties"));
        assertThat(asMap(envelopeProperties.get("value")))
                .containsEntry("$ref", "#/components/schemas/com.example.UserResponse603");
    }

    /** {@code qName<T>} carrying {@code value: T} and {@code values: List<T>}. */
    @NotNull
    private static KekropPlainClass genericWrapperDtoWithList(@NotNull String qName) {
        KekropTypeParameter typeParameter = new KekropTypeParameterBuilder("T").build();
        KekropType typeVariable =
                new KekropTypeVariableBuilder().withParameter(typeParameter).build();
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withTypeParameter(typeParameter)
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withOwnClass(dummyOwner())
                                .build())
                .withField(field("value", typeVariable, null, null))
                .withField(field("values", listOf(typeVariable), null, null))
                .build();
    }

    /** The {@code code} property schema of one error response entry. */
    @NotNull
    private static Map<String, Object> codeSchemaOf(
            @NotNull Map<String, Object> responses, @NotNull String statusKey) {
        return asMap(asMap(schemaOf(responses, statusKey).get("properties")).get("code"));
    }

    /** {@code qName<T>} carrying {@code items: List<T>}/{@code countTotal: long} (mirrors {@code
     * org.kekrop.paging.KekropPage} structurally) — a hand-built generic-DTO fixture. */
    @NotNull
    private static KekropPlainClass genericPageDto(@NotNull String qName) {
        KekropTypeParameter typeParameter = new KekropTypeParameterBuilder("T").build();
        KekropType typeVariable =
                new KekropTypeVariableBuilder().withParameter(typeParameter).build();
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withTypeParameter(typeParameter)
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withOwnClass(dummyOwner())
                                .build())
                .withField(field("items", listOf(typeVariable), null, null))
                .withField(field("countTotal", primType(SimpleTypeEnum.LONG), null, null))
                .build();
    }

    /** {@code qName<T>} carrying a single {@code value: T} field — a minimal generic wrapper fixture,
     * used to prove a type argument that is ITSELF parameterized (e.g. {@code
     * Envelope<UserResponse>} passed as {@code KekropPage}'s own {@code T}) is never flattened to its
     * own bare/erased name by {@link OpenApiFragmentGenerator}'s schema-naming logic. */
    @NotNull
    private static KekropPlainClass genericWrapperDto(@NotNull String qName) {
        KekropTypeParameter typeParameter = new KekropTypeParameterBuilder("T").build();
        KekropType typeVariable =
                new KekropTypeVariableBuilder().withParameter(typeParameter).build();
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withTypeParameter(typeParameter)
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withOwnClass(dummyOwner())
                                .build())
                .withField(field("value", typeVariable, null, null))
                .build();
    }

    @NotNull
    private static KekropType genericComplexType(
            @NotNull String qName, @NotNull KekropType... typeArguments) {
        List<KekropTypeArgument> arguments = new java.util.ArrayList<>();
        for (KekropType argument : typeArguments) {
            arguments.add(new KekropTypeArgumentBuilder(argument).build());
        }
        return new KekropComplexTypeBuilder()
                .withQName(qName)
                .withArgumentList(
                        KekropTypeArgumentList.of(arguments.toArray(new KekropTypeArgument[0])))
                .build();
    }

    // === @ResponseHeader documents response headers (#851)
    // ===========================================

    private static final String RESPONSE_HEADER = "org.kekrop.web.ResponseHeader";
    private static final String RESPONSE_HEADERS = "org.kekrop.web.ResponseHeaders";
    private static final String KEKROP_WEB_EXCEPTION = "org.kekrop.web.KekropWebException";

    // Pins WEB-DOC-16, WEB-HANDLER-OPENAPI-13, WEB-HANDLER-OPENAPI-15.
    @Test
    @DisplayName(
            "a @ResponseHeader on a Response<T> route becomes a header of the success response with description, "
                    + "required true and a string schema")
    void routeHeaderBecomesSuccessResponseHeader() {
        KekropPlainMethod get =
                headerRoute(
                        responseOf(STRING_TYPE),
                        headerAnnotation("ETag", "entity tag of the item", null, null, null));
        FakeContext ctx = new FakeContext(controller("com.example.EtagController851", get));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> headers = headersOf(responsesOf(ctx), "200");
        assertThat(headers).containsOnlyKeys("ETag");
        Map<String, Object> etag = asMap(headers.get("ETag"));
        assertThat(etag).containsOnlyKeys("description", "required", "schema");
        assertThat(etag.get("description")).isEqualTo("entity tag of the item");
        assertThat(etag.get("required")).isEqualTo(true);
        assertThat(asMap(etag.get("schema"))).isEqualTo(Map.of("type", "string"));
    }

    // Pins WEB-HANDLER-OPENAPI-15, WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName(
            "type, required = false and example are rendered as the schema, required false and a typed example")
    void typeRequiredFalseAndExampleAreRendered() {
        KekropPlainMethod get =
                headerRoute(
                        responseOf(STRING_TYPE),
                        headerAnnotation(
                                "X-Page-Count",
                                "pages",
                                primType(SimpleTypeEnum.INT),
                                false,
                                "30"));
        FakeContext ctx = new FakeContext(controller("com.example.TypedHeaderController851", get));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> header = asMap(headersOf(responsesOf(ctx), "200").get("X-Page-Count"));
        assertThat(header.get("required")).isEqualTo(false);
        assertThat(asMap(header.get("schema")))
                .isEqualTo(Map.of("type", "integer", "format", "int32"));
        assertThat(header.get("example")).isEqualTo(30);
    }

    // Pins WEB-HANDLER-OPENAPI-15.
    @Test
    @DisplayName(
            "an empty doc and an empty example leave the Header Object with no description and no example key")
    void emptyDocAndExampleOmitTheirKeys() {
        KekropPlainMethod get =
                headerRoute(
                        responseOf(STRING_TYPE),
                        headerAnnotation("X-Plain", null, null, null, null));
        FakeContext ctx = new FakeContext(controller("com.example.PlainHeaderController851", get));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> header = asMap(headersOf(responsesOf(ctx), "200").get("X-Plain"));
        assertThat(header).containsOnlyKeys("required", "schema");
        assertThat(header.get("required")).isEqualTo(true);
    }

    // Pins WEB-HANDLER-OPENAPI-15, WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName(
            "an enum type renders a string schema with its constants and an example that is one of them")
    void enumTypedHeaderRendersTheEnumSchema() {
        KekropEnum colorEnum = colorEnum851();
        KekropPlainMethod get =
                headerRoute(
                        responseOf(STRING_TYPE),
                        headerAnnotation(
                                "X-Color", null, complexType(colorEnum.getQName()), null, "GREEN"));
        FakeContext ctx =
                new FakeContext(controller("com.example.EnumHeaderController851", get), colorEnum);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> header = asMap(headersOf(responsesOf(ctx), "200").get("X-Color"));
        assertThat(asMap(header.get("schema")))
                .containsEntry("type", "string")
                .containsEntry("enum", List.of("RED", "GREEN"));
        assertThat(header.get("example")).isEqualTo("GREEN");
    }

    // Pins WEB-HANDLER-OPENAPI-15, WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName("the scalar types of the fixed mapping render their schema in a header")
    void scalarTypesRenderTheirFixedMappingSchema() {
        Map<KekropType, Map<String, Object>> expected = new java.util.LinkedHashMap<>();
        expected.put(primType(SimpleTypeEnum.LONG), Map.of("type", "integer", "format", "int64"));
        expected.put(primType(SimpleTypeEnum.BOOLEAN), Map.of("type", "boolean"));
        expected.put(
                complexType("java.time.LocalDate"), Map.of("type", "string", "format", "date"));
        expected.put(
                complexType("java.time.Instant"), Map.of("type", "string", "format", "date-time"));
        for (Map.Entry<KekropType, Map<String, Object>> entry : expected.entrySet()) {
            KekropPlainMethod get =
                    headerRoute(
                            responseOf(STRING_TYPE),
                            headerAnnotation("X-Scalar", null, entry.getKey(), null, null));
            FakeContext ctx =
                    new FakeContext(controller("com.example.ScalarHeaderController851", get));

            OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

            Map<String, Object> header = asMap(headersOf(responsesOf(ctx), "200").get("X-Scalar"));
            assertThat(asMap(header.get("schema")))
                    .as(entry.getKey().getName())
                    .isEqualTo(entry.getValue());
        }
    }

    // Pins WEB-HANDLER-OPENAPI-13.
    @Test
    @DisplayName(
            "repeated @ResponseHeader declarations on a route (container form) become headers in declaration order")
    void repeatedRouteHeadersKeepDeclarationOrder() {
        KekropPlainMethod get =
                headerRoute(
                        responseOf(STRING_TYPE),
                        headersContainer(
                                headerAnnotation("ETag", null, null, null, null),
                                headerAnnotation("Last-Modified", null, null, null, null),
                                headerAnnotation("Cache-Control", null, null, null, null)));
        FakeContext ctx = new FakeContext(controller("com.example.ManyHeadersController851", get));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(headersOf(responsesOf(ctx), "200").keySet())
                .containsExactly("ETag", "Last-Modified", "Cache-Control");
    }

    // Pins WEB-HANDLER-OPENAPI-13.
    @Test
    @DisplayName(
            "a header on a void-body route (a @Nullable Response<Void>) is documented on its success response")
    void headerOnAVoidBodyRouteIsDocumented() {
        KekropPlainMethod get =
                methodBuilder("get", responseOf("java.lang.Void"))
                        .withAnnotation(annotation("org.jetbrains.annotations.Nullable"))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .withAnnotation(headerAnnotation("X-Trace", null, null, null, null))
                        .build();
        FakeContext ctx = new FakeContext(controller("com.example.VoidHeaderController851", get));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> responses = responsesOf(ctx);
        String successKey = responses.containsKey("204") ? "204" : "200";
        assertThat(headersOf(responses, successKey)).containsOnlyKeys("X-Trace");
    }

    // Pins WEB-HANDLER-OPENAPI-13.
    @Test
    @DisplayName(
            "a route with no @ResponseHeader produces a fragment byte-identical to the one before the feature")
    void routeWithoutHeadersProducesTheUnchangedFragment() {
        KekropPlainClass conflict =
                customStatusException("com.example.PlainConflict851", 409, "PLAIN_CONFLICT");
        KekropPlainMethod get =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .withThrowable(complexType(conflict.getQName()))
                        .build();
        FakeContext ctx =
                new FakeContext(controller("com.example.NoHeaderController851", get), conflict);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        byte[] bytes = ctx.registeredResources().get(ctx.registeredPath());
        assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo(NO_HEADER_FRAGMENT_851);
    }

    // Pins WEB-DOC-16, WEB-HANDLER-OPENAPI-14, WEB-ERROR-12.
    @Test
    @DisplayName(
            "a route declaring KekropTooManyRequestsException documents a required integer Retry-After on its 429")
    void tooManyRequestsDocumentsRetryAfter() {
        KekropClass<?> tooMany = compiledClass(org.kekrop.web.KekropTooManyRequestsException.class);
        KekropClass<?> base = compiledClass(org.kekrop.web.KekropWebException.class);
        KekropPlainMethod get =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .withThrowable(complexType("org.kekrop.web.KekropTooManyRequestsException"))
                        .build();
        FakeContext ctx =
                new FakeContext(controller("com.example.RateController851", get), tooMany, base);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> retryAfter =
                asMap(headersOf(responsesOf(ctx), "429").get("Retry-After"));
        assertThat(retryAfter.get("required")).isEqualTo(true);
        assertThat(asMap(retryAfter.get("schema")))
                .isEqualTo(Map.of("type", "integer", "format", "int32"));
        assertThat(retryAfter.get("description")).isInstanceOf(String.class);
        assertThat((String) retryAfter.get("description")).isNotBlank();
    }

    // Pins WEB-HANDLER-OPENAPI-14, WEB-ERROR-12.
    @Test
    @DisplayName(
            "a route that does not declare KekropTooManyRequestsException documents no 429 at all")
    void routeWithoutTooManyRequestsHasNo429() {
        KekropPlainMethod get =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .build();
        FakeContext ctx = new FakeContext(controller("com.example.NoRateController851", get));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(responsesOf(ctx)).doesNotContainKey("429");
    }

    // === failure codes and headers an interceptor's before(...) declares in throws (#863)
    // ===========

    // Pins WEB-HANDLER-FAILURECODES-6, WEB-HANDLER-ERRORSCHEMA-10, WEB-HANDLER-OPENAPI-14,
    // WEB-ERROR-12.
    @Test
    @DisplayName(
            "an interceptor whose before(...) declares KekropTooManyRequestsException gives the route a 429 "
                    + "with its code in the enum and the required Retry-After header, the route method declaring nothing")
    void interceptorThrowingTooManyRequestsDocuments429WithRetryAfter() {
        KekropClass<?> tooMany = compiledClass(org.kekrop.web.KekropTooManyRequestsException.class);
        KekropClass<?> base = compiledClass(org.kekrop.web.KekropWebException.class);
        KekropPlainClass limiter =
                interceptorThrowing863(
                        "com.example.RateLimiter863",
                        org.kekrop.web.KekropTooManyRequestsException.class.getName());
        KekropPlainMethod get = interceptedRoute863("com.example.RateLimited863");
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.RateLimitedController863", get),
                        tooMany,
                        base,
                        limiter,
                        interceptsMarker863("com.example.RateLimited863", limiter.getQName()));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> responses = responsesOf(ctx);
        assertThat(responses).containsKey("429");
        assertThat(asStringList(codeSchemaOf(responses, "429").get("enum")))
                .containsExactly("TOO_MANY_REQUESTS");
        Map<String, Object> retryAfter = asMap(headersOf(responses, "429").get("Retry-After"));
        assertThat(retryAfter.get("required")).isEqualTo(true);
        assertThat(asMap(retryAfter.get("schema")))
                .isEqualTo(Map.of("type", "integer", "format", "int32"));
    }

    // Pins WEB-HANDLER-FAILURECODES-6, WEB-HANDLER-ERRORSCHEMA-10, WEB-HANDLER-OPENAPI-14.
    @Test
    @DisplayName(
            "an interceptor exception sharing a status with a route-method exception is united in one response: "
                    + "both codes in the enum, headers united by name with the required rule")
    void interceptorExceptionIsUnitedWithTheRouteMethodExceptionOfTheSameStatus() {
        KekropPlainClass routeFailure =
                statusException863(
                        "com.example.RouteConflict863",
                        409,
                        "ROUTE_CONFLICT",
                        headerAnnotation("X-Route", null, null, null, null),
                        headerAnnotation("X-Shared", null, null, null, null));
        KekropPlainClass interceptorFailure =
                statusException863(
                        "com.example.GuardConflict863",
                        409,
                        "GUARD_CONFLICT",
                        headerAnnotation("X-Guard", null, null, null, null),
                        headerAnnotation("X-Shared", null, null, null, null));
        KekropPlainClass guard =
                interceptorThrowing863("com.example.Guard863", interceptorFailure.getQName());
        KekropPlainMethod get =
                interceptedRouteThrowing863(
                        List.of(routeFailure.getQName()), "com.example.Guarded863");
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.GuardedController863", get),
                        routeFailure,
                        interceptorFailure,
                        guard,
                        interceptsMarker863("com.example.Guarded863", guard.getQName()));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> responses = responsesOf(ctx);
        assertThat(asStringList(codeSchemaOf(responses, "409").get("enum")))
                .containsExactly("GUARD_CONFLICT", "ROUTE_CONFLICT");
        Map<String, Object> headers = headersOf(responses, "409");
        assertThat(headers).containsOnlyKeys("X-Route", "X-Guard", "X-Shared");
        assertThat(asMap(headers.get("X-Route")).get("required")).isEqualTo(false);
        assertThat(asMap(headers.get("X-Guard")).get("required")).isEqualTo(false);
        assertThat(asMap(headers.get("X-Shared")).get("required")).isEqualTo(true);
    }

    // Pins WEB-HANDLER-FAILURECODES-6, WEB-HANDLER-OPENAPI-19.
    @Test
    @DisplayName(
            "a header both the route method's exception and an interceptor's exception declare keeps the route "
                    + "method's description and example")
    void routeMethodExceptionSuppliesTheSharedHeaderTextBeforeAnInterceptorException() {
        KekropPlainClass routeFailure =
                statusException863(
                        "com.example.RouteFirst863",
                        409,
                        "ROUTE_FIRST",
                        headerAnnotation("X-Id", "route wording", null, null, "route-1"));
        KekropPlainClass interceptorFailure =
                statusException863(
                        "com.example.InterceptorSecond863",
                        409,
                        "INTERCEPTOR_SECOND",
                        headerAnnotation(
                                "X-Id", "interceptor wording", null, null, "interceptor-1"),
                        headerAnnotation("X-Extra", null, null, null, null));
        KekropPlainClass guard =
                interceptorThrowing863("com.example.OrderGuard863", interceptorFailure.getQName());
        KekropPlainMethod get =
                interceptedRouteThrowing863(
                        List.of(routeFailure.getQName()), "com.example.Ordered863");
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.OrderedController863", get),
                        routeFailure,
                        interceptorFailure,
                        guard,
                        interceptsMarker863("com.example.Ordered863", guard.getQName()));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> headers = headersOf(responsesOf(ctx), "409");
        assertThat(headers).containsOnlyKeys("X-Id", "X-Extra");
        assertThat(asMap(headers.get("X-Id")).get("description")).isEqualTo("route wording");
        assertThat(asMap(headers.get("X-Id")).get("example")).isEqualTo("route-1");
    }

    // Pins WEB-HANDLER-FAILURECODES-6, WEB-HANDLER-OPENAPI-19.
    @Test
    @DisplayName(
            "exceptions of several interceptors are taken in the interceptors' run order, not in the order "
                    + "their markers stand on the route")
    void interceptorExceptionsAreTakenInTheInterceptorsRunOrder() {
        KekropPlainClass firstFailure =
                statusException863(
                        "com.example.RunsFirst863",
                        409,
                        "RUNS_FIRST",
                        headerAnnotation("X-Id", "first wording", null, null, null));
        KekropPlainClass secondFailure =
                statusException863(
                        "com.example.RunsSecond863",
                        409,
                        "RUNS_SECOND",
                        headerAnnotation("X-Id", "second wording", null, null, null));
        KekropPlainClass firstGuard =
                interceptorThrowing863("com.example.FirstGuard863", firstFailure.getQName());
        KekropPlainClass secondGuard =
                interceptorThrowing863("com.example.SecondGuard863", secondFailure.getQName());
        // The marker of the second guard stands first on the route but runs after the first one's.
        KekropPlainMethod get =
                interceptedRoute863("com.example.SecondRuns863", "com.example.FirstRuns863");
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.RunOrderController863", get),
                        firstFailure,
                        secondFailure,
                        firstGuard,
                        secondGuard,
                        interceptsMarker863("com.example.FirstRuns863", firstGuard.getQName()),
                        interceptsMarker863(
                                "com.example.SecondRuns863",
                                secondGuard.getQName(),
                                "com.example.FirstRuns863"));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> responses = responsesOf(ctx);
        assertThat(responses).containsKey("409");
        assertThat(asStringList(codeSchemaOf(responses, "409").get("enum")))
                .containsExactly("RUNS_FIRST", "RUNS_SECOND");
        assertThat(asMap(headersOf(responses, "409").get("X-Id")).get("description"))
                .isEqualTo("first wording");
    }

    // Pins WEB-HANDLER-FAILURECODES-6, WEB-HANDLER-ERRORSCHEMA-10.
    @Test
    @DisplayName(
            "a type declared by the route method and by interceptors counts once: each code appears once in the enum")
    void aTypeDeclaredByTheRouteMethodAndInterceptorsCountsOnce() {
        KekropPlainClass shared =
                statusException863("com.example.SharedFailure863", 409, "SHARED_FAILURE");
        KekropPlainClass other =
                statusException863("com.example.OtherFailure863", 409, "OTHER_FAILURE");
        KekropPlainClass firstGuard =
                interceptorThrowing863(
                        "com.example.CountGuardA863", shared.getQName(), other.getQName());
        KekropPlainClass secondGuard =
                interceptorThrowing863("com.example.CountGuardB863", other.getQName());
        KekropPlainMethod get =
                interceptedRouteThrowing863(
                        List.of(shared.getQName()),
                        "com.example.CountA863",
                        "com.example.CountB863");
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.CountController863", get),
                        shared,
                        other,
                        firstGuard,
                        secondGuard,
                        interceptsMarker863("com.example.CountA863", firstGuard.getQName()),
                        interceptsMarker863("com.example.CountB863", secondGuard.getQName()));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(asStringList(codeSchemaOf(responsesOf(ctx), "409").get("enum")))
                .containsExactly("OTHER_FAILURE", "SHARED_FAILURE");
    }

    // Pins WEB-HANDLER-FAILURECODES-6, WEB-HANDLER-ERRORSCHEMA-9.
    @Test
    @DisplayName(
            "the 500 response also lists the explicit code of a KekropWebException an interceptor declares with "
                    + "status 500")
    void theFiveHundredResponseListsTheExplicitCodeOfAnInterceptorsKekropWebException() {
        KekropPlainClass down =
                statusException863("com.example.InterceptorDown863", 500, "INTERCEPTOR_DOWN");
        KekropPlainClass guard =
                interceptorThrowing863("com.example.DownGuard863", down.getQName());
        KekropPlainMethod get = interceptedRoute863("com.example.Down863");
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.DownController863", get),
                        down,
                        guard,
                        interceptsMarker863("com.example.Down863", guard.getQName()));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(asStringList(codeSchemaOf(responsesOf(ctx), "500").get("enum")))
                .containsExactly("INTERCEPTOR_DOWN", "INTERNAL_ERROR");
    }

    // Pins WEB-HANDLER-FAILURECODES-6.
    @Test
    @DisplayName(
            "the codes reachable through an interceptor's own parameters stay out: the declared throws add a "
                    + "429, but the interceptor's query group adds no 422 and no parameter")
    void anInterceptorsOwnParameterCodesStayOut() {
        KekropClass<?> tooMany = compiledClass(org.kekrop.web.KekropTooManyRequestsException.class);
        KekropClass<?> base = compiledClass(org.kekrop.web.KekropWebException.class);
        KekropInterfaceLike query =
                queryGroup(
                        "com.example.GuardQuery863",
                        methodBuilder("term", primType2(STRING_TYPE))
                                .withAnnotation(annotation("org.kekrop.web.Query"))
                                .build());
        KekropPlainMethod before =
                methodBuilder("before", complexType(STRING_TYPE))
                        .withParameter(groupParam("query", query.qName()))
                        .withThrowable(
                                complexType(
                                        org.kekrop.web.KekropTooManyRequestsException.class
                                                .getName()))
                        .build();
        KekropPlainClass guard =
                new KekropPlainClassBuilder("com.example.QueryGuard863")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withInterface(
                                new KekropComplexTypeBuilder()
                                        .withQName("org.kekrop.web.Interceptor")
                                        .withArgumentList(
                                                KekropTypeArgumentList.of(
                                                        new KekropTypeArgumentBuilder(
                                                                        complexType(STRING_TYPE))
                                                                .build()))
                                        .build())
                        .withMethod(before)
                        .build();
        KekropPlainMethod get = interceptedRoute863("com.example.QueryGuarded863");
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.QueryGuardController863", get),
                        tooMany,
                        base,
                        query.asClass(),
                        guard,
                        interceptsMarker863("com.example.QueryGuarded863", guard.getQName()));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/h", "get");
        assertThat(asMap(operation.get("responses"))).containsKey("429").doesNotContainKey("422");
        assertThat(operation).doesNotContainKey("parameters");
    }

    // Pins WEB-HANDLER-FAILURECODES-6, WEB-HANDLER-ERRORSCHEMA-10.
    @Test
    @DisplayName(
            "a route with no interceptor, or with an interceptor whose before(...) declares nothing, produces "
                    + "the same operation as before, whatever interceptors the build knows")
    void aRouteWithoutInterceptorThrowsProducesTheUnchangedOperation() {
        KekropPlainClass conflict =
                customStatusException("com.example.PlainConflict863", 409, "PLAIN_CONFLICT");
        KekropClass<?> tooMany = compiledClass(org.kekrop.web.KekropTooManyRequestsException.class);
        KekropClass<?> base = compiledClass(org.kekrop.web.KekropWebException.class);
        KekropPlainClass limiter =
                interceptorThrowing863(
                        "com.example.UnusedLimiter863",
                        org.kekrop.web.KekropTooManyRequestsException.class.getName());
        KekropPlainClass quiet = interceptorThrowing863("com.example.QuietGuard863");
        KekropPlainMethod plain = interceptedRouteThrowing863(List.of(conflict.getQName()));
        KekropPlainMethod withQuiet =
                interceptedRouteThrowing863(List.of(conflict.getQName()), "com.example.Quiet863");
        FakeContext plainCtx =
                new FakeContext(controller("com.example.UnchangedController863", plain), conflict);
        FakeContext knownCtx =
                new FakeContext(
                        controller("com.example.UnchangedController863", plain),
                        conflict,
                        tooMany,
                        base,
                        limiter,
                        interceptsMarker863("com.example.Unused863", limiter.getQName()));
        FakeContext quietCtx =
                new FakeContext(
                        controller("com.example.UnchangedController863", withQuiet),
                        conflict,
                        quiet,
                        interceptsMarker863("com.example.Quiet863", quiet.getQName()));

        OpenApiFragmentGenerator.generate(plainCtx, HttpVerb.GET);
        OpenApiFragmentGenerator.generate(knownCtx, HttpVerb.GET);
        OpenApiFragmentGenerator.generate(quietCtx, HttpVerb.GET);

        String expected =
                new String(
                        plainCtx.registeredResources().get(plainCtx.registeredPath()),
                        StandardCharsets.UTF_8);
        assertThat(expected).contains("PLAIN_CONFLICT").doesNotContain("\"429\"");
        assertThat(
                        new String(
                                knownCtx.registeredResources().get(knownCtx.registeredPath()),
                                StandardCharsets.UTF_8))
                .isEqualTo(expected);
        assertThat(
                        new String(
                                quietCtx.registeredResources().get(quietCtx.registeredPath()),
                                StandardCharsets.UTF_8))
                .isEqualTo(expected);
    }

    /** A GET {@code /h} route named {@code get}, carrying the given method-level interceptor markers. */
    @NotNull
    private static KekropPlainMethod interceptedRoute863(@NotNull String... markerQNames) {
        return interceptedRouteThrowing863(List.of(), markerQNames);
    }

    /** Like {@link #interceptedRoute863} with the given types in the route method's own {@code throws}. */
    @NotNull
    private static KekropPlainMethod interceptedRouteThrowing863(
            @NotNull List<String> throwableQNames, @NotNull String... markerQNames) {
        KekropPlainMethodBuilder builder =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"));
        for (String marker : markerQNames) {
            builder.withAnnotation(annotation(marker));
        }
        for (String throwable : throwableQNames) {
            builder.withThrowable(complexType(throwable));
        }
        return builder.build();
    }

    /** An {@code Interceptor<String>} whose {@code before(...)} declares the given types in {@code throws}. */
    @NotNull
    private static KekropPlainClass interceptorThrowing863(
            @NotNull String qName, @NotNull String... throwableQNames) {
        KekropPlainMethodBuilder before = methodBuilder("before", complexType(STRING_TYPE));
        for (String throwable : throwableQNames) {
            before.withThrowable(complexType(throwable));
        }
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withOwnClass(dummyOwner())
                                .build())
                .withInterface(
                        new KekropComplexTypeBuilder()
                                .withQName("org.kekrop.web.Interceptor")
                                .withArgumentList(
                                        KekropTypeArgumentList.of(
                                                new KekropTypeArgumentBuilder(
                                                                complexType(STRING_TYPE))
                                                        .build()))
                                .build())
                .withMethod(before.build())
                .build();
    }

    /** A marker annotation declaration carrying {@code @Intercepts(value = interceptor, after = {afterMarkers})}. */
    @NotNull
    private static KekropAnnotationClass interceptsMarker863(
            @NotNull String markerQName,
            @NotNull String interceptorQName,
            @NotNull String... afterMarkerQNames) {
        KekropAnnotationBuilder intercepts =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Intercepts"))
                        .withParameter(
                                "value",
                                complexType("java.lang.Class"),
                                complexType(interceptorQName));
        if (afterMarkerQNames.length > 0) {
            org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameterBuilder after =
                    new org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameterBuilder()
                            .withValueType(complexType("java.lang.Class"));
            for (String afterMarker : afterMarkerQNames) {
                after.withValue(complexType(afterMarker));
            }
            intercepts.withParameter("after", after.build());
        }
        return new org.kekrop.model.ast.class_.annotation.KekropAnnotationClassBuilder(markerQName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withAnnotation(intercepts.build())
                .build();
    }

    /** A {@code KekropWebException} subclass with {@code @StatusCode}, {@code @ErrorCode} and the given headers. */
    @NotNull
    private static KekropPlainClass statusException863(
            @NotNull String qName,
            int status,
            @NotNull String errorCode,
            @NotNull KekropAnnotation... headers) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType(KEKROP_WEB_EXCEPTION))
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.StatusCode"))
                                        .withParameter(
                                                "value", primType(SimpleTypeEnum.INT), status)
                                        .build())
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.ErrorCode"))
                                        .withParameter("value", complexType(STRING_TYPE), errorCode)
                                        .build());
        if (headers.length > 1) {
            builder.withAnnotation(headersContainer(headers));
        } else {
            for (KekropAnnotation header : headers) {
                builder.withAnnotation(header);
            }
        }
        return builder.build();
    }

    // Pins WEB-HANDLER-OPENAPI-14.
    @Test
    @DisplayName(
            "a header on an exception class becomes a header of its status in every operation listing it")
    void exceptionHeaderAppearsInEveryOperationListingIt() {
        KekropPlainClass conflict =
                headerException(
                        "com.example.IdConflict851",
                        KEKROP_WEB_EXCEPTION,
                        409,
                        headerAnnotation(
                                "X-Conflict-Id", "id of the clashing item", null, null, null));
        KekropPlainMethod first =
                methodBuilder("first", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/first"))
                        .withThrowable(complexType(conflict.getQName()))
                        .build();
        KekropPlainMethod second =
                methodBuilder("second", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/second"))
                        .withThrowable(complexType(conflict.getQName()))
                        .build();
        KekropPlainMethod third =
                methodBuilder("third", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/third"))
                        .build();
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.TwoOpsController851", first, second, third),
                        conflict);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        for (String path : List.of("/first", "/second")) {
            Map<String, Object> responses =
                    asMap(operationOf(ctx.singleFragmentJson(), path, "get").get("responses"));
            Map<String, Object> header = asMap(headersOf(responses, "409").get("X-Conflict-Id"));
            assertThat(header.get("description")).as(path).isEqualTo("id of the clashing item");
            assertThat(header.get("required")).as(path).isEqualTo(true);
        }
        assertThat(asMap(operationOf(ctx.singleFragmentJson(), "/third", "get").get("responses")))
                .doesNotContainKey("409");
    }

    // Pins WEB-HANDLER-OPENAPI-14.
    @Test
    @DisplayName(
            "an exception not listed in the route's throws contributes no header and no response")
    void anUnlistedExceptionContributesNothing() {
        KekropPlainClass conflict =
                headerException(
                        "com.example.UnlistedConflict851",
                        KEKROP_WEB_EXCEPTION,
                        409,
                        headerAnnotation("X-Conflict-Id", null, null, null, null));
        KekropPlainMethod get =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .build();
        FakeContext ctx =
                new FakeContext(controller("com.example.UnlistedController851", get), conflict);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(responsesOf(ctx)).doesNotContainKey("409");
    }

    // Pins WEB-HANDLER-OPENAPI-14.
    @Test
    @DisplayName(
            "two exceptions of one status, only one declaring a header: that header is required false")
    void headerNotDeclaredByEveryExceptionOfAStatusIsNotRequired() {
        KekropPlainClass withHeader =
                headerException(
                        "com.example.WithHeader851",
                        KEKROP_WEB_EXCEPTION,
                        409,
                        headerAnnotation("X-Only-A", null, null, null, null),
                        headerAnnotation("X-Shared", null, null, null, null));
        KekropPlainClass without =
                headerException(
                        "com.example.WithoutHeader851",
                        KEKROP_WEB_EXCEPTION,
                        409,
                        headerAnnotation("X-Shared", null, null, null, null));
        KekropPlainMethod get =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .withThrowable(complexType(withHeader.getQName()))
                        .withThrowable(complexType(without.getQName()))
                        .build();
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.UnionController851", get), withHeader, without);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> headers = headersOf(responsesOf(ctx), "409");
        assertThat(headers).containsOnlyKeys("X-Only-A", "X-Shared");
        assertThat(asMap(headers.get("X-Only-A")).get("required")).isEqualTo(false);
        assertThat(asMap(headers.get("X-Shared")).get("required")).isEqualTo(true);
    }

    // Pins WEB-HANDLER-OPENAPI-14.
    @Test
    @DisplayName(
            "two exceptions of one status declaring one header, required = true first then required = false: "
                    + "the header is required false")
    void sharedHeaderRequiredTrueThenFalseIsNotRequired() {
        assertThat(sharedHeaderRequiredOf(true, false)).isEqualTo(false);
    }

    // Pins WEB-HANDLER-OPENAPI-14.
    @Test
    @DisplayName(
            "two exceptions of one status declaring one header, required = false first then required = true: "
                    + "the header is required false")
    void sharedHeaderRequiredFalseThenTrueIsNotRequired() {
        assertThat(sharedHeaderRequiredOf(false, true)).isEqualTo(false);
    }

    // Pins WEB-HANDLER-OPENAPI-14.
    @Test
    @DisplayName(
            "two exceptions of one status both declaring one header with required = true: the header is required true")
    void sharedHeaderRequiredByBothIsRequired() {
        assertThat(sharedHeaderRequiredOf(true, true)).isEqualTo(true);
    }

    /** The written {@code required} of {@code X-Id} on a 409 two exceptions share, in the given {@code throws} order. */
    @NotNull
    private static Object sharedHeaderRequiredOf(boolean firstRequired, boolean secondRequired) {
        KekropPlainClass first =
                headerException(
                        "com.example.FirstShared851",
                        KEKROP_WEB_EXCEPTION,
                        409,
                        headerAnnotation("X-Id", null, null, firstRequired, null));
        KekropPlainClass second =
                headerException(
                        "com.example.SecondShared851",
                        KEKROP_WEB_EXCEPTION,
                        409,
                        headerAnnotation("X-Id", null, null, secondRequired, null));
        KekropPlainMethod get =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .withThrowable(complexType(first.getQName()))
                        .withThrowable(complexType(second.getQName()))
                        .build();
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.SharedRequiredController851", get), first, second);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        return asMap(headersOf(responsesOf(ctx), "409").get("X-Id")).get("required");
    }

    // Pins WEB-HANDLER-OPENAPI-14.
    @Test
    @DisplayName("a subclass inherits the @ResponseHeader declarations of its ancestors")
    void subclassInheritsAnAncestorsHeaders() {
        KekropPlainClass base =
                headerException(
                        "com.example.BaseFailure851",
                        KEKROP_WEB_EXCEPTION,
                        null,
                        headerAnnotation("X-Base", "from the ancestor", null, null, null));
        KekropPlainClass child =
                headerException(
                        "com.example.ChildFailure851",
                        base.getQName(),
                        409,
                        headerAnnotation("X-Child", null, null, null, null));
        KekropPlainMethod get =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .withThrowable(complexType(child.getQName()))
                        .build();
        FakeContext ctx =
                new FakeContext(controller("com.example.InheritController851", get), base, child);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> headers = headersOf(responsesOf(ctx), "409");
        assertThat(headers).containsOnlyKeys("X-Base", "X-Child");
        assertThat(asMap(headers.get("X-Base")).get("description")).isEqualTo("from the ancestor");
    }

    // Pins WEB-HANDLER-OPENAPI-14.
    @Test
    @DisplayName("the same name on a subclass and an ancestor keeps the subclass's declaration")
    void subclassDeclarationWinsOverTheAncestorsOfTheSameName() {
        KekropPlainClass base =
                headerException(
                        "com.example.BaseWins851",
                        KEKROP_WEB_EXCEPTION,
                        null,
                        headerAnnotation("X-Id", "ancestor wording", null, null, null));
        KekropPlainClass child =
                headerException(
                        "com.example.ChildWins851",
                        base.getQName(),
                        409,
                        headerAnnotation(
                                "X-Id",
                                "subclass wording",
                                primType(SimpleTypeEnum.INT),
                                null,
                                null));
        KekropPlainMethod get =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .withThrowable(complexType(child.getQName()))
                        .build();
        FakeContext ctx =
                new FakeContext(controller("com.example.OverrideController851", get), base, child);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> headers = headersOf(responsesOf(ctx), "409");
        assertThat(headers).containsOnlyKeys("X-Id");
        Map<String, Object> id = asMap(headers.get("X-Id"));
        assertThat(id.get("description")).isEqualTo("subclass wording");
        assertThat(asMap(id.get("schema"))).containsEntry("type", "integer");
    }

    // === @ResponseHeader build-time refusals (#851)
    // ==================================================

    // Pins WEB-HANDLER-OPENAPI-16.
    @Test
    @DisplayName(
            "a @ResponseHeader on a route that does not return Response<T> is a build error naming class, method and type")
    void headerOnARouteNotReturningResponseIsRefused() {
        List<KekropType> returnTypes =
                List.of(primType(SimpleTypeEnum.VOID), complexType(STRING_TYPE));
        for (KekropType returnType : returnTypes) {
            KekropPlainMethod list =
                    headerRoute(returnType, headerAnnotation("ETag", null, null, null, null));
            FakeContext ctx =
                    new FakeContext(controller("com.example.NotResponseController851", list));

            assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                    .as(returnType.getName())
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining("com.example.NotResponseController851")
                    .hasMessageContaining("get")
                    .hasMessageContaining(returnType.getName());
        }
    }

    // Pins WEB-HANDLER-OPENAPI-16.
    @Test
    @DisplayName(
            "a @ResponseHeader on an exception that is no KekropWebException is a build error naming the class")
    void headerOnANonKekropWebExceptionIsRefused() {
        KekropPlainClass plain =
                headerException(
                        "com.example.PlainFailure851",
                        "java.lang.RuntimeException",
                        409,
                        headerAnnotation("X-Never-Sent", null, null, null, null));
        KekropPlainMethod get =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .withThrowable(complexType(plain.getQName()))
                        .build();
        FakeContext ctx =
                new FakeContext(controller("com.example.PlainFailureController851", get), plain);

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.PlainFailure851")
                .hasMessageContaining("X-Never-Sent");
    }

    // Pins WEB-HANDLER-OPENAPI-18.
    @Test
    @DisplayName("a @ResponseHeader on the controller type is a build error naming the class")
    void headerOnAControllerTypeIsRefused() {
        KekropPlainMethod get = headerRoute(responseOf(STRING_TYPE));
        FakeContext ctx =
                new FakeContext(
                        controllerWithAnnotations(
                                "com.example.TypeHeaderController853",
                                get,
                                headerAnnotation("ETag", null, null, null, null)));

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.TypeHeaderController853")
                .hasMessageContaining("ResponseHeader");
    }

    // Pins WEB-HANDLER-OPENAPI-18.
    @Test
    @DisplayName(
            "the @ResponseHeaders container on the controller type is a build error naming the class")
    void headerContainerOnAControllerTypeIsRefused() {
        KekropPlainMethod get = headerRoute(responseOf(STRING_TYPE));
        FakeContext ctx =
                new FakeContext(
                        controllerWithAnnotations(
                                "com.example.TypeContainerController853",
                                get,
                                headersContainer(
                                        headerAnnotation("ETag", null, null, null, null),
                                        headerAnnotation("X-Other", null, null, null, null))));

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.TypeContainerController853")
                .hasMessageContaining("ResponseHeader");
    }

    // Pins WEB-HANDLER-OPENAPI-18.
    @Test
    @DisplayName(
            "a @ResponseHeader on a controller method that is not a route is a build error naming class and method")
    void headerOnANonRouteMethodIsRefused() {
        KekropPlainMethod get = headerRoute(responseOf(STRING_TYPE));
        KekropPlainMethod helper =
                methodBuilder("loadItem853", responseOf(STRING_TYPE))
                        .withAnnotation(headerAnnotation("ETag", null, null, null, null))
                        .build();
        FakeContext ctx =
                new FakeContext(controller("com.example.NonRouteHeaderController853", get, helper));

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.NonRouteHeaderController853")
                .hasMessageContaining("loadItem853");
    }

    // Pins WEB-HANDLER-OPENAPI-18.
    @Test
    @DisplayName(
            "the @ResponseHeaders container on a non-route controller method is a build error naming class and method")
    void headerContainerOnANonRouteMethodIsRefused() {
        KekropPlainMethod get = headerRoute(responseOf(STRING_TYPE));
        KekropPlainMethod helper =
                methodBuilder("loadItem853", responseOf(STRING_TYPE))
                        .withAnnotation(
                                headersContainer(
                                        headerAnnotation("ETag", null, null, null, null),
                                        headerAnnotation("X-Other", null, null, null, null)))
                        .build();
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.NonRouteContainerController853", get, helper));

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.NonRouteContainerController853")
                .hasMessageContaining("loadItem853");
    }

    // Pins WEB-HANDLER-OPENAPI-18.
    @Test
    @DisplayName(
            "a @ResponseHeader on an exception class that no route lists in throws is not refused")
    void headerOnAnUnlistedExceptionIsNotRefused() {
        KekropPlainClass unlisted =
                headerException(
                        "com.example.UnlistedFailure853",
                        KEKROP_WEB_EXCEPTION,
                        409,
                        headerAnnotation("Retry-After", null, null, null, null));
        KekropPlainMethod get = headerRoute(responseOf(STRING_TYPE));
        FakeContext ctx =
                new FakeContext(controller("com.example.UnlistedController853", get), unlisted);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(responsesOf(ctx)).containsKey("200").doesNotContainKey("409");
    }

    // Pins WEB-HANDLER-OPENAPI-17, WEB-ERROR-8.
    @Test
    @DisplayName(
            "a name that is no RFC 7230 token is a build error naming the class, the member and the value")
    void nameThatIsNoTokenIsRefused() {
        for (String badName : List.of("Bad Name", "X:Y", "", "X-Über", "a(b)")) {
            KekropPlainMethod get =
                    headerRoute(
                            responseOf(STRING_TYPE),
                            headerAnnotation(badName, null, null, null, null));
            FakeContext ctx = new FakeContext(controller("com.example.BadNameController851", get));

            assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                    .as("name '%s'", badName)
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining("com.example.BadNameController851")
                    .hasMessageContaining("name")
                    .hasMessageContaining(badName);
        }
    }

    // Pins WEB-HANDLER-OPENAPI-17.
    @Test
    @DisplayName("the name Content-Type, in any letter case, is a build error")
    void contentTypeNameIsRefused() {
        for (String name : List.of("Content-Type", "content-type", "CONTENT-TYPE")) {
            KekropPlainMethod get =
                    headerRoute(
                            responseOf(STRING_TYPE),
                            headerAnnotation(name, null, null, null, null));
            FakeContext ctx =
                    new FakeContext(controller("com.example.ContentTypeController851", get));

            assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                    .as(name)
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining("com.example.ContentTypeController851")
                    .hasMessageContaining(name);
        }
    }

    // Pins WEB-HANDLER-OPENAPI-17.
    @Test
    @DisplayName("the same header name twice on one route method, ignoring case, is a build error")
    void duplicateNameOnARouteMethodIsRefused() {
        KekropPlainMethod get =
                headerRoute(
                        responseOf(STRING_TYPE),
                        headersContainer(
                                headerAnnotation("ETag", null, null, null, null),
                                headerAnnotation("etag", null, null, null, null)));
        FakeContext ctx = new FakeContext(controller("com.example.DuplicateController851", get));

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.DuplicateController851")
                .hasMessageContaining("etag");
    }

    // Pins WEB-HANDLER-OPENAPI-17.
    @Test
    @DisplayName(
            "the same header name twice on one exception class, ignoring case, is a build error")
    void duplicateNameOnAnExceptionClassIsRefused() {
        KekropPlainClass failure =
                headerException(
                        "com.example.DuplicateFailure851",
                        KEKROP_WEB_EXCEPTION,
                        409,
                        headersContainer(
                                headerAnnotation("X-Id", null, null, null, null),
                                headerAnnotation("X-ID", null, null, null, null)));
        KekropPlainMethod get =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .withThrowable(complexType(failure.getQName()))
                        .build();
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.DuplicateFailureController851", get), failure);

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.DuplicateFailure851")
                .hasMessageContaining("X-ID");
    }

    // Pins WEB-HANDLER-OPENAPI-17, WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName(
            "a type outside the scalar and enum set (a DTO, a collection, UploadedFile, an unresolvable type) "
                    + "is a build error naming the member and the type")
    void typeOutsideTheScalarAndEnumSetIsRefused() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.HeaderDto851")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(field("value", primType2(STRING_TYPE), null, null))
                        .build();
        List<String> badTypes =
                List.of(
                        dto.getQName(),
                        "java.util.List",
                        "org.kekrop.web.UploadedFile",
                        "com.example.MissingType851");
        for (String badType : badTypes) {
            KekropPlainMethod get =
                    headerRoute(
                            responseOf(STRING_TYPE),
                            headerAnnotation("X-Bad-Type", null, complexType(badType), null, null));
            FakeContext ctx =
                    new FakeContext(controller("com.example.BadTypeController851", get), dto);

            assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                    .as(badType)
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining("com.example.BadTypeController851")
                    .hasMessageContaining("type")
                    .hasMessageContaining(badType);
        }
    }

    // Pins WEB-HANDLER-OPENAPI-17.
    @Test
    @DisplayName("a bad type on an exception class's header is a build error naming that class")
    void badTypeOnAnExceptionClassIsRefused() {
        KekropPlainClass failure =
                headerException(
                        "com.example.BadTypeFailure851",
                        KEKROP_WEB_EXCEPTION,
                        409,
                        headerAnnotation(
                                "X-Bad-Type", null, complexType("java.util.List"), null, null));
        KekropPlainMethod get =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .withThrowable(complexType(failure.getQName()))
                        .build();
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.BadTypeFailureController851", get), failure);

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.BadTypeFailure851")
                .hasMessageContaining("java.util.List");
    }

    // Pins WEB-HANDLER-OPENAPI-17, WEB-HANDLER-OPENAPI-4.
    @Test
    @DisplayName(
            "a non-empty example that does not parse as the type is a build error naming the member and the value")
    void exampleThatDoesNotParseAsTheTypeIsRefused() {
        KekropEnum colorEnum = colorEnum851();
        Map<KekropType, String> badExamples = new java.util.LinkedHashMap<>();
        badExamples.put(primType(SimpleTypeEnum.INT), "abc");
        badExamples.put(primType(SimpleTypeEnum.LONG), "12x");
        badExamples.put(complexType(colorEnum.getQName()), "PURPLE");
        for (Map.Entry<KekropType, String> entry : badExamples.entrySet()) {
            KekropPlainMethod get =
                    headerRoute(
                            responseOf(STRING_TYPE),
                            headerAnnotation(
                                    "X-Bad-Example", null, entry.getKey(), null, entry.getValue()));
            FakeContext ctx =
                    new FakeContext(
                            controller("com.example.BadExampleHeaderController851", get),
                            colorEnum);

            assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                    .as(entry.getKey().getName())
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining("com.example.BadExampleHeaderController851")
                    .hasMessageContaining("example")
                    .hasMessageContaining(entry.getValue());
        }
    }

    // Pins WEB-HANDLER-OPENAPI-17.
    @Test
    @DisplayName(
            "two exceptions of one status declaring the same header name with different types are a build error "
                    + "naming both classes")
    void conflictingTypesAcrossExceptionsOfOneStatusAreRefused() {
        KekropPlainClass asText =
                headerException(
                        "com.example.TextIdFailure851",
                        KEKROP_WEB_EXCEPTION,
                        409,
                        headerAnnotation("X-Id", null, null, null, null));
        KekropPlainClass asNumber =
                headerException(
                        "com.example.NumberIdFailure851",
                        KEKROP_WEB_EXCEPTION,
                        409,
                        headerAnnotation("X-Id", null, primType(SimpleTypeEnum.INT), null, null));
        KekropPlainMethod get =
                methodBuilder("get", responseOf(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"))
                        .withThrowable(complexType(asText.getQName()))
                        .withThrowable(complexType(asNumber.getQName()))
                        .build();
        FakeContext ctx =
                new FakeContext(
                        controller("com.example.ConflictTypeController851", get), asText, asNumber);

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.TextIdFailure851")
                .hasMessageContaining("com.example.NumberIdFailure851")
                .hasMessageContaining("X-Id");
    }

    // --- @ResponseHeader fixtures
    // -------------------------------------------------------------------

    @NotNull
    private static KekropEnum colorEnum851() {
        return new KekropEnumBuilder("com.example.HeaderColor851")
                .withAccessLevel(AccessLevel.PUBLIC)
                .withEnumConstant(new KekropEnumConstantBuilder().withName("RED").build())
                .withEnumConstant(new KekropEnumConstantBuilder().withName("GREEN").build())
                .build();
    }

    /** {@code Response<argument>}. */
    @NotNull
    private static KekropType responseOf(@NotNull String argumentQName) {
        return genericComplexType("org.kekrop.web.Response", complexType(argumentQName));
    }

    /** A GET {@code /h} route named {@code get} carrying the given annotations. */
    @NotNull
    private static KekropPlainMethod headerRoute(
            @NotNull KekropType returnType, @NotNull KekropAnnotation... annotations) {
        KekropPlainMethodBuilder builder =
                methodBuilder("get", returnType)
                        .withAnnotation(verbAnnotation("org.kekrop.web.Get", "/h"));
        for (KekropAnnotation annotation : annotations) {
            builder.withAnnotation(annotation);
        }
        return builder.build();
    }

    /**
     * One {@code @ResponseHeader}; a {@code null} member is left unwritten, so its default applies.
     * {@code type} is the class literal's referenced type.
     */
    @NotNull
    private static KekropAnnotation headerAnnotation(
            @NotNull String name,
            @Nullable String doc,
            @Nullable KekropType type,
            @Nullable Boolean required,
            @Nullable String example) {
        KekropAnnotationBuilder builder =
                new KekropAnnotationBuilder(complexType(RESPONSE_HEADER))
                        .withParameter("name", complexType(STRING_TYPE), name);
        if (doc != null) {
            builder.withParameter("doc", complexType(STRING_TYPE), doc);
        }
        if (type != null) {
            builder.withParameter("type", complexType("java.lang.Class"), type);
        }
        if (required != null) {
            builder.withParameter("required", primType(SimpleTypeEnum.BOOLEAN), required);
        }
        if (example != null) {
            builder.withParameter("example", complexType(STRING_TYPE), example);
        }
        return builder.build();
    }

    /** The {@code @ResponseHeaders} container javac writes for two or more repeated declarations. */
    @NotNull
    private static KekropAnnotation headersContainer(@NotNull KekropAnnotation... headers) {
        org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameterBuilder values =
                new org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameterBuilder()
                        .withValueType(complexType(RESPONSE_HEADER));
        for (KekropAnnotation header : headers) {
            values.withValue(header);
        }
        return new KekropAnnotationBuilder(complexType(RESPONSE_HEADERS))
                .withParameter("value", values.build())
                .build();
    }

    /** An exception class; a {@code null} status leaves it with no {@code @StatusCode}. */
    @NotNull
    private static KekropPlainClass headerException(
            @NotNull String qName,
            @NotNull String superQName,
            @Nullable Integer status,
            @NotNull KekropAnnotation... headers) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType(superQName));
        if (status != null) {
            builder.withAnnotation(
                    new KekropAnnotationBuilder(complexType("org.kekrop.web.StatusCode"))
                            .withParameter("value", primType(SimpleTypeEnum.INT), status)
                            .build());
        }
        // javac writes two or more repeated declarations as the container, one as the plain
        // annotation.
        if (headers.length > 1) {
            builder.withAnnotation(headersContainer(headers));
        } else {
            for (KekropAnnotation header : headers) {
                builder.withAnnotation(header);
            }
        }
        return builder.build();
    }

    @NotNull
    private static Map<String, Object> responsesOf(@NotNull FakeContext ctx) {
        return asMap(operationOf(ctx.singleFragmentJson(), "/h", "get").get("responses"));
    }

    /** The {@code headers} object of one response; fails when the response carries none. */
    @NotNull
    private static Map<String, Object> headersOf(
            @NotNull Map<String, Object> responses, @NotNull String statusKey) {
        assertThat(responses).as("responses").containsKey(statusKey);
        Map<String, Object> response = asMap(responses.get(statusKey));
        assertThat(response).as("response " + statusKey).containsKey("headers");
        return asMap(response.get("headers"));
    }

    /** A class of the production classpath read through {@link BytecodeMapper}, as the real build reads it. */
    @NotNull
    private static KekropClass<?> compiledClass(@NotNull Class<?> type) {
        String resource = type.getName().replace('.', '/') + ".class";
        try (java.io.InputStream in = type.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as(resource).isNotNull();
            return new BytecodeMapper().read(in.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The fragment of a route with no {@code @ResponseHeader}, as the generator wrote it before the feature. */
    private static final String NO_HEADER_FRAGMENT_851 =
            "{\"paths\":{\"/h\":{\"get\":{\"operationId\":\"com.example.NoHeaderController851#get(GET /h)\",\"tags\":[\"NoH"
                    + "eaderController851\"],\"responses\":{\"200\":{\"description\":\"OK\",\"content\":{\"application/json\":{\"sche"
                    + "ma\":{\"type\":\"string\"}}}},\"409\":{\"description\":\"Conflict\",\"content\":{\"application/json\":{\"schem"
                    + "a\":{\"type\":\"object\",\"properties\":{\"status\":{\"type\":\"integer\",\"format\":\"int32\"},\"title\":{\"t"
                    + "ype\":\"string\"},\"detail\":{\"type\":\"string\"},\"code\":{\"type\":\"string\",\"enum\":[\"PLAIN_CONFLICT\"]"
                    + "},\"errors\":{\"type\":\"array\",\"items\":{\"type\":\"object\",\"properties\":{\"code\":{\"type\":\"string\"}"
                    + ",\"field\":{\"type\":\"string\"},\"in\":{\"type\":\"string\",\"enum\":[\"query\",\"header\",\"cookie\"]},\"all"
                    + "owed\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}}}}}}}}}},\"500\":{\"description\":\"Internal Server"
                    + " Error\",\"content\":{\"application/json\":{\"schema\":{\"type\":\"object\",\"properties\":{\"status\":{\"type"
                    + "\":\"integer\",\"format\":\"int32\"},\"title\":{\"type\":\"string\"},\"detail\":{\"type\":\"string\"},\"code\""
                    + ":{\"type\":\"string\",\"enum\":[\"INTERNAL_ERROR\"]}}}}}}}}}}}";

    // === @Idempotent documents the key header, the replay header and the idempotency codes
    // ===========

    /** {@code @Post("/orders") [@Idempotent...] String create()} in a controller of its own. */
    @NotNull
    private static FakeContext idempotentOrdersContext(
            @NotNull String controllerQName, @Nullable KekropAnnotation idempotent) {
        KekropPlainMethodBuilder builder =
                methodBuilder("create", primType2(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Post", "/orders"));
        if (idempotent != null) {
            builder.withAnnotation(idempotent);
        }
        return new FakeContext(controller(controllerQName, builder.build()));
    }

    @NotNull
    private static Map<String, Object> idempotentOperation(@NotNull FakeContext ctx) {
        return operationOf(ctx.singleFragmentJson(), "/orders", "post");
    }

    /** The one response keyed by a 2xx status of {@code operation}. */
    @NotNull
    private static Map<String, Object> successResponseOf(@NotNull Map<String, Object> operation) {
        Map<String, Object> responses = asMap(operation.get("responses"));
        String key =
                responses.keySet().stream()
                        .filter(k -> k.startsWith("2"))
                        .findFirst()
                        .orElseThrow(() ->
                                new AssertionError("no 2xx response in " + responses.keySet()));
        return asMap(responses.get(key));
    }

    private static boolean hasParameterNamed(
            @NotNull Map<String, Object> operation, @NotNull String name) {
        Object parameters = operation.get("parameters");
        return parameters != null
                && ((List<?>) parameters)
                        .stream()
                                .map(OpenApiFragmentGeneratorTest::asMap)
                                .anyMatch(p -> name.equals(p.get("name")));
    }

    // Pins WEB-HANDLER-OPENAPI-20.
    @Test
    @DisplayName(
            "an @Idempotent operation documents the Idempotency-Key header parameter: string, format uuid, "
                    + "required by default")
    void idempotentOperationDocumentsTheRequiredKeyHeader() {
        FakeContext ctx =
                idempotentOrdersContext(
                        "com.example.KeyController", annotation("org.kekrop.web.Idempotent"));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        assertThat(hasParameterNamed(idempotentOperation(ctx), "Idempotency-Key"))
                .as("the key parameter")
                .isTrue();
        Map<String, Object> key = parameterNamed(idempotentOperation(ctx), "Idempotency-Key");
        assertThat(key).containsEntry("in", "header").containsEntry("required", true);
        assertThat(asMap(key.get("schema")))
                .containsEntry("type", "string")
                .containsEntry("format", "uuid");
    }

    // Pins WEB-HANDLER-OPENAPI-20.
    @Test
    @DisplayName("required = false makes the Idempotency-Key header parameter optional")
    void requiredFalseMakesTheKeyHeaderOptional() {
        KekropAnnotation optional =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Idempotent"))
                        .withParameter("required", primType(SimpleTypeEnum.BOOLEAN), false)
                        .build();
        FakeContext ctx = idempotentOrdersContext("com.example.OptionalKeyController", optional);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        assertThat(hasParameterNamed(idempotentOperation(ctx), "Idempotency-Key"))
                .as("the key parameter")
                .isTrue();
        assertThat(parameterNamed(idempotentOperation(ctx), "Idempotency-Key"))
                .containsEntry("required", false);
    }

    // Pins WEB-HANDLER-OPENAPI-20, WEB-HANDLER-IDEMPOTENT-11.
    @Test
    @DisplayName("a route without @Idempotent documents no Idempotency-Key parameter")
    void aPlainRouteDocumentsNoKeyHeader() {
        FakeContext ctx = idempotentOrdersContext("com.example.PlainOrdersController", null);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        assertThat(hasParameterNamed(idempotentOperation(ctx), "Idempotency-Key")).isFalse();
    }

    // Pins WEB-HANDLER-OPENAPI-21.
    @Test
    @DisplayName(
            "an @Idempotent operation documents the optional Idempotent-Replayed response header, enum true, "
                    + "on its success response")
    void idempotentOperationDocumentsTheReplayHeader() {
        FakeContext ctx =
                idempotentOrdersContext(
                        "com.example.ReplayController", annotation("org.kekrop.web.Idempotent"));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> headers =
                asMap(successResponseOf(idempotentOperation(ctx)).get("headers"));
        assertThat(headers).containsKey("Idempotent-Replayed");
        Map<String, Object> replayed = asMap(headers.get("Idempotent-Replayed"));
        assertThat(replayed).containsEntry("required", false);
        assertThat(asMap(replayed.get("schema"))).containsEntry("type", "string");
        assertThat(asMap(replayed.get("schema")).get("enum")).isEqualTo(List.of("true"));
        assertThat(replayed.get("description")).isInstanceOf(String.class);
    }

    // Pins WEB-HANDLER-OPENAPI-21, WEB-HANDLER-IDEMPOTENT-11.
    @Test
    @DisplayName("a route without @Idempotent documents no Idempotent-Replayed header")
    void aPlainRouteDocumentsNoReplayHeader() {
        FakeContext ctx = idempotentOrdersContext("com.example.PlainReplayController", null);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        assertThat(successResponseOf(idempotentOperation(ctx)).get("headers")).isNull();
    }

    // Pins WEB-HANDLER-OPENAPI-22, WEB-HANDLER-FAILURECODES-10.
    @Test
    @DisplayName(
            "an @Idempotent operation lists INVALID_IDEMPOTENCY_KEY and IDEMPOTENCY_KEY_REQUIRED in 400, "
                    + "IDEMPOTENCY_KEY_IN_PROGRESS in 409, IDEMPOTENCY_KEY_REUSED in 422 and the cookie refusal beside "
                    + "INTERNAL_ERROR in 500")
    void idempotentOperationListsTheIdempotencyCodes() {
        FakeContext ctx =
                idempotentOrdersContext(
                        "com.example.CodesController", annotation("org.kekrop.web.Idempotent"));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> responses = asMap(idempotentOperation(ctx).get("responses"));
        assertThat(responses).containsKeys("400", "409", "422", "500");
        assertThat(asStringList(codeSchemaOf(responses, "400").get("enum")))
                .containsExactlyInAnyOrder("INVALID_IDEMPOTENCY_KEY", "IDEMPOTENCY_KEY_REQUIRED");
        assertThat(asStringList(codeSchemaOf(responses, "409").get("enum")))
                .containsExactly("IDEMPOTENCY_KEY_IN_PROGRESS");
        assertThat(asStringList(codeSchemaOf(responses, "422").get("enum")))
                .containsExactly("IDEMPOTENCY_KEY_REUSED");
        assertThat(asStringList(codeSchemaOf(responses, "500").get("enum")))
                .containsExactlyInAnyOrder("INTERNAL_ERROR", "IDEMPOTENCY_RESPONSE_SET_COOKIE");
    }

    // Pins WEB-HANDLER-OPENAPI-22.
    @Test
    @DisplayName("with required = false the 400 response lists INVALID_IDEMPOTENCY_KEY only")
    void optionalKeyOperationListsOnlyTheInvalidKeyCode() {
        KekropAnnotation optional =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Idempotent"))
                        .withParameter("required", primType(SimpleTypeEnum.BOOLEAN), false)
                        .build();
        FakeContext ctx = idempotentOrdersContext("com.example.OptionalCodesController", optional);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> responses = asMap(idempotentOperation(ctx).get("responses"));
        assertThat(responses).containsKey("400");
        assertThat(asStringList(codeSchemaOf(responses, "400").get("enum")))
                .containsExactly("INVALID_IDEMPOTENCY_KEY");
    }

    /** {@code @Idempotent(requestFingerprint = ...)}. */
    @NotNull
    private static KekropAnnotation idempotentFingerprint(boolean requestFingerprint) {
        return new KekropAnnotationBuilder(complexType("org.kekrop.web.Idempotent"))
                .withParameter(
                        "requestFingerprint", primType(SimpleTypeEnum.BOOLEAN), requestFingerprint)
                .build();
    }

    // Pins WEB-HANDLER-OPENAPI-22, WEB-HANDLER-IDEMPOTENT-16.
    @Test
    @DisplayName(
            "with requestFingerprint = false the operation has no 422 response and lists no "
                    + "IDEMPOTENCY_KEY_REUSED, and keeps the key parameter, the replay header and the 400, 409 and 500 codes")
    void noFingerprintOperationHasNoKeyReusedResponse() {
        FakeContext ctx =
                idempotentOrdersContext(
                        "com.example.NoFingerprintCodesController", idempotentFingerprint(false));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> operation = idempotentOperation(ctx);
        Map<String, Object> responses = asMap(operation.get("responses"));
        assertThat(responses).containsKeys("400", "409", "500").doesNotContainKey("422");
        assertThat(asStringList(codeSchemaOf(responses, "400").get("enum")))
                .containsExactlyInAnyOrder("INVALID_IDEMPOTENCY_KEY", "IDEMPOTENCY_KEY_REQUIRED");
        assertThat(asStringList(codeSchemaOf(responses, "409").get("enum")))
                .containsExactly("IDEMPOTENCY_KEY_IN_PROGRESS");
        assertThat(asStringList(codeSchemaOf(responses, "500").get("enum")))
                .containsExactlyInAnyOrder("INTERNAL_ERROR", "IDEMPOTENCY_RESPONSE_SET_COOKIE");
        assertThat(hasParameterNamed(operation, "Idempotency-Key")).isTrue();
        assertThat(asMap(successResponseOf(operation).get("headers")))
                .containsKey("Idempotent-Replayed");
        assertThat(operation.toString()).doesNotContain("IDEMPOTENCY_KEY_REUSED");
    }

    // Pins WEB-HANDLER-OPENAPI-22, WEB-HANDLER-IDEMPOTENT-16.
    @Test
    @DisplayName(
            "with requestFingerprint = true written out the operation is the one of the default, 422 included")
    void explicitTrueFingerprintOperationIsTheDefaultOne() {
        FakeContext explicit =
                idempotentOrdersContext(
                        "com.example.ExplicitTrueController", idempotentFingerprint(true));
        FakeContext implicit =
                idempotentOrdersContext(
                        "com.example.ExplicitTrueController",
                        annotation("org.kekrop.web.Idempotent"));

        OpenApiFragmentGenerator.generate(explicit, HttpVerb.POST);
        OpenApiFragmentGenerator.generate(implicit, HttpVerb.POST);

        assertThat(asMap(idempotentOperation(explicit).get("responses"))).containsKey("422");
        assertThat(idempotentOperation(explicit)).isEqualTo(idempotentOperation(implicit));
    }

    // Pins WEB-HANDLER-OPENAPI-22.
    @Test
    @DisplayName(
            "a route without @Idempotent lists none of the idempotency codes and no 409 or 422 response")
    void aPlainRouteListsNoIdempotencyCodes() {
        FakeContext ctx = idempotentOrdersContext("com.example.PlainCodesController", null);

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);

        Map<String, Object> responses = asMap(idempotentOperation(ctx).get("responses"));
        assertThat(responses).doesNotContainKeys("409", "422");
        assertThat(asStringList(codeSchemaOf(responses, "500").get("enum")))
                .containsExactly("INTERNAL_ERROR");
    }

    // === @ConditionalGet documents the 304 response
    // =====================================================

    /** The marker {@code @ConditionalGet}, as the model reads it from a compiled route. */
    @NotNull
    private static KekropAnnotation conditionalGet() {
        return new KekropAnnotationBuilder(complexType("org.kekrop.web.ConditionalGet")).build();
    }

    // Pins WEB-HANDLER-OPENAPI-23.
    @Test
    @DisplayName(
            "a @ConditionalGet route lists a 304 response with no content and an ETag header, beside its 200")
    void aConditionalGetRouteListsA304WithNoContentAndAnETagHeader() {
        KekropPlainMethod get = headerRoute(responseOf(STRING_TYPE), conditionalGet());
        FakeContext ctx =
                new FakeContext(controller("com.example.ConditionalGetDocController948", get));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        Map<String, Object> responses = responsesOf(ctx);
        assertThat(responses).containsKeys("200", "304");
        assertThat(asMap(responses.get("304"))).doesNotContainKey("content");
        assertThat(headersOf(responses, "304")).containsKey("ETag");
    }

    // Pins WEB-HANDLER-OPENAPI-23.
    @Test
    @DisplayName("a route without @ConditionalGet lists no 304 response")
    void aRouteWithoutConditionalGetListsNo304() {
        KekropPlainMethod get = headerRoute(responseOf(STRING_TYPE));
        FakeContext ctx = new FakeContext(controller("com.example.PlainDocController948", get));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(responsesOf(ctx)).doesNotContainKey("304");
    }

    // === fixtures
    // ======================================================================================

    @NotNull
    private static Map<String, Object> operationOf(
            @NotNull Map<String, Object> fragment, @NotNull String path, @NotNull String verbKey) {
        Map<String, Object> paths = asMap(fragment.get("paths"));
        Map<String, Object> pathItem = asMap(paths.get(path));
        return asMap(pathItem.get(verbKey));
    }

    @SuppressWarnings("unchecked")
    @NotNull
    private static Map<String, Object> asMap(@NotNull Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    @NotNull
    private static List<String> asStringList(@NotNull Object value) {
        return (List<String>) value;
    }

    /** Navigates one error response entry down to its own {@code application/json} schema object. */
    @NotNull
    private static Map<String, Object> schemaOf(
            @NotNull Map<String, Object> responses, @NotNull String statusKey) {
        Map<String, Object> response = asMap(responses.get(statusKey));
        Map<String, Object> content = asMap(response.get("content"));
        Map<String, Object> mediaType = asMap(content.get("application/json"));
        return asMap(mediaType.get("schema"));
    }

    /**
     * A minimal {@code @StatusCode}({@code @ErrorCode})-carrying exception class fixture
     * (mirroring {@code DispatcherGeneratorTest#customStatusException}) — {@link
     * OpenApiFragmentGenerator}
     * only ever reads a throwable's own annotations and superclass chain structurally, so, unlike that
     * sibling fixture, this one never needs a real constructor.
     */
    @NotNull
    private static KekropPlainClass customStatusException(
            @NotNull String qName, int status, @NotNull String errorCode) {
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withSuperClass(complexType("java.lang.RuntimeException"))
                .withAnnotation(
                        new KekropAnnotationBuilder(complexType("org.kekrop.web.StatusCode"))
                                .withParameter("value", primType(SimpleTypeEnum.INT), status)
                                .build())
                .withAnnotation(
                        new KekropAnnotationBuilder(complexType("org.kekrop.web.ErrorCode"))
                                .withParameter("value", complexType(STRING_TYPE), errorCode)
                                .build())
                .build();
    }

    /** A minimal wrapper naming a hand-built {@code @PathGroup}/{@code @QueryGroup} interface fixture. */
    private record KekropInterfaceLike(@NotNull String qName, @NotNull KekropClass<?> asClass) {}

    @NotNull
    private static KekropInterfaceLike pathGroup(
            @NotNull String qName, @NotNull KekropPlainMethod... methods) {
        return groupInterface(qName, "org.kekrop.web.PathGroup", methods);
    }

    @NotNull
    private static KekropInterfaceLike queryGroup(
            @NotNull String qName, @NotNull KekropPlainMethod... methods) {
        return groupInterface(qName, "org.kekrop.web.QueryGroup", methods);
    }

    @NotNull
    private static KekropInterfaceLike groupInterface(
            @NotNull String qName,
            @NotNull String markerAnnotationQName,
            @NotNull KekropPlainMethod... methods) {
        org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder builder =
                new org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation(markerAnnotationQName));
        for (KekropPlainMethod method : methods) {
            builder.withMethod(method);
        }
        return new KekropInterfaceLike(qName, builder.build());
    }

    @NotNull
    private static KekropPlainMethod method(@NotNull String name, @NotNull KekropType returnType) {
        return methodBuilder(name, returnType).build();
    }

    @NotNull
    private static KekropPlainMethod queryMethodWithDefault(
            @NotNull String name, @NotNull KekropType returnType, @NotNull String def) {
        KekropAnnotation query =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Query"))
                        .withParameter("def", complexType(STRING_TYPE), def)
                        .build();
        return methodBuilder(name, returnType).withAnnotation(query).build();
    }

    @NotNull
    private static KekropPlainMethodBuilder methodBuilder(
            @NotNull String name, @NotNull KekropType returnType) {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(returnType)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withOwnClass(dummyOwner());
    }

    @NotNull
    private static KekropPlainMethod routeMethod(
            @NotNull String name,
            @NotNull String verbAnnotationQName,
            @NotNull String path,
            @NotNull KekropType returnType,
            @NotNull KekropMethodParameter... parameters) {
        KekropPlainMethodBuilder builder =
                methodBuilder(name, returnType)
                        .withAnnotation(verbAnnotation(verbAnnotationQName, path));
        for (KekropMethodParameter parameter : parameters) {
            builder.withParameter(parameter);
        }
        return builder.build();
    }

    @NotNull
    private static KekropAnnotation verbAnnotation(
            @NotNull String verbAnnotationQName, @NotNull String path) {
        return new KekropAnnotationBuilder(complexType(verbAnnotationQName))
                .withParameter("value", complexType(STRING_TYPE), path)
                .build();
    }

    @NotNull
    private static KekropMethodParameter groupParam(
            @NotNull String name, @NotNull String groupInterfaceQName) {
        return new KekropMethodParameterBuilder(name, complexType(groupInterfaceQName)).build();
    }

    @NotNull
    private static KekropPlainClass controller(
            @NotNull String qName, @NotNull KekropPlainMethod... methods) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build());
        for (KekropPlainMethod method : methods) {
            builder.withMethod(method);
        }
        return builder.build();
    }

    /** A controller like {@link #controller} whose type carries the given annotations. */
    @NotNull
    private static KekropPlainClass controllerWithAnnotations(
            @NotNull String qName,
            @NotNull KekropPlainMethod method,
            @NotNull KekropAnnotation... annotations) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withMethod(method);
        for (KekropAnnotation annotation : annotations) {
            builder.withAnnotation(annotation);
        }
        return builder.build();
    }

    @NotNull
    private static KekropClassField field(
            @NotNull String name,
            @NotNull KekropType type,
            @org.jetbrains.annotations.Nullable String exampleAnnotationQName,
            @org.jetbrains.annotations.Nullable String exampleValue) {
        KekropClassFieldBuilder builder =
                new KekropClassFieldBuilder(name, type).withAccessLevel(AccessLevel.PUBLIC);
        if (exampleAnnotationQName != null) {
            // exampleValue is always non-null together with exampleAnnotationQName at every call
            // site
            // in this file - the two are always passed as a pair.
            builder.withAnnotation(
                    new KekropAnnotationBuilder(complexType(exampleAnnotationQName))
                            .withParameter(
                                    "value",
                                    complexType(STRING_TYPE),
                                    Objects.requireNonNull(
                                            exampleValue,
                                            "exampleValue must be set together with exampleAnnotationQName"))
                            .build());
        }
        return builder.build();
    }

    @NotNull
    private static KekropAnnotation annotation(@NotNull String qName) {
        return new KekropAnnotationBuilder(complexType(qName)).build();
    }

    @NotNull
    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @NotNull
    private static KekropType primType(@NotNull SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    @NotNull
    private static KekropType primType2(@NotNull String qName) {
        return complexType(qName);
    }

    @NotNull
    private static KekropType listOf(@NotNull KekropType elementType) {
        KekropTypeArgument argument = new KekropTypeArgumentBuilder(elementType).build();
        return new KekropComplexTypeBuilder()
                .withQName("java.util.List")
                .withArgumentList(KekropTypeArgumentList.of(argument))
                .build();
    }

    @NotNull
    private static KekropClass<?> dummyOwner() {
        return new KekropPlainClassBuilder("com.example.Owner").build();
    }

    /**
     * Compiles {@code source} with the real {@code javac} ("a model built the way the real
     * engine builds a record ... read from real compiled bytecode, not a hand-built plain-class
     * stand-in") and reads the resulting class file back through {@link BytecodeMapper} — the SAME
     * read path {@code kekrop-maven-plugin} drives against a user project's own compiled classes,
     * exercising the record-component/field population {@code kekrop-bytecode} added, never a
     * fixture {@link OpenApiFragmentGenerator} could not actually receive in production.
     *
     * @param binaryName the record's fully qualified name, e.g. {@code "com.example.ItemResponse541"}
     * @param source     the complete Java source declaring that one top-level record
     */
    @NotNull
    private static KekropRecord compileRecord(@NotNull String binaryName, @NotNull String source) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler)
                .as("system Java compiler (the test JVM must be a JDK, not a JRE)")
                .isNotNull();
        try {
            Path outputDir = Files.createTempDirectory("kekrop-web-handler-record-fixture");
            try (StandardJavaFileManager fileManager =
                    compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
                fileManager.setLocation(StandardLocation.CLASS_OUTPUT, List.of(outputDir.toFile()));

                StringWriter diagnostics = new StringWriter();
                JavaFileObject sourceFile = new StringSource(binaryName, source);
                boolean succeeded =
                        compiler.getTask(
                                        diagnostics,
                                        fileManager,
                                        null,
                                        List.of("--release", "21"),
                                        null,
                                        List.of(sourceFile))
                                .call();
                assertThat(succeeded)
                        .as("javac compiled record fixture %s%n%s", binaryName, diagnostics)
                        .isTrue();

                Path classFile = outputDir.resolve(binaryName.replace('.', '/') + ".class");
                byte[] bytes = Files.readAllBytes(classFile);
                KekropClass<?> model = new BytecodeMapper().read(bytes);
                assertThat(model)
                        .as("javac-compiled record %s reads back as a KekropRecord", binaryName)
                        .isInstanceOf(KekropRecord.class);
                return (KekropRecord) model;
            } finally {
                deleteRecursively(outputDir);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void deleteRecursively(@NotNull Path root) throws IOException {
        try (var walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try {
                            Files.delete(path);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    });
        }
    }

    /** An in-memory {@code javac} source file, keyed by binary name — the same shape
     * {@code RecordAdversarialAcceptanceTest} (kekrop-bytecode) already uses. */
    private static final class StringSource extends SimpleJavaFileObject {
        @NotNull private final String source;

        private StringSource(@NotNull String binaryName, @NotNull String source) {
            super(
                    URI.create("string:///" + binaryName.replace('.', '/') + Kind.SOURCE.extension),
                    Kind.SOURCE);
            this.source = source;
        }

        @Override
        @NotNull
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
        }
    }

    /**
     * A minimal {@link Context} test double: a fixed, hand-supplied class universe (never a real
     * {@code classesDir}/classpath), a single "current class" cursor, and a captured
     * {@link #registerResource} call — enough for {@link OpenApiFragmentGenerator}, which only ever
     * reads {@link #currentClass()}/{@link #neighbor(String)} and registers exactly one resource.
     */
    private static final class FakeContext implements Context {

        @NotNull private final KekropPlainClass current;
        @NotNull private final Map<String, KekropClass<?>> universe = new HashMap<>();
        @NotNull private final Map<String, byte[]> registered = new HashMap<>();

        FakeContext(@NotNull KekropPlainClass current, @NotNull KekropClass<?>... neighbors) {
            this.current = current;
            universe.put(current.getQName(), current);
            for (KekropClass<?> neighbor : neighbors) {
                universe.put(neighbor.getQName(), neighbor);
            }
        }

        @NotNull
        @Override
        public KekropClass<?> currentClass() {
            return current;
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editClass() {
            throw new UnsupportedOperationException("not needed by OpenApiFragmentGenerator");
        }

        @NotNull
        @Override
        public KekropClass<?> neighbor(@NotNull String qName) {
            KekropClass<?> found = universe.get(qName);
            if (found == null) {
                throw new EngineException("no such neighbor in this fixture universe: " + qName);
            }
            return found;
        }

        @NotNull
        @Override
        public KekropClassBuilder<?, ?, ?> editNeighbor(@NotNull String qName) {
            throw new UnsupportedOperationException("not needed by OpenApiFragmentGenerator");
        }

        @NotNull
        @Override
        public org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder createClass(
                @NotNull String qName) {
            throw new UnsupportedOperationException("not needed by OpenApiFragmentGenerator");
        }

        @Override
        public void registerResource(@NotNull String path, byte @NotNull [] content) {
            if (registered.containsKey(path)) {
                throw new EngineException("resource already registered this run: " + path);
            }
            registered.put(path, content.clone());
        }

        @NotNull
        @Override
        public List<MethodTrigger> triggeringMethods() {
            return List.of();
        }

        @Override
        public void relocateBodyToHelper(
                @NotNull org.kekrop.model.ast.method.plain.KekropPlainMethod method,
                @NotNull String helperName) {
            throw new UnsupportedOperationException("not needed by OpenApiFragmentGenerator");
        }

        @NotNull private final Map<Class<?>, Object> runState = new HashMap<>();

        // The generator gathers its routes through the run-scoped store; a plain map is enough
        // here.
        @NotNull
        @Override
        public <T> T runState(
                @NotNull Class<T> key, @NotNull java.util.function.Supplier<? extends T> factory) {
            return key.cast(runState.computeIfAbsent(key, k -> factory.get()));
        }

        @NotNull
        String registeredPath() {
            assertThat(registered).as("exactly one resource registered").hasSize(1);
            return registered.keySet().iterator().next();
        }

        @NotNull
        Map<String, byte[]> registeredResources() {
            return registered;
        }

        @SuppressWarnings("unchecked")
        @NotNull
        Map<String, Object> singleFragmentJson() {
            byte[] content = registered.get(registeredPath());
            String json = new String(content, StandardCharsets.UTF_8);
            return (Map<String, Object>) MiniJsonReader.parse(json);
        }
    }

    /**
     * The read-back half of {@link JsonWriter}'s own value tree (Map/List/String/Number/Boolean/null),
     * used only by this test to assert on the fragment {@link OpenApiFragmentGenerator} registered —
     * never shipped as production code, and deliberately as small as {@link JsonWriter} itself.
     */
    private static final class MiniJsonReader {

        private final String text;
        private int pos;

        private MiniJsonReader(@NotNull String text) {
            this.text = text;
        }

        @NotNull
        static Object parse(@NotNull String text) {
            MiniJsonReader reader = new MiniJsonReader(text);
            // Every caller of parse() in this file parses a JSON object, never the bare literal
            // null.
            Object value =
                    Objects.requireNonNull(
                            reader.readValue(), "parse() is only ever called on a JSON object");
            reader.skipWhitespace();
            return value;
        }

        // A JSON value can genuinely be the literal null (readNull()), so this cannot be @NotNull.
        @org.jetbrains.annotations.Nullable
        private Object readValue() {
            skipWhitespace();
            char c = text.charAt(pos);
            return switch (c) {
                case '{' -> readObject();
                case '[' -> readArray();
                case '"' -> readString();
                case 't', 'f' -> readBoolean();
                case 'n' -> readNull();
                default -> readNumber();
            };
        }

        @NotNull
        private Map<String, Object> readObject() {
            Map<String, Object> result = new java.util.LinkedHashMap<>();
            pos++; // '{'
            skipWhitespace();
            if (text.charAt(pos) == '}') {
                pos++;
                return result;
            }
            while (true) {
                skipWhitespace();
                String key = readString();
                skipWhitespace();
                pos++; // ':'
                Object value = readValue();
                result.put(key, value);
                skipWhitespace();
                char next = text.charAt(pos++);
                if (next == '}') {
                    break;
                }
            }
            return result;
        }

        @NotNull
        private List<Object> readArray() {
            List<Object> result = new java.util.ArrayList<>();
            pos++; // '['
            skipWhitespace();
            if (text.charAt(pos) == ']') {
                pos++;
                return result;
            }
            while (true) {
                Object value = readValue();
                result.add(value);
                skipWhitespace();
                char next = text.charAt(pos++);
                if (next == ']') {
                    break;
                }
            }
            return result;
        }

        @NotNull
        private String readString() {
            pos++; // opening quote
            StringBuilder sb = new StringBuilder();
            while (true) {
                char c = text.charAt(pos++);
                if (c == '"') {
                    break;
                }
                if (c == '\\') {
                    char escaped = text.charAt(pos++);
                    switch (escaped) {
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        case 'u' -> {
                            String hex = text.substring(pos, pos + 4);
                            pos += 4;
                            sb.append((char) Integer.parseInt(hex, 16));
                        }
                        default -> sb.append(escaped);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        @NotNull
        private Object readNumber() {
            int start = pos;
            while (pos < text.length() && "-+.0123456789eE".indexOf(text.charAt(pos)) >= 0) {
                pos++;
            }
            String raw = text.substring(start, pos);
            if (raw.contains(".") || raw.contains("e") || raw.contains("E")) {
                return Double.parseDouble(raw);
            }
            long asLong = Long.parseLong(raw);
            return asLong == (int) asLong ? (Object) (int) asLong : (Object) asLong;
        }

        @NotNull
        private Boolean readBoolean() {
            if (text.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            pos += 5;
            return Boolean.FALSE;
        }

        @org.jetbrains.annotations.Nullable
        private Object readNull() {
            pos += 4;
            return null;
        }

        private void skipWhitespace() {
            while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
                pos++;
            }
        }
    }

    // Pins WEB-HANDLER-OPENAPI-20, WEB-HANDLER-OPENAPI-21, WEB-HANDLER-OPENAPI-22,
    // WEB-HANDLER-IDEMPOTENT-1.
    @Test
    @DisplayName(
            "an @Idempotent @Put operation documents the Idempotency-Key parameter, the Idempotent-Replayed "
                    + "response header and the idempotency codes, as a post operation does")
    void idempotentPutOperationDocumentsTheIdempotencyContract() {
        KekropPlainMethodBuilder builder =
                methodBuilder("replace", primType2(STRING_TYPE))
                        .withAnnotation(verbAnnotation("org.kekrop.web.Put", "/orders"))
                        .withAnnotation(annotation("org.kekrop.web.Idempotent"));
        FakeContext ctx =
                new FakeContext(controller("com.example.PutKeyController", builder.build()));

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.PUT);

        Map<String, Object> operation = operationOf(ctx.singleFragmentJson(), "/orders", "put");
        assertThat(hasParameterNamed(operation, "Idempotency-Key")).isTrue();
        assertThat(parameterNamed(operation, "Idempotency-Key"))
                .containsEntry("in", "header")
                .containsEntry("required", true);
        assertThat(asMap(successResponseOf(operation).get("headers")))
                .containsKey("Idempotent-Replayed");
        Map<String, Object> responses = asMap(operation.get("responses"));
        assertThat(responses).containsKeys("400", "409", "422", "500");
        assertThat(asStringList(codeSchemaOf(responses, "400").get("enum")))
                .containsExactlyInAnyOrder("INVALID_IDEMPOTENCY_KEY", "IDEMPOTENCY_KEY_REQUIRED");
        assertThat(asStringList(codeSchemaOf(responses, "409").get("enum")))
                .containsExactly("IDEMPOTENCY_KEY_IN_PROGRESS");
        assertThat(asStringList(codeSchemaOf(responses, "422").get("enum")))
                .containsExactly("IDEMPOTENCY_KEY_REUSED");
    }
}
