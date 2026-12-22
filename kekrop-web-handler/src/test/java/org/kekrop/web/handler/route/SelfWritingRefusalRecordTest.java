package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.kekrop.web.handler.route.BodyTypeFixtures.record;
import static org.kekrop.web.handler.route.BodyTypeFixtures.returningRoute;
import static org.kekrop.web.handler.route.BodyTypeFixtures.sources;
import static org.kekrop.web.handler.route.OutcomeFixtures.controller;

import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Task #1076: a refusal record that writes its own JSON fails the build, because a refusal body is one member per
 * record component. A class that writes itself anywhere else, and a serializer on a single component, still build.
 */
class SelfWritingRefusalRecordTest {

    private static final String PROBE = "com.example.ProbeController";

    private static final String JSON_VALUE = "@com.fasterxml.jackson.annotation.JsonValue ";

    private static final String JSON_SERIALIZE =
            "@com.fasterxml.jackson.databind.annotation.JsonSerialize("
                    + "using = com.fasterxml.jackson.databind.ser.std.ToStringSerializer.class) ";

    private static final String JSON_VALUE_OFF =
            "@com.fasterxml.jackson.annotation.JsonValue(false) ";

    private static final String SERIALIZE =
            "@com.fasterxml.jackson.databind.annotation.JsonSerialize";

    private static final String TYPING_ONLY =
            SERIALIZE
                    + "(typing = com.fasterxml.jackson.databind.annotation.JsonSerialize.Typing.STATIC) ";

    private static final String CONVERTED = SERIALIZE + "(converter = com.example.Conv.class) ";

    private static final String CONVERTER =
            "package com.example; public class Conv extends "
                    + "com.fasterxml.jackson.databind.util.StdConverter<Object, String> { "
                    + "public String convert(Object value) { return \"c\"; } }";

    /** The annotation {@code com.example.<name>}, a bundle that stands for {@code inside}. */
    @NotNull
    private static String bundle(@NotNull String name, @NotNull String inside) {
        return "package com.example; "
                + "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) "
                + "@com.fasterxml.jackson.annotation.JacksonAnnotationsInside "
                + inside
                + "public @interface "
                + name
                + " {}";
    }

    /**
     * A {@code PriceChanged} annotated {@code annotations}, with the bundles {@code @Whole} (a serializer),
     * {@code @Typed} (typing only), {@code @WholeFirst} and {@code @TypedFirst} (both, in that order).
     */
    @NotNull
    private static Arguments ordered(@NotNull String annotations) {
        return selfWriting(
                annotations,
                "@JsonSerialize",
                sealedRefusal("", ""),
                refusal(annotations, "String at", "Refusal", ""),
                serializerBundles());
    }

    @NotNull
    private static String[] serializerBundles() {
        return new String[] {
            "com.example.Whole",
            bundle("Whole", JSON_SERIALIZE),
            "com.example.Typed",
            bundle("Typed", TYPING_ONLY),
            "com.example.WholeFirst",
            bundle("WholeFirst", "@Whole " + TYPING_ONLY),
            "com.example.TypedFirst",
            bundle("TypedFirst", TYPING_ONLY + "@Whole ")
        };
    }

    /** Two bundles of {@code @JsonValue}: {@code @Text} switches it on, {@code @Mute} off. */
    @NotNull
    private static String[] valueBundles() {
        return new String[] {
            "com.example.Text",
            bundle("Text", JSON_VALUE),
            "com.example.Mute",
            bundle("Mute", JSON_VALUE_OFF)
        };
    }

    /** A second interface {@code Silenced} that is no refusal type of its own. */
    @NotNull
    private static String silenced() {
        return "package com.example; public interface Silenced { "
                + JSON_VALUE_OFF
                + "String text(); }";
    }

    /** The sealed {@code Refusal}, carrying {@code annotation} and declaring {@code members}. */
    @NotNull
    private static String sealedRefusal(@NotNull String annotation, @NotNull String members) {
        return "package com.example; import org.kekrop.web.KekropRefusal; "
                + annotation
                + "public sealed interface Refusal extends KekropRefusal permits PriceChanged { "
                + members
                + " }";
    }

    /** An interface {@code Written} that is no refusal type of its own. */
    @NotNull
    private static String helper(@NotNull String annotation, @NotNull String members) {
        return "package com.example; "
                + annotation
                + "public interface Written { "
                + members
                + " }";
    }

    /** The refusal record {@code PriceChanged}, with {@code members} besides its {@code detail()}. */
    @NotNull
    private static String refusal(
            @NotNull String annotation,
            @NotNull String components,
            @NotNull String implemented,
            @NotNull String members) {
        return OutcomeFixtures.refusalRecord(
                        "PriceChanged",
                        implemented,
                        "@StatusCode(409) @ErrorCode(\"PRICE_CHANGED\") " + annotation,
                        components,
                        "\"changed\"")
                .replace("@Override", members + "\n    @Override");
    }

    /** The sources of a route returning {@code Outcome<success, Refusal>}, plus {@code declarations}. */
    @NotNull
    private static Map<String, String> route(
            @NotNull String success, @NotNull String... declarations) {
        Map<String, String> sources = sources(declarations);
        sources.put("com.example.Item", OutcomeFixtures.ITEM_SOURCE);
        sources.put(
                PROBE,
                controller("ProbeController", returningRoute("Outcome<" + success + ", Refusal>")));
        return sources;
    }

    @NotNull
    private static Arguments selfWriting(
            @NotNull String place,
            @NotNull String annotation,
            @NotNull String sealed,
            @NotNull String record,
            @NotNull String... helpers) {
        Map<String, String> sources =
                route("Item", "com.example.Refusal", sealed, "com.example.PriceChanged", record);
        sources.putAll(sources(helpers));
        return Arguments.of(place, annotation, sources);
    }

    static Stream<Arguments> selfWritingRefusals() {
        String plain = sealedRefusal("", "");
        String text = "public String text() { return at; }";
        return Stream.of(
                selfWriting(
                        "@JsonValue on a method",
                        "@JsonValue",
                        plain,
                        refusal("", "String at", "Refusal", JSON_VALUE + text)),
                selfWriting(
                        "@JsonValue on a component",
                        "@JsonValue",
                        plain,
                        refusal("", JSON_VALUE + "String at", "Refusal", "")),
                selfWriting(
                        "a class-level @JsonSerialize",
                        "@JsonSerialize",
                        plain,
                        refusal(JSON_SERIALIZE, "String at", "Refusal", "")),
                selfWriting(
                        "@JsonValue inherited from an interface",
                        "@JsonValue",
                        plain,
                        refusal("", "String at", "Refusal, Written", text),
                        "com.example.Written",
                        helper("", JSON_VALUE + "String text();")),
                selfWriting(
                        "@JsonSerialize inherited from an interface",
                        "@JsonSerialize",
                        plain,
                        refusal("", "String at", "Refusal, Written", ""),
                        "com.example.Written",
                        helper(JSON_SERIALIZE, "")),
                selfWriting(
                        "@JsonValue inherited from the sealed refusal interface",
                        "@JsonValue",
                        sealedRefusal("", JSON_VALUE + "String text();"),
                        refusal("", "String at", "Refusal", text)),
                selfWriting(
                        "@JsonSerialize inherited from the sealed refusal interface",
                        "@JsonSerialize",
                        sealedRefusal(JSON_SERIALIZE, ""),
                        refusal("", "String at", "Refusal", "")),
                selfWriting(
                        "@JsonValue on the interface listed before the one that switches it off",
                        "@JsonValue",
                        plain,
                        refusal("", "String at", "Refusal, Written, Silenced", text),
                        "com.example.Written",
                        helper("", JSON_VALUE + "String text();"),
                        "com.example.Silenced",
                        silenced()),
                selfWriting(
                        "@JsonValue on another member than the one switched off",
                        "@JsonValue",
                        plain,
                        refusal(
                                "",
                                "String at",
                                "Refusal",
                                JSON_VALUE_OFF
                                        + text
                                        + " "
                                        + JSON_VALUE
                                        + "public String other() { return at; }")),
                selfWriting(
                        "a class-level @JsonSerialize with a converter",
                        "@JsonSerialize",
                        plain,
                        refusal(CONVERTED, "String at", "Refusal", ""),
                        "com.example.Conv",
                        CONVERTER),
                selfWriting(
                        "a bundled class-level @JsonSerialize",
                        "@JsonSerialize",
                        plain,
                        refusal("@Whole ", "String at", "Refusal", ""),
                        "com.example.Whole",
                        bundle("Whole", JSON_SERIALIZE)),
                selfWriting(
                        "a bundled @JsonValue on a method",
                        "@JsonValue",
                        plain,
                        refusal("", "String at", "Refusal", "@Text " + text),
                        "com.example.Text",
                        bundle("Text", JSON_VALUE)),
                selfWriting(
                        "a bundled @JsonValue on a component",
                        "@JsonValue",
                        plain,
                        refusal("", "@Text String at", "Refusal", ""),
                        "com.example.Text",
                        bundle("Text", JSON_VALUE)),
                selfWriting(
                        "a @JsonValue in a bundle of a bundle",
                        "@JsonValue",
                        plain,
                        refusal("", "String at", "Refusal", "@Outer " + text),
                        "com.example.Outer",
                        bundle("Outer", "@Text "),
                        "com.example.Text",
                        bundle("Text", JSON_VALUE)),
                selfWriting(
                        "a bundled @JsonValue declared after @JsonValue(false)",
                        "@JsonValue",
                        plain,
                        refusal("", "String at", "Refusal", JSON_VALUE_OFF + "@Text " + text),
                        "com.example.Text",
                        bundle("Text", JSON_VALUE)),
                ordered("@Whole " + TYPING_ONLY),
                ordered("@Whole @Typed "),
                ordered("@WholeFirst "),
                selfWriting(
                        "a bundle that switches @JsonValue on after one that switches it off",
                        "@JsonValue",
                        plain,
                        refusal("", "String at", "Refusal", "@Mute @Text " + text),
                        valueBundles()),
                selfWriting(
                        "a bundled @JsonValue inherited by a record accessor",
                        "@JsonValue",
                        plain,
                        refusal("", "String at", "Refusal, Written", ""),
                        "com.example.Written",
                        helper("", "@Text String at();"),
                        "com.example.Text",
                        bundle("Text", JSON_VALUE)));
    }

    // Pins WEB-HANDLER-OUTCOME-18, WEB-HANDLER-BODYTYPES-7.
    @ParameterizedTest(name = "{0}")
    @MethodSource("selfWritingRefusals")
    @DisplayName(
            "ERROR: a refusal record that writes itself fails the build, naming the route, the record, the "
                    + "annotation and the reason")
    void selfWritingRefusalRecordFailsTheBuild(
            @NotNull String place,
            @NotNull String annotation,
            @NotNull Map<String, String> sources,
            @TempDir Path dir) {
        assertThatThrownBy(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(PROBE)
                .hasMessageContaining("probe")
                .hasMessageContaining("com.example.PriceChanged")
                .hasMessageContaining(annotation)
                .hasMessageContaining("component");
    }

    static Stream<Arguments> allowed() {
        String refusal = refusal("", "String at", "Refusal", "");
        String byValue =
                record("Price", "@NotNull String amount")
                        .replace(
                                "{\n}",
                                "{ " + JSON_VALUE + "public String text() { return amount; } }");
        String byClass =
                record("Price", "@NotNull String amount")
                        .replace("public record", JSON_SERIALIZE + "public record");
        String text = "public String text() { return at; }";
        return Stream.of(
                allowedCase(
                        "a typing-only @JsonSerialize before a bundled serializer",
                        "Item",
                        refusal(TYPING_ONLY + "@Whole ", "String at", "Refusal", ""),
                        serializerBundles()),
                allowedCase(
                        "a typing-only bundle before a serializer bundle",
                        "Item",
                        refusal("@Typed @Whole ", "String at", "Refusal", ""),
                        serializerBundles()),
                allowedCase(
                        "a bundle that declares typing before its serializer",
                        "Item",
                        refusal("@TypedFirst ", "String at", "Refusal", ""),
                        serializerBundles()),
                allowedCase(
                        "a bundle that switches @JsonValue off after one that switches it on",
                        "Item",
                        refusal("", "String at", "Refusal", "@Text @Mute " + text),
                        valueBundles()),
                allowedCase(
                        "@JsonValue on a static method",
                        "Item",
                        refusal(
                                "",
                                "String at",
                                "Refusal",
                                JSON_VALUE + "public static String text() { return \"x\"; }")),
                allowedCase(
                        "@JsonValue on a method with a parameter",
                        "Item",
                        refusal(
                                "",
                                "String at",
                                "Refusal",
                                JSON_VALUE + "public String text(int n) { return at; }")),
                allowedCase(
                        "a class-level @JsonSerialize with typing only",
                        "Item",
                        refusal(TYPING_ONLY, "String at", "Refusal", "")),
                allowedCase(
                        "a typing-only @JsonSerialize over an inherited one with a serializer",
                        "Item",
                        refusal(TYPING_ONLY, "String at", "Refusal, Written", ""),
                        "com.example.Written",
                        helper(JSON_SERIALIZE, "")),
                allowedCase(
                        "a bundled @JsonValue switched off by a later @JsonValue(false)",
                        "Item",
                        refusal("", "String at", "Refusal", "@Text " + JSON_VALUE_OFF + text),
                        "com.example.Text",
                        bundle("Text", JSON_VALUE)),
                allowedCase(
                        "@JsonValue(false) on a method of a refusal record",
                        "Item",
                        refusal("", "String at", "Refusal", JSON_VALUE_OFF + text)),
                allowedCase(
                        "@JsonValue(false) on the override of an interface @JsonValue",
                        "Item",
                        refusal("", "String at", "Refusal, Written", JSON_VALUE_OFF + text),
                        "com.example.Written",
                        helper("", JSON_VALUE + "String text();")),
                allowedCase(
                        "@JsonValue(false) on the component that overrides an interface @JsonValue",
                        "Item",
                        refusal("", JSON_VALUE_OFF + "String text", "Refusal, Written", ""),
                        "com.example.Written",
                        helper("", JSON_VALUE + "String text();")),
                allowedCase(
                        "@JsonValue switched off by the interface listed first",
                        "Item",
                        refusal("", "String at", "Refusal, Silenced, Written", text),
                        "com.example.Written",
                        helper("", JSON_VALUE + "String text();"),
                        "com.example.Silenced",
                        silenced()),
                allowedCase(
                        "@JsonSerialize on a single component of a refusal record",
                        "Item",
                        refusal("", JSON_SERIALIZE + "String at", "Refusal", "")),
                allowedCase(
                        "a success value with @JsonValue",
                        "Price",
                        refusal,
                        "com.example.Price",
                        byValue),
                allowedCase(
                        "a success value with a class-level @JsonSerialize",
                        "Price",
                        refusal,
                        "com.example.Price",
                        byClass),
                allowedCase(
                        "a self-writing member of a success DTO",
                        "Root",
                        refusal,
                        "com.example.Root",
                        record("Root", "@NotNull Price price"),
                        "com.example.Price",
                        byValue),
                allowedCase(
                        "a self-writing member of a refusal record",
                        "Item",
                        refusal("", "@NotNull Price price", "Refusal", ""),
                        "com.example.Price",
                        byValue));
    }

    @NotNull
    private static Arguments allowedCase(
            @NotNull String place,
            @NotNull String success,
            @NotNull String record,
            @NotNull String... helpers) {
        Map<String, String> sources =
                route(
                        success,
                        "com.example.Refusal",
                        sealedRefusal("", ""),
                        "com.example.PriceChanged",
                        record);
        sources.putAll(sources(helpers));
        return Arguments.of(place, sources);
    }

    // Pins WEB-HANDLER-OUTCOME-18, WEB-HANDLER-BODYTYPES-7.
    @ParameterizedTest(name = "{0}")
    @MethodSource("allowed")
    @DisplayName("a serializer on one component, and a class that writes itself elsewhere, build")
    void selfWritingOutsideTheRefusalRecordBuilds(
            @NotNull String place, @NotNull Map<String, String> sources, @TempDir Path dir) {
        assertThatCode(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, HttpVerb.GET))
                .doesNotThrowAnyException();
    }

    static Stream<Arguments> switchedOffSuccessValues() {
        String time = "java.time.LocalDateTime at";
        String text = "public String text() { return \"x\"; }";
        String own = record("Price", time).replace("{\n}", "{ " + JSON_VALUE_OFF + text + " }");
        String override =
                record("Price", time)
                        .replace("{\n}", "implements Written { " + JSON_VALUE_OFF + text + " }");
        String base = "package com.example; public class Base { " + JSON_VALUE + text + " }";
        String subclass =
                "package com.example; public class Price extends Base { public java.time.LocalDateTime at; @Override "
                        + JSON_VALUE_OFF
                        + text
                        + " }";
        return Stream.of(
                Arguments.of("on the method", sources("com.example.Price", own)),
                Arguments.of(
                        "on the override of an interface",
                        sources(
                                "com.example.Price",
                                override,
                                "com.example.Written",
                                helper("", JSON_VALUE + "String text();"))),
                Arguments.of(
                        "on the override of a superclass",
                        sources("com.example.Price", subclass, "com.example.Base", base)));
    }

    // Pins WEB-HANDLER-BODYTYPES-7.
    @ParameterizedTest(name = "{0}")
    @MethodSource("switchedOffSuccessValues")
    @DisplayName("@JsonValue(false) does not exempt a success value from the response walk")
    void switchedOffJsonValueIsStillJudged(
            @NotNull String place, @NotNull Map<String, String> price, @TempDir Path dir) {
        Map<String, String> sources = route("Price", "com.example.Refusal", sealedRefusal("", ""));
        sources.put("com.example.PriceChanged", refusal("", "String at", "Refusal", ""));
        sources.putAll(price);

        assertThatThrownBy(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("java.time.LocalDateTime");
    }

    // Pins WEB-HANDLER-BODYTYPES-7, WEB-HANDLER-OUTCOME-18.
    @ParameterizedTest(name = "{0}")
    @ValueSource(
            strings = {
                JSON_VALUE + "public static String text() { return \"x\"; }",
                JSON_VALUE + "public String text(int n) { return \"x\"; }"
            })
    @DisplayName("the limits on a refusal record do not narrow the exemption of a success value")
    void refusalLimitsDoNotNarrowTheExemption(@NotNull String member, @TempDir Path dir) {
        Map<String, String> sources = route("Price", "com.example.Refusal", sealedRefusal("", ""));
        sources.put("com.example.PriceChanged", refusal("", "String at", "Refusal", ""));
        sources.putAll(
                sources(
                        "com.example.Price",
                        record("Price", "java.time.LocalDateTime at")
                                .replace("{\n}", "{ " + member + " }")));

        assertThatCode(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, HttpVerb.GET))
                .doesNotThrowAnyException();
    }

    static Stream<Arguments> refusalsThatDoNotWriteThemselves() {
        String time = "java.time.LocalDateTime when";
        return Stream.of(
                Arguments.of(
                        "a typing-only @JsonSerialize", refusal(TYPING_ONLY, time, "Refusal", "")),
                Arguments.of(
                        "a static @JsonValue",
                        refusal(
                                "",
                                time,
                                "Refusal",
                                JSON_VALUE + "public static String text() { return \"x\"; }")),
                Arguments.of(
                        "a @JsonValue with a parameter",
                        refusal(
                                "",
                                time,
                                "Refusal",
                                JSON_VALUE + "public String text(int n) { return \"x\"; }")));
    }

    // Pins WEB-HANDLER-BODYTYPES-7, WEB-HANDLER-BODYTYPES-6.
    @ParameterizedTest(name = "{0}")
    @MethodSource("refusalsThatDoNotWriteThemselves")
    @DisplayName("a refusal record that does not write itself is walked")
    void refusalRecordThatDoesNotWriteItselfIsJudged(
            @NotNull String place, @NotNull String record, @TempDir Path dir) {
        Map<String, String> sources =
                route(
                        "Item",
                        "com.example.Refusal",
                        sealedRefusal("", ""),
                        "com.example.PriceChanged",
                        record);

        assertThatThrownBy(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, HttpVerb.GET))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining("java.time.LocalDateTime")
                .hasMessageContaining("when");
    }

    // Pins WEB-HANDLER-BODYTYPES-7, WEB-HANDLER-OUTCOME-18.
    @Test
    @DisplayName("a success value with a typing-only @JsonSerialize keeps its exemption")
    void typingOnlySuccessValueKeepsTheExemption(@TempDir Path dir) {
        Map<String, String> sources = route("Price", "com.example.Refusal", sealedRefusal("", ""));
        sources.put("com.example.PriceChanged", refusal("", "String at", "Refusal", ""));
        sources.putAll(
                sources(
                        "com.example.Price",
                        record("Price", "java.time.LocalDateTime at")
                                .replace("public record", TYPING_ONLY + "public record")));

        assertThatCode(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, HttpVerb.GET))
                .doesNotThrowAnyException();
    }

    // Pins WEB-HANDLER-OUTCOME-19.
    @Test
    @DisplayName("known gap: a @JsonValue inherited from an interface default method is not seen")
    void jsonValueOnAnInterfaceDefaultMethodBuilds(@TempDir Path dir) {
        Map<String, String> sources =
                route(
                        "Item",
                        "com.example.Refusal",
                        sealedRefusal("", ""),
                        "com.example.PriceChanged",
                        refusal("", "String at", "Refusal, Written", ""),
                        "com.example.Written",
                        helper("", JSON_VALUE + "default String text() { return \"x\"; }"));

        assertThatCode(() -> BodyTypeFixtures.buildRoutes(dir, sources, PROBE, HttpVerb.GET))
                .doesNotThrowAnyException();
    }
}
