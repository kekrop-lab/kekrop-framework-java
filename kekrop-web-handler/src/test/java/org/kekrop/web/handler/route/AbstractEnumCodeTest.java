package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.WriteOptions;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.ClasspathExternalCallResolver;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.enum_.code.Code;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.enum_.KekropEnumBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstantBuilder;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.web.handler.route.fixture.BlankCodeSkill;
import org.kekrop.web.handler.route.fixture.Color;
import org.kekrop.web.handler.route.fixture.DuplicateCodeSkill;
import org.kekrop.web.handler.route.fixture.ShadowCodeSkill;
import org.kekrop.web.handler.route.fixture.Skill;

/**
 * The enum-code oracle of {@code kekrop-web-handler}: the code of an enum constant (its {@code @Code} value,
 * else its Java name) drives the OpenAPI and AsyncAPI {@code enum} lists, the {@code @Example} and
 * {@code @Query(def)} checks and the generated parameter binding, and a blank or duplicate code fails the
 * build. Every behaviour runs for an enum model of this build (hand-built) and for the same enum read as a
 * compile-classpath neighbour (real javac bytecode through {@code BytecodeMapper}); generated binding bytes
 * are verified with {@code BytecodeAssertions} before they are loaded.
 */
abstract class AbstractEnumCodeTest {

    private static final String STRING_QNAME = "java.lang.String";
    private static final String CODE_QNAME = "org.kekrop.enum_.code.Code";
    private static final String CODES_JSON =
            "\"enum\":[\"sleightOfHand\",\"skill.athletics\",\"PERCEPTION\"]";
    private static final String ALLOWED = "allowed=[sleightOfHand, skill.athletics, PERCEPTION]";

    /** Where the enum model comes from: a type of this build, or a neighbour read from compiled bytes. */
    enum Origin {
        BUILD,
        NEIGHBOUR
    }

    /** The origin this concrete suite runs every behaviour for. */
    @NotNull
    abstract Origin origin();

    // === documents: OpenAPI and AsyncAPI
    // =================================================================

    // Pins WEB-HANDLER-ENUMCODE-1, WEB-HANDLER-ENUMCODE-3, WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName(
            "an OpenAPI DTO field of an enum lists the codes in declaration order, never the Java names")
    void openApiDtoFieldListsCodes() {
        KekropEnum skill = enumModel(origin(), Skill.class);
        KekropPlainClass dto = dtoWith("com.example.SkillDto", "skill", skill.getQName(), null);
        KekropPlainClass controller =
                controller(
                        "com.example.SkillController",
                        routeMethod(
                                "get",
                                "org.kekrop.web.Get",
                                "/skill",
                                complexType(dto.getQName())));

        FakeContext ctx = new FakeContext(controller, dto, skill);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        String fragment = ctx.compactFragment();
        assertThat(fragment).contains(CODES_JSON);
        assertThat(fragment).doesNotContain("SLEIGHT_OF_HAND").doesNotContain("\"ATHLETICS\"");
    }

    // Pins WEB-HANDLER-ENUMCODE-1, WEB-HANDLER-ENUMCODE-3, WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName("an OpenAPI query parameter of an enum lists the codes in declaration order")
    void openApiQueryParameterListsCodes() {
        KekropEnum skill = enumModel(origin(), Skill.class);
        KekropInterface group =
                queryGroup(
                        "com.example.SkillQuery",
                        member("skill", complexType(skill.getQName()), null));
        KekropPlainClass controller =
                controller(
                        "com.example.SkillQueryController",
                        routeMethod(
                                "list",
                                "org.kekrop.web.Get",
                                "",
                                voidType(),
                                groupParam("skill", group.getQName())));

        FakeContext ctx = new FakeContext(controller, group, skill);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        String fragment = ctx.compactFragment();
        assertThat(fragment).contains(CODES_JSON);
        assertThat(fragment).doesNotContain("SLEIGHT_OF_HAND").doesNotContain("\"ATHLETICS\"");
    }

    // Pins WEB-HANDLER-ENUMCODE-1, WEB-HANDLER-ENUMCODE-3, WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName(
            "an AsyncAPI socket message with an enum field lists the codes in declaration order")
    void asyncApiMessageListsCodes() {
        KekropEnum skill = enumModel(origin(), Skill.class);
        KekropPlainClass message =
                dtoWith("com.example.PickMessage", "skill", skill.getQName(), null);
        KekropPlainClass socket = socketWithMessage("com.example.PickSocket", message);

        FakeContext ctx = new FakeContext(socket, message, skill);
        SocketAsyncApiGenerator.generate(ctx);

        String fragment = ctx.compactFragment();
        assertThat(fragment).contains(CODES_JSON);
        assertThat(fragment).doesNotContain("SLEIGHT_OF_HAND").doesNotContain("\"ATHLETICS\"");
    }

    // Pins WEB-HANDLER-ENUMCODE-3.
    @Test
    @DisplayName(
            "an enum without @Code gives the byte-identical OpenAPI fragment it gave before codes existed")
    void plainEnumOpenApiFragmentIsUnchanged() throws Exception {
        KekropEnum color = readModel(Color.class);
        KekropPlainClass dto = dtoWith("com.example.ColorDto", "color", color.getQName(), null);
        KekropInterface group =
                queryGroup(
                        "com.example.ColorQuery",
                        member("shade", complexType(color.getQName()), "RED"));
        KekropPlainClass controller =
                controller(
                        "com.example.ColorController",
                        routeMethod(
                                "get",
                                "org.kekrop.web.Get",
                                "/color",
                                complexType(dto.getQName()),
                                groupParam("shade", group.getQName())));

        FakeContext ctx = new FakeContext(controller, dto, group, color);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(ctx.rawFragment()).isEqualTo(golden("enum-plain-openapi-fragment.json"));
    }

    // Pins WEB-HANDLER-ENUMCODE-3.
    @Test
    @DisplayName(
            "an enum without @Code gives the byte-identical AsyncAPI fragment it gave before codes existed")
    void plainEnumAsyncApiFragmentIsUnchanged() throws Exception {
        KekropEnum color = readModel(Color.class);
        KekropPlainClass message =
                dtoWith("com.example.ColorMessage", "color", color.getQName(), null);
        KekropPlainClass socket = socketWithMessage("com.example.ColorSocket", message);

        FakeContext ctx = new FakeContext(socket, message, color);
        SocketAsyncApiGenerator.generate(ctx);

        assertThat(ctx.rawFragment()).isEqualTo(golden("enum-plain-asyncapi-fragment.json"));
    }

    // === @Example
    // ========================================================================================

    // Pins WEB-HANDLER-OPENAPI-4, WEB-HANDLER-ENUMCODE-1.
    @Test
    @DisplayName("@Example(\"sleightOfHand\") on an enum field passes and is the specimen value")
    void exampleWithACodePasses() {
        FakeContext ctx = openApiWithExample(origin(), Skill.class, "sleightOfHand");

        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(ctx.compactFragment()).contains("\"skill\":\"sleightOfHand\"");
    }

    // Pins WEB-HANDLER-OPENAPI-4, WEB-HANDLER-ENUMCODE-1.
    @Test
    @DisplayName("@Example of a dotted code and of an unannotated constant's name passes")
    void exampleWithOtherCodesPasses() {
        FakeContext dotted = openApiWithExample(origin(), Skill.class, "skill.athletics");
        FakeContext plain = openApiWithExample(origin(), Skill.class, "PERCEPTION");

        OpenApiFragmentGenerator.generate(dotted, HttpVerb.GET);
        OpenApiFragmentGenerator.generate(plain, HttpVerb.GET);

        assertThat(dotted.compactFragment()).contains("\"skill\":\"skill.athletics\"");
        assertThat(plain.compactFragment()).contains("\"skill\":\"PERCEPTION\"");
    }

    // Pins WEB-HANDLER-OPENAPI-4, WEB-HANDLER-ENUMCODE-1.
    @Test
    @DisplayName(
            "@Example(\"SLEIGHT_OF_HAND\"), the Java name of a constant whose code differs, fails the build")
    void exampleWithTheJavaNameOfACodedConstantFails() {
        FakeContext ctx = openApiWithExample(origin(), Skill.class, "SLEIGHT_OF_HAND");

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("SLEIGHT_OF_HAND");
    }

    // Pins WEB-HANDLER-OPENAPI-4, WEB-HANDLER-ENUMCODE-1.
    @Test
    @DisplayName(
            "@Example(\"ATHLETICS\"), the Java name of the constant coded skill.athletics, fails the build")
    void exampleWithTheJavaNameOfADottedConstantFails() {
        FakeContext ctx = openApiWithExample(origin(), Skill.class, "ATHLETICS");

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("ATHLETICS");
    }

    // === @Query(def)
    // =====================================================================================

    // Pins WEB-HANDLER-GROUPS-8, WEB-HANDLER-GROUPS-9, WEB-HANDLER-ENUMCODE-1.
    @Test
    @DisplayName(
            "an OpenAPI query parameter with @Query(def=\"sleightOfHand\") documents that default")
    void openApiQueryDefaultByCodePasses() {
        KekropEnum skill = enumModel(origin(), Skill.class);
        KekropInterface group =
                queryGroup(
                        "com.example.SkillDefaultQuery",
                        member("skill", complexType(skill.getQName()), "sleightOfHand"));
        KekropPlainClass controller =
                controller(
                        "com.example.SkillDefaultController",
                        routeMethod(
                                "list",
                                "org.kekrop.web.Get",
                                "",
                                voidType(),
                                groupParam("skill", group.getQName())));

        FakeContext ctx = new FakeContext(controller, group, skill);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET);

        assertThat(ctx.compactFragment()).contains("\"default\":\"sleightOfHand\"");
    }

    // Pins WEB-HANDLER-GROUPS-8, WEB-HANDLER-ENUMCODE-1.
    @Test
    @DisplayName(
            "the compiled-in default of @Query(def=\"sleightOfHand\") is the constant with that code, "
                    + "and @Query(def=\"skill.athletics\") the one coded so")
    void queryDefaultResolvesToTheConstantWithThatCode(@TempDir Path dir) throws Exception {
        KekropEnum skill = enumModel(origin(), Skill.class);
        Class<?> byName =
                generateLoad(
                        dir,
                        "com.example.DefaultAQuery",
                        skill,
                        member("skill", complexType(skill.getQName()), "sleightOfHand"));
        Class<?> dotted =
                generateLoad(
                        dir,
                        "com.example.DefaultBQuery",
                        skill,
                        member("skill", complexType(skill.getQName()), "skill.athletics"));

        assertThat(invoke(newInstance(byName, Map.of()), "skill").toString())
                .isEqualTo("SLEIGHT_OF_HAND");
        assertThat(invoke(newInstance(dotted, Map.of()), "skill").toString())
                .isEqualTo("ATHLETICS");
    }

    // Pins WEB-HANDLER-GROUPS-9, WEB-HANDLER-ENUMCODE-1.
    @Test
    @DisplayName("@Query(def=\"SLEIGHT_OF_HAND\") fails the build and names the legal codes")
    void queryDefaultWithTheJavaNameOfACodedConstantFails() {
        KekropEnum skill = enumModel(origin(), Skill.class);
        KekropInterface group =
                queryGroup(
                        "com.example.BadDefaultQuery",
                        member("skill", complexType(skill.getQName()), "SLEIGHT_OF_HAND"));

        assertThatThrownBy(() -> generateOnly(group, skill))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("@Query(def")
                .hasMessageContaining("SLEIGHT_OF_HAND")
                .hasMessageContaining("sleightOfHand")
                .hasMessageContaining("skill.athletics")
                .hasMessageContaining("PERCEPTION");
    }

    // Pins WEB-HANDLER-GROUPS-9, WEB-HANDLER-ENUMCODE-1.
    @Test
    @DisplayName(
            "@Query(def=\"ATHLETICS\"), the Java name of the constant coded skill.athletics, fails the build")
    void queryDefaultWithTheJavaNameOfADottedConstantFails() {
        KekropEnum skill = enumModel(origin(), Skill.class);
        KekropInterface group =
                queryGroup(
                        "com.example.BadDottedDefaultQuery",
                        member("skill", complexType(skill.getQName()), "ATHLETICS"));

        assertThatThrownBy(() -> generateOnly(group, skill))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("ATHLETICS");
    }

    // === generated binding
    // ===============================================================================

    // Pins WEB-HANDLER-BINDING-12, WEB-HANDLER-VALIDATION-8.
    @Test
    @DisplayName(
            "a query member parses skill.athletics to ATHLETICS and refuses ATHLETICS with allowed = the codes")
    void queryBindingParsesByCode(@TempDir Path dir) throws Exception {
        KekropEnum skill = enumModel(origin(), Skill.class);
        Class<?> impl =
                generateLoad(
                        dir,
                        "com.example.BindQuery",
                        skill,
                        member("skill", complexType(skill.getQName()), null));

        Object parsed = newInstance(impl, Map.of("skill", List.of("skill.athletics")));
        Object refused = newInstance(impl, Map.of("skill", List.of("ATHLETICS")));

        assertThat(invoke(parsed, "skill").toString()).isEqualTo("ATHLETICS");
        assertThat(collectViolations(parsed)).isEmpty();
        assertThat(collectViolations(refused))
                .containsExactly(
                        "KekropViolation[code=UNKNOWN_VALUE, field=skill, in=QUERY, "
                                + ALLOWED
                                + "]");
    }

    // Pins WEB-HANDLER-BINDING-12.
    @Test
    @DisplayName(
            "a query member parses a code that equals the Java name of an unannotated constant")
    void queryBindingParsesAnUnannotatedConstantByName(@TempDir Path dir) throws Exception {
        KekropEnum skill = enumModel(origin(), Skill.class);
        Class<?> impl =
                generateLoad(
                        dir,
                        "com.example.BindPlainQuery",
                        skill,
                        member("skill", complexType(skill.getQName()), null));

        Object instance = newInstance(impl, Map.of("skill", List.of("PERCEPTION")));

        assertThat(invoke(instance, "skill").toString()).isEqualTo("PERCEPTION");
    }

    // Pins WEB-HANDLER-BINDING-12, WEB-HANDLER-VALIDATION-8.
    @Test
    @DisplayName("a List<enum> query member parses every element by code and refuses a Java name")
    void queryListBindingParsesByCode(@TempDir Path dir) throws Exception {
        KekropEnum skill = enumModel(origin(), Skill.class);
        KekropType listType = listOf(complexType(skill.getQName()));
        Class<?> impl =
                generateLoad(
                        dir, "com.example.BindListQuery", skill, member("skills", listType, null));

        Object parsed = newInstance(impl, Map.of("skills", List.of("sleightOfHand", "PERCEPTION")));
        Object refused =
                newInstance(impl, Map.of("skills", List.of("sleightOfHand", "SLEIGHT_OF_HAND")));

        assertThat(invoke(parsed, "skills").toString()).isEqualTo("[SLEIGHT_OF_HAND, PERCEPTION]");
        assertThat(collectViolations(refused))
                .containsExactly(
                        "KekropViolation[code=UNKNOWN_VALUE, field=skills, in=QUERY, "
                                + ALLOWED
                                + "]");
    }

    // Pins WEB-HANDLER-BINDING-12, WEB-HANDLER-VALIDATION-8.
    @Test
    @DisplayName("a header member and a cookie member parse by code and refuse a Java name")
    void headerAndCookieBindingParseByCode(@TempDir Path dir) throws Exception {
        KekropEnum skill = enumModel(origin(), Skill.class);
        Class<?> header =
                generateLoad(
                        dir,
                        "com.example.BindHeaders",
                        skill,
                        "org.kekrop.web.HeaderGroup",
                        marked("org.kekrop.web.Header", "skill", complexType(skill.getQName())));
        Class<?> cookie =
                generateLoad(
                        dir,
                        "com.example.BindCookies",
                        skill,
                        "org.kekrop.web.CookieGroup",
                        marked("org.kekrop.web.Cookie", "skill", complexType(skill.getQName())));
        Map<String, String> goodHeader = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        goodHeader.put("skill", "skill.athletics");
        Map<String, String> badHeader = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        badHeader.put("skill", "ATHLETICS");

        assertThat(invoke(newInstance(header, goodHeader), "skill").toString())
                .isEqualTo("ATHLETICS");
        assertThat(collectViolations(newInstance(header, badHeader)))
                .containsExactly(
                        "KekropViolation[code=UNKNOWN_VALUE, field=Skill, in=HEADER, "
                                + ALLOWED
                                + "]");
        assertThat(
                        invoke(newInstance(cookie, Map.of("skill", "skill.athletics")), "skill")
                                .toString())
                .isEqualTo("ATHLETICS");
        assertThat(collectViolations(newInstance(cookie, Map.of("skill", "ATHLETICS"))))
                .containsExactly(
                        "KekropViolation[code=UNKNOWN_VALUE, field=skill, in=COOKIE, "
                                + ALLOWED
                                + "]");
    }

    // Pins WEB-HANDLER-BINDING-12.
    @Test
    @DisplayName("a path member parses by code and refuses a Java name")
    void pathBindingParsesByCode(@TempDir Path dir) throws Exception {
        KekropEnum skill = enumModel(origin(), Skill.class);
        Class<?> impl =
                generateLoad(
                        dir,
                        "com.example.BindPath",
                        skill,
                        "org.kekrop.web.PathGroup",
                        marked(null, "skill", complexType(skill.getQName())));

        Object parsed = newInstance(impl, Map.of("skill", "skill.athletics"));
        Object refused = newInstance(impl, Map.of("skill", "ATHLETICS"));

        assertThat(invoke(parsed, "skill").toString()).isEqualTo("ATHLETICS");
        assertThat(catchThrowable(() -> invoke(refused, "skill"))).isNotNull();
    }

    // === blank and duplicate codes
    // =======================================================================

    // Pins WEB-HANDLER-ENUMCODE-2.
    @Test
    @DisplayName(
            "a blank code fails OpenAPI generation of a DTO field with a RouteTableException naming "
                    + "the enum and the constant")
    void blankCodeFailsOpenApiDto() {
        KekropEnum blank = enumModel(origin(), BlankCodeSkill.class);
        KekropPlainClass dto = dtoWith("com.example.BlankDto", "skill", blank.getQName(), null);
        KekropPlainClass controller =
                controller(
                        "com.example.BlankController",
                        routeMethod(
                                "get",
                                "org.kekrop.web.Get",
                                "/blank",
                                complexType(dto.getQName())));
        FakeContext ctx = new FakeContext(controller, dto, blank);

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(BlankCodeSkill.class.getName())
                .hasMessageContaining("ATHLETICS");
    }

    // Pins WEB-HANDLER-ENUMCODE-2.
    @Test
    @DisplayName(
            "two constants with one code fail OpenAPI generation of a DTO field with a RouteTableException "
                    + "naming the enum, both constants and the code")
    void duplicateCodeFailsOpenApiDto() {
        KekropEnum duplicate = enumModel(origin(), DuplicateCodeSkill.class);
        KekropPlainClass dto =
                dtoWith("com.example.DuplicateDto", "skill", duplicate.getQName(), null);
        KekropPlainClass controller =
                controller(
                        "com.example.DuplicateController",
                        routeMethod(
                                "get",
                                "org.kekrop.web.Get",
                                "/duplicate",
                                complexType(dto.getQName())));
        FakeContext ctx = new FakeContext(controller, dto, duplicate);

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(DuplicateCodeSkill.class.getName())
                .hasMessageContaining("ATHLETICS")
                .hasMessageContaining("ACROBATICS")
                .hasMessageContaining("dup");
    }

    // Pins WEB-HANDLER-ENUMCODE-2.
    @Test
    @DisplayName(
            "a @Code equal to the name of another, unannotated constant fails OpenAPI generation as a duplicate")
    void codeEqualToAnotherConstantNameFailsOpenApiDto() {
        KekropEnum shadow = enumModel(origin(), ShadowCodeSkill.class);
        KekropPlainClass dto = dtoWith("com.example.ShadowDto", "skill", shadow.getQName(), null);
        KekropPlainClass controller =
                controller(
                        "com.example.ShadowController",
                        routeMethod(
                                "get",
                                "org.kekrop.web.Get",
                                "/shadow",
                                complexType(dto.getQName())));
        FakeContext ctx = new FakeContext(controller, dto, shadow);

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(ShadowCodeSkill.class.getName())
                .hasMessageContaining("ATHLETICS")
                .hasMessageContaining("PERCEPTION");
    }

    // Pins WEB-HANDLER-ENUMCODE-2.
    @Test
    @DisplayName(
            "a duplicate code fails OpenAPI generation of a query parameter naming the enum and the code")
    void duplicateCodeFailsOpenApiQueryParameter() {
        KekropEnum duplicate = enumModel(origin(), DuplicateCodeSkill.class);
        KekropInterface group =
                queryGroup(
                        "com.example.DuplicateQuery",
                        member("skill", complexType(duplicate.getQName()), null));
        KekropPlainClass controller =
                controller(
                        "com.example.DuplicateQueryController",
                        routeMethod(
                                "list",
                                "org.kekrop.web.Get",
                                "",
                                voidType(),
                                groupParam("skill", group.getQName())));
        FakeContext ctx = new FakeContext(controller, group, duplicate);

        assertThatThrownBy(() -> OpenApiFragmentGenerator.generate(ctx, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(DuplicateCodeSkill.class.getName())
                .hasMessageContaining("dup");
    }

    // Pins WEB-HANDLER-ENUMCODE-2.
    @Test
    @DisplayName("a blank code and a duplicate code fail AsyncAPI generation of a socket message")
    void blankAndDuplicateCodeFailAsyncApi() {
        KekropEnum blank = enumModel(origin(), BlankCodeSkill.class);
        KekropEnum duplicate = enumModel(origin(), DuplicateCodeSkill.class);
        KekropPlainClass blankMessage =
                dtoWith("com.example.BlankMessage", "skill", blank.getQName(), null);
        KekropPlainClass duplicateMessage =
                dtoWith("com.example.DuplicateMessage", "skill", duplicate.getQName(), null);
        FakeContext blankCtx =
                new FakeContext(
                        socketWithMessage("com.example.BlankSocket", blankMessage),
                        blankMessage,
                        blank);
        FakeContext duplicateCtx =
                new FakeContext(
                        socketWithMessage("com.example.DuplicateSocket", duplicateMessage),
                        duplicateMessage,
                        duplicate);

        assertThatThrownBy(() -> SocketAsyncApiGenerator.generate(blankCtx))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(BlankCodeSkill.class.getName());
        assertThatThrownBy(() -> SocketAsyncApiGenerator.generate(duplicateCtx))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(DuplicateCodeSkill.class.getName())
                .hasMessageContaining("dup");
    }

    // Pins WEB-HANDLER-ENUMCODE-2, WEB-HANDLER-BINDING-12.
    @Test
    @DisplayName(
            "a blank, a duplicate and a shadowing code fail the binding of a group member naming the enum")
    void blankAndDuplicateCodeFailBinding() {
        KekropEnum blank = enumModel(origin(), BlankCodeSkill.class);
        KekropEnum duplicate = enumModel(origin(), DuplicateCodeSkill.class);
        KekropEnum shadow = enumModel(origin(), ShadowCodeSkill.class);
        KekropInterface blankGroup =
                queryGroup(
                        "com.example.BlankBindQuery",
                        member("skill", complexType(blank.getQName()), null));
        KekropInterface duplicateGroup =
                queryGroup(
                        "com.example.DuplicateBindQuery",
                        member("skill", complexType(duplicate.getQName()), null));
        KekropInterface shadowGroup =
                queryGroup(
                        "com.example.ShadowBindQuery",
                        member("skill", complexType(shadow.getQName()), null));

        assertThatThrownBy(() -> generateOnly(blankGroup, blank))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(BlankCodeSkill.class.getName());
        assertThatThrownBy(() -> generateOnly(duplicateGroup, duplicate))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(DuplicateCodeSkill.class.getName())
                .hasMessageContaining("dup");
        assertThatThrownBy(() -> generateOnly(shadowGroup, shadow))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(ShadowCodeSkill.class.getName())
                .hasMessageContaining("PERCEPTION");
    }

    // === harness
    // =========================================================================================

    @NotNull
    private static FakeContext openApiWithExample(
            @NotNull Origin origin, @NotNull Class<?> enumClass, @NotNull String example) {
        KekropEnum model = enumModel(origin, enumClass);
        KekropPlainClass dto =
                dtoWith("com.example.ExampleDto", "skill", model.getQName(), example);
        KekropPlainClass controller =
                controller(
                        "com.example.ExampleController",
                        routeMethod(
                                "get",
                                "org.kekrop.web.Get",
                                "/example",
                                complexType(dto.getQName())));
        return new FakeContext(controller, dto, model);
    }

    @NotNull
    private static KekropEnum enumModel(@NotNull Origin origin, @NotNull Class<?> enumClass) {
        return origin == Origin.NEIGHBOUR ? readModel(enumClass) : buildModel(enumClass);
    }

    /** The enum as the compile classpath serves it: real javac bytes read through the production reader. */
    @NotNull
    private static KekropEnum readModel(@NotNull Class<?> enumClass) {
        try {
            return (KekropEnum) new BytecodeMapper().read(classBytes(enumClass));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The enum as a type of this build: hand-built, each constant carrying its {@code @Code} in the model. */
    @NotNull
    private static KekropEnum buildModel(@NotNull Class<?> enumClass) {
        KekropEnumBuilder builder =
                new KekropEnumBuilder(enumClass.getName()).withAccessLevel(AccessLevel.PUBLIC);
        try {
            for (Object constant : enumClass.getEnumConstants()) {
                String name = ((Enum<?>) constant).name();
                KekropEnumConstantBuilder constantBuilder =
                        new KekropEnumConstantBuilder().withName(name);
                Code code = enumClass.getField(name).getAnnotation(Code.class);
                if (code != null) {
                    constantBuilder.withAnnotation(
                            new KekropAnnotationBuilder(complexType(CODE_QNAME))
                                    .withParameter("value", complexType(STRING_QNAME), code.value())
                                    .build());
                }
                builder.withEnumConstant(constantBuilder.build());
            }
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
        return builder.build();
    }

    private static byte @NotNull [] classBytes(@NotNull Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in =
                AbstractEnumCodeTest.class.getClassLoader().getResourceAsStream(resource)) {
            return Objects.requireNonNull(in, "compiled .class for " + type.getName())
                    .readAllBytes();
        }
    }

    @NotNull
    private static String golden(@NotNull String name) throws IOException {
        try (InputStream in = AbstractEnumCodeTest.class.getResourceAsStream("/" + name)) {
            return new String(
                    Objects.requireNonNull(in, "golden fixture missing: " + name).readAllBytes(),
                    StandardCharsets.UTF_8);
        }
    }

    private static void generateOnly(
            @NotNull KekropInterface group, @NotNull KekropEnum enumModel) {
        Map<String, KekropClass<?>> byQName = new HashMap<>();
        byQName.put(group.getQName(), group);
        byQName.put(enumModel.getQName(), enumModel);
        GroupImplementationGenerator.generate(
                new KekropPlainClassBuilder(
                        GroupImplementationGenerator.implementationQName(group.getQName())),
                group,
                byQName);
    }

    @NotNull
    private static Class<?> generateLoad(
            @NotNull Path dir,
            @NotNull String groupQName,
            @NotNull KekropEnum enumModel,
            @NotNull KekropPlainMethod member)
            throws Exception {
        return generateLoad(dir, groupQName, enumModel, "org.kekrop.web.QueryGroup", member);
    }

    /**
     * Generates the group implementation from the enum MODEL (hand-built or read), verifies its bytes, and loads
     * it through a loader that also sees the compiled enum fixture, so the generated binding runs for real.
     */
    @NotNull
    private static Class<?> generateLoad(
            @NotNull Path dir,
            @NotNull String groupQName,
            @NotNull KekropEnum enumModel,
            @NotNull String marker,
            @NotNull KekropPlainMethod member)
            throws Exception {
        KekropInterface group =
                new KekropInterfaceBuilder(groupQName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation(marker))
                        .withMethod(member)
                        .build();
        copyClass(dir, Class.forName(enumModel.getQName()));
        writeAndVerify(dir, group, null);

        String implQName = GroupImplementationGenerator.implementationQName(groupQName);
        KekropPlainClassBuilder implBuilder = new KekropPlainClassBuilder(implQName);
        Map<String, KekropClass<?>> byQName = new HashMap<>();
        byQName.put(groupQName, group);
        byQName.put(enumModel.getQName(), enumModel);
        GroupImplementationGenerator.generate(implBuilder, group, byQName);

        try (URLClassLoader probe = freshLoader(dir)) {
            writeAndVerify(dir, implBuilder.build(), new ClasspathExternalCallResolver(probe));
        }
        return Class.forName(implQName, true, freshLoader(dir));
    }

    private static void copyClass(@NotNull Path dir, @NotNull Class<?> type) throws IOException {
        Path target = dir.resolve(type.getName().replace('.', '/') + ".class");
        Files.createDirectories(target.getParent());
        Files.write(target, classBytes(type));
    }

    private static void writeAndVerify(
            @NotNull Path dir,
            @NotNull KekropClass<?> model,
            org.kekrop.bytecode.write.ExternalCallResolver resolver)
            throws IOException {
        byte[] bytes =
                resolver == null
                        ? new BytecodeMapper().write(model)
                        : new BytecodeMapper()
                                .write(
                                        model,
                                        WriteOptions.defaults().withExternalCallResolver(resolver));
        BytecodeAssertions.assertValid(bytes);
        Path target = dir.resolve(model.getQName().replace('.', '/') + ".class");
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
    }

    @NotNull
    private static URLClassLoader freshLoader(@NotNull Path dir) throws IOException {
        URL[] urls = {
            dir.toUri().toURL(),
            codeSource(org.kekrop.web.KekropBadRequestException.class),
            codeSource(org.kekrop.web.core.parse.ValueParsers.class),
        };
        return new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
    }

    @NotNull
    private static URL codeSource(@NotNull Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    @NotNull
    private static Object newInstance(@NotNull Class<?> implClass, @NotNull Map<String, ?> raw)
            throws Exception {
        return implClass.getConstructor(Map.class).newInstance(raw);
    }

    @NotNull
    private static Object invoke(@NotNull Object target, @NotNull String methodName)
            throws Exception {
        try {
            return Objects.requireNonNull(
                    target.getClass().getMethod(methodName).invoke(target), methodName);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException re) {
                throw re;
            }
            throw e;
        }
    }

    @NotNull
    private static List<String> collectViolations(@NotNull Object instance) throws Exception {
        List<Object> violations = new ArrayList<>();
        instance.getClass().getMethod("collectViolations", List.class).invoke(instance, violations);
        return violations.stream().map(Object::toString).toList();
    }

    // === model fixtures
    // ==================================================================================

    @NotNull
    private static KekropPlainClass dtoWith(
            @NotNull String qName,
            @NotNull String fieldName,
            @NotNull String fieldTypeQName,
            String example) {
        KekropClassFieldBuilder field =
                new KekropClassFieldBuilder(fieldName, complexType(fieldTypeQName))
                        .withAccessLevel(AccessLevel.PUBLIC);
        if (example != null) {
            field.withAnnotation(
                    new KekropAnnotationBuilder(complexType("org.kekrop.web.Example"))
                            .withParameter("value", complexType(STRING_QNAME), example)
                            .build());
        }
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withConstructor(
                        new KekropConstructorBuilder()
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withOwnClass(dummyOwner())
                                .build())
                .withField(field.build())
                .build();
    }

    @NotNull
    private static KekropPlainClass socketWithMessage(
            @NotNull String qName, @NotNull KekropPlainClass message) {
        KekropMethodParameter msg =
                new KekropMethodParameterBuilder("msg", complexType(message.getQName())).build();
        KekropPlainMethod onPick =
                new KekropPlainMethodBuilder("onPick")
                        .withReturnType(voidType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withOwnClass(dummyOwner())
                        .withStatement(new ReturnStatementBuilder().build())
                        .withParameter(msg)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.OnMessage"))
                                        .withParameter("value", complexType(STRING_QNAME), "pick")
                                        .build())
                        .build();
        return new KekropPlainClassBuilder(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withAnnotation(
                        new KekropAnnotationBuilder(complexType("org.kekrop.web.Socket"))
                                .withParameter("value", complexType(STRING_QNAME), "/pick")
                                .build())
                .withMethod(onPick)
                .build();
    }

    @NotNull
    private static KekropInterface queryGroup(
            @NotNull String qName, @NotNull KekropPlainMethod... members) {
        KekropInterfaceBuilder builder =
                new KekropInterfaceBuilder(qName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("org.kekrop.web.QueryGroup"));
        for (KekropPlainMethod member : members) {
            builder.withMethod(member);
        }
        return builder.build();
    }

    /** A {@code @Query} member, with {@code def} when given. */
    @NotNull
    private static KekropPlainMethod member(
            @NotNull String name, @NotNull KekropType type, String def) {
        KekropAnnotationBuilder query =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Query"));
        if (def != null) {
            query.withParameter("def", complexType(STRING_QNAME), def);
        }
        return memberBuilder(name, type).withAnnotation(query.build()).build();
    }

    /** A member carrying {@code markerQName} (or none, for a path member). */
    @NotNull
    private static KekropPlainMethod marked(
            String markerQName, @NotNull String name, @NotNull KekropType type) {
        KekropPlainMethodBuilder builder = memberBuilder(name, type);
        if (markerQName != null) {
            builder.withAnnotation(annotation(markerQName));
        }
        return builder.build();
    }

    @NotNull
    private static KekropPlainMethodBuilder memberBuilder(
            @NotNull String name, @NotNull KekropType type) {
        return new KekropPlainMethodBuilder(name)
                .withReturnType(new KekropReturnTypeBuilder(type).build())
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.ABSTRACT)
                .withOwnClass(dummyOwner());
    }

    @NotNull
    private static KekropPlainMethod routeMethod(
            @NotNull String name,
            @NotNull String verbQName,
            @NotNull String path,
            @NotNull KekropType returnType,
            @NotNull KekropMethodParameter... parameters) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name)
                        .withReturnType(returnType)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withOwnClass(dummyOwner())
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType(verbQName))
                                        .withParameter("value", complexType(STRING_QNAME), path)
                                        .build());
        for (KekropMethodParameter parameter : parameters) {
            builder.withParameter(parameter);
        }
        return builder.build();
    }

    @NotNull
    private static KekropMethodParameter groupParam(
            @NotNull String name, @NotNull String groupQName) {
        return new KekropMethodParameterBuilder(name, complexType(groupQName)).build();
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

    @NotNull
    private static KekropAnnotation annotation(@NotNull String qName) {
        return new KekropAnnotationBuilder(complexType(qName)).build();
    }

    @NotNull
    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @NotNull
    private static KekropType voidType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build();
    }

    @NotNull
    private static KekropType listOf(@NotNull KekropType elementType) {
        return new KekropComplexTypeBuilder()
                .withQName("java.util.List")
                .withArgumentList(
                        KekropTypeArgumentList.of(
                                new KekropTypeArgumentBuilder(elementType).build()))
                .build();
    }

    @NotNull
    private static KekropClass<?> dummyOwner() {
        return new KekropPlainClassBuilder("com.example.Owner").build();
    }

    /** A minimal {@link Context} over a fixed class universe that captures the one registered resource. */
    private static final class FakeContext implements Context {

        @NotNull private final KekropPlainClass current;
        @NotNull private final Map<String, KekropClass<?>> universe = new HashMap<>();
        @NotNull private final Map<String, byte[]> registered = new HashMap<>();
        @NotNull private final Map<Class<?>, Object> runState = new HashMap<>();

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
            throw new UnsupportedOperationException("not needed");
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
            throw new UnsupportedOperationException("not needed");
        }

        @NotNull
        @Override
        public KekropPlainClassBuilder createClass(@NotNull String qName) {
            throw new UnsupportedOperationException("not needed");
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
                @NotNull KekropPlainMethod method, @NotNull String helperName) {
            throw new UnsupportedOperationException("not needed");
        }

        @NotNull
        @Override
        public <T> T runState(
                @NotNull Class<T> key, @NotNull java.util.function.Supplier<? extends T> factory) {
            return key.cast(runState.computeIfAbsent(key, k -> factory.get()));
        }

        @NotNull
        String rawFragment() {
            assertThat(registered).as("exactly one resource registered").hasSize(1);
            return new String(registered.values().iterator().next(), StandardCharsets.UTF_8);
        }

        /** The fragment with all whitespace removed, so a substring check does not depend on pretty-printing. */
        @NotNull
        String compactFragment() {
            return rawFragment().replaceAll("\\s", "");
        }
    }
}
