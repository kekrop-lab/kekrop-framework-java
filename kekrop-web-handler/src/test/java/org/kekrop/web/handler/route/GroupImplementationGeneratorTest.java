package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.WriteOptions;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.ClasspathExternalCallResolver;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.web.handler.route.fixture.Color;
import org.kekrop.web.handler.route.fixture.NullableHeaderGroupFixture;

/**
 * The end-to-end oracle for {@link GroupImplementationGenerator}: each behaviour
 * worth a test is proven by actually generating the implementation to
 * real bytecode, verifying it with {@code BytecodeAssertions} ({@code qa/project_patterns.md}),
 * loading it via a fresh classloader, and invoking it — never merely inspecting the model. The group
 * interface fixture is likewise hand-built and written to real bytecode (never compiled Java source),
 * the same style {@link RouteTableBuilderTest} already uses for the model half.
 */
class GroupImplementationGeneratorTest {

    private static final String STRING_TYPE_QNAME = "java.lang.String";
    private static final String NULLABLE_QNAME = "org.jetbrains.annotations.Nullable";

    // Pins WEB-HANDLER-BINDING-3.
    @Test
    @DisplayName(
            "a group composed with extends carries its parent's members too, and both are implemented")
    void inheritedMembersAreImplemented(@TempDir Path dir) throws Exception {
        KekropInterface parent =
                groupInterface(
                        "com.example.ParentQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("page", intType(), null, false));
        KekropInterface child =
                new KekropInterfaceBuilder("com.example.ChildQuery")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withAnnotation(annotation("org.kekrop.web.QueryGroup"))
                        .withInterface(complexType("com.example.ParentQuery"))
                        .withMethod(queryMethod("size", intType(), null, false))
                        .build();

        Class<?> implClass = generateLoad(dir, List.of(parent, child), child);
        Object instance =
                newInstance(implClass, Map.of("page", List.of("2"), "size", List.of("10")));

        assertThat(invoke(instance, "page")).isEqualTo(2);
        assertThat(invoke(instance, "size")).isEqualTo(10);
    }

    // Pins WEB-HANDLER-BINDING-9.
    @Test
    @DisplayName("an explicit @Query(\"key\") overrides the derived (method-name) key")
    void explicitKeyOverridesDerivedKey(@TempDir Path dir) throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.OverrideQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("pageSize", intType(), "limit", false));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);
        Object instance = newInstance(implClass, Map.of("limit", List.of("50")));

        assertThat(invoke(instance, "pageSize")).isEqualTo(50);
    }

    // Pins WEB-HANDLER-GROUPS-5.
    @Test
    @DisplayName("header keys derive to Kebab-Case and are matched case-insensitively")
    void headerKeysAreMatchedCaseInsensitively(@TempDir Path dir) throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.AuthHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerMethod("xRequestId", stringType(), null, false));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);
        // The derived key is "X-Request-Id"; the raw map is keyed case-insensitively (the
        // documented
        // caller contract, WEB-HANDLER-GROUPS-1) and the request happens to carry a different
        // casing.
        Map<String, String> raw = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        raw.put("x-request-id", "abc-123");
        Object instance = newInstance(implClass, raw);

        assertThat(invoke(instance, "xRequestId")).isEqualTo("abc-123");
    }

    // Pins WEB-HANDLER-VALIDATION-7.
    @Test
    @DisplayName(
            "an ordinary (mandatory) member throws KekropBadRequestException when absent; "
                    + "an @Nullable member yields null instead")
    void mandatoryAbsentThrowsNullableAbsentYieldsNull(@TempDir Path dir) throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.CookieGroupFixture",
                        "org.kekrop.web.CookieGroup",
                        cookieMethod("session", stringType(), null, false),
                        cookieMethod("theme", stringType(), null, true));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);
        Object instance = newInstance(implClass, Map.of());

        assertThat(invoke(instance, "theme")).isNull();
        // Compared by name, never a `.class` literal: the thrown instance was classloaded through
        // this
        // test's own throwaway URLClassLoader (freshLoader), a DIFFERENT defining loader than the
        // one
        // that loaded org.kekrop.web.KekropBadRequestException for this test class itself — the
        // same
        // classloader-identity reasoning TableHandlerPackagePrivateRegistrarEngineIntegrationTest
        // states.
        Throwable thrown = catchThrowable(() -> invoke(instance, "session"));
        // the missing-value failure is a dedicated KekropBadRequestException subtype, so
        // collectViolations can tell "missing" from "unparsable" structurally.
        assertThat(thrown.getClass().getName())
                .isEqualTo("org.kekrop.web.core.parse.KekropMissingValueException");
        assertThat(thrown.getMessage()).contains("session");
    }

    // Pins WEB-HANDLER-NULLABILITY-1.
    @Test
    @DisplayName(
            "a member marked @Nullable in GENUINELY COMPILED source (read through the "
                    + "real kekrop-bytecode read path, never a hand-built model) yields null when absent, instead of "
                    + "the 400 the bug reported here always threw; a mandatory sibling member still throws")
    void nullableMemberReadThroughTheRealReadPathYieldsNullNotA400(@TempDir Path dir)
            throws Exception {
        // The whole point of this test (the instruction): the fixture above is compiled by
        // javac, not hand-built here — every fixture in this file up to this point places @Nullable
        // on
        // the RETURN TYPE (interfaceMethodBuilder), which is exactly what the buggy production code
        // used
        // to read and is therefore worthless as evidence for this bug. A genuinely compiled
        // @Nullable
        // method carries the annotation on the METHOD's own declaration
        // (RuntimeInvisibleAnnotations) —
        // never the return type's map, which kekrop-bytecode's read side never populates at all.
        KekropInterface iface = readCompiledInterfaceFixture(NullableHeaderGroupFixture.class);

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);
        Object instance = newInstance(implClass, Map.of("X-Required", "present"));

        assertThat(invoke(instance, "authorization")).isNull();
        assertThat(invoke(instance, "required")).isEqualTo("present");

        Object neitherPresent = newInstance(implClass, Map.of());
        Throwable thrown = catchThrowable(() -> invoke(neitherPresent, "required"));
        assertThat(thrown.getClass().getName())
                .isEqualTo("org.kekrop.web.core.parse.KekropMissingValueException");
        assertThat(thrown.getMessage()).contains("required");
    }

    // Pins WEB-HANDLER-GROUPS-4, WEB-HANDLER-GROUPS-7.
    @Test
    @DisplayName(
            "a repeated (List<T>) query member reads every occurrence, in order, and resolves to "
                    + "an empty list when the key is absent; ?name= (present, empty) is a present empty-string value")
    void repeatedQueryKeysPopulateAListAndAbsentResolvesEmpty(@TempDir Path dir) throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.IdsQuery",
                        "org.kekrop.web.QueryGroup",
                        queryListMethod("ids", stringType()),
                        queryMethod("name", stringType(), null, true));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);

        Object present =
                newInstance(implClass, Map.of("ids", List.of("1", "2", "3"), "name", List.of("")));
        @SuppressWarnings("unchecked")
        List<String> ids = (List<String>) invoke(present, "ids");
        assertThat(ids).containsExactly("1", "2", "3");
        assertThat(invoke(present, "name")).isEqualTo("");

        Object absent = newInstance(implClass, Map.of());
        assertThat((List<?>) invoke(absent, "ids")).isEmpty();
    }

    // Pins WEB-HANDLER-GROUPS-8.
    @Test
    @DisplayName(
            "@Query(def = \"20\") is compiled in as a build-time-parsed constant, used when absent; "
                    + "an unrelated query key present in the raw request is simply ignored")
    void buildTimeDefaultIsUsedWhenAbsentAndUnknownKeysAreIgnored(@TempDir Path dir)
            throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.PageQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("page", intType(), null, "20"));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);

        Object absent = newInstance(implClass, Map.of("somethingElse", List.of("noise")));
        assertThat(invoke(absent, "page")).isEqualTo(20);

        Object present = newInstance(implClass, Map.of("page", List.of("7")));
        assertThat(invoke(present, "page")).isEqualTo(7);
        assertThat(
                        java.util.Arrays.stream(implClass.getDeclaredFields())
                                .filter(f -> java.lang.reflect.Modifier.isStatic(f.getModifiers())))
                .as("an int default is a real literal, never a static field")
                .isEmpty();
    }

    // Pins WEB-HANDLER-GROUPS-8.
    @Test
    @DisplayName(
            "a default with no Java literal form (BigDecimal) is computed once, in a static "
                    + "initializer, and used when the key is absent")
    void nonLiteralDefaultIsComputedOnceInAStaticInitializer(@TempDir Path dir) throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.PriceQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("minPrice", bigDecimalType(), null, "9.99"));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);

        Object absent = newInstance(implClass, Map.of());
        assertThat(invoke(absent, "minPrice")).isEqualTo(new java.math.BigDecimal("9.99"));

        Object present = newInstance(implClass, Map.of("minPrice", List.of("5.00")));
        assertThat(invoke(present, "minPrice")).isEqualTo(new java.math.BigDecimal("5.00"));
        assertThat(
                        java.util.Arrays.stream(implClass.getDeclaredFields())
                                .filter(f -> java.lang.reflect.Modifier.isStatic(f.getModifiers())))
                .as("the BigDecimal default lives in a private static final field set once")
                .singleElement()
                .satisfies(f -> {
                    assertThat(java.lang.reflect.Modifier.isPrivate(f.getModifiers())).isTrue();
                    assertThat(java.lang.reflect.Modifier.isFinal(f.getModifiers())).isTrue();
                });
    }

    // Pins WEB-HANDLER-GROUPS-4.
    @Test
    @DisplayName("a @PathGroup member binds directly off the raw path-variable map")
    void pathGroupBindsFromPathVariables(@TempDir Path dir) throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.IdPath",
                        "org.kekrop.web.PathGroup",
                        pathMethod("id", longType()));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);
        Object instance = newInstance(implClass, Map.of("id", "42"));

        assertThat(invoke(instance, "id")).isEqualTo(42L);
    }

    @Test
    @DisplayName(
            "@Nullable boxed Integer/Long/Boolean members parse-and-box (maybeBox) when present, "
                    + "and yield null when absent — the one combination where @Nullable on one of these types is "
                    + "even legal Java (a primitive int/long/boolean cannot carry @Nullable)")
    void nullableBoxedNumericAndBooleanTypesParseAndBoxOrYieldNull(@TempDir Path dir)
            throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.BoxedQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("count", complexType("java.lang.Integer"), null, true),
                        queryMethod("total", complexType("java.lang.Long"), null, true),
                        queryMethod("active", complexType("java.lang.Boolean"), null, true));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);

        Object present =
                newInstance(
                        implClass,
                        Map.of(
                                "count",
                                List.of("5"),
                                "total",
                                List.of("9000000000"),
                                "active",
                                List.of("true")));
        assertThat(invoke(present, "count")).isEqualTo(5);
        assertThat(invoke(present, "total")).isEqualTo(9000000000L);
        assertThat(invoke(present, "active")).isEqualTo(true);

        Object absent = newInstance(implClass, Map.of());
        assertThat(invoke(absent, "count")).isNull();
        assertThat(invoke(absent, "total")).isNull();
        assertThat(invoke(absent, "active")).isNull();
    }

    @Test
    @DisplayName("scalar LocalDate and Instant members parse via ValueParsers")
    void localDateAndInstantParseCorrectly(@TempDir Path dir) throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.DateQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("since", complexType("java.time.LocalDate"), null, false),
                        queryMethod("at", complexType("java.time.Instant"), null, false));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);
        Object instance =
                newInstance(
                        implClass,
                        Map.of(
                                "since",
                                List.of("2024-01-31"),
                                "at",
                                List.of("2024-01-31T10:15:30Z")));

        assertThat(invoke(instance, "since")).isEqualTo(java.time.LocalDate.parse("2024-01-31"));
        assertThat(invoke(instance, "at"))
                .isEqualTo(java.time.Instant.parse("2024-01-31T10:15:30Z"));
    }

    @Test
    @DisplayName(
            "an enum-typed member parses to the matching constant; a valid @Query(def=...) resolves "
                    + "when the key is absent")
    void enumMemberParsesAndValidDefaultResolvesWhenAbsent(@TempDir Path dir) throws Exception {
        KekropEnum colorEnum = readCompiledEnumFixture(dir, Color.class);
        KekropInterface iface =
                groupInterface(
                        "com.example.ColorQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("color", complexType(colorEnum.getQName()), null, "RED"));

        Class<?> implClass =
                generateLoad(dir, List.of(iface), Map.of(colorEnum.getQName(), colorEnum), iface);

        // Compared by .toString() (the constant's own name), never a Color.BLUE literal: the
        // returned
        // instance was classloaded through this test's own throwaway URLClassLoader, a DIFFERENT
        // defining loader than the one that loaded org.kekrop.web.handler.route.fixture.Color for
        // this
        // test class itself (the same classloader-identity reasoning as the
        // KekropBadRequestException
        // check above).
        Object present = newInstance(implClass, Map.of("color", List.of("BLUE")));
        assertThat(
                        Objects.requireNonNull(
                                        invoke(present, "color"),
                                        "color is present, never null here")
                                .toString())
                .isEqualTo("BLUE");

        Object absent = newInstance(implClass, Map.of());
        assertThat(
                        Objects.requireNonNull(
                                        invoke(absent, "color"),
                                        "a valid default always resolves, never null here")
                                .toString())
                .isEqualTo("RED");
    }

    // Pins WEB-HANDLER-GROUPS-9.
    @Test
    @DisplayName(
            "an @Query(def=...) naming no legal constant of an enum member is a BUILD-time error, "
                    + "never deferred to a runtime static-initializer failure")
    void invalidEnumDefaultFailsAtBuildTime(@TempDir Path dir) throws Exception {
        KekropEnum colorEnum = readCompiledEnumFixture(dir, Color.class);
        KekropInterface iface =
                groupInterface(
                        "com.example.BadColorQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("color", complexType(colorEnum.getQName()), null, "PURPLE"));
        Map<String, KekropClass<?>> byQName = new HashMap<>();
        byQName.put(iface.getQName(), iface);
        byQName.put(colorEnum.getQName(), colorEnum);
        KekropPlainClassBuilder implBuilder =
                new KekropPlainClassBuilder(
                        GroupImplementationGenerator.implementationQName(iface.getQName()));

        assertThatThrownBy(() -> GroupImplementationGenerator.generate(implBuilder, iface, byQName))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("@Query(def")
                .hasMessageContaining("PURPLE")
                .hasMessageContaining("RED")
                .hasMessageContaining("GREEN")
                .hasMessageContaining("BLUE");
    }

    // Pins WEB-HANDLER-BINDING-5.
    @Test
    @DisplayName(
            "an unparseable @Query(def=...) on an int member fails with the RouteTableException when "
                    + "the group is generated on its own, never with a bare NumberFormatException")
    void unparseableIntDefaultFailsWithRouteTableExceptionWithoutTheRouteTable() {
        KekropInterface iface =
                groupInterface(
                        "com.example.BadIntQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("limit", intType(), null, "abc"));
        KekropPlainClassBuilder implBuilder =
                new KekropPlainClassBuilder(
                        GroupImplementationGenerator.implementationQName(iface.getQName()));

        assertThatThrownBy(() ->
                        GroupImplementationGenerator.generate(
                                implBuilder, iface, Map.of(iface.getQName(), iface)))
                .isInstanceOf(RouteTableException.class)
                .isNotInstanceOf(NumberFormatException.class)
                .hasMessageContaining("does not parse into type 'int'");
    }

    // Pins WEB-HANDLER-BINDING-5.
    @Test
    @DisplayName(
            "an unparseable @Query(def=...) on a long member fails with the RouteTableException when "
                    + "the group is generated on its own")
    void unparseableLongDefaultFailsWithRouteTableExceptionWithoutTheRouteTable() {
        KekropInterface iface =
                groupInterface(
                        "com.example.BadLongQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("limit", longType(), null, "abc"));
        KekropPlainClassBuilder implBuilder =
                new KekropPlainClassBuilder(
                        GroupImplementationGenerator.implementationQName(iface.getQName()));

        assertThatThrownBy(() ->
                        GroupImplementationGenerator.generate(
                                implBuilder, iface, Map.of(iface.getQName(), iface)))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("does not parse into type 'long'");
    }

    @Test
    @DisplayName(
            "a non-String repeated (List<T>) query member — Integer — parses every occurrence, in order")
    void nonStringRepeatedListParsesCorrectly(@TempDir Path dir) throws Exception {
        // List<int> is not legal Java generics (a type argument must be a reference type) — the
        // WRAPPER form is the correct fixture, exactly as a real consumer would declare it.
        KekropInterface iface =
                groupInterface(
                        "com.example.ScoresQuery",
                        "org.kekrop.web.QueryGroup",
                        queryListMethod("scores", complexType("java.lang.Integer")));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);
        Object instance = newInstance(implClass, Map.of("scores", List.of("10", "20", "30")));

        @SuppressWarnings("unchecked")
        List<Integer> scores = (List<Integer>) invoke(instance, "scores");
        assertThat(scores).containsExactly(10, 20, 30);
    }

    // Pins WEB-HANDLER-BINDING-4, WEB-HANDLER-GROUPS-7.
    @Test
    @DisplayName(
            "a @Header(\"Accept-Language\") List<String> member generates a verified, loadable "
                    + "implementation (it used to fail with \"no ValueParsers mapping for type 'java.util.List'\"), "
                    + "and so does a List<Integer> one beside a plain String member")
    void listHeaderMembersGenerateAVerifiedImplementation(@TempDir Path dir) throws Exception {
        KekropInterface languages =
                groupInterface(
                        "com.example.LanguageHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerListMethod("languages", "Accept-Language", stringType()));
        KekropInterface mixed =
                groupInterface(
                        "com.example.MixedHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerListMethod("ids", "X-Ids", complexType("java.lang.Integer")),
                        headerMethod("xTraceId", stringType(), null, false));

        Class<?> languagesImpl = generateLoad(dir, List.of(languages), languages);
        Class<?> mixedImpl = generateLoad(dir, List.of(mixed), mixed);

        assertThat(languagesImpl.getMethod("languages").getReturnType()).isEqualTo(List.class);
        assertThat(mixedImpl.getMethod("ids").getReturnType()).isEqualTo(List.class);
        assertThat(mixedImpl.getMethod("xTraceId").getReturnType()).isEqualTo(String.class);
    }

    // === ValidatableGroup#collectViolations ==================================================

    /** Calls the generated {@code collectViolations(List)} and returns each appended entry rendered by its
     * own record {@code toString()} — the entries are instances of a class loaded by this test's throwaway
     * loader, so they are compared by text, never by type. */
    @NotNull
    private static List<String> collectViolations(@NotNull Object instance) throws Exception {
        List<Object> violations = new java.util.ArrayList<>();
        instance.getClass().getMethod("collectViolations", List.class).invoke(instance, violations);
        return violations.stream().map(Object::toString).toList();
    }

    // Pins WEB-HANDLER-VALIDATION-5.
    @Test
    @DisplayName(
            "the generated group implements ValidatableGroup, and collectViolations reports "
                    + "EVERY failing member — missing (REQUIRED), unparsable (INVALID_VALUE), unknown enum "
                    + "(UNKNOWN_VALUE with its allowed constants) — in member order, with in: query; members that "
                    + "resolve (a default, an absent @Nullable, a valid value) append nothing")
    void collectViolationsReportsEveryFailingMemberInOrder(@TempDir Path dir) throws Exception {
        KekropEnum colorEnum = readCompiledEnumFixture(dir, Color.class);
        KekropInterface iface =
                groupInterface(
                        "com.example.AllKindsQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("term", stringType(), null, false),
                        queryMethod("count", intType(), null, false),
                        queryMethod("color", complexType(colorEnum.getQName()), null, false),
                        queryMethod("optional", stringType(), null, true),
                        queryMethod("size", intType(), null, "25"),
                        queryMethod("fine", stringType(), null, false));

        Class<?> implClass =
                generateLoad(dir, List.of(iface), Map.of(colorEnum.getQName(), colorEnum), iface);

        assertThat(java.util.Arrays.stream(implClass.getInterfaces()).map(Class::getName))
                .contains("org.kekrop.web.core.parse.ValidatableGroup");
        Object instance =
                newInstance(
                        implClass,
                        Map.of(
                                "count",
                                List.of("x"),
                                "color",
                                List.of("PURPLE"),
                                "fine",
                                List.of("ok")));
        assertThat(collectViolations(instance))
                .containsExactly(
                        "KekropViolation[code=REQUIRED, field=term, in=QUERY, allowed=null]",
                        "KekropViolation[code=INVALID_VALUE, field=count, in=QUERY, allowed=null]",
                        "KekropViolation[code=UNKNOWN_VALUE, field=color, in=QUERY, allowed=[RED, GREEN, BLUE]]");

        Object clean =
                newInstance(
                        implClass,
                        Map.of(
                                "term",
                                List.of("t"),
                                "count",
                                List.of("1"),
                                "color",
                                List.of("RED"),
                                "fine",
                                List.of("ok")));
        assertThat(collectViolations(clean)).isEmpty();
    }

    // Pins WEB-HANDLER-VALIDATION-5.
    @Test
    @DisplayName(
            "a header group reports in: header under its derived key, a cookie group "
                    + "in: cookie — the source travels with the violation")
    void collectViolationsCarriesTheGroupsOwnSource(@TempDir Path dir) throws Exception {
        KekropInterface headers =
                groupInterface(
                        "com.example.TraceHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerMethod("xTraceId", stringType(), null, false));
        KekropInterface cookies =
                groupInterface(
                        "com.example.VisitCookies",
                        "org.kekrop.web.CookieGroup",
                        cookieMethod("visits", intType(), null, false));

        Class<?> headerImpl = generateLoad(dir, List.of(headers), headers);
        Class<?> cookieImpl = generateLoad(dir, List.of(cookies), cookies);

        assertThat(collectViolations(newInstance(headerImpl, Map.of())))
                .containsExactly(
                        "KekropViolation[code=REQUIRED, field=X-Trace-Id, in=HEADER, allowed=null]");
        assertThat(collectViolations(newInstance(cookieImpl, Map.of("visits", "many"))))
                .containsExactly(
                        "KekropViolation[code=INVALID_VALUE, field=visits, in=COOKIE, allowed=null]");
    }

    // Pins WEB-HANDLER-VALIDATION-5.
    @Test
    @DisplayName(
            "a path group's entries carry no in — the caller only counts them "
                    + "(any entry is a 404) and never reports them")
    void collectViolationsOfAPathGroupCarriesNoSource(@TempDir Path dir) throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.NumberPath",
                        "org.kekrop.web.PathGroup",
                        pathMethod("id", longType()));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);

        assertThat(collectViolations(newInstance(implClass, Map.of("id", "abc"))))
                .containsExactly(
                        "KekropViolation[code=INVALID_VALUE, field=id, in=null, allowed=null]");
        assertThat(collectViolations(newInstance(implClass, Map.of("id", "42")))).isEmpty();
    }

    // === fact-corpus coverage ================================================================

    // Pins WEB-HANDLER-GROUPS-2.
    @Test
    @DisplayName(
            "the implementation is public, in the group interface's own package, named <interface>KekropImpl")
    void implementationIsPublicInTheInterfacePackageWithTheKekropImplSuffix(@TempDir Path dir)
            throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.named.NamedQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("page", intType(), null, false));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);

        assertThat(GroupImplementationGenerator.implementationQName("com.example.named.NamedQuery"))
                .isEqualTo("com.example.named.NamedQueryKekropImpl");
        assertThat(implClass.getName()).isEqualTo("com.example.named.NamedQueryKekropImpl");
        assertThat(implClass.getPackageName()).isEqualTo("com.example.named");
        assertThat(java.lang.reflect.Modifier.isPublic(implClass.getModifiers())).isTrue();
    }

    // Pins WEB-HANDLER-GROUPS-4.
    @Test
    @DisplayName("the constructor takes one java.util.Map and stores it in one private final field")
    void constructorTakesOneMapStoredInOnePrivateFinalField(@TempDir Path dir) throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.OneMapQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("page", intType(), null, false));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);

        assertThat(implClass.getConstructors())
                .singleElement()
                .satisfies(c -> assertThat(c.getParameterTypes()).containsExactly(Map.class));
        assertThat(implClass.getDeclaredFields())
                .singleElement()
                .satisfies(f -> {
                    assertThat(f.getType()).isEqualTo(Map.class);
                    assertThat(java.lang.reflect.Modifier.isPrivate(f.getModifiers())).isTrue();
                    assertThat(java.lang.reflect.Modifier.isFinal(f.getModifiers())).isTrue();
                });
    }

    // Pins WEB-HANDLER-GROUPS-4.
    @Test
    @DisplayName(
            "each source reads its own raw map shape: path and cookie String values, header String or List<String>, query List<String>")
    void eachSourceReadsItsOwnRawMapShape(@TempDir Path dir) throws Exception {
        KekropInterface path =
                groupInterface(
                        "com.example.ShapePath",
                        "org.kekrop.web.PathGroup",
                        pathMethod("id", longType()));
        KekropInterface query =
                groupInterface(
                        "com.example.ShapeQuery",
                        "org.kekrop.web.QueryGroup",
                        queryListMethod("ids", stringType()),
                        queryMethod("name", stringType(), null, false));
        KekropInterface header =
                groupInterface(
                        "com.example.ShapeHeader",
                        "org.kekrop.web.HeaderGroup",
                        headerMethod("accept", stringType(), null, false));
        KekropInterface cookie =
                groupInterface(
                        "com.example.ShapeCookie",
                        "org.kekrop.web.CookieGroup",
                        cookieMethod("session", stringType(), null, false));

        Class<?> pathImpl = generateLoad(dir, List.of(path), path);
        Class<?> queryImpl = generateLoad(dir, List.of(query), query);
        Class<?> headerImpl = generateLoad(dir, List.of(header), header);
        Class<?> cookieImpl = generateLoad(dir, List.of(cookie), cookie);

        assertThat(invoke(newInstance(pathImpl, Map.of("id", "5")), "id")).isEqualTo(5L);
        Object queryInstance =
                newInstance(queryImpl, Map.of("ids", List.of("a", "b"), "name", List.of("x", "y")));
        assertThat(invoke(queryInstance, "ids"))
                .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
                .containsExactly("a", "b");
        assertThat(invoke(queryInstance, "name"))
                .as("a scalar query member reads the first occurrence")
                .isEqualTo("x");
        assertThat(invoke(newInstance(headerImpl, Map.of("Accept", "text/plain")), "accept"))
                .isEqualTo("text/plain");
        assertThat(invoke(newInstance(cookieImpl, Map.of("session", "s1")), "session"))
                .isEqualTo("s1");
    }

    // Pins WEB-HANDLER-GROUPS-5.
    @Test
    @DisplayName(
            "a header lookup is a plain Map.get on the Kebab-Case key: a case-sensitive map misses a differently cased name")
    void headerLookupIsAPlainMapGetOnTheKebabCaseKey(@TempDir Path dir) throws Exception {
        KekropInterface iface =
                groupInterface(
                        "com.example.PlainGetHeaders",
                        "org.kekrop.web.HeaderGroup",
                        headerMethod("xRequestId", stringType(), null, false));

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);

        Object exactCase = newInstance(implClass, Map.of("X-Request-Id", "abc"));
        Object otherCase = newInstance(implClass, Map.of("x-request-id", "abc"));
        assertThat(invoke(exactCase, "xRequestId")).isEqualTo("abc");
        Throwable thrown = catchThrowable(() -> invoke(otherCase, "xRequestId"));
        assertThat(thrown.getClass().getName())
                .isEqualTo("org.kekrop.web.core.parse.KekropMissingValueException");
    }

    // Pins WEB-HANDLER-GROUPS-7.
    @Test
    @DisplayName(
            "a @Query(def) and a stray @Nullable on a repeated member are ignored: an absent key is an empty list")
    void absentRepeatedMemberIsAnEmptyListWhateverItsNullabilityOrDefault(@TempDir Path dir)
            throws Exception {
        KekropTypeArgument argument = new KekropTypeArgumentBuilder(stringType()).build();
        KekropType listType =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(KekropTypeArgumentList.of(argument))
                        .build();
        KekropPlainMethod nullableWithDefault =
                interfaceMethodBuilder("tags", listType, true)
                        .withAnnotation(
                                new KekropAnnotationBuilder(complexType("org.kekrop.web.Query"))
                                        .withParameter(
                                                "def", complexType(STRING_TYPE_QNAME), "fallback")
                                        .build())
                        .build();
        KekropInterface iface =
                groupInterface(
                        "com.example.TagsDefaultQuery",
                        "org.kekrop.web.QueryGroup",
                        nullableWithDefault);

        Class<?> implClass = generateLoad(dir, List.of(iface), iface);

        assertThat((List<?>) invoke(newInstance(implClass, Map.of()), "tags")).isEmpty();
        assertThat(invoke(newInstance(implClass, Map.of("tags", List.of("x"))), "tags"))
                .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
                .containsExactly("x");
    }

    // Pins WEB-HANDLER-GROUPS-9.
    @Test
    @DisplayName("an enum default is matched case-sensitively against the constants")
    void enumDefaultIsMatchedCaseSensitively(@TempDir Path dir) throws Exception {
        KekropEnum colorEnum = readCompiledEnumFixture(dir, Color.class);
        KekropInterface iface =
                groupInterface(
                        "com.example.LowerColorQuery",
                        "org.kekrop.web.QueryGroup",
                        queryMethod("color", complexType(colorEnum.getQName()), null, "red"));
        Map<String, KekropClass<?>> byQName = new HashMap<>();
        byQName.put(iface.getQName(), iface);
        byQName.put(colorEnum.getQName(), colorEnum);
        KekropPlainClassBuilder implBuilder =
                new KekropPlainClassBuilder(
                        GroupImplementationGenerator.implementationQName(iface.getQName()));

        assertThatThrownBy(() -> GroupImplementationGenerator.generate(implBuilder, iface, byQName))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("'red'");
    }

    // === generation + real-bytecode load harness
    // =======================================================

    @NotNull
    private static Class<?> generateLoad(
            @NotNull Path dir,
            @NotNull List<KekropInterface> classesToResolve,
            @NotNull KekropInterface target)
            throws Exception {
        return generateLoad(dir, classesToResolve, Map.of(), target);
    }

    @NotNull
    private static Class<?> generateLoad(
            @NotNull Path dir,
            @NotNull List<KekropInterface> classesToResolve,
            @NotNull Map<String, KekropClass<?>> extraByQName,
            @NotNull KekropInterface target)
            throws Exception {
        Map<String, KekropClass<?>> byQName = new HashMap<>(extraByQName);
        for (KekropInterface iface : classesToResolve) {
            byQName.put(iface.getQName(), iface);
        }
        for (KekropInterface iface : classesToResolve) {
            writeAndVerify(dir, iface, null);
        }

        String implQName = GroupImplementationGenerator.implementationQName(target.getQName());
        KekropPlainClassBuilder implBuilder = new KekropPlainClassBuilder(implQName);
        GroupImplementationGenerator.generate(implBuilder, target, byQName);
        KekropPlainClass implModel = implBuilder.build();

        URLClassLoader probeLoader = freshLoader(dir);
        writeAndVerify(dir, implModel, new ClasspathExternalCallResolver(probeLoader));
        probeLoader.close();

        URLClassLoader loader = freshLoader(dir);
        return Class.forName(implQName, true, loader);
    }

    /**
     * Copies {@code compiledEnumClass}'s ALREADY-COMPILED {@code .class} (a real javac output, never
     * regenerated) from this test's own classpath into {@code dir} — so the same {@code freshLoader(dir)}
     * a generated implementation loads through can also resolve the enum it names — and reads it back
     * into a {@link KekropEnum} model, the same {@code byQName} shape {@link GroupImplementationGenerator}
     * expects (mirrors {@code TableHandlerPackagePrivateRegistrarEngineIntegrationTest}'s own
     * {@code copyCompiledClassInto}). A hand-built {@code KekropEnumBuilder} fixture is deliberately not
     * used here: a real, loadable enum needs its synthetic {@code values()}/{@code valueOf(String)} and
     * {@code $VALUES} array, which only a real compiler produces.
     */
    @NotNull
    private static KekropEnum readCompiledEnumFixture(
            @NotNull Path dir, @NotNull Class<?> compiledEnumClass) throws Exception {
        String resource = compiledEnumClass.getName().replace('.', '/') + ".class";
        byte[] bytes;
        try (InputStream in =
                GroupImplementationGeneratorTest.class
                        .getClassLoader()
                        .getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + compiledEnumClass.getName()).isNotNull();
            bytes = in.readAllBytes();
        }
        Path target = dir.resolve(resource);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);
        return (KekropEnum) new BytecodeMapper().read(bytes);
    }

    /**
     * Reads {@code compiledInterfaceClass}'s ALREADY-COMPILED {@code .class} bytes (a real javac output)
     * straight into a {@link KekropInterface} model, through the real {@code kekrop-bytecode} read path — the
     * one thing {@code interfaceMethodBuilder}'s hand-built fixtures below can never stand in for:
     * a hand-built member places {@code @Nullable} on the return type, exactly where the (fixed)
     * bug used to look; a genuinely compiled member carries it on the method's own declaration instead,
     * which is what production code reads today. No copy onto disk is needed here (unlike {@link
     * #readCompiledEnumFixture} for an enum, which needs its own real classfile to classload later) —
     * {@link #generateLoad} already re-writes every {@code classesToResolve} entry via {@link
     * BytecodeMapper#write} before loading, so the model read here is what actually matters, not the
     * bytes on disk.
     */
    @NotNull
    private static KekropInterface readCompiledInterfaceFixture(
            @NotNull Class<?> compiledInterfaceClass) throws Exception {
        String resource = compiledInterfaceClass.getName().replace('.', '/') + ".class";
        byte[] bytes;
        try (InputStream in =
                GroupImplementationGeneratorTest.class
                        .getClassLoader()
                        .getResourceAsStream(resource)) {
            assertThat(in)
                    .as("compiled .class for " + compiledInterfaceClass.getName())
                    .isNotNull();
            bytes = in.readAllBytes();
        }
        return (KekropInterface) new BytecodeMapper().read(bytes);
    }

    private static void writeAndVerify(
            @NotNull Path dir,
            @NotNull KekropClass<?> model,
            org.kekrop.bytecode.write.ExternalCallResolver resolver)
            throws Exception {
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
    private static URLClassLoader freshLoader(@NotNull Path dir) throws Exception {
        URL[] urls = {
            dir.toUri().toURL(),
            codeSourceUrl(org.kekrop.web.KekropBadRequestException.class),
            codeSourceUrl(org.kekrop.web.core.parse.ValueParsers.class),
        };
        return new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
    }

    @NotNull
    private static URL codeSourceUrl(@NotNull Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    @NotNull
    private static Object newInstance(@NotNull Class<?> implClass, @NotNull Map<String, ?> raw)
            throws Exception {
        return implClass.getConstructor(Map.class).newInstance(raw);
    }

    @Nullable
    private static Object invoke(@NotNull Object target, @NotNull String methodName)
            throws Exception {
        Method method = target.getClass().getMethod(methodName);
        try {
            return method.invoke(target);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            throw e;
        }
    }

    // === fixtures
    // ======================================================================================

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
    private static KekropPlainMethod queryMethod(
            @NotNull String name,
            @NotNull KekropType type,
            @Nullable String explicitKey,
            boolean nullable) {
        return queryMethod(name, type, explicitKey, null, nullable);
    }

    @NotNull
    private static KekropPlainMethod queryMethod(
            @NotNull String name,
            @NotNull KekropType type,
            @Nullable String explicitKey,
            @Nullable String def) {
        return queryMethod(name, type, explicitKey, def, false);
    }

    @NotNull
    private static KekropPlainMethod queryMethod(
            @NotNull String name,
            @NotNull KekropType type,
            @Nullable String explicitKey,
            @Nullable String def,
            boolean nullable) {
        KekropAnnotationBuilder query =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Query"));
        if (explicitKey != null) {
            query.withParameter("value", complexType(STRING_TYPE_QNAME), explicitKey);
        }
        if (def != null) {
            query.withParameter("def", complexType(STRING_TYPE_QNAME), def);
        }
        return interfaceMethodBuilder(name, type, nullable).withAnnotation(query.build()).build();
    }

    @NotNull
    private static KekropPlainMethod queryListMethod(
            @NotNull String name, @NotNull KekropType elementType) {
        KekropTypeArgument argument = new KekropTypeArgumentBuilder(elementType).build();
        KekropType listType =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(KekropTypeArgumentList.of(argument))
                        .build();
        return interfaceMethodBuilder(name, listType, false)
                .withAnnotation(annotation("org.kekrop.web.Query"))
                .build();
    }

    @NotNull
    private static KekropPlainMethod headerMethod(
            @NotNull String name,
            @NotNull KekropType type,
            @Nullable String explicitKey,
            boolean nullable) {
        KekropAnnotationBuilder header =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Header"));
        if (explicitKey != null) {
            header.withParameter("value", complexType(STRING_TYPE_QNAME), explicitKey);
        }
        return interfaceMethodBuilder(name, type, nullable).withAnnotation(header.build()).build();
    }

    @NotNull
    private static KekropPlainMethod headerListMethod(
            @NotNull String name, @NotNull String explicitKey, @NotNull KekropType elementType) {
        KekropTypeArgument argument = new KekropTypeArgumentBuilder(elementType).build();
        KekropType listType =
                new KekropComplexTypeBuilder()
                        .withQName("java.util.List")
                        .withArgumentList(KekropTypeArgumentList.of(argument))
                        .build();
        KekropAnnotationBuilder header =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Header"))
                        .withParameter("value", complexType(STRING_TYPE_QNAME), explicitKey);
        return interfaceMethodBuilder(name, listType, false).withAnnotation(header.build()).build();
    }

    @NotNull
    private static KekropPlainMethod cookieMethod(
            @NotNull String name,
            @NotNull KekropType type,
            @Nullable String explicitKey,
            boolean nullable) {
        KekropAnnotationBuilder cookie =
                new KekropAnnotationBuilder(complexType("org.kekrop.web.Cookie"));
        if (explicitKey != null) {
            cookie.withParameter("value", complexType(STRING_TYPE_QNAME), explicitKey);
        }
        return interfaceMethodBuilder(name, type, nullable).withAnnotation(cookie.build()).build();
    }

    @NotNull
    private static KekropPlainMethod pathMethod(@NotNull String name, @NotNull KekropType type) {
        return interfaceMethodBuilder(name, type, false).build();
    }

    @NotNull
    private static KekropPlainMethodBuilder interfaceMethodBuilder(
            @NotNull String name, @NotNull KekropType type, boolean nullable) {
        KekropReturnType returnType = new KekropReturnTypeBuilder(type).build();
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name)
                        .withReturnType(returnType)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.ABSTRACT)
                        .withOwnClass(dummyOwner());
        // @Nullable is a DECLARATION annotation on the member itself, never a type
        // annotation on its return type — this hand-built fixture now places it where production
        // code
        // (and a genuinely compiled javac member) actually carries it, so it stays useful as a
        // priority/default-interaction fixture alongside — never instead of — the real-compile
        // oracle
        // in nullableMemberReadThroughTheRealReadPathYieldsNullNotA400.
        if (nullable) {
            builder = builder.withAnnotation(annotation(NULLABLE_QNAME));
        }
        return builder;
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
    private static KekropType stringType() {
        return complexType(STRING_TYPE_QNAME);
    }

    @NotNull
    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    @NotNull
    private static KekropType longType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.LONG).build();
    }

    @NotNull
    private static KekropType bigDecimalType() {
        return complexType("java.math.BigDecimal");
    }

    /** A throwaway owning class required by the method builder; never asserted on. */
    @NotNull
    private static KekropClass<?> dummyOwner() {
        return new KekropPlainClassBuilder("com.example.Owner").build();
    }
}
