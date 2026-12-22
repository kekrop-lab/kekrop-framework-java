package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.EngineLog;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameterBuilder;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClassBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnumBuilder;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;

/**
 * The build-time validation-sweep oracle for {@link RouteTableBuilder}: every one of the
 * eleven ERROR cases and the one WARNING is proven to actually fire, each on a minimal, hand-built
 * model fixture — the same style {@code kekrop-bytecode}'s own round-trip suites use
 * ({@code ClassMethodRoundTripTest}: model fixtures built directly via the {@code Kekrop*Builder}
 * family, never a compiled-and-read {@code .class} file), since the builder's deliverable is a plain
 * function over an already-read model, not a live engine run (see {@link RouteTableBuilder}'s own
 * class-level javadoc).
 */
class RouteTableBuilderTest {

    private static final String STRING_TYPE = "java.lang.String";

    // === happy path
    // ====================================================================================

    // Pins WEB-HANDLER-BINDING-1, WEB-HANDLER-FAILURECODES-1, WEB-HANDLER-MAXBODYSIZE-1.
    @Test
    @DisplayName("a valid controller builds a route and prints the whole table into the log")
    void buildsAndPrintsWholeRouteTable() {
        KekropInterface pathGroup =
                groupInterface(
                        "com.example.IdPath",
                        "org.kekrop.web.PathGroup",
                        method("id", primType(SimpleTypeEnum.LONG)));
        KekropPlainClass controller =
                controller(
                        "com.example.UserController",
                        routeMethod(
                                "getUser",
                                "org.kekrop.web.Get",
                                "/{id}",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("path", pathGroup)));

        CapturingLog log = new CapturingLog();
        RouteTable table = RouteTableBuilder.build(List.of(controller, pathGroup), log);

        assertThat(table.size()).isEqualTo(1);
        RouteEntry entry = table.entries().getFirst();
        assertThat(entry.verb()).isEqualTo(HttpVerb.GET);
        assertThat(entry.path()).isEqualTo("/{id}");
        assertThat(entry.declaringClass()).isEqualTo("com.example.UserController");
        assertThat(entry.declaringMethod()).isEqualTo("getUser");
        assertThat(entry.successCode()).isEqualTo(204);
        // a long path value that does not convert is a 404, and no 400 can occur without a @Body.
        assertThat(entry.failureCodes()).contains(500, 404).doesNotContain(400);
        // a route declaring no @MaxBodySize keeps this null — the server's own
        // configured global default applies instead.
        assertThat(entry.maxBodySizeBytes()).isNull();
        assertThat(log.infos)
                .anySatisfy(line ->
                        assertThat(line)
                                .contains("GET")
                                .contains("/{id}")
                                .contains("UserController")
                                .contains("getUser"));
    }

    // Pins WEB-HANDLER-ROUTETABLE-13.
    @Test
    @DisplayName("a repeated (@Repeatable List) verb annotation produces one route per occurrence")
    void repeatableVerbAnnotationProducesOneRoutePerOccurrence() {
        KekropAnnotation firstGet =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Get"))
                        .withParameter("value", complexType(STRING_TYPE), "/a")
                        .build();
        KekropAnnotation secondGet =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Get"))
                        .withParameter("value", complexType(STRING_TYPE), "/b")
                        .build();
        KekropAnnotationParameter values =
                new KekropAnnotationParameterBuilder()
                        .withValueType(complexType("org.kekrop.web.Get"))
                        .withValue(firstGet)
                        .withValue(secondGet)
                        .build();
        KekropAnnotation container =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Get$List"))
                        .withParameter("value", values)
                        .build();

        KekropPlainMethod method =
                methodBuilder("index", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(container)
                        .build();
        KekropPlainClass controller = controller("com.example.AliasController", method);

        RouteTable table = RouteTableBuilder.build(List.of(controller), CapturingLog.discard());

        assertThat(table.entries())
                .extracting(RouteEntry::path)
                .containsExactlyInAnyOrder("/a", "/b");
    }

    // === WARNING: a root-level template segment with no class prefix =======================

    // Pins WEB-HANDLER-BINDING-7.
    @Test
    @DisplayName(
            "WARNING: @Get(\"/{x}\") with no class-level @Route prefix warns, and the build succeeds")
    void rootLevelTemplateSegmentWarnsAndBuildSucceeds() {
        KekropInterface xGroup =
                groupInterface(
                        "com.example.XPath",
                        "org.kekrop.web.PathGroup",
                        method("x", primType(SimpleTypeEnum.LONG)));
        KekropPlainMethod method =
                routeMethod(
                        "byId",
                        "org.kekrop.web.Get",
                        "/{x}",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("path", xGroup));
        KekropPlainClass controller = controller("com.example.RootController", method);

        CapturingLog log = new CapturingLog();
        RouteTable table = RouteTableBuilder.build(List.of(controller, xGroup), log);

        assertThat(table.size()).isEqualTo(1);
        assertThat(log.warns)
                .anySatisfy(
                        line -> assertThat(line).contains("root-level template").contains("/{x}"));
    }

    // Pins WEB-HANDLER-BINDING-7.
    @Test
    @DisplayName(
            "no root-level-template warning when the controller has a class-level @Route prefix")
    void noRootLevelTemplateWarningWithClassPrefix() {
        KekropInterface xGroup =
                groupInterface(
                        "com.example.XPath",
                        "org.kekrop.web.PathGroup",
                        method("x", primType(SimpleTypeEnum.LONG)));
        KekropPlainMethod method =
                routeMethod(
                        "byId",
                        "org.kekrop.web.Get",
                        "/{x}",
                        primType(SimpleTypeEnum.VOID),
                        groupParam("path", xGroup));
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.PrefixedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Route"))
                                        .withParameter("value", complexType(STRING_TYPE), "/users")
                                        .build())
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withMethod(method)
                        .build();

        CapturingLog log = new CapturingLog();
        RouteTableBuilder.build(List.of(controller, xGroup), log);

        assertThat(log.warns).noneSatisfy(line -> assertThat(line).contains("root-level template"));
    }

    // Pins WEB-HANDLER-BINDING-7.
    @Test
    @DisplayName("no root-level-template warning when the first (and only) segment is concrete")
    void noRootLevelTemplateWarningWhenConcrete() {
        KekropPlainMethod method =
                routeMethod("list", "org.kekrop.web.Get", "/users", primType(SimpleTypeEnum.VOID));
        KekropPlainClass controller = controller("com.example.OkController", method);

        CapturingLog log = new CapturingLog();
        RouteTableBuilder.build(List.of(controller), log);

        assertThat(log.warns).noneSatisfy(line -> assertThat(line).contains("root-level template"));
    }

    // === ERROR 1: duplicate path+verb =======================================================

    // Pins WEB-HANDLER-ROUTETABLE-3.
    @Test
    @DisplayName("ERROR: a duplicate path+verb across two different controllers fails the build")
    void duplicatePathAndVerbIsBuildError() {
        KekropPlainClass first =
                controller(
                        "com.example.FirstController",
                        routeMethod(
                                "handle",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID)));
        KekropPlainClass second =
                controller(
                        "com.example.SecondController",
                        routeMethod(
                                "handle",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID)));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(List.of(first, second), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("FirstController")
                .hasMessageContaining("SecondController");
    }

    // Pins WEB-HANDLER-ROUTETABLE-3.
    @Test
    @DisplayName(
            "ERROR: a template positional duplicate (differing template NAMES) also fails the build")
    void duplicateByPositionalTemplateIsBuildError() {
        KekropInterface idGroup =
                groupInterface(
                        "com.example.IdPath",
                        "org.kekrop.web.PathGroup",
                        method("id", primType(SimpleTypeEnum.LONG)));
        KekropInterface codeGroup =
                groupInterface(
                        "com.example.CodePath",
                        "org.kekrop.web.PathGroup",
                        method("code", primType(SimpleTypeEnum.LONG)));
        KekropPlainClass first =
                controller(
                        "com.example.FirstController",
                        routeMethod(
                                "byId",
                                "org.kekrop.web.Get",
                                "/{id}",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("path", idGroup)));
        KekropPlainClass second =
                controller(
                        "com.example.SecondController",
                        routeMethod(
                                "byCode",
                                "org.kekrop.web.Get",
                                "/{code}",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("path", codeGroup)));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(first, second, idGroup, codeGroup), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("duplicate route");
    }

    // === ERROR 2: template <-> @PathGroup member mismatch (both directions) ================

    // Pins WEB-HANDLER-BINDING-6.
    @Test
    @DisplayName("ERROR: a {template} segment with no matching @PathGroup method fails the build")
    void templateWithNoMatchingPathGroupMemberIsBuildError() {
        KekropInterface pathGroup =
                groupInterface("com.example.EmptyPath", "org.kekrop.web.PathGroup");
        KekropPlainClass controller =
                controller(
                        "com.example.UserController",
                        routeMethod(
                                "getUser",
                                "org.kekrop.web.Get",
                                "/{id}",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("path", pathGroup)));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, pathGroup), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("id");
    }

    // Pins WEB-HANDLER-BINDING-6.
    @Test
    @DisplayName(
            "ERROR: a @PathGroup method with no matching template segment fails the build (reverse)")
    void pathGroupMemberWithNoMatchingTemplateIsBuildError() {
        KekropInterface pathGroup =
                groupInterface(
                        "com.example.IdPath",
                        "org.kekrop.web.PathGroup",
                        method("id", primType(SimpleTypeEnum.LONG)));
        KekropPlainClass controller =
                controller(
                        "com.example.UserController",
                        routeMethod(
                                "getUser",
                                "org.kekrop.web.Get",
                                "/users",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("path", pathGroup)));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, pathGroup), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("id");
    }

    // === ERROR 3: parameter source cannot be determined ====================================

    // Pins WEB-HANDLER-BINDING-1.
    @Test
    @DisplayName(
            "ERROR: a parameter with no @Body/@ClientIp whose type is not a group interface fails")
    void undeterminedParameterSourceIsBuildError() {
        KekropPlainClass controller =
                controller(
                        "com.example.BadController",
                        routeMethod(
                                "handle",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID),
                                plainParam("dto", complexType("com.example.SomePlainDto"))));

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("cannot be determined");
    }

    // === ERROR 4: type outside the accepted set =============================================

    // Pins WEB-HANDLER-BINDING-4.
    @Test
    @DisplayName(
            "ERROR: a @QueryGroup member returning a type outside the accepted set fails the build")
    void typeOutsideAcceptedSetIsBuildError() {
        KekropInterface queryGroup =
                groupInterface(
                        "com.example.BadQuery",
                        "org.kekrop.web.QueryGroup",
                        method("thing", complexType("java.lang.Object")));
        KekropPlainClass controller =
                controller(
                        "com.example.BadController",
                        routeMethod(
                                "handle",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("query", queryGroup)));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, queryGroup), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("outside the accepted set");
    }

    // Pins WEB-HANDLER-BINDING-4.
    @Test
    @DisplayName("an enum @QueryGroup member IS accepted (the open, structurally-checked type)")
    void enumMemberTypeIsAccepted() {
        KekropClass<?> status =
                new KekropEnumBuilder("com.example.Status")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withEnumConstant(
                                new org.kekrop.model.ast.class_.enum_.KekropEnumConstantBuilder()
                                        .withName("ACTIVE")
                                        .build())
                        .build();
        KekropInterface queryGroup =
                groupInterface(
                        "com.example.StatusQuery",
                        "org.kekrop.web.QueryGroup",
                        method("status", complexType("com.example.Status")));
        KekropPlainClass controller =
                controller(
                        "com.example.OkController",
                        routeMethod(
                                "handle",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("query", queryGroup)));

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(controller, queryGroup, status), CapturingLog.discard());

        assertThat(table.size()).isEqualTo(1);
    }

    // === ERROR 5: @Query(def = ...) that will not parse ====================================

    // Pins WEB-HANDLER-BINDING-5.
    @Test
    @DisplayName("ERROR: @Query(def = \"abc\") on an int-returning member fails the build")
    void unparsableQueryDefaultIsBuildError() {
        KekropAnnotation queryAnnotation =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Query"))
                        .withParameter("def", complexType(STRING_TYPE), "abc")
                        .build();
        KekropPlainMethod member =
                methodBuilder("page", primType(SimpleTypeEnum.INT))
                        .withAnnotation(queryAnnotation)
                        .build();
        KekropInterface queryGroup =
                groupInterface("com.example.PageQuery", "org.kekrop.web.QueryGroup", member);
        KekropPlainClass controller =
                controller(
                        "com.example.BadController",
                        routeMethod(
                                "handle",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("query", queryGroup)));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, queryGroup), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("does not")
                .hasMessageContaining("parse");
    }

    // === a group member's own @Doc reaches its RouteParameter ==============================

    // Pins WEB-HANDLER-BINDING-11.
    @Test
    @DisplayName("a @QueryGroup member carrying @Doc produces a parameter with that description")
    void groupMemberDocReachesParameter() {
        KekropAnnotation doc =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Doc"))
                        .withParameter("value", complexType(STRING_TYPE), "the page number")
                        .build();
        KekropPlainMethod member =
                methodBuilder("page", primType(SimpleTypeEnum.INT)).withAnnotation(doc).build();
        KekropInterface queryGroup =
                groupInterface("com.example.PageQuery", "org.kekrop.web.QueryGroup", member);
        KekropPlainClass controller =
                controller(
                        "com.example.ItemController",
                        routeMethod(
                                "list",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("query", queryGroup)));

        RouteTable table =
                RouteTableBuilder.build(List.of(controller, queryGroup), CapturingLog.discard());

        RouteParameter pageParameter = table.entries().getFirst().parameters().getFirst();
        assertThat(pageParameter.docText()).isEqualTo("the page number");
    }

    // Pins WEB-HANDLER-BINDING-11.
    @Test
    @DisplayName(
            "a @QueryGroup member with no @Doc produces a parameter with no description (not an empty string)")
    void groupMemberWithNoDocProducesNullDocText() {
        KekropInterface queryGroup =
                groupInterface(
                        "com.example.PlainQuery",
                        "org.kekrop.web.QueryGroup",
                        method("page", primType(SimpleTypeEnum.INT)));
        KekropPlainClass controller =
                controller(
                        "com.example.ItemController",
                        routeMethod(
                                "list",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("query", queryGroup)));

        RouteTable table =
                RouteTableBuilder.build(List.of(controller, queryGroup), CapturingLog.discard());

        RouteParameter pageParameter = table.entries().getFirst().parameters().getFirst();
        assertThat(pageParameter.docText()).isNull();
    }

    // Pins WEB-HANDLER-BINDING-11.
    @Test
    @DisplayName(
            "a member whose @Query(value = ...) names a different key still gets its own @Doc text"
                    + " — the case key-matching would have got wrong")
    void groupMemberDocSurvivesExplicitKeyDivergingFromMemberName() {
        KekropAnnotation doc =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Doc"))
                        .withParameter("value", complexType(STRING_TYPE), "the search term")
                        .build();
        KekropAnnotation query =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Query"))
                        .withParameter("value", complexType(STRING_TYPE), "q")
                        .build();
        // The member's own name ("searchTerm") deliberately diverges from the explicit @Query key
        // ("q") that RouteTableBuilder#deriveKey would otherwise never have produced — exactly the
        // divergence a reconstruct-by-key approach would have resolved against the wrong member (or
        // none at all).
        KekropPlainMethod member =
                methodBuilder("searchTerm", complexType(STRING_TYPE))
                        .withAnnotation(doc)
                        .withAnnotation(query)
                        .build();
        KekropInterface queryGroup =
                groupInterface("com.example.SearchQuery", "org.kekrop.web.QueryGroup", member);
        KekropPlainClass controller =
                controller(
                        "com.example.SearchController",
                        routeMethod(
                                "search",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("query", queryGroup)));

        RouteTable table =
                RouteTableBuilder.build(List.of(controller, queryGroup), CapturingLog.discard());

        RouteParameter searchParameter = table.entries().getFirst().parameters().getFirst();
        assertThat(searchParameter.key()).isEqualTo("q");
        assertThat(searchParameter.docText()).isEqualTo("the search term");
    }

    // === ERROR 6a: two @Body parameters =====================================================

    // Pins WEB-HANDLER-ROUTETABLE-11.
    @Test
    @DisplayName("ERROR: two @Body parameters on the same method fail the build")
    void twoBodyParametersIsBuildError() {
        KekropMethodParameter first = bodyParam("a", complexType("com.example.DtoA"), false);
        KekropMethodParameter second = bodyParam("b", complexType("com.example.DtoB"), false);
        KekropPlainMethod method =
                methodBuilder("handle", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(annotation("org.kekrop.web.Post"))
                        .withParameter(first)
                        .withParameter(second)
                        .build();
        KekropPlainClass controller = controller("com.example.BadController", method);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("two @Body parameters")
                .hasMessageContaining("'a'")
                .hasMessageContaining("'b'");
    }

    // === ERROR 6b: @Body on a body-less verb without @Nullable =============================

    // Pins WEB-HANDLER-ROUTETABLE-12.
    @Test
    @DisplayName("ERROR: @Body on GET without @Nullable fails the build")
    void bodyOnBodylessVerbWithoutNullableIsBuildError() {
        KekropMethodParameter body = bodyParam("payload", complexType("com.example.Dto"), false);
        KekropPlainMethod method =
                methodBuilder("handle", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .withParameter(body)
                        .build();
        KekropPlainClass controller = controller("com.example.BadController", method);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("body-less verb");
    }

    // Pins WEB-HANDLER-ROUTETABLE-12.
    @Test
    @DisplayName("@Body on GET WITH @Nullable does not fail the build (only warns)")
    void bodyOnGetWithNullableIsOnlyAWarning() {
        KekropMethodParameter body = bodyParam("payload", complexType("com.example.Dto"), true);
        KekropPlainMethod method =
                methodBuilder("handle", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .withParameter(body)
                        .build();
        KekropPlainClass controller = controller("com.example.OkController", method);

        CapturingLog log = new CapturingLog();
        RouteTableBuilder.build(List.of(controller), log);

        assertThat(log.warns)
                .anySatisfy(line -> assertThat(line).contains("@Body").contains("GET"));
    }

    // === ERROR 7: group interface extending a group of a DIFFERENT source ==================

    // Pins WEB-HANDLER-BINDING-3.
    @Test
    @DisplayName("ERROR: a @QueryGroup extending a @HeaderGroup fails the build")
    void groupExtendingDifferentSourceIsBuildError() {
        KekropInterface headerParent =
                groupInterface(
                        "com.example.AuthHeader",
                        "org.kekrop.web.HeaderGroup",
                        method("token", complexType(STRING_TYPE)));
        KekropInterface queryChild =
                new KekropInterfaceBuilder("com.example.BadQuery")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("org.kekrop.web.QueryGroup"))
                        .withInterface(complexType("com.example.AuthHeader"))
                        .withMethod(method("page", primType(SimpleTypeEnum.INT)))
                        .build();
        KekropPlainClass controller =
                controller(
                        "com.example.BadController",
                        routeMethod(
                                "handle",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("query", queryChild)));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, queryChild, headerParent),
                                CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("SAME source");
    }

    // === ERROR 8: name conflict between a group's parents ==================================

    // Pins WEB-HANDLER-BINDING-3.
    @Test
    @DisplayName("ERROR: two parent groups both declaring the same member name fails the build")
    void nameConflictBetweenGroupParentsIsBuildError() {
        KekropInterface parentA =
                groupInterface(
                        "com.example.ParentA",
                        "org.kekrop.web.QueryGroup",
                        method("page", primType(SimpleTypeEnum.INT)));
        KekropInterface parentB =
                groupInterface(
                        "com.example.ParentB",
                        "org.kekrop.web.QueryGroup",
                        method("page", complexType(STRING_TYPE)));
        KekropInterface child =
                new KekropInterfaceBuilder("com.example.Child")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("org.kekrop.web.QueryGroup"))
                        .withInterface(complexType("com.example.ParentA"))
                        .withInterface(complexType("com.example.ParentB"))
                        .build();
        KekropPlainClass controller =
                controller(
                        "com.example.BadController",
                        routeMethod(
                                "handle",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("query", child)));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, child, parentA, parentB),
                                CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("name conflict")
                .hasMessageContaining("ParentA")
                .hasMessageContaining("ParentB");
    }

    // === ERROR 9: Response<?> / Response<Object> ============================================

    // Pins WEB-HANDLER-ROUTETABLE-10.
    @Test
    @DisplayName("ERROR: Response<?> fails the build")
    void responseWildcardIsBuildError() {
        KekropWildcardType wildcard =
                new KekropWildcardTypeBuilder()
                        .withBoundType(KekropWildcardType.BoundType.UNBOUNDED)
                        .build();
        KekropType responseOfWildcard = parameterizedType("org.kekrop.web.Response", wildcard);
        KekropPlainMethod method =
                methodBuilder("handle", responseOfWildcard)
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .build();
        KekropPlainClass controller = controller("com.example.BadController", method);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("Response<?>");
    }

    // Pins WEB-HANDLER-ROUTETABLE-10.
    @Test
    @DisplayName("ERROR: Response<Object> fails the build")
    void responseObjectIsBuildError() {
        KekropType responseOfObject =
                parameterizedType("org.kekrop.web.Response", complexType("java.lang.Object"));
        KekropPlainMethod method =
                methodBuilder("handle", responseOfObject)
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .build();
        KekropPlainClass controller = controller("com.example.BadController", method);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("Response<Object>");
    }

    // === ERROR 10: a method returning null-able without @Nullable ==========================

    // Pins WEB-HANDLER-ROUTETABLE-9.
    @Test
    @DisplayName("ERROR: Response<Void> without @Nullable fails the build")
    void voidBodyWithoutNullableIsBuildError() {
        KekropType responseOfVoid =
                parameterizedType("org.kekrop.web.Response", complexType("java.lang.Void"));
        KekropPlainMethod method =
                methodBuilder("handle", responseOfVoid)
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .build();
        KekropPlainClass controller = controller("com.example.BadController", method);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("java.lang.Void")
                .hasMessageContaining("@Nullable");
    }

    // Pins WEB-HANDLER-ROUTETABLE-9.
    @Test
    @DisplayName("Response<Void> WITH @Nullable does not fail the build, and reaches 404")
    void voidBodyWithNullableIsAccepted() {
        // @Nullable is a DECLARATION annotation on the method itself, never a type
        // annotation on its return type — kekrop-bytecode's read side never populates a type's own
        // annotation map, so this fixture places it where a genuinely compiled method actually
        // carries it (and where resolveReturnInfo actually reads it now).
        KekropType responseOfVoid =
                parameterizedType("org.kekrop.web.Response", complexType("java.lang.Void"));
        KekropPlainMethod method =
                new KekropPlainMethodBuilder("handle")
                        .withReturnType(
                                new org.kekrop.model.ast.returntype.KekropReturnTypeBuilder(
                                                responseOfVoid)
                                        .build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withModifier(KekropModifier.STATIC)
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .withAnnotation(annotation("org.jetbrains.annotations.Nullable"))
                        .build();
        KekropPlainClass controller = controller("com.example.OkController", method);

        RouteTable table = RouteTableBuilder.build(List.of(controller), CapturingLog.discard());

        RouteEntry entry = table.entries().getFirst();
        assertThat(entry.returnTypeName()).isEqualTo("java.lang.Void");
        assertThat(entry.failureCodes()).contains(404);
    }

    // === WEB-HANDLER-ROUTETABLE-5: retargeted controller-shape checks (a controller is never
    // instantiated)
    // ====

    // Pins WEB-HANDLER-ROUTETABLE-5.
    @Test
    @DisplayName("ERROR: a route handler method that is not static fails the build")
    void nonStaticHandlerMethodIsBuildError() {
        KekropAnnotation get =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Get"))
                        .withParameter("value", complexType(STRING_TYPE), "/x")
                        .build();
        KekropPlainMethod route =
                new KekropPlainMethodBuilder("handle")
                        .withReturnType(primType(SimpleTypeEnum.VOID))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(get)
                        .build();
        KekropPlainClass controller = controller("com.example.BadController", route);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("must be static");
    }

    // Pins WEB-HANDLER-ROUTETABLE-6.
    @Test
    @DisplayName("ERROR: a mutable (non-final) static field on a controller fails the build")
    void mutableStaticFieldIsBuildError() {
        KekropPlainMethod route =
                routeMethod("handle", "org.kekrop.web.Get", "/x", primType(SimpleTypeEnum.VOID));
        KekropClassField mutableStatic =
                new KekropClassFieldBuilder()
                        .withName("counter")
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withModifier(KekropModifier.STATIC)
                        .withType(primType(SimpleTypeEnum.INT))
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.BadFieldController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(mutableStatic)
                        .withMethod(route)
                        .build();

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("mutable (non-final) static field");
    }

    // Pins WEB-HANDLER-ROUTETABLE-7.
    @Test
    @DisplayName(
            "WARNING (not an error): an instance field on a controller is unreachable dead weight")
    void instanceFieldIsWarningOnly() {
        KekropPlainMethod route =
                routeMethod("handle", "org.kekrop.web.Get", "/x", primType(SimpleTypeEnum.VOID));
        KekropClassField instanceField =
                new KekropClassFieldBuilder()
                        .withName("unreachable")
                        .withAccessLevel(AccessLevel.PRIVATE)
                        .withType(complexType(STRING_TYPE))
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.InstanceFieldController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(instanceField)
                        .withMethod(route)
                        .build();

        CapturingLog log = new CapturingLog();
        RouteTable table = RouteTableBuilder.build(List.of(controller), log);

        assertThat(table.entries()).hasSize(1);
        assertThat(log.warns).anyMatch(w -> w.contains("unreachable") && w.contains("dead weight"));
    }

    // === interceptors =======================================================================

    // Pins WEB-HANDLER-INTERCEPTORS-1.
    @Test
    @DisplayName("a parameter's own interceptor marker binds the interceptor's produced value")
    void interceptorBoundParameterRecordsSourceKeyTypeAndInterceptor() {
        KekropAnnotationClass securedMarker =
                markerAnnotationDeclaration(
                        "com.example.Secured", "com.example.SecuredInterceptor");
        KekropPlainClass securedInterceptor =
                interceptorClass("com.example.SecuredInterceptor", "com.example.User");
        KekropPlainClass controller =
                controller(
                        "com.example.UserController",
                        routeMethod(
                                "get",
                                "org.kekrop.web.Get",
                                "/",
                                primType(SimpleTypeEnum.VOID),
                                interceptorBoundParam(
                                        "user", "com.example.Secured", "com.example.User")));

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(controller, securedMarker, securedInterceptor),
                        CapturingLog.discard());

        RouteParameter parameter = table.entries().getFirst().parameters().getFirst();
        assertThat(parameter.source()).isEqualTo(ParameterSource.INTERCEPTOR);
        assertThat(parameter.key()).isEqualTo("com.example.Secured");
        assertThat(parameter.javaTypeName()).isEqualTo("com.example.User");
        assertThat(parameter.interceptorQName()).isEqualTo("com.example.SecuredInterceptor");
    }

    // Pins WEB-HANDLER-INTERCEPTORS-2, WEB-HANDLER-BINDING-1.
    @Test
    @DisplayName(
            "ERROR: a parameter annotation with no @Intercepts on its own declaration falls to the "
                    + "pre-existing \"cannot be determined\" error, which now also names @Intercepts as a cause")
    void parameterAnnotationWithNoInterceptsFallsToCannotBeDeterminedError() {
        KekropAnnotationClass plainMarker =
                new KekropAnnotationClassBuilder("com.example.NotAMarker")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();
        KekropPlainClass controller =
                controller(
                        "com.example.UserController2",
                        routeMethod(
                                "get",
                                "org.kekrop.web.Get",
                                "/",
                                primType(SimpleTypeEnum.VOID),
                                interceptorBoundParam(
                                        "user", "com.example.NotAMarker", "com.example.User")));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, plainMarker), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("cannot be determined")
                .hasMessageContaining("@Intercepts");
    }

    // Pins WEB-HANDLER-INTERCEPTORS-2.
    @Test
    @DisplayName(
            "a group parameter this project's own @NotNull also annotates is "
                    + "NOT misidentified as an interceptor marker — the inversion's whole point")
    void notNullAnnotatedGroupParameterIsNotMisidentifiedAsInterceptorMarker() {
        // A real, RESOLVABLE @NotNull declaration, carrying no @Intercepts — proving the fix
        // resolves it
        // structurally and finds no marker, rather than merely proving an unresolvable annotation
        // is
        // harmlessly skipped (a weaker, less direct proof of the same defect).
        KekropAnnotationClass notNullDeclaration =
                new KekropAnnotationClassBuilder("org.jetbrains.annotations.NotNull")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();
        KekropInterface pathGroup =
                groupInterface(
                        "com.example.NotNullIdPath",
                        "org.kekrop.web.PathGroup",
                        method("id", primType(SimpleTypeEnum.LONG)));
        KekropMethodParameter notNullGroupParam =
                new KekropMethodParameterBuilder("path", complexType(pathGroup.getQName()))
                        .withAnnotation(annotation("org.jetbrains.annotations.NotNull"))
                        .build();
        KekropPlainClass controller =
                controller(
                        "com.example.NotNullController",
                        routeMethod(
                                "get",
                                "org.kekrop.web.Get",
                                "/{id}",
                                primType(SimpleTypeEnum.VOID),
                                notNullGroupParam));

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(controller, pathGroup, notNullDeclaration), CapturingLog.discard());

        RouteParameter parameter = table.entries().getFirst().parameters().getFirst();
        assertThat(parameter.source()).isEqualTo(ParameterSource.PATH);
    }

    // Pins WEB-HANDLER-INTERCEPTORS-5.
    @Test
    @DisplayName(
            "ERROR: a parameter's own type disagreeing with the interceptor's produced type fails the build")
    void producedTypeMismatchIsBuildError() {
        KekropAnnotationClass securedMarker =
                markerAnnotationDeclaration(
                        "com.example.Secured2", "com.example.SecuredInterceptor2");
        KekropPlainClass securedInterceptor =
                interceptorClass("com.example.SecuredInterceptor2", "com.example.User");
        KekropPlainClass controller =
                controller(
                        "com.example.UserController3",
                        routeMethod(
                                "get",
                                "org.kekrop.web.Get",
                                "/",
                                primType(SimpleTypeEnum.VOID),
                                interceptorBoundParam(
                                        "user", "com.example.Secured2", STRING_TYPE)));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, securedMarker, securedInterceptor),
                                CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.User")
                .hasMessageContaining(STRING_TYPE);
    }

    // Pins WEB-HANDLER-INTERCEPTORS-7.
    @Test
    @DisplayName("ERROR: a cycle in the declared interceptor ordering fails the build")
    void cycleInDeclaredOrderingIsBuildError() {
        KekropAnnotationClass markerA =
                markerAnnotationDeclaration(
                        "com.example.MarkerA", "com.example.InterceptorA", "com.example.MarkerB");
        KekropAnnotationClass markerB =
                markerAnnotationDeclaration(
                        "com.example.MarkerB", "com.example.InterceptorB", "com.example.MarkerA");
        KekropPlainClass interceptorA =
                interceptorClass("com.example.InterceptorA", "java.lang.Void");
        KekropPlainClass interceptorB =
                interceptorClass("com.example.InterceptorB", "java.lang.Void");
        KekropPlainMethod getMethod =
                routeMethod("get", "org.kekrop.web.Get", "/", primType(SimpleTypeEnum.VOID));
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.CycleController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.MarkerA"))
                        .withAnnotation(annotation("com.example.MarkerB"))
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withMethod(getMethod)
                        .build();

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, markerA, markerB, interceptorA, interceptorB),
                                CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("cycle");
    }

    // Pins WEB-HANDLER-INTERCEPTORS-6.
    @Test
    @DisplayName(
            "the same marker at class level AND on a parameter resolves to ONE interceptor "
                    + "application — \"runs at most once per request\"")
    void classAndParameterMarkerMergeIntoOneApplication() {
        KekropAnnotationClass securedMarker =
                markerAnnotationDeclaration(
                        "com.example.Secured3", "com.example.SecuredInterceptor3");
        KekropPlainClass securedInterceptor =
                interceptorClass("com.example.SecuredInterceptor3", "com.example.User");
        KekropPlainMethod getMethod =
                routeMethod(
                        "get",
                        "org.kekrop.web.Get",
                        "/",
                        primType(SimpleTypeEnum.VOID),
                        interceptorBoundParam("user", "com.example.Secured3", "com.example.User"));
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.MergeController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.Secured3"))
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withMethod(getMethod)
                        .build();

        Map<String, KekropClass<?>> byQName =
                byQNameOf(controller, securedMarker, securedInterceptor);
        List<RouteParameter> parameters =
                RouteTableBuilder.buildParameters(controller, getMethod, byQName::get);
        List<RouteTableBuilder.InterceptorApplication> interceptors =
                RouteTableBuilder.resolveInterceptors(
                        RouteTableBuilder.routeSite(controller, getMethod),
                        controller,
                        getMethod,
                        parameters,
                        byQName::get);

        assertThat(interceptors).hasSize(1);
        assertThat(interceptors.getFirst().markerQName()).isEqualTo("com.example.Secured3");
    }

    // Pins WEB-HANDLER-INTERCEPTORS-7.
    @Test
    @DisplayName(
            "@Intercepts#after() orders interceptors; an entry naming an absent marker is vacuous")
    void interceptorsAreOrderedByDeclaredAfterConstraint() {
        KekropAnnotationClass markerA =
                markerAnnotationDeclaration("com.example.MarkerA2", "com.example.InterceptorA2");
        KekropAnnotationClass markerB =
                markerAnnotationDeclaration(
                        "com.example.MarkerB2",
                        "com.example.InterceptorB2",
                        "com.example.MarkerA2",
                        "com.example.NoSuchMarker");
        KekropPlainClass interceptorA =
                interceptorClass("com.example.InterceptorA2", "java.lang.Void");
        KekropPlainClass interceptorB =
                interceptorClass("com.example.InterceptorB2", "java.lang.Void");
        KekropPlainMethod getMethod =
                routeMethod("get", "org.kekrop.web.Get", "/", primType(SimpleTypeEnum.VOID));
        // Declared B first, A second, on purpose — proves the order comes from @Intercepts#after(),
        // never
        // from the controller's own annotation-declaration order.
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.OrderController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.MarkerB2"))
                        .withAnnotation(annotation("com.example.MarkerA2"))
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withMethod(getMethod)
                        .build();

        Map<String, KekropClass<?>> byQName =
                byQNameOf(controller, markerA, markerB, interceptorA, interceptorB);
        List<RouteParameter> parameters =
                RouteTableBuilder.buildParameters(controller, getMethod, byQName::get);
        List<RouteTableBuilder.InterceptorApplication> interceptors =
                RouteTableBuilder.resolveInterceptors(
                        RouteTableBuilder.routeSite(controller, getMethod),
                        controller,
                        getMethod,
                        parameters,
                        byQName::get);

        assertThat(interceptors)
                .extracting(RouteTableBuilder.InterceptorApplication::markerQName)
                .containsExactly("com.example.MarkerA2", "com.example.MarkerB2");
    }

    // === @ErrorCode build-time validation ======================================

    // Pins WEB-HANDLER-ERRORCODES-2.
    @Test
    @DisplayName(
            "an @ErrorCode value not matching [A-Z][A-Z0-9_]* fails the build, naming the "
                    + "declaring exception class")
    void malformedErrorCodeFailsBuild() {
        KekropPlainClassBuilder exceptionBuilder =
                new KekropPlainClassBuilder("com.example.OddCodeException")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType("java.lang.RuntimeException"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.StatusCode"))
                                        .withParameter("value", primType(SimpleTypeEnum.INT), 400)
                                        .build())
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.ErrorCode"))
                                        .withParameter(
                                                "value",
                                                complexType(STRING_TYPE),
                                                "not-upper-snake")
                                        .build())
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build());
        KekropPlainClass exceptionClass = exceptionBuilder.build();
        KekropComplexType exceptionType = complexType(exceptionClass.getQName());

        KekropPlainMethod method =
                methodBuilder("get", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Get"))
                                        .withParameter("value", complexType(STRING_TYPE), "/odd")
                                        .build())
                        .withThrowable(exceptionType)
                        .build();
        KekropPlainClass controller = controller("com.example.OddCodeController", method);

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, exceptionClass), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.OddCodeException")
                .hasMessageContaining("not-upper-snake");
    }

    // === the fallback walk must terminate cleanly at the JDK boundary ======================

    // Pins WEB-HANDLER-ANCESTRY-1.
    @Test
    @DisplayName(
            "an exception with no @ErrorCode anywhere in its REAL hierarchy — walking "
                    + "through the real org.kekrop.web.KekropWebException/RuntimeException/Exception/Throwable "
                    + "ancestor models (never hand-built stand-ins that stop short of Throwable) — builds "
                    + "cleanly and falls back to the status-derived code, instead of throwing an NPE once the "
                    + "walk reaches java.lang.Throwable (whose own superclass is the implicit, null-encoded "
                    + "Object — the same encoding every direct-Object-subclass model carries)")
    void noErrorCodeInRealHierarchyReachesThrowableWithoutCrashing() throws Exception {
        KekropPlainClass exceptionClass =
                new KekropPlainClassBuilder("com.example.BlockedItemNameException")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType("org.kekrop.web.KekropWebException"))
                        .withAnnotation(
                                new KekropAnnotationBuilder(
                                                complexType("org.kekrop.web.StatusCode"))
                                        .withParameter("value", primType(SimpleTypeEnum.INT), 403)
                                        .build())
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .build();
        KekropComplexType exceptionType = complexType(exceptionClass.getQName());
        KekropPlainMethod method =
                methodBuilder("rename", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Post"))
                                        .withParameter(
                                                "value", complexType(STRING_TYPE), "/items/rename")
                                        .build())
                        .withThrowable(exceptionType)
                        .build();
        KekropPlainClass controller = controller("com.example.ItemController", method);

        List<KekropClass<?>> classes =
                new ArrayList<>(
                        List.of(
                                controller,
                                exceptionClass,
                                realClass(org.kekrop.web.KekropWebException.class),
                                realClass(RuntimeException.class),
                                realClass(Exception.class),
                                realClass(Throwable.class)));

        RouteTable table = RouteTableBuilder.build(classes, CapturingLog.discard());

        RouteEntry entry = table.entries().getFirst();
        assertThat(entry.failureCodes()).contains(403, 500);

        Map<String, KekropClass<?>> byQName = byQNameOf(classes.toArray(new KekropClass<?>[0]));
        assertThat(
                        RouteTableBuilder.resolveErrorCode(
                                exceptionClass.getQName(), byQName::get, new HashSet<>()))
                .as(
                        "no @ErrorCode anywhere up to java.lang.Throwable — the caller falls back to the "
                                + "status-derived code")
                .isNull();
        assertThat(RouteTableBuilder.statusDerivedErrorCode(403)).isEqualTo("FORBIDDEN");
        assertThat(
                        RouteTableBuilder.isSubtypeOf(
                                "java.lang.Throwable",
                                "org.kekrop.web.KekropWebException",
                                byQName::get))
                .as(
                        "java.lang.Throwable's own superclass is Object (implicit) — the walk must terminate "
                                + "cleanly with no match, instead of NPEing")
                .isFalse();
    }

    // === @MaxBodySize build-time resolution/validation ========================

    // Pins WEB-HANDLER-MAXBODYSIZE-1, WEB-HANDLER-FAILURECODES-4.
    @Test
    @DisplayName(
            "a route's own @MaxBodySize resolves into RouteEntry#maxBodySizeBytes(), and "
                    + "a body-binding route's own failure codes now include 413")
    void maxBodySizeResolvesIntoRouteEntryAndFailureCodesIncludeContentTooLarge() {
        KekropPlainMethod route =
                routeMethodWithMaxBodySize(
                        "create",
                        "org.kekrop.web.Post",
                        "/notes",
                        primType(SimpleTypeEnum.VOID),
                        2_000_000L,
                        bodyParam("note", complexType(STRING_TYPE), false));
        KekropPlainClass controller = controller("com.example.NoteController", route);

        RouteTable table = RouteTableBuilder.build(List.of(controller), CapturingLog.discard());

        RouteEntry entry = table.entries().getFirst();
        assertThat(entry.maxBodySizeBytes()).isEqualTo(2_000_000L);
        assertThat(entry.failureCodes()).contains(400, 415, 413);
    }

    // Pins WEB-HANDLER-MAXBODYSIZE-1, WEB-HANDLER-FAILURECODES-4.
    @Test
    @DisplayName(
            "a body-binding route with no @MaxBodySize still gains 413 among its own "
                    + "failure codes (the global cap can always answer it)")
    void bodyRouteWithNoMaxBodySizeStillReachesContentTooLarge() {
        KekropPlainMethod route =
                routeMethod(
                        "create",
                        "org.kekrop.web.Post",
                        "/notes",
                        primType(SimpleTypeEnum.VOID),
                        bodyParam("note", complexType(STRING_TYPE), false));
        KekropPlainClass controller = controller("com.example.PlainNoteController", route);

        RouteTable table = RouteTableBuilder.build(List.of(controller), CapturingLog.discard());

        RouteEntry entry = table.entries().getFirst();
        assertThat(entry.maxBodySizeBytes()).isNull();
        assertThat(entry.failureCodes()).contains(413).doesNotContain(422);
    }

    // Pins WEB-HANDLER-FAILURECODES-4, WEB-HANDLER-BODYVALIDATION-1.
    @Test
    @DisplayName(
            "a JSON DTO or List body adds 422 to the route's failure codes; a scalar body and a multipart "
                    + "body add none")
    void jsonDtoAndListBodiesReach422ButScalarAndMultipartBodiesDoNot() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.SignupDto")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                new KekropClassFieldBuilder()
                                        .withName("name")
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withType(complexType(STRING_TYPE))
                                        .build())
                        .build();
        KekropPlainClass upload = multipartBodyDto("com.example.UploadDto");
        KekropType listOfDto =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(
                                KekropTypeArgumentList.of(
                                        new KekropTypeArgumentBuilder(complexType(dto.getQName()))
                                                .build()))
                        .build();
        KekropPlainMethod dtoRoute =
                routeMethod(
                        "dtoRoute",
                        "org.kekrop.web.Post",
                        "/dto",
                        primType(SimpleTypeEnum.VOID),
                        bodyParam("body", complexType(dto.getQName()), false));
        KekropPlainMethod listRoute =
                routeMethod(
                        "listRoute",
                        "org.kekrop.web.Post",
                        "/list",
                        primType(SimpleTypeEnum.VOID),
                        bodyParam("body", listOfDto, false));
        KekropPlainMethod scalarRoute =
                routeMethod(
                        "scalarRoute",
                        "org.kekrop.web.Post",
                        "/scalar",
                        primType(SimpleTypeEnum.VOID),
                        bodyParam("body", complexType(STRING_TYPE), false));
        KekropPlainMethod multipartRoute =
                routeMethod(
                        "multipartRoute",
                        "org.kekrop.web.Post",
                        "/multipart",
                        primType(SimpleTypeEnum.VOID),
                        bodyParam("body", complexType(upload.getQName()), false));
        KekropPlainClass controller =
                controller(
                        "com.example.BodyCodesController",
                        dtoRoute,
                        listRoute,
                        scalarRoute,
                        multipartRoute);

        RouteTable table =
                RouteTableBuilder.build(List.of(controller, dto, upload), CapturingLog.discard());

        Map<String, RouteEntry> byPath = new java.util.HashMap<>();
        table.entries().forEach(entry -> byPath.put(entry.path(), entry));
        assertThat(byPath.get("/dto").failureCodes()).contains(400, 415, 413, 422);
        assertThat(byPath.get("/list").failureCodes()).contains(422);
        assertThat(byPath.get("/scalar").failureCodes()).doesNotContain(422);
        assertThat(byPath.get("/multipart").failureCodes()).doesNotContain(422);
    }

    // Pins WEB-HANDLER-FAILURECODES-7.
    @Test
    @DisplayName(
            "a JSON-body route and a multipart-body route list 408 among their failure codes; "
                    + "a body-less route does not")
    void bodyRoutesReach408ButABodylessRouteDoesNot() {
        KekropPlainClass dto =
                new KekropPlainClassBuilder("com.example.TimeoutDto")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                new KekropClassFieldBuilder()
                                        .withName("name")
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withType(complexType(STRING_TYPE))
                                        .build())
                        .build();
        KekropPlainClass upload = multipartBodyDto("com.example.TimeoutUploadDto");
        KekropPlainMethod jsonRoute =
                routeMethod(
                        "jsonRoute",
                        "org.kekrop.web.Post",
                        "/json",
                        primType(SimpleTypeEnum.VOID),
                        bodyParam("body", complexType(dto.getQName()), false));
        KekropPlainMethod multipartRoute =
                routeMethod(
                        "multipartRoute",
                        "org.kekrop.web.Post",
                        "/multipart",
                        primType(SimpleTypeEnum.VOID),
                        bodyParam("body", complexType(upload.getQName()), false));
        KekropPlainMethod bodylessRoute =
                routeMethod(
                        "bodylessRoute",
                        "org.kekrop.web.Get",
                        "/bodyless",
                        primType(SimpleTypeEnum.VOID));
        KekropPlainClass controller =
                controller(
                        "com.example.TimeoutCodesController",
                        jsonRoute,
                        multipartRoute,
                        bodylessRoute);

        RouteTable table =
                RouteTableBuilder.build(List.of(controller, dto, upload), CapturingLog.discard());

        Map<String, RouteEntry> byPath = new java.util.HashMap<>();
        table.entries().forEach(entry -> byPath.put(entry.path(), entry));
        assertThat(byPath.get("/json").failureCodes()).contains(408);
        assertThat(byPath.get("/multipart").failureCodes()).contains(408);
        assertThat(byPath.get("/bodyless").failureCodes()).doesNotContain(408);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-FAILURECODES-4.
    @Test
    @DisplayName(
            "a route whose root body DTO, or whose List element DTO, the check skips never lists 422")
    void skippedBodyDtoDoesNotReach422() {
        KekropPlainClass skipped =
                new KekropPlainClassBuilder("com.example.SkippedDto")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.fasterxml.jackson.annotation.JsonTypeInfo"))
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withField(
                                new KekropClassFieldBuilder()
                                        .withName("name")
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withType(complexType(STRING_TYPE))
                                        .build())
                        .build();
        KekropType listOfSkipped =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(
                                KekropTypeArgumentList.of(
                                        new KekropTypeArgumentBuilder(
                                                        complexType(skipped.getQName()))
                                                .build()))
                        .build();
        KekropPlainMethod dtoRoute =
                routeMethod(
                        "dtoRoute",
                        "org.kekrop.web.Post",
                        "/dto",
                        primType(SimpleTypeEnum.VOID),
                        bodyParam("body", complexType(skipped.getQName()), false));
        KekropPlainMethod listRoute =
                routeMethod(
                        "listRoute",
                        "org.kekrop.web.Post",
                        "/list",
                        primType(SimpleTypeEnum.VOID),
                        bodyParam("body", listOfSkipped, false));
        KekropPlainClass controller =
                controller("com.example.SkippedCodesController", dtoRoute, listRoute);

        RouteTable table =
                RouteTableBuilder.build(List.of(controller, skipped), CapturingLog.discard());

        Map<String, RouteEntry> byPath = new java.util.HashMap<>();
        table.entries().forEach(entry -> byPath.put(entry.path(), entry));
        assertThat(byPath.get("/dto").failureCodes()).contains(400, 415, 413).doesNotContain(422);
        assertThat(byPath.get("/list").failureCodes()).contains(400, 415, 413).doesNotContain(422);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-9, WEB-HANDLER-FAILURECODES-4.
    @Test
    @DisplayName(
            "a body DTO with a @JsonCreator constructor beside a no-argument constructor is skipped and never lists 422; "
                    + "a plain DTO with no no-argument constructor and no @JsonCreator is checked and lists 422")
    void jsonCreatorConstructorSkipsTheBodyCheckAndOtherwiseItRuns() {
        KekropPlainClass creator =
                new KekropPlainClassBuilder("com.example.CreatorDto")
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
                        .withField(
                                new KekropClassFieldBuilder()
                                        .withName("name")
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withType(complexType(STRING_TYPE))
                                        .build())
                        .build();
        KekropPlainClass plain =
                new KekropPlainClassBuilder("com.example.ParameterOnlyDto")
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
                        .withField(
                                new KekropClassFieldBuilder()
                                        .withName("name")
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withType(complexType(STRING_TYPE))
                                        .build())
                        .build();
        KekropPlainMethod creatorRoute =
                routeMethod(
                        "creatorRoute",
                        "org.kekrop.web.Post",
                        "/creator",
                        primType(SimpleTypeEnum.VOID),
                        bodyParam("body", complexType(creator.getQName()), false));
        KekropPlainMethod plainRoute =
                routeMethod(
                        "plainRoute",
                        "org.kekrop.web.Post",
                        "/plain",
                        primType(SimpleTypeEnum.VOID),
                        bodyParam("body", complexType(plain.getQName()), false));
        KekropPlainClass controller =
                controller("com.example.CreatorCodesController", creatorRoute, plainRoute);

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(controller, creator, plain), CapturingLog.discard());

        Map<String, RouteEntry> byPath = new java.util.HashMap<>();
        table.entries().forEach(entry -> byPath.put(entry.path(), entry));
        assertThat(byPath.get("/creator").failureCodes())
                .contains(400, 415, 413)
                .doesNotContain(422);
        assertThat(byPath.get("/plain").failureCodes()).contains(422);
    }

    // Pins WEB-HANDLER-MAXBODYSIZE-2.
    @Test
    @DisplayName("ERROR: a non-positive @MaxBodySize value fails the build, naming the method")
    void nonPositiveMaxBodySizeFailsBuild() {
        KekropPlainMethod route =
                routeMethodWithMaxBodySize(
                        "create",
                        "org.kekrop.web.Post",
                        "/notes",
                        primType(SimpleTypeEnum.VOID),
                        0L,
                        bodyParam("note", complexType(STRING_TYPE), false));
        KekropPlainClass controller = controller("com.example.BadCapController", route);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.BadCapController")
                .hasMessageContaining("create")
                .hasMessageContaining("strictly positive");
    }

    // Pins WEB-HANDLER-MAXBODYSIZE-3.
    @Test
    @DisplayName("ERROR: @MaxBodySize on a multipart route fails the build, naming the method")
    void maxBodySizeOnMultipartRouteFailsBuild() {
        KekropPlainClass upload = multipartBodyDto("com.example.Upload");
        KekropPlainMethod route =
                routeMethodWithMaxBodySize(
                        "upload",
                        "org.kekrop.web.Post",
                        "/uploads",
                        primType(SimpleTypeEnum.VOID),
                        2_000_000L,
                        bodyParam("body", complexType(upload.getQName()), false));
        KekropPlainClass controller = controller("com.example.UploadController", route);

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, upload), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.UploadController")
                .hasMessageContaining("upload")
                .hasMessageContaining("multipart");
    }

    // === fact-corpus coverage: rules of docs/kekrop-web-handler no test pinned before ======

    // Pins WEB-HANDLER-ROUTETABLE-9.
    @Test
    @DisplayName(
            "ERROR: a bare Void return without @Nullable fails the build, and is accepted with @Nullable")
    void bareVoidReturnNeedsNullable() {
        KekropPlainMethod withoutNullable =
                methodBuilder("handle", complexType("java.lang.Void"))
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .build();
        KekropPlainMethod withNullable =
                methodBuilder("handle", complexType("java.lang.Void"))
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .withAnnotation(annotation("org.jetbrains.annotations.Nullable"))
                        .build();

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(
                                        controller(
                                                "com.example.BareVoidController", withoutNullable)),
                                CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("java.lang.Void")
                .hasMessageContaining("@Nullable");
        RouteTable table =
                RouteTableBuilder.build(
                        List.of(controller("com.example.BareVoidOkController", withNullable)),
                        CapturingLog.discard());
        assertThat(table.entries().getFirst().failureCodes()).contains(404);
    }

    // Pins WEB-HANDLER-ROUTETABLE-10.
    @Test
    @DisplayName("ERROR: a raw Response (no type argument) fails the build, naming the method")
    void rawResponseWithoutTypeArgumentIsBuildError() {
        KekropPlainMethod method =
                methodBuilder("handle", complexType("org.kekrop.web.Response"))
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .build();
        KekropPlainClass controller = controller("com.example.RawResponseController", method);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("RawResponseController#handle")
                .hasMessageContaining("exactly one type argument");
    }

    // Pins WEB-HANDLER-ROUTETABLE-18.
    @Test
    @DisplayName(
            "ERROR: @ConditionalGet on a @Post route fails the build, naming the controller, the method "
                    + "and the rule")
    void conditionalGetOnAPostRouteIsBuildError() {
        KekropType responseOfString =
                parameterizedType("org.kekrop.web.Response", complexType("java.lang.String"));
        KekropPlainMethod method =
                methodBuilder("handle", responseOfString)
                        .withAnnotation(annotation("org.kekrop.web.Post"))
                        .withAnnotation(annotation("org.kekrop.web.ConditionalGet"))
                        .build();
        KekropPlainClass controller = controller("com.example.ConditionalPostController", method);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("ConditionalPostController#handle")
                .hasMessageContaining("@ConditionalGet")
                .hasMessageContaining("@Get");
    }

    // Pins WEB-HANDLER-ROUTETABLE-18.
    @Test
    @DisplayName(
            "ERROR: @ConditionalGet on a @Get route returning a plain DTO fails the build, naming the "
                    + "controller, the method and the rule")
    void conditionalGetOnAPlainReturnIsBuildError() {
        KekropPlainMethod method =
                methodBuilder("handle", complexType("com.example.Dto"))
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .withAnnotation(annotation("org.kekrop.web.ConditionalGet"))
                        .build();
        KekropPlainClass controller = controller("com.example.ConditionalPlainController", method);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("ConditionalPlainController#handle")
                .hasMessageContaining("@ConditionalGet")
                .hasMessageContaining("Response");
    }

    // Pins WEB-HANDLER-ROUTETABLE-18.
    @Test
    @DisplayName(
            "@ConditionalGet on a @Get route and on a @Head route returning Response<T> builds")
    void conditionalGetOnGetAndHeadResponseRoutesBuilds() {
        KekropType responseOfString =
                parameterizedType("org.kekrop.web.Response", complexType("java.lang.String"));
        for (String verb : List.of("Get", "Head")) {
            KekropPlainMethod method =
                    methodBuilder("handle", responseOfString)
                            .withAnnotation(annotation("org.kekrop.web." + verb))
                            .withAnnotation(annotation("org.kekrop.web.ConditionalGet"))
                            .build();

            RouteTable table =
                    RouteTableBuilder.build(
                            List.of(
                                    controller(
                                            "com.example.ConditionalOk" + verb + "Controller",
                                            method)),
                            CapturingLog.discard());

            assertThat(table.entries()).hasSize(1);
        }
    }

    // Pins WEB-HANDLER-ROUTETABLE-12.
    @Test
    @DisplayName("ERROR: a mandatory @Body fails on every body-less verb, per verb occurrence only")
    void mandatoryBodyFailsOnEveryBodylessVerbButNotOnABodyCarryingAlias() {
        for (String verb : List.of("Get", "Head", "Delete", "Options")) {
            KekropPlainMethod method =
                    methodBuilder("handle", primType(SimpleTypeEnum.VOID))
                            .withAnnotation(annotation("org.kekrop.web." + verb))
                            .withParameter(
                                    bodyParam("payload", complexType("com.example.Dto"), false))
                            .build();
            KekropPlainClass controller =
                    controller("com.example.Bodyless" + verb + "Controller", method);

            assertThatThrownBy(() ->
                            RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                    .as(verb)
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining("body-less verb");
        }
        KekropPlainMethod bodyCarrying =
                methodBuilder("handle", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(annotation("org.kekrop.web.Post"))
                        .withParameter(bodyParam("payload", complexType("com.example.Dto"), false))
                        .build();

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(controller("com.example.PostBodyController", bodyCarrying)),
                        CapturingLog.discard());

        assertThat(table.size()).isEqualTo(1);
    }

    // Pins WEB-HANDLER-ROUTETABLE-12.
    @Test
    @DisplayName(
            "a method aliased under a body-carrying and a body-less verb is rejected for the body-less one only")
    void aliasedBodyMethodIsRejectedForTheBodylessVerbOnly() {
        KekropPlainMethod method =
                methodBuilder("handle", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(annotation("org.kekrop.web.Post"))
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .withParameter(bodyParam("payload", complexType("com.example.Dto"), false))
                        .build();
        KekropPlainClass controller = controller("com.example.AliasedBodyController", method);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("(GET)")
                .hasMessageContaining("body-less verb");
    }

    // Pins WEB-HANDLER-ROUTETABLE-12.
    @Test
    @DisplayName("@Body on HEAD warns even with @Nullable, and on DELETE it does not warn")
    void bodyOnHeadWarnsButOnDeleteDoesNot() {
        KekropPlainMethod head =
                methodBuilder("probe", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(annotation("org.kekrop.web.Head"))
                        .withParameter(bodyParam("payload", complexType("com.example.Dto"), true))
                        .build();
        KekropPlainMethod delete =
                methodBuilder("remove", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(annotation("org.kekrop.web.Delete"))
                        .withParameter(bodyParam("payload", complexType("com.example.Dto"), true))
                        .build();
        CapturingLog headLog = new CapturingLog();
        CapturingLog deleteLog = new CapturingLog();

        RouteTableBuilder.build(
                List.of(controller("com.example.HeadBodyController", head)), headLog);
        RouteTableBuilder.build(
                List.of(controller("com.example.DeleteBodyController", delete)), deleteLog);

        assertThat(headLog.warns)
                .anySatisfy(line -> assertThat(line).contains("@Body").contains("HEAD"));
        assertThat(deleteLog.warns).noneSatisfy(line -> assertThat(line).contains("@Body"));
    }

    // Pins WEB-HANDLER-ROUTETABLE-13.
    @Test
    @DisplayName(
            "every occurrence of a repeated verb annotation is joined to the class-level @Route prefix")
    void repeatedVerbOccurrencesAreJoinedToTheClassPrefix() {
        KekropAnnotation firstGet =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Get"))
                        .withParameter("value", complexType(STRING_TYPE), "/a")
                        .build();
        KekropAnnotation secondGet =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Get"))
                        .withParameter("value", complexType(STRING_TYPE), "/b")
                        .build();
        KekropAnnotationParameter values =
                new KekropAnnotationParameterBuilder()
                        .withValueType(complexType("org.kekrop.web.Get"))
                        .withValue(firstGet)
                        .withValue(secondGet)
                        .build();
        KekropAnnotation container =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Get$List"))
                        .withParameter("value", values)
                        .build();
        KekropPlainMethod method =
                methodBuilder("index", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(container)
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.PrefixedAliasController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Route"))
                                        .withParameter("value", complexType(STRING_TYPE), "/api")
                                        .build())
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withMethod(method)
                        .build();

        RouteTable table = RouteTableBuilder.build(List.of(controller), CapturingLog.discard());

        assertThat(table.entries())
                .extracting(RouteEntry::path)
                .containsExactlyInAnyOrder("/api/a", "/api/b");
    }

    // Pins WEB-HANDLER-BINDING-3.
    @Test
    @DisplayName("ERROR: a group extending a plain interface that is not a group fails the build")
    void groupExtendingANonGroupInterfaceIsBuildError() {
        KekropInterface plainParent =
                new KekropInterfaceBuilder("com.example.NotAGroup")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(method("page", primType(SimpleTypeEnum.INT)))
                        .build();
        KekropInterface child =
                new KekropInterfaceBuilder("com.example.BadChild")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("org.kekrop.web.QueryGroup"))
                        .withInterface(complexType("com.example.NotAGroup"))
                        .build();
        KekropPlainClass controller =
                controller(
                        "com.example.NonGroupParentController",
                        routeMethod(
                                "handle",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("query", child)));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, child, plainParent), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("SAME source");
    }

    // Pins WEB-HANDLER-BINDING-3.
    @Test
    @DisplayName(
            "ERROR: a group extending an interface that cannot be resolved at all fails the build")
    void groupExtendingAnUnresolvableInterfaceIsBuildError() {
        KekropInterface child =
                new KekropInterfaceBuilder("com.example.OrphanChild")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("org.kekrop.web.QueryGroup"))
                        .withInterface(complexType("com.example.Missing"))
                        .build();
        KekropPlainClass controller =
                controller(
                        "com.example.OrphanParentController",
                        routeMethod(
                                "handle",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("query", child)));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(List.of(controller, child), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.Missing")
                .hasMessageContaining("cannot be resolved as a group interface");
    }

    // Pins WEB-HANDLER-BINDING-3.
    @Test
    @DisplayName(
            "a child group redeclaring a parent's method is an ordinary override, not a name conflict")
    void childRedeclaringAParentMethodIsAnOrdinaryOverride() {
        KekropInterface parent =
                groupInterface(
                        "com.example.OverriddenParent",
                        "org.kekrop.web.QueryGroup",
                        method("page", primType(SimpleTypeEnum.INT)));
        KekropInterface child =
                new KekropInterfaceBuilder("com.example.OverridingChild")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("org.kekrop.web.QueryGroup"))
                        .withInterface(complexType("com.example.OverriddenParent"))
                        .withMethod(method("page", primType(SimpleTypeEnum.INT)))
                        .build();
        KekropPlainClass controller =
                controller(
                        "com.example.OverrideController",
                        routeMethod(
                                "handle",
                                "org.kekrop.web.Get",
                                "/x",
                                primType(SimpleTypeEnum.VOID),
                                groupParam("query", child)));

        RouteTable table =
                RouteTableBuilder.build(List.of(controller, child, parent), CapturingLog.discard());

        assertThat(table.entries().getFirst().parameters())
                .extracting(RouteParameter::key)
                .containsExactly("page");
    }

    // Pins WEB-HANDLER-BINDING-4.
    @Test
    @DisplayName(
            "a List member of a @QueryGroup or @HeaderGroup is a List of exactly one accepted type argument,"
                    + " and a List member of a @CookieGroup or @PathGroup still fails the build")
    void listMemberIsAcceptedOnlyForQueryAndHeaderGroups() {
        KekropInterface accepted =
                groupInterface(
                        "com.example.TagsQuery",
                        "org.kekrop.web.QueryGroup",
                        method(
                                "tags",
                                parameterizedType("java.util.List", complexType(STRING_TYPE))));
        KekropInterface rawList =
                groupInterface(
                        "com.example.RawListQuery",
                        "org.kekrop.web.QueryGroup",
                        method("tags", complexType("java.util.List")));
        KekropInterface outsideSet =
                groupInterface(
                        "com.example.ObjectListQuery",
                        "org.kekrop.web.QueryGroup",
                        method(
                                "tags",
                                parameterizedType(
                                        "java.util.List", complexType("java.lang.Object"))));
        KekropInterface rawHeaderList =
                groupInterface(
                        "com.example.RawListHeader",
                        "org.kekrop.web.HeaderGroup",
                        method("tags", complexType("java.util.List")));
        KekropInterface objectHeaderList =
                groupInterface(
                        "com.example.ObjectListHeader",
                        "org.kekrop.web.HeaderGroup",
                        method(
                                "tags",
                                parameterizedType(
                                        "java.util.List", complexType("java.lang.Object"))));

        KekropInterface cookieList =
                groupInterface(
                        "com.example.ListCookie",
                        "org.kekrop.web.CookieGroup",
                        method(
                                "tags",
                                parameterizedType("java.util.List", complexType(STRING_TYPE))));
        KekropInterface pathList =
                groupInterface(
                        "com.example.ListPath",
                        "org.kekrop.web.PathGroup",
                        method(
                                "tags",
                                parameterizedType("java.util.List", complexType(STRING_TYPE))));

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(
                                controller(
                                        "com.example.TagsController",
                                        routeMethod(
                                                "handle",
                                                "org.kekrop.web.Get",
                                                "/x",
                                                primType(SimpleTypeEnum.VOID),
                                                groupParam("query", accepted))),
                                accepted),
                        CapturingLog.discard());

        assertThat(table.entries().getFirst().parameters().getFirst().repeated()).isTrue();
        Map<KekropInterface, String> expectedMessage = new java.util.LinkedHashMap<>();
        expectedMessage.put(rawList, "exactly one type argument");
        expectedMessage.put(outsideSet, "outside the accepted set");
        expectedMessage.put(rawHeaderList, "exactly one type argument");
        expectedMessage.put(objectHeaderList, "outside the accepted set");
        expectedMessage.put(cookieList, "outside the accepted set");
        expectedMessage.put(pathList, "outside the accepted set");
        for (Map.Entry<KekropInterface, String> bad : expectedMessage.entrySet()) {
            KekropPlainClass controller =
                    controller(
                            "com.example.Bad"
                                    + bad.getKey().getQName().substring(12)
                                    + "Controller",
                            routeMethod(
                                    "handle",
                                    "org.kekrop.web.Get",
                                    "/x",
                                    primType(SimpleTypeEnum.VOID),
                                    groupParam("group", bad.getKey())));

            assertThatThrownBy(() ->
                            RouteTableBuilder.build(
                                    List.of(controller, bad.getKey()), CapturingLog.discard()))
                    .as(bad.getKey().getQName())
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining(bad.getValue());
        }
    }

    // Pins WEB-HANDLER-BINDING-4.
    @Test
    @DisplayName(
            "a @HeaderGroup member may be a List of one accepted type argument, String or not, beside a plain String member")
    void headerMemberMayBeAListOfOneAcceptedTypeArgument() {
        KekropInterface languages =
                groupInterface(
                        "com.example.LanguageHeaders",
                        "org.kekrop.web.HeaderGroup",
                        method(
                                "acceptLanguage",
                                parameterizedType("java.util.List", complexType(STRING_TYPE))),
                        method(
                                "xIds",
                                parameterizedType(
                                        "java.util.List", complexType("java.lang.Integer"))),
                        method("xTraceId", complexType(STRING_TYPE)));

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(
                                controller(
                                        "com.example.LanguageController",
                                        routeMethod(
                                                "handle",
                                                "org.kekrop.web.Get",
                                                "/x",
                                                primType(SimpleTypeEnum.VOID),
                                                groupParam("headers", languages))),
                                languages),
                        CapturingLog.discard());

        assertThat(table.entries().getFirst().parameters())
                .extracting(RouteParameter::source, RouteParameter::key)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(
                                ParameterSource.HEADER, "Accept-Language"),
                        org.assertj.core.groups.Tuple.tuple(ParameterSource.HEADER, "X-Ids"),
                        org.assertj.core.groups.Tuple.tuple(ParameterSource.HEADER, "X-Trace-Id"));
    }

    // Pins WEB-HANDLER-BINDING-2.
    @Test
    @DisplayName(
            "ERROR: a @ClientIp parameter of any type but String fails the build, naming parameter and type")
    void clientIpOnANonStringParameterIsBuildError() {
        KekropMethodParameter longIp =
                new KekropMethodParameterBuilder("ip", complexType("java.lang.Long"))
                        .withAnnotation(annotation("org.kekrop.web.ClientIp"))
                        .build();
        KekropMethodParameter stringIp =
                new KekropMethodParameterBuilder("ip", complexType(STRING_TYPE))
                        .withAnnotation(annotation("org.kekrop.web.ClientIp"))
                        .build();

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(
                                        controller(
                                                "com.example.BadIpController",
                                                routeMethod(
                                                        "handle",
                                                        "org.kekrop.web.Get",
                                                        "/x",
                                                        primType(SimpleTypeEnum.VOID),
                                                        longIp))),
                                CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("'ip'")
                .hasMessageContaining("java.lang.Long");
        RouteTable table =
                RouteTableBuilder.build(
                        List.of(
                                controller(
                                        "com.example.OkIpController",
                                        routeMethod(
                                                "handle",
                                                "org.kekrop.web.Get",
                                                "/x",
                                                primType(SimpleTypeEnum.VOID),
                                                stringIp))),
                        CapturingLog.discard());
        assertThat(table.entries().getFirst().parameters().getFirst().source())
                .isEqualTo(ParameterSource.CLIENT_IP);
    }

    // Pins WEB-HANDLER-BINDING-8.
    @Test
    @DisplayName(
            "deriveKey keeps a path, query and cookie member name and Kebab-Cases a header member name")
    void deriveKeyKebabCasesOnlyHeaderMembers() {
        assertThat(RouteTableBuilder.deriveKey("xRequestId", ParameterSource.HEADER))
                .isEqualTo("X-Request-Id");
        assertThat(RouteTableBuilder.deriveKey("authorization", ParameterSource.HEADER))
                .isEqualTo("Authorization");
        assertThat(RouteTableBuilder.deriveKey("pageSize", ParameterSource.QUERY))
                .isEqualTo("pageSize");
        assertThat(RouteTableBuilder.deriveKey("sessionId", ParameterSource.COOKIE))
                .isEqualTo("sessionId");
        assertThat(RouteTableBuilder.deriveKey("userId", ParameterSource.PATH)).isEqualTo("userId");
    }

    // Pins WEB-HANDLER-FAILURECODES-1.
    @Test
    @DisplayName("a route with no parameters and no throws clause reaches exactly 500")
    void routeWithNoParametersAndNoThrowsReachesOnly500() {
        KekropPlainClass controller =
                controller(
                        "com.example.PlainController",
                        routeMethod(
                                "handle", "org.kekrop.web.Get", "/x", complexType(STRING_TYPE)));

        RouteTable table = RouteTableBuilder.build(List.of(controller), CapturingLog.discard());

        assertThat(table.entries().getFirst().failureCodes()).containsExactly(500);
    }

    // Pins WEB-HANDLER-FAILURECODES-5.
    @Test
    @DisplayName(
            "a declared throwable contributes the status of the closest @StatusCode up its superclass chain")
    void declaredThrowableContributesTheClosestStatusUpItsSuperclassChain() {
        KekropPlainClass grandParent =
                statusCodeClass("com.example.GrandParentException", 400, null);
        KekropPlainClass parent =
                statusCodeClass(
                        "com.example.ParentException", 409, "com.example.GrandParentException");
        KekropPlainClass child =
                statusCodeClass("com.example.ChildException", -1, "com.example.ParentException");
        KekropPlainMethod method =
                methodBuilder("handle", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .withThrowable(complexType("com.example.ChildException"))
                        .build();
        KekropPlainClass controller = controller("com.example.ChainController", method);

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(controller, child, parent, grandParent), CapturingLog.discard());

        assertThat(table.entries().getFirst().failureCodes()).containsExactly(409, 500);
    }

    // Pins WEB-HANDLER-FAILURECODES-5, WEB-HANDLER-ANCESTRY-1.
    @Test
    @DisplayName(
            "a route with a throwable chain that carries no @StatusCode anywhere still builds, reaching 500 only")
    void throwableChainWithoutStatusCodeReaches500Only() {
        KekropPlainClass lone =
                statusCodeClass("com.example.LoneException", -1, "java.lang.RuntimeException");
        KekropPlainMethod method =
                methodBuilder("handle", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .withThrowable(complexType("com.example.LoneException"))
                        .build();

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(controller("com.example.LoneController", method), lone),
                        CapturingLog.discard());

        assertThat(table.entries().getFirst().failureCodes()).containsExactly(500);
    }

    // Pins WEB-HANDLER-MAXBODYSIZE-3.
    @Test
    @DisplayName("@MaxBodySize on a route with no @Body builds and resolves its value")
    void maxBodySizeOnARouteWithNoBodyIsAccepted() {
        KekropPlainMethod route =
                routeMethodWithMaxBodySize(
                        "ping",
                        "org.kekrop.web.Post",
                        "/ping",
                        primType(SimpleTypeEnum.VOID),
                        4096L);
        KekropPlainClass controller = controller("com.example.NoBodyCapController", route);

        RouteTable table = RouteTableBuilder.build(List.of(controller), CapturingLog.discard());

        assertThat(table.entries().getFirst().maxBodySizeBytes()).isEqualTo(4096L);
    }

    // Pins WEB-HANDLER-INTERCEPTORS-1.
    @Test
    @DisplayName("ERROR: @Intercepts naming a class that is not resolvable fails the build")
    void interceptsNamingAnUnresolvableClassIsBuildError() {
        KekropAnnotationClass marker =
                markerAnnotationDeclaration("com.example.GhostMarker", "com.example.Ghost");
        KekropPlainClass controller =
                controller(
                        "com.example.GhostController",
                        routeMethod(
                                "get",
                                "org.kekrop.web.Get",
                                "/",
                                primType(SimpleTypeEnum.VOID),
                                interceptorBoundParam(
                                        "user", "com.example.GhostMarker", "com.example.User")));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, marker), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.Ghost")
                .hasMessageContaining("cannot be resolved as a concrete Interceptor");
    }

    // Pins WEB-HANDLER-INTERCEPTORS-1.
    @Test
    @DisplayName("ERROR: @Intercepts without a value fails the build")
    void interceptsWithoutAValueIsBuildError() {
        KekropAnnotationClass marker =
                new KekropAnnotationClassBuilder("com.example.ValuelessMarker")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("org.kekrop.web.Intercepts"))
                        .build();
        KekropPlainClass controller =
                controller(
                        "com.example.ValuelessController",
                        routeMethod(
                                "get",
                                "org.kekrop.web.Get",
                                "/",
                                primType(SimpleTypeEnum.VOID),
                                interceptorBoundParam(
                                        "user",
                                        "com.example.ValuelessMarker",
                                        "com.example.User")));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, marker), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("declares no interceptor");
    }

    // Pins WEB-HANDLER-INTERCEPTORS-1.
    @Test
    @DisplayName("ERROR: an interceptor without exactly one method named before fails the build")
    void interceptorWithoutExactlyOneBeforeMethodIsBuildError() {
        KekropAnnotationClass noBeforeMarker =
                markerAnnotationDeclaration(
                        "com.example.NoBeforeMarker", "com.example.NoBeforeInterceptor");
        KekropPlainClass noBefore =
                new KekropPlainClassBuilder("com.example.NoBeforeInterceptor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .build();
        KekropAnnotationClass twoBeforeMarker =
                markerAnnotationDeclaration(
                        "com.example.TwoBeforeMarker", "com.example.TwoBeforeInterceptor");
        KekropPlainClass twoBefore =
                new KekropPlainClassBuilder("com.example.TwoBeforeInterceptor")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withMethod(method("before", complexType("com.example.User")))
                        .withMethod(
                                new KekropPlainMethodBuilder("before")
                                        .withReturnType(complexType("com.example.User"))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .withParameter(
                                                plainParam("extra", complexType(STRING_TYPE)))
                                        .build())
                        .build();

        for (String marker : List.of("NoBefore", "TwoBefore")) {
            KekropPlainClass controller =
                    controller(
                            "com.example." + marker + "Controller",
                            routeMethod(
                                    "get",
                                    "org.kekrop.web.Get",
                                    "/",
                                    primType(SimpleTypeEnum.VOID),
                                    interceptorBoundParam(
                                            "user",
                                            "com.example." + marker + "Marker",
                                            "com.example.User")));

            assertThatThrownBy(() ->
                            RouteTableBuilder.build(
                                    List.of(
                                            controller,
                                            noBeforeMarker,
                                            noBefore,
                                            twoBeforeMarker,
                                            twoBefore),
                                    CapturingLog.discard()))
                    .as(marker)
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining("exactly one method named 'before'");
        }
    }

    // Pins WEB-HANDLER-INTERCEPTORS-4.
    @Test
    @DisplayName(
            "a class-level or method-level annotation carrying no @Intercepts is not an interceptor usage, never an error")
    void classAndMethodAnnotationsWithoutInterceptsAreNotInterceptorUsages() {
        KekropAnnotationClass plainAnnotation =
                new KekropAnnotationClassBuilder("com.example.JustAnAnnotation")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();
        KekropPlainMethod method =
                methodBuilder("get", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(annotation("org.kekrop.web.Get"))
                        .withAnnotation(annotation("com.example.JustAnAnnotation"))
                        .withAnnotation(annotation("com.example.NotResolvableAnnotation"))
                        .build();
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.AnnotatedController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.JustAnAnnotation"))
                        .withAnnotation(annotation("com.example.NotResolvableAnnotation"))
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withMethod(method)
                        .build();
        Map<String, KekropClass<?>> byQName = byQNameOf(controller, plainAnnotation);

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(controller, plainAnnotation), CapturingLog.discard());
        List<RouteTableBuilder.InterceptorApplication> interceptors =
                RouteTableBuilder.resolveInterceptors(
                        RouteTableBuilder.routeSite(controller, method),
                        controller,
                        method,
                        List.of(),
                        byQName::get);

        assertThat(table.size()).isEqualTo(1);
        assertThat(interceptors).isEmpty();
    }

    // Pins WEB-HANDLER-INTERCEPTORS-4.
    @Test
    @DisplayName(
            "a class-level marker alone applies its interceptor to the route (class placement)")
    void classLevelMarkerAloneAppliesItsInterceptor() {
        KekropAnnotationClass securedMarker =
                markerAnnotationDeclaration(
                        "com.example.Secured4", "com.example.SecuredInterceptor4");
        KekropPlainClass securedInterceptor =
                interceptorClass("com.example.SecuredInterceptor4", "java.lang.Void");
        KekropPlainMethod getMethod =
                routeMethod("get", "org.kekrop.web.Get", "/", primType(SimpleTypeEnum.VOID));
        KekropPlainClass controller =
                new KekropPlainClassBuilder("com.example.ClassMarkerController")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("com.example.Secured4"))
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withMethod(getMethod)
                        .build();
        Map<String, KekropClass<?>> byQName =
                byQNameOf(controller, securedMarker, securedInterceptor);

        List<RouteTableBuilder.InterceptorApplication> interceptors =
                RouteTableBuilder.resolveInterceptors(
                        RouteTableBuilder.routeSite(controller, getMethod),
                        controller,
                        getMethod,
                        List.of(),
                        byQName::get);

        assertThat(interceptors)
                .extracting(RouteTableBuilder.InterceptorApplication::markerQName)
                .containsExactly("com.example.Secured4");
    }

    // Pins WEB-HANDLER-ERRORCODES-3.
    @Test
    @DisplayName(
            "the status-derived error code is INTERNAL_ERROR for any 5xx, the reason phrase when known, else HTTP_<status>")
    void statusDerivedErrorCodeFollowsTheThreeStepFallback() {
        assertThat(RouteTableBuilder.statusDerivedErrorCode(500)).isEqualTo("INTERNAL_ERROR");
        assertThat(RouteTableBuilder.statusDerivedErrorCode(503)).isEqualTo("INTERNAL_ERROR");
        assertThat(RouteTableBuilder.statusDerivedErrorCode(599)).isEqualTo("INTERNAL_ERROR");
        assertThat(RouteTableBuilder.statusDerivedErrorCode(403)).isEqualTo("FORBIDDEN");
        assertThat(RouteTableBuilder.statusDerivedErrorCode(409)).isEqualTo("CONFLICT");
        assertThat(RouteTableBuilder.statusDerivedErrorCode(418)).isEqualTo("HTTP_418");
        assertThat(RouteTableBuilder.statusDerivedErrorCode(299)).isEqualTo("HTTP_299");
    }

    /** A class annotated {@code @StatusCode(status)} (none when {@code status < 0}) extending {@code superQName}. */
    @NotNull
    private static KekropPlainClass statusCodeClass(
            @NotNull String qName, int status, @Nullable String superQName) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build());
        if (superQName != null) {
            builder.withSuperClass(complexType(superQName));
        }
        if (status >= 0) {
            builder.withAnnotation(
                    new KekropAnnotationBuilder(complexType("org.kekrop.web.StatusCode"))
                            .withParameter("value", primType(SimpleTypeEnum.INT), status)
                            .build());
        }
        return builder.build();
    }

    // === @Idempotent build-time checks (WEB-HANDLER-IDEMPOTENT-*)
    // ===================================

    private static final String IDEMPOTENT = "org.kekrop.web.Idempotent";
    private static final String IDEMPOTENCY_SCOPE = "org.kekrop.web.IdempotencyScope";

    /** {@code @Idempotent} with its defaults. */
    @NotNull
    private static KekropAnnotation idempotent() {
        return annotation(IDEMPOTENT);
    }

    /** {@code @Idempotent(keep = ...)}. */
    @NotNull
    private static KekropAnnotation idempotentKeeping(@NotNull String keep) {
        return new KekropAnnotationBuilder(complexType(IDEMPOTENT))
                .withParameter("keep", complexType(STRING_TYPE), keep)
                .build();
    }

    /** {@code @Idempotent(required = ...)}. */
    @NotNull
    private static KekropAnnotation idempotentRequired(boolean required) {
        return new KekropAnnotationBuilder(complexType(IDEMPOTENT))
                .withParameter("required", primType(SimpleTypeEnum.BOOLEAN), required)
                .build();
    }

    /** {@code @Idempotent(requestFingerprint = ...)}. */
    @NotNull
    private static KekropAnnotation idempotentFingerprint(boolean requestFingerprint) {
        return new KekropAnnotationBuilder(complexType(IDEMPOTENT))
                .withParameter(
                        "requestFingerprint", primType(SimpleTypeEnum.BOOLEAN), requestFingerprint)
                .build();
    }

    /** A static route method carrying the given verb annotations (all on {@code path}) and {@code extra}. */
    @NotNull
    private static KekropPlainMethod idempotentRoute(
            @NotNull String name,
            @NotNull KekropType returnType,
            @NotNull List<String> verbQNames,
            @NotNull String path,
            @NotNull List<KekropAnnotation> extra,
            @NotNull KekropMethodParameter... parameters) {
        KekropPlainMethodBuilder builder = methodBuilder(name, returnType);
        for (String verb : verbQNames) {
            builder.withAnnotation(
                    new KekropAnnotationBuilder(complexType(verb))
                            .withParameter("value", complexType(STRING_TYPE), path)
                            .build());
        }
        for (KekropAnnotation annotation : extra) {
            builder.withAnnotation(annotation);
        }
        for (KekropMethodParameter parameter : parameters) {
            builder.withParameter(parameter);
        }
        return builder.build();
    }

    /** {@code @Post("/orders") @Idempotent... void create()}. */
    @NotNull
    private static KekropPlainMethod idempotentPost(@NotNull KekropAnnotation idempotent) {
        return idempotentRoute(
                "create",
                primType(SimpleTypeEnum.VOID),
                List.of("org.kekrop.web.Post"),
                "/orders",
                List.of(idempotent));
    }

    /** A plain class implementing {@code IdempotencyScope} directly. */
    @NotNull
    private static KekropPlainClass scopeValueClass(@NotNull String qName) {
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withOwnClass(dummyOwner())
                                .build())
                .withInterface(complexType(IDEMPOTENCY_SCOPE))
                .build();
    }

    /** A plain class with no relation to {@code IdempotencyScope}. */
    @NotNull
    private static KekropPlainClass plainValueClass(@NotNull String qName) {
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withOwnClass(dummyOwner())
                                .build())
                .build();
    }

    /** A controller whose type carries the given marker annotations beside the given methods. */
    @NotNull
    private static KekropPlainClass markedController(
            @NotNull String qName,
            @NotNull List<String> markerQNames,
            @NotNull KekropPlainMethod... methods) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build());
        for (String marker : markerQNames) {
            builder.withAnnotation(annotation(marker));
        }
        for (KekropPlainMethod method : methods) {
            builder.withMethod(method);
        }
        return builder.build();
    }

    // Pins WEB-HANDLER-IDEMPOTENT-1.
    @Test
    @DisplayName(
            "ERROR: @Idempotent on a @Get route fails the build, naming the controller and the method")
    void idempotentOnAGetRouteFailsTheBuild() {
        KekropPlainMethod route =
                idempotentRoute(
                        "fetch",
                        primType(SimpleTypeEnum.VOID),
                        List.of("org.kekrop.web.Get"),
                        "/orders",
                        List.of(idempotent()));
        KekropPlainClass controller = controller("com.example.OrderController", route);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.OrderController")
                .hasMessageContaining("fetch")
                .hasMessageContaining("@Idempotent")
                .hasMessageContaining("@Post")
                .hasMessageContaining("@Put")
                .hasMessageContaining("@Patch");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-1.
    @Test
    @DisplayName(
            "ERROR: @Idempotent on a @Delete and @Head route fails the build too, the message naming @Post, @Put and @Patch")
    void idempotentOnOtherVerbsFailsTheBuild() {
        for (String verb : List.of("org.kekrop.web.Delete", "org.kekrop.web.Head")) {
            KekropPlainMethod route =
                    idempotentRoute(
                            "other",
                            primType(SimpleTypeEnum.VOID),
                            List.of(verb),
                            "/orders",
                            List.of(idempotent()));
            KekropPlainClass controller = controller("com.example.OtherVerbController", route);

            assertThatThrownBy(() ->
                            RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                    .as("@Idempotent on " + verb)
                    .isInstanceOf(RouteTableException.class)
                    .hasMessageContaining("com.example.OtherVerbController")
                    .hasMessageContaining("other")
                    .hasMessageContaining("@Post")
                    .hasMessageContaining("@Put")
                    .hasMessageContaining("@Patch");
        }
    }

    // Pins WEB-HANDLER-IDEMPOTENT-1.
    @Test
    @DisplayName("ERROR: @Idempotent on a method with no verb annotation fails the build")
    void idempotentOnAMethodWithNoVerbFailsTheBuild() {
        KekropPlainMethod notARoute =
                methodBuilder("helper", primType(SimpleTypeEnum.VOID))
                        .withAnnotation(idempotent())
                        .build();
        KekropPlainClass controller = controller("com.example.HelperController", notARoute);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.HelperController")
                .hasMessageContaining("helper");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-1.
    @Test
    @DisplayName("ERROR: a method carrying @Post and @Get fails because of its @Get occurrence")
    void idempotentOnAPostAndGetMethodFailsBecauseOfTheGet() {
        KekropPlainMethod route =
                idempotentRoute(
                        "both",
                        primType(SimpleTypeEnum.VOID),
                        List.of("org.kekrop.web.Post", "org.kekrop.web.Get"),
                        "/orders",
                        List.of(idempotent()));
        KekropPlainClass controller = controller("com.example.BothController", route);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.BothController")
                .hasMessageContaining("both");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-1.
    @Test
    @DisplayName("@Idempotent on a @Post and on a @Patch route builds")
    void idempotentOnPostAndPatchBuilds() {
        KekropPlainClass post =
                controller(
                        "com.example.PostController",
                        idempotentRoute(
                                "create",
                                primType(SimpleTypeEnum.VOID),
                                List.of("org.kekrop.web.Post"),
                                "/orders",
                                List.of(idempotent())));
        KekropPlainClass patch =
                controller(
                        "com.example.PatchController",
                        idempotentRoute(
                                "change",
                                primType(SimpleTypeEnum.VOID),
                                List.of("org.kekrop.web.Patch"),
                                "/orders",
                                List.of(idempotent())));

        RouteTable postTable = RouteTableBuilder.build(List.of(post), CapturingLog.discard());
        RouteTable patchTable = RouteTableBuilder.build(List.of(patch), CapturingLog.discard());

        assertThat(postTable.size()).isEqualTo(1);
        assertThat(postTable.entries().getFirst().verb()).isEqualTo(HttpVerb.POST);
        assertThat(patchTable.size()).isEqualTo(1);
        assertThat(patchTable.entries().getFirst().verb()).isEqualTo(HttpVerb.PATCH);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-1.
    @Test
    @DisplayName("@Idempotent on a @Put route builds into a PUT entry")
    void idempotentOnPutBuilds() {
        KekropPlainClass put =
                controller(
                        "com.example.PutController",
                        idempotentRoute(
                                "replace",
                                primType(SimpleTypeEnum.VOID),
                                List.of("org.kekrop.web.Put"),
                                "/orders",
                                List.of(idempotent())));

        RouteTable table = RouteTableBuilder.build(List.of(put), CapturingLog.discard());

        assertThat(table.size()).isEqualTo(1);
        assertThat(table.entries().getFirst().verb()).isEqualTo(HttpVerb.PUT);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-1.
    @Test
    @DisplayName(
            "ERROR: a method carrying @Put and @Delete fails because of its @Delete occurrence")
    void idempotentOnAPutAndDeleteMethodFailsBecauseOfTheDelete() {
        KekropPlainMethod route =
                idempotentRoute(
                        "both",
                        primType(SimpleTypeEnum.VOID),
                        List.of("org.kekrop.web.Put", "org.kekrop.web.Delete"),
                        "/orders",
                        List.of(idempotent()));
        KekropPlainClass controller = controller("com.example.PutDeleteController", route);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.PutDeleteController")
                .hasMessageContaining("both")
                .hasMessageContaining("@Put");
    }

    private void assertKeepRefused(@NotNull String keep) {
        KekropPlainClass controller =
                controller("com.example.KeepController", idempotentPost(idempotentKeeping(keep)));

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .as("keep = " + keep)
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.KeepController")
                .hasMessageContaining("create")
                .hasMessageContaining(keep);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-2.
    @Test
    @DisplayName(
            "ERROR: a keep that does not parse fails the build, naming controller, method and the value")
    void anUnparseableKeepFailsTheBuild() {
        assertKeepRefused("garbage");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-2.
    @Test
    @DisplayName("ERROR: a calendar keep with months or years (P1M, P1Y) fails the build")
    void aMonthOrYearKeepFailsTheBuild() {
        assertKeepRefused("P1M");
        assertKeepRefused("P1Y");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-2.
    @Test
    @DisplayName("ERROR: a zero or negative keep fails the build")
    void aZeroOrNegativeKeepFailsTheBuild() {
        assertKeepRefused("PT0S");
        assertKeepRefused("-PT1H");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-2.
    @Test
    @DisplayName("ERROR: a keep below one millisecond fails the build")
    void aSubMillisecondKeepFailsTheBuild() {
        assertKeepRefused("PT0.0005S");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-2.
    @Test
    @DisplayName("ERROR: a keep longer than the store accepts fails the build")
    void aKeepLongerThanTheStoreAcceptsFailsTheBuild() {
        assertKeepRefused("P200000000000D");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-2.
    @Test
    @DisplayName("PT24H, P365D, a one-millisecond keep and an absent keep all build")
    void validAndAbsentKeepBuild() {
        for (KekropAnnotation annotation :
                List.of(
                        idempotentKeeping("PT24H"),
                        idempotentKeeping("P365D"),
                        idempotentKeeping("PT0.001S"),
                        idempotentKeeping("PT90M"),
                        idempotent())) {
            KekropPlainClass controller =
                    controller("com.example.GoodKeepController", idempotentPost(annotation));

            RouteTable table = RouteTableBuilder.build(List.of(controller), CapturingLog.discard());

            assertThat(table.size()).isEqualTo(1);
        }
    }

    // Pins WEB-HANDLER-IDEMPOTENT-13.
    @Test
    @DisplayName(
            "ERROR: an @Idempotent route with a multipart @Body fails the build, saying no multipart body is taken")
    void idempotentWithAMultipartBodyFailsTheBuild() {
        KekropPlainClass upload = multipartBodyDto("com.example.Upload");
        KekropPlainMethod route =
                idempotentRoute(
                        "upload",
                        primType(SimpleTypeEnum.VOID),
                        List.of("org.kekrop.web.Post"),
                        "/uploads",
                        List.of(idempotent()),
                        bodyParam("body", complexType(upload.getQName()), false));
        KekropPlainClass controller = controller("com.example.UploadController", route);

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, upload), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.UploadController")
                .hasMessageContaining("upload")
                .hasMessageContaining("multipart");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-13.
    @Test
    @DisplayName("an @Idempotent route with a JSON @Body, and one with no body, build")
    void idempotentWithAJsonBodyOrNoBodyBuilds() {
        KekropPlainClass note = plainValueClass("com.example.Note");
        KekropPlainMethod withBody =
                idempotentRoute(
                        "create",
                        primType(SimpleTypeEnum.VOID),
                        List.of("org.kekrop.web.Post"),
                        "/notes",
                        List.of(idempotent()),
                        bodyParam("body", complexType(note.getQName()), false));

        RouteTable withBodyTable =
                RouteTableBuilder.build(
                        List.of(controller("com.example.NoteController", withBody), note),
                        CapturingLog.discard());
        RouteTable noBodyTable =
                RouteTableBuilder.build(
                        List.of(
                                controller(
                                        "com.example.PingController",
                                        idempotentPost(idempotent()))),
                        CapturingLog.discard());

        assertThat(withBodyTable.size()).isEqualTo(1);
        assertThat(noBodyTable.size()).isEqualTo(1);
    }

    /** An interceptor whose {@code before(...)} binds {@code body} as its {@code @Body}. */
    @NotNull
    private static KekropPlainClass bodyBindingInterceptor(
            @NotNull String qName,
            @NotNull String producedTypeQName,
            @NotNull KekropMethodParameter body) {
        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(complexType(producedTypeQName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withParameter(body)
                        .build();
        KekropComplexType interceptorInterfaceType =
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
                .withInterface(interceptorInterfaceType)
                .withMethod(beforeMethod)
                .build();
    }

    // Pins WEB-HANDLER-IDEMPOTENT-13.
    @Test
    @DisplayName(
            "ERROR: an @Idempotent route whose interceptor binds a multipart @Body fails the build, naming the interceptor")
    void idempotentWithAMultipartBodyInAnInterceptorFailsTheBuild() {
        KekropPlainClass upload = multipartBodyDto("com.example.InterceptorUpload");
        KekropAnnotationClass marker =
                markerAnnotationDeclaration(
                        "com.example.Uploading", "com.example.UploadInterceptor");
        KekropPlainClass interceptor =
                bodyBindingInterceptor(
                        "com.example.UploadInterceptor",
                        "java.lang.Void",
                        bodyParam("upload", complexType(upload.getQName()), false));
        KekropPlainClass controller =
                markedController(
                        "com.example.UploadingController",
                        List.of("com.example.Uploading"),
                        idempotentPost(idempotent()));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, marker, interceptor, upload),
                                CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.UploadingController")
                .hasMessageContaining("create")
                .hasMessageContaining("com.example.UploadInterceptor")
                .hasMessageContaining("multipart");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-13.
    @Test
    @DisplayName("an @Idempotent route whose interceptor binds a JSON @Body builds")
    void idempotentWithAJsonBodyInAnInterceptorBuilds() {
        KekropPlainClass note = plainValueClass("com.example.InterceptorNote");
        KekropAnnotationClass marker =
                markerAnnotationDeclaration("com.example.Noting", "com.example.NoteInterceptor");
        KekropPlainClass interceptor =
                bodyBindingInterceptor(
                        "com.example.NoteInterceptor",
                        "java.lang.Void",
                        bodyParam("note", complexType(note.getQName()), false));
        KekropPlainClass controller =
                markedController(
                        "com.example.NotingController",
                        List.of("com.example.Noting"),
                        idempotentPost(idempotent()));

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(controller, marker, interceptor, note), CapturingLog.discard());

        assertThat(table.size()).isEqualTo(1);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-13, WEB-HANDLER-IDEMPOTENT-16.
    @Test
    @DisplayName(
            "ERROR: an @Idempotent route written with requestFingerprint = true and a multipart @Body fails "
                    + "the build as with the default")
    void explicitTrueFingerprintWithAMultipartBodyFailsTheBuild() {
        KekropPlainClass upload = multipartBodyDto("com.example.ExplicitUpload");
        KekropPlainMethod route =
                idempotentRoute(
                        "upload",
                        primType(SimpleTypeEnum.VOID),
                        List.of("org.kekrop.web.Post"),
                        "/uploads",
                        List.of(idempotentFingerprint(true)),
                        bodyParam("body", complexType(upload.getQName()), false));
        KekropPlainClass controller = controller("com.example.ExplicitUploadController", route);

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, upload), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.ExplicitUploadController")
                .hasMessageContaining("upload")
                .hasMessageContaining("multipart");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-13, WEB-HANDLER-IDEMPOTENT-17.
    @Test
    @DisplayName(
            "an @Idempotent route with requestFingerprint = false and a multipart @Body builds")
    void noFingerprintWithAMultipartBodyBuilds() {
        KekropPlainClass upload = multipartBodyDto("com.example.OffUpload");
        KekropPlainMethod route =
                idempotentRoute(
                        "upload",
                        primType(SimpleTypeEnum.VOID),
                        List.of("org.kekrop.web.Post"),
                        "/uploads",
                        List.of(idempotentFingerprint(false)),
                        bodyParam("body", complexType(upload.getQName()), false));
        KekropPlainClass controller = controller("com.example.OffUploadController", route);

        RouteTable table =
                RouteTableBuilder.build(List.of(controller, upload), CapturingLog.discard());

        assertThat(table.size()).isEqualTo(1);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-13, WEB-HANDLER-IDEMPOTENT-17.
    @Test
    @DisplayName(
            "an @Idempotent route with requestFingerprint = false whose interceptor binds a multipart @Body builds")
    void noFingerprintWithAMultipartBodyInAnInterceptorBuilds() {
        KekropPlainClass upload = multipartBodyDto("com.example.OffInterceptorUpload");
        KekropAnnotationClass marker =
                markerAnnotationDeclaration(
                        "com.example.OffUploading", "com.example.OffUploadInterceptor");
        KekropPlainClass interceptor =
                bodyBindingInterceptor(
                        "com.example.OffUploadInterceptor",
                        "java.lang.Void",
                        bodyParam("upload", complexType(upload.getQName()), false));
        KekropPlainClass controller =
                markedController(
                        "com.example.OffUploadingController",
                        List.of("com.example.OffUploading"),
                        idempotentPost(idempotentFingerprint(false)));

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(controller, marker, interceptor, upload), CapturingLog.discard());

        assertThat(table.size()).isEqualTo(1);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-13, WEB-HANDLER-IDEMPOTENT-16.
    @Test
    @DisplayName(
            "ERROR: an @Idempotent route with the fingerprint written as true whose interceptor binds a "
                    + "multipart @Body still fails the build, naming the interceptor")
    void explicitTrueFingerprintWithAMultipartBodyInAnInterceptorFailsTheBuild() {
        KekropPlainClass upload = multipartBodyDto("com.example.ExplicitInterceptorUpload");
        KekropAnnotationClass marker =
                markerAnnotationDeclaration(
                        "com.example.ExplicitUploading", "com.example.ExplicitUploadInterceptor");
        KekropPlainClass interceptor =
                bodyBindingInterceptor(
                        "com.example.ExplicitUploadInterceptor",
                        "java.lang.Void",
                        bodyParam("upload", complexType(upload.getQName()), false));
        KekropPlainClass controller =
                markedController(
                        "com.example.ExplicitUploadingController",
                        List.of("com.example.ExplicitUploading"),
                        idempotentPost(idempotentFingerprint(true)));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(controller, marker, interceptor, upload),
                                CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.ExplicitUploadInterceptor")
                .hasMessageContaining("multipart");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-14, WEB-HANDLER-IDEMPOTENT-16.
    @Test
    @DisplayName(
            "ERROR: an @Idempotent route returning DownloadFile fails the build with requestFingerprint = false too")
    void noFingerprintReturningADownloadFileStillFailsTheBuild() {
        KekropPlainMethod route =
                idempotentRoute(
                        "export",
                        complexType("org.kekrop.web.DownloadFile"),
                        List.of("org.kekrop.web.Post"),
                        "/exports",
                        List.of(idempotentFingerprint(false)));
        KekropPlainClass controller = controller("com.example.OffExportController", route);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.OffExportController")
                .hasMessageContaining("export")
                .hasMessageContaining("download");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-14.
    @Test
    @DisplayName(
            "ERROR: an @Idempotent route returning DownloadFile fails the build, saying a stream cannot be stored")
    void idempotentReturningADownloadFileFailsTheBuild() {
        KekropPlainMethod route =
                idempotentRoute(
                        "export",
                        complexType("org.kekrop.web.DownloadFile"),
                        List.of("org.kekrop.web.Post"),
                        "/exports",
                        List.of(idempotent()));
        KekropPlainClass controller = controller("com.example.ExportController", route);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.ExportController")
                .hasMessageContaining("export")
                .hasMessageContaining("download");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-14.
    @Test
    @DisplayName("ERROR: an @Idempotent route returning Response<DownloadFile> fails the build too")
    void idempotentReturningAResponseOfDownloadFileFailsTheBuild() {
        KekropPlainMethod route =
                idempotentRoute(
                        "export",
                        parameterizedType(
                                "org.kekrop.web.Response",
                                complexType("org.kekrop.web.DownloadFile")),
                        List.of("org.kekrop.web.Post"),
                        "/exports",
                        List.of(idempotent()));
        KekropPlainClass controller = controller("com.example.WrappedExportController", route);

        assertThatThrownBy(
                        () -> RouteTableBuilder.build(List.of(controller), CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.WrappedExportController")
                .hasMessageContaining("export")
                .hasMessageContaining("download");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-14.
    @Test
    @DisplayName("a non-idempotent route returning DownloadFile is unaffected")
    void aNonIdempotentDownloadStillBuilds() {
        KekropPlainMethod route =
                routeMethod(
                        "export",
                        "org.kekrop.web.Post",
                        "/exports",
                        complexType("org.kekrop.web.DownloadFile"));

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(controller("com.example.PlainExportController", route)),
                        CapturingLog.discard());

        assertThat(table.size()).isEqualTo(1);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-4.
    @Test
    @DisplayName(
            "an interceptor producing an IdempotencyScope builds whether its marker sits on a parameter or on the class")
    void aScopeProducingInterceptorBuildsInEveryPlacement() {
        KekropAnnotationClass marker =
                markerAnnotationDeclaration(
                        "com.example.Authenticated", "com.example.CallerInterceptor");
        KekropPlainClass interceptor =
                interceptorClass("com.example.CallerInterceptor", "com.example.Caller");
        KekropPlainClass caller = scopeValueClass("com.example.Caller");
        KekropPlainMethod withParameter =
                idempotentRoute(
                        "create",
                        primType(SimpleTypeEnum.VOID),
                        List.of("org.kekrop.web.Post"),
                        "/orders",
                        List.of(idempotent()),
                        interceptorBoundParam(
                                "caller", "com.example.Authenticated", "com.example.Caller"));
        KekropPlainClass onClass =
                markedController(
                        "com.example.OnClassController",
                        List.of("com.example.Authenticated"),
                        idempotentPost(idempotent()));

        RouteTable parameterTable =
                RouteTableBuilder.build(
                        List.of(
                                controller("com.example.OnParameterController", withParameter),
                                marker,
                                interceptor,
                                caller),
                        CapturingLog.discard());
        RouteTable classTable =
                RouteTableBuilder.build(
                        List.of(onClass, marker, interceptor, caller), CapturingLog.discard());

        assertThat(parameterTable.size()).isEqualTo(1);
        assertThat(classTable.size()).isEqualTo(1);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-4.
    @Test
    @DisplayName(
            "a produced type reaching IdempotencyScope only through a superclass counts as scope-producing: "
                    + "beside a second such interceptor the build fails")
    void aScopeReachedThroughASuperclassCounts() {
        KekropAnnotationClass userMarker =
                markerAnnotationDeclaration("com.example.AsUser", "com.example.UserInterceptor");
        KekropAnnotationClass tenantMarker =
                markerAnnotationDeclaration(
                        "com.example.AsTenant", "com.example.TenantInterceptor");
        KekropPlainClass userInterceptor =
                interceptorClass("com.example.UserInterceptor", "com.example.AdminUser");
        KekropPlainClass tenantInterceptor =
                interceptorClass("com.example.TenantInterceptor", "com.example.Tenant");
        KekropPlainClass baseUser = scopeValueClass("com.example.BaseUser");
        KekropPlainClass adminUser =
                new KekropPlainClassBuilder("com.example.AdminUser")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withOwnClass(dummyOwner())
                                        .build())
                        .withSuperClass(complexType("com.example.BaseUser"))
                        .build();
        KekropPlainClass tenant = scopeValueClass("com.example.Tenant");
        KekropPlainClass controller =
                markedController(
                        "com.example.TwoScopesController",
                        List.of("com.example.AsUser", "com.example.AsTenant"),
                        idempotentPost(idempotent()));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(
                                        controller,
                                        userMarker,
                                        tenantMarker,
                                        userInterceptor,
                                        tenantInterceptor,
                                        baseUser,
                                        adminUser,
                                        tenant),
                                CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.TwoScopesController")
                .hasMessageContaining("create");
    }

    // Pins WEB-HANDLER-IDEMPOTENT-4.
    @Test
    @DisplayName(
            "ERROR: two interceptors of one route whose produced types both implement IdempotencyScope fail "
                    + "the build, naming both")
    void twoScopeProducingInterceptorsFailTheBuild() {
        KekropAnnotationClass userMarker =
                markerAnnotationDeclaration("com.example.AsUser", "com.example.UserInterceptor");
        KekropAnnotationClass tenantMarker =
                markerAnnotationDeclaration(
                        "com.example.AsTenant", "com.example.TenantInterceptor");
        KekropPlainClass userInterceptor =
                interceptorClass("com.example.UserInterceptor", "com.example.User");
        KekropPlainClass tenantInterceptor =
                interceptorClass("com.example.TenantInterceptor", "com.example.Tenant");
        KekropPlainClass user = scopeValueClass("com.example.User");
        KekropPlainClass tenant = scopeValueClass("com.example.Tenant");
        KekropPlainClass controller =
                markedController(
                        "com.example.TwoScopesController",
                        List.of("com.example.AsUser", "com.example.AsTenant"),
                        idempotentPost(idempotent()));

        assertThatThrownBy(() ->
                        RouteTableBuilder.build(
                                List.of(
                                        controller,
                                        userMarker,
                                        tenantMarker,
                                        userInterceptor,
                                        tenantInterceptor,
                                        user,
                                        tenant),
                                CapturingLog.discard()))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("com.example.TwoScopesController")
                .hasMessageContaining("create")
                .satisfies(failure -> {
                    String message = String.valueOf(failure.getMessage());
                    assertThat(message)
                            .matches(m ->
                                    m.contains("com.example.UserInterceptor")
                                            || m.contains("com.example.AsUser")
                                            || m.contains("com.example.User"));
                    assertThat(message)
                            .matches(m ->
                                    m.contains("com.example.TenantInterceptor")
                                            || m.contains("com.example.AsTenant")
                                            || m.contains("com.example.Tenant"));
                });
    }

    // Pins WEB-HANDLER-IDEMPOTENT-4.
    @Test
    @DisplayName("one scope-producing interceptor beside another that produces a plain type builds")
    void oneScopeProducingInterceptorBesideAPlainOneBuilds() {
        KekropAnnotationClass userMarker =
                markerAnnotationDeclaration("com.example.AsUser", "com.example.UserInterceptor");
        KekropAnnotationClass auditMarker =
                markerAnnotationDeclaration("com.example.Audited", "com.example.AuditInterceptor");
        KekropPlainClass userInterceptor =
                interceptorClass("com.example.UserInterceptor", "com.example.User");
        KekropPlainClass auditInterceptor =
                interceptorClass("com.example.AuditInterceptor", "com.example.Audit");
        KekropPlainClass user = scopeValueClass("com.example.User");
        KekropPlainClass audit = plainValueClass("com.example.Audit");
        KekropPlainClass controller =
                markedController(
                        "com.example.OneScopeController",
                        List.of("com.example.AsUser", "com.example.Audited"),
                        idempotentPost(idempotent()));

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(
                                controller,
                                userMarker,
                                auditMarker,
                                userInterceptor,
                                auditInterceptor,
                                user,
                                audit),
                        CapturingLog.discard());

        assertThat(table.size()).isEqualTo(1);
    }

    // Pins WEB-HANDLER-IDEMPOTENT-4.
    @Test
    @DisplayName("two scope-producing interceptors on a route that is not idempotent are no error")
    void twoScopeProducingInterceptorsOnANonIdempotentRouteBuild() {
        KekropAnnotationClass userMarker =
                markerAnnotationDeclaration("com.example.AsUser", "com.example.UserInterceptor");
        KekropAnnotationClass tenantMarker =
                markerAnnotationDeclaration(
                        "com.example.AsTenant", "com.example.TenantInterceptor");
        KekropPlainClass userInterceptor =
                interceptorClass("com.example.UserInterceptor", "com.example.User");
        KekropPlainClass tenantInterceptor =
                interceptorClass("com.example.TenantInterceptor", "com.example.Tenant");
        KekropPlainClass user = scopeValueClass("com.example.User");
        KekropPlainClass tenant = scopeValueClass("com.example.Tenant");
        KekropPlainClass controller =
                markedController(
                        "com.example.PlainTwoController",
                        List.of("com.example.AsUser", "com.example.AsTenant"),
                        routeMethod(
                                "create",
                                "org.kekrop.web.Post",
                                "/orders",
                                primType(SimpleTypeEnum.VOID)));

        RouteTable table =
                RouteTableBuilder.build(
                        List.of(
                                controller,
                                userMarker,
                                tenantMarker,
                                userInterceptor,
                                tenantInterceptor,
                                user,
                                tenant),
                        CapturingLog.discard());

        assertThat(table.size()).isEqualTo(1);
    }

    // Pins WEB-HANDLER-FAILURECODES-10.
    @Test
    @DisplayName(
            "an @Idempotent route can answer 400, 409, 422 and 500; the same route without it adds none of the three")
    void anIdempotentRouteAddsTheIdempotencyFailureCodes() {
        KekropPlainClass idempotentController =
                controller("com.example.CodesController", idempotentPost(idempotent()));
        KekropPlainClass plainController =
                controller(
                        "com.example.PlainCodesController",
                        routeMethod(
                                "create",
                                "org.kekrop.web.Post",
                                "/orders",
                                primType(SimpleTypeEnum.VOID)));

        RouteEntry idempotentEntry =
                RouteTableBuilder.build(List.of(idempotentController), CapturingLog.discard())
                        .entries()
                        .getFirst();
        RouteEntry plainEntry =
                RouteTableBuilder.build(List.of(plainController), CapturingLog.discard())
                        .entries()
                        .getFirst();

        assertThat(idempotentEntry.failureCodes()).contains(400, 409, 422, 500);
        assertThat(plainEntry.failureCodes()).contains(500).doesNotContain(400, 409, 422);
    }

    // Pins WEB-HANDLER-FAILURECODES-10.
    @Test
    @DisplayName(
            "with required = false an @Idempotent route still can answer 400: a malformed key is refused")
    void anOptionalKeyRouteStillCanAnswer400() {
        KekropPlainClass controller =
                controller(
                        "com.example.OptionalKeyController",
                        idempotentPost(idempotentRequired(false)));

        RouteEntry entry =
                RouteTableBuilder.build(List.of(controller), CapturingLog.discard())
                        .entries()
                        .getFirst();

        assertThat(entry.failureCodes()).contains(400, 409, 422, 500);
    }

    // Pins WEB-HANDLER-FAILURECODES-10, WEB-HANDLER-IDEMPOTENT-16.
    @Test
    @DisplayName(
            "with requestFingerprint = false an @Idempotent route can answer 400, 409 and 500 but not 422")
    void aNoFingerprintRouteHasNoKeyReusedStatus() {
        KekropPlainClass controller =
                controller(
                        "com.example.NoFingerprintCodesController",
                        idempotentPost(idempotentFingerprint(false)));

        RouteEntry entry =
                RouteTableBuilder.build(List.of(controller), CapturingLog.discard())
                        .entries()
                        .getFirst();

        assertThat(entry.failureCodes()).contains(400, 409, 500).doesNotContain(422);
    }

    // Pins WEB-HANDLER-FAILURECODES-10, WEB-HANDLER-IDEMPOTENT-16.
    @Test
    @DisplayName(
            "with requestFingerprint = true written out an @Idempotent route has the failure codes of the default")
    void anExplicitTrueFingerprintRouteHasTheDefaultCodes() {
        KekropPlainClass controller =
                controller(
                        "com.example.ExplicitTrueCodesController",
                        idempotentPost(idempotentFingerprint(true)));

        RouteEntry entry =
                RouteTableBuilder.build(List.of(controller), CapturingLog.discard())
                        .entries()
                        .getFirst();

        assertThat(entry.failureCodes()).contains(400, 409, 422, 500);
    }

    // === fixtures
    // ======================================================================================

    @NotNull
    private static KekropPlainClass controller(
            @NotNull String qName, @NotNull KekropPlainMethod... methods) {
        // Real compiled bytecode always carries at least the compiler-synthesized public no-arg
        // constructor (a class is never truly constructor-less on the wire) — added explicitly here
        // since a hand-built model fixture has no compiler to synthesize one, unlike
        // controllerWithNoNoArgConstructorIsBuildError's own deliberately constructor-narrowed
        // fixture.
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

    @NotNull
    private static KekropInterface groupInterface(
            @NotNull String qName,
            @NotNull String markerAnnotationQName,
            @NotNull KekropPlainMethod... methods) {
        KekropInterfaceBuilder builder =
                new KekropInterfaceBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation(markerAnnotationQName));
        for (KekropPlainMethod method : methods) {
            builder.withMethod(method);
        }
        return builder.build();
    }

    @NotNull
    private static KekropPlainMethod method(@NotNull String name, @NotNull KekropType returnType) {
        return methodBuilder(name, returnType).build();
    }

    /**
     * Shared method-fixture builder — {@code static} unconditionally (WEB-HANDLER-ROUTETABLE-5: a controller
     * is a routing table, never instantiated, so every real handler method is static). This file never writes
     * a fixture to real bytecode (a model-level oracle only, {@link RouteTableBuilder}'s own class
     * Javadoc), so marking a group-interface member fixture {@code static} too, alongside a controller
     * route method, costs nothing: neither shape is ever compiled or verified here, and {@link
     * RouteTableBuilder#checkHandlerMethodIsStatic} is never even reached for a group member (it fires
     * only on a method a verb annotation was found on).
     */
    @NotNull
    private static KekropPlainMethodBuilder methodBuilder(
            @NotNull String name, @NotNull KekropType returnType) {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(returnType)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withOwnClass(dummyOwner());
    }

    @NotNull
    private static KekropPlainMethod routeMethod(
            @NotNull String name,
            @NotNull String verbAnnotationQName,
            @NotNull String path,
            @NotNull KekropType returnType,
            @NotNull KekropMethodParameter... parameters) {
        KekropAnnotation verb =
                new KekropAnnotationBuilder(complexType(verbAnnotationQName))
                        .withParameter("value", complexType(STRING_TYPE), path)
                        .build();
        KekropPlainMethodBuilder builder = methodBuilder(name, returnType).withAnnotation(verb);
        for (KekropMethodParameter parameter : parameters) {
            builder.withParameter(parameter);
        }
        return builder.build();
    }

    /** {@link #routeMethod}, plus a {@code @MaxBodySize(maxBodySizeBytes)} annotation. */
    @NotNull
    private static KekropPlainMethod routeMethodWithMaxBodySize(
            @NotNull String name,
            @NotNull String verbAnnotationQName,
            @NotNull String path,
            @NotNull KekropType returnType,
            long maxBodySizeBytes,
            @NotNull KekropMethodParameter... parameters) {
        KekropAnnotation verb =
                new KekropAnnotationBuilder(complexType(verbAnnotationQName))
                        .withParameter("value", complexType(STRING_TYPE), path)
                        .build();
        KekropPlainMethodBuilder builder =
                methodBuilder(name, returnType)
                        .withAnnotation(verb)
                        .withAnnotation(maxBodySizeAnnotation(maxBodySizeBytes));
        for (KekropMethodParameter parameter : parameters) {
            builder.withParameter(parameter);
        }
        return builder.build();
    }

    @NotNull
    private static KekropAnnotation maxBodySizeAnnotation(long value) {
        return new KekropAnnotationBuilder(complexType("org.kekrop.web.MaxBodySize"))
                .withParameter("value", primType(SimpleTypeEnum.LONG), value)
                .build();
    }

    /** A minimal multipart {@code @Body} DTO: a no-arg constructor, one non-static field of
     * type {@code org.kekrop.web.UploadedFile} — the exact shape {@code OpenApiFragmentGenerator
     * #isMultipart} recognizes. */
    @NotNull
    private static KekropPlainClass multipartBodyDto(@NotNull String qName) {
        KekropClassField fileField =
                new KekropClassFieldBuilder()
                        .withName("file")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withType(complexType("org.kekrop.web.UploadedFile"))
                        .build();
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withOwnClass(dummyOwner())
                                .build())
                .withField(fileField)
                .build();
    }

    @NotNull
    private static KekropMethodParameter groupParam(
            @NotNull String name, @NotNull KekropInterface groupInterface) {
        return new KekropMethodParameterBuilder(name, complexType(groupInterface.getQName()))
                .build();
    }

    @NotNull
    private static KekropMethodParameter plainParam(
            @NotNull String name, @NotNull KekropType type) {
        return new KekropMethodParameterBuilder(name, type).build();
    }

    @NotNull
    private static KekropMethodParameter bodyParam(
            @NotNull String name, @NotNull KekropType type, boolean nullable) {
        KekropMethodParameterBuilder builder =
                new KekropMethodParameterBuilder(name, type)
                        .withAnnotation(annotation("org.kekrop.web.Body"));
        if (nullable) {
            builder.withAnnotation(annotation("org.jetbrains.annotations.Nullable"));
        }
        return builder.build();
    }

    @NotNull
    private static KekropAnnotation annotation(@NotNull String qName) {
        return new KekropAnnotationBuilder(complexType(qName)).build();
    }

    // === interceptor fixtures ==============================================================

    /**
     * A marker annotation's own declaration, carrying {@code @Intercepts(<interceptorQName>.class,
     * after = {<afterMarkerQNames>...})} — the fixture shape every interceptor test above resolves via
     * {@link RouteTableBuilder}'s own {@code resolver}.
     */
    @NotNull
    private static KekropAnnotationClass markerAnnotationDeclaration(
            @NotNull String markerQName,
            @NotNull String interceptorQName,
            @NotNull String... afterMarkerQNames) {
        KekropAnnotationBuilder interceptsBuilder =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Intercepts"))
                        .withParameter(
                                "value",
                                complexType("java.lang.Class"),
                                complexType(interceptorQName));
        if (afterMarkerQNames.length > 0) {
            KekropAnnotationParameterBuilder afterBuilder =
                    new KekropAnnotationParameterBuilder(complexType("java.lang.Class"));
            for (String after : afterMarkerQNames) {
                afterBuilder.withValue(complexType(after));
            }
            interceptsBuilder.withParameter("after", afterBuilder.build());
        }
        return new KekropAnnotationClassBuilder(markerQName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withAnnotation(interceptsBuilder.build())
                .build();
    }

    /**
     * A concrete {@code Interceptor<producedTypeQName>} implementation, declaring exactly one
     * {@code before()} method (no parameters — this file's own tests never exercise a group/body-bound
     * {@code before()}, which {@code DispatcherGeneratorTest} covers at the bytecode level instead).
     */
    @NotNull
    private static KekropPlainClass interceptorClass(
            @NotNull String qName, @NotNull String producedTypeQName) {
        KekropPlainMethod beforeMethod =
                new KekropPlainMethodBuilder("before")
                        .withReturnType(complexType(producedTypeQName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .build();
        KekropComplexType interceptorInterfaceType =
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
                .withInterface(interceptorInterfaceType)
                .withMethod(beforeMethod)
                .build();
    }

    /** A route parameter carrying {@code markerQName} as its own interceptor marker annotation. */
    @NotNull
    private static KekropMethodParameter interceptorBoundParam(
            @NotNull String name, @NotNull String markerQName, @NotNull String producedTypeQName) {
        return new KekropMethodParameterBuilder(name, complexType(producedTypeQName))
                .withAnnotation(annotation(markerQName))
                .build();
    }

    @NotNull
    private static Map<String, KekropClass<?>> byQNameOf(@NotNull KekropClass<?>... classes) {
        Map<String, KekropClass<?>> byQName = new HashMap<>();
        for (KekropClass<?> clazz : classes) {
            byQName.put(clazz.getQName(), clazz);
        }
        return byQName;
    }

    /**
     * Reads {@code type}'s OWN already-compiled {@code .class} bytes off this test's own classpath —
     * a JDK class (e.g. {@code java.lang.Throwable}) included, since the JDK's own {@code .class}
     * resources are ordinary classpath resources too — and returns the model the real engine would
     * build for it (the whole point is a JDK ancestor's genuine "implicit Object superclass"
     * encoding, which no hand-built fixture can honestly stand in for).
     */
    @NotNull
    private static KekropClass<?> realClass(@NotNull Class<?> type) throws java.io.IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        byte[] bytes;
        try (InputStream in =
                RouteTableBuilderTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            bytes = in.readAllBytes();
        }
        return new BytecodeMapper().read(bytes);
    }

    @NotNull
    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @NotNull
    private static KekropType parameterizedType(
            @NotNull String qName, @NotNull KekropType argument) {
        KekropTypeArgument typeArgument = new KekropTypeArgumentBuilder(argument).build();
        return new KekropComplexTypeBuilder()
                .withQName(qName)
                .withArgumentList(KekropTypeArgumentList.of(typeArgument))
                .build();
    }

    @NotNull
    private static KekropType primType(@NotNull SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    /** A throwaway owning class required by several builders; never asserted on. */
    @NotNull
    private static KekropClass<?> dummyOwner() {
        return new KekropPlainClassBuilder("com.example.Owner").build();
    }

    /** Records every {@code info}/{@code warn} line for assertion. */
    private static final class CapturingLog implements EngineLog {

        @NotNull final List<String> infos = new ArrayList<>();
        @NotNull final List<String> warns = new ArrayList<>();

        @NotNull
        static CapturingLog discard() {
            return new CapturingLog();
        }

        @Override
        public void info(@NotNull String message) {
            infos.add(message);
        }

        @Override
        public void warn(@NotNull String message) {
            warns.add(message);
        }
    }
}
