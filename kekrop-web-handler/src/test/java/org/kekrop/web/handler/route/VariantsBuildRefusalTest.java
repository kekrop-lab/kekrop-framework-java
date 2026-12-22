package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.EngineLog;
import org.kekrop.model.ast.class_.KekropClass;

/**
 * Task #952, the build refusals of a malformed {@code @Variants} union: every case compiles real sources with the
 * real {@code javac}, reads them back through the bytecode mapper and builds the route table, which must fail with a
 * {@link RouteTableException} naming the interface and the offending type or member.
 */
class VariantsBuildRefusalTest {

    private static final String BAD_CONTROLLER = "com.example.BadController";

    // Pins WEB-HANDLER-VARIANTS-1, WEB-HANDLER-VARIANTS-2, WEB-HANDLER-VARIANTS-3,
    // WEB-HANDLER-VARIANTS-4, WEB-HANDLER-VARIANTS-5.
    @Test
    @DisplayName(
            "a well-formed pair of unions as a body, a List body and a response builds with no refusal")
    void wellFormedUnionsBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                VariantsFixtures.plus(
                        VariantsFixtures.unionSources(),
                        BAD_CONTROLLER,
                        VariantsFixtures.controller(
                                "BadController",
                                VariantsFixtures.postRoute("one", "/one", "Change"),
                                VariantsFixtures.postRoute(
                                        "many", "/many", "java.util.List<Change>"),
                                """
                                    @Get("/current")
                                    public static @NotNull Change current() {
                                        return new Strength(1);
                                    }
                                """));

        RouteTable table = build(dir, sources);

        assertThat(table.entries())
                .extracting(RouteEntry::path)
                .containsExactlyInAnyOrder("/one", "/many", "/current");
    }

    // Pins WEB-HANDLER-VARIANTS-2.
    @Test
    @DisplayName(
            "ERROR: @Variants on an interface that is not sealed fails the build, naming the interface")
    void variantsOnNonSealedInterfaceFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                shapeSources(
                        """
                        package com.example;
                        import org.kekrop.web.Variants;
                        @Variants(by = "type")
                        public interface Shape {
                        }
                        """);
        sources.put(
                "com.example.Circle", variantRecord("Circle", "circle", "Shape", "double radius"));

        assertRefused(dir, sources, "Shape");
    }

    // Pins WEB-HANDLER-VARIANTS-2.
    @Test
    @DisplayName("ERROR: @Variants on a class fails the build, naming the type")
    void variantsOnClassFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                shapeSources(
                        """
                        package com.example;
                        import org.kekrop.web.Variants;
                        @Variants(by = "type")
                        public class Shape {
                        }
                        """);

        assertRefused(dir, sources, "Shape");
    }

    // Pins WEB-HANDLER-VARIANTS-2.
    @Test
    @DisplayName("ERROR: a blank discriminator name fails the build, naming the interface")
    void blankDiscriminatorNameFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                shapeSources(
                        """
                        package com.example;
                        import org.kekrop.web.Variants;
                        @Variants(by = "  ")
                        public sealed interface Shape permits Circle {
                        }
                        """);
        sources.put(
                "com.example.Circle", variantRecord("Circle", "circle", "Shape", "double radius"));

        assertRefused(dir, sources, "Shape");
    }

    // Pins WEB-HANDLER-VARIANTS-3.
    @Test
    @DisplayName(
            "ERROR: a permitted subtype that is a class and not a record fails the build, naming the union and the subtype")
    void permittedClassFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = shapeSources(sealedShape("Circle"));
        sources.put(
                "com.example.Circle",
                """
                package com.example;
                import org.kekrop.web.Variant;
                @Variant("circle")
                public final class Circle implements Shape {
                }
                """);

        assertRefused(dir, sources, "Shape", "Circle");
    }

    // Pins WEB-HANDLER-VARIANTS-3.
    @Test
    @DisplayName(
            "ERROR: a permitted sealed sub-interface fails the build, naming the union and the sub-interface")
    void permittedSealedSubInterfaceFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = shapeSources(sealedShape("Round"));
        sources.put(
                "com.example.Round",
                """
                package com.example;
                import org.kekrop.web.Variant;
                @Variant("round")
                public sealed interface Round extends Shape permits Circle {
                }
                """);
        sources.put(
                "com.example.Circle",
                """
                package com.example;
                public record Circle(double radius) implements Round {
                }
                """);

        assertRefused(dir, sources, "Shape", "Round");
    }

    // Pins WEB-HANDLER-VARIANTS-3.
    @Test
    @DisplayName(
            "ERROR: a permitted record without @Variant fails the build, naming the union and the record")
    void permittedRecordWithoutVariantFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = shapeSources(sealedShape("Circle"));
        sources.put(
                "com.example.Circle",
                """
                package com.example;
                public record Circle(double radius) implements Shape {
                }
                """);

        assertRefused(dir, sources, "Shape", "Circle");
    }

    // Pins WEB-HANDLER-VARIANTS-3.
    @Test
    @DisplayName("ERROR: a blank tag fails the build, naming the union and the record")
    void blankTagFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = shapeSources(sealedShape("Circle"));
        sources.put("com.example.Circle", variantRecord("Circle", " ", "Shape", "double radius"));

        assertRefused(dir, sources, "Shape", "Circle");
    }

    // Pins WEB-HANDLER-VARIANTS-3.
    @Test
    @DisplayName(
            "ERROR: two permitted subtypes with one tag fail the build, naming the union and the tag")
    void repeatedTagFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = shapeSources(sealedShape("Circle, Square"));
        sources.put("com.example.Circle", variantRecord("Circle", "dup", "Shape", "double radius"));
        sources.put("com.example.Square", variantRecord("Square", "dup", "Shape", "double side"));

        assertRefused(dir, sources, "Shape", "dup");
    }

    // Pins WEB-HANDLER-VARIANTS-4.
    @Test
    @DisplayName(
            "ERROR: a variant member named like the discriminator fails the build, naming the union, the variant and the member")
    void memberNamedLikeTheDiscriminatorFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = shapeSources(sealedShape("Circle"));
        sources.put(
                "com.example.Circle",
                variantRecord("Circle", "circle", "Shape", "@NotNull String type"));

        assertRefused(dir, sources, "Shape", "Circle", "type");
    }

    // Pins WEB-HANDLER-VARIANTS-4.
    @Test
    @DisplayName(
            "ERROR: a variant member whose @JsonProperty name equals the discriminator fails the build too")
    void renamedMemberNamedLikeTheDiscriminatorFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = shapeSources(sealedShape("Circle"));
        sources.put(
                "com.example.Circle",
                variantRecord(
                        "Circle",
                        "circle",
                        "Shape",
                        "@NotNull @com.fasterxml.jackson.annotation.JsonProperty(\"type\") String kindName"));

        assertRefused(dir, sources, "Shape", "Circle");
    }

    // Pins WEB-HANDLER-VARIANTS-5.
    @Test
    @DisplayName(
            "ERROR: a record permitted by two @Variants interfaces fails the build, naming the record and both interfaces")
    void recordInTwoUnionsFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = shapeSources(sealedShape("Circle"));
        sources.put(
                "com.example.Figure",
                """
                package com.example;
                import org.kekrop.web.Variants;
                @Variants(by = "kind")
                public sealed interface Figure permits Circle {
                }
                """);
        sources.put(
                "com.example.Circle",
                """
                package com.example;
                import org.kekrop.web.Variant;
                @Variant("circle")
                public record Circle(double radius) implements Shape, Figure {
                }
                """);

        assertRefused(dir, sources, "Circle", "Shape", "Figure");
    }

    // Pins WEB-HANDLER-VARIANTS-1, WEB-HANDLER-VARIANTS-2.
    @Test
    @DisplayName("ERROR: a malformed union reached only as a route response fails the build")
    void malformedUnionAsResponseFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                VariantsFixtures.plus(
                        nonSealedShape(),
                        BAD_CONTROLLER,
                        VariantsFixtures.controller(
                                "BadController",
                                """
                                    @Get("/current")
                                    public static @NotNull Shape current() {
                                        throw new IllegalStateException();
                                    }
                                """));

        assertRefused(dir, sources, "Shape");
    }

    // Pins WEB-HANDLER-VARIANTS-1, WEB-HANDLER-VARIANTS-2.
    @Test
    @DisplayName(
            "ERROR: a malformed union reached only as the element of a List body fails the build")
    void malformedUnionAsListElementFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                VariantsFixtures.plus(
                        nonSealedShape(),
                        BAD_CONTROLLER,
                        VariantsFixtures.controller(
                                "BadController",
                                VariantsFixtures.postRoute(
                                        "many", "/many", "java.util.List<Shape>")));

        assertRefused(dir, sources, "Shape");
    }

    // Pins WEB-HANDLER-VARIANTS-1, WEB-HANDLER-VARIANTS-2.
    @Test
    @DisplayName(
            "ERROR: a malformed union reached only as a record component of a body DTO fails the build")
    void malformedUnionAsRecordComponentFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                VariantsFixtures.plus(
                        nonSealedShape(),
                        "com.example.Holder",
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        public record Holder(@NotNull Shape shape) {
                        }
                        """);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("one", "/one", "Holder")));

        assertRefused(dir, sources, "Shape");
    }

    // Pins WEB-HANDLER-VARIANTS-1, WEB-HANDLER-VARIANTS-2.
    @Test
    @DisplayName(
            "ERROR: a malformed union that is a member of a variant record of a well-formed union fails the build")
    void malformedUnionInsideAVariantFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources =
                VariantsFixtures.plus(
                        nonSealedShape(),
                        "com.example.Holder",
                        """
                        package com.example;
                        import org.jetbrains.annotations.NotNull;
                        import org.kekrop.web.Variant;
                        @Variant("holder")
                        public record Holder(@NotNull Shape shape) implements Outer {
                        }
                        """);
        sources.put(
                "com.example.Outer",
                """
                package com.example;
                import org.kekrop.web.Variants;
                @Variants(by = "type")
                public sealed interface Outer permits Holder {
                }
                """);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("one", "/one", "Outer")));

        assertRefused(dir, sources, "Shape");
    }

    // Pins WEB-HANDLER-VARIANTS-2.
    @Test
    @DisplayName(
            "ERROR: @Variants on an enum reached only as a response member fails the build, naming the enum")
    void variantsOnEnumAsResponseMemberFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = enumSources();
        sources.put(
                "com.example.Holder",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Holder(@NotNull Kind kind) {
                }
                """);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController",
                        """
                            @Get("/current")
                            public static @NotNull Holder current() {
                                throw new IllegalStateException();
                            }
                        """));

        assertRefused(dir, sources, "Kind");
    }

    // Pins WEB-HANDLER-VARIANTS-2.
    @Test
    @DisplayName(
            "ERROR: @Variants on an enum reached only inside a body DTO the body check skips fails the build, "
                    + "naming the enum")
    void variantsOnEnumInsideAnUncheckedBodyFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = enumSources();
        sources.put(
                "com.example.Skipped",
                """
                package com.example;
                @com.fasterxml.jackson.annotation.JsonTypeInfo(use = com.fasterxml.jackson.annotation.JsonTypeInfo.Id.NAME)
                public class Skipped {
                    public Kind kind;
                }
                """);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("one", "/one", "Skipped")));

        assertRefused(dir, sources, "Kind");
    }

    // Pins WEB-HANDLER-VARIANTS-1, WEB-HANDLER-VARIANTS-3.
    @Test
    @DisplayName(
            "ERROR: a malformed union reached only through the message DTO of an @OnMessage callback fails the "
                    + "build, naming the union and the offending record")
    void malformedUnionInSocketMessageFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = malformedShapeSources();
        sources.put(
                "com.example.Holder",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Holder(@NotNull Shape shape) {
                }
                """);
        sources.put(
                SOCKET,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.OnMessage;
                import org.kekrop.web.Socket;
                @Socket("/hero")
                public class HeroSocket {
                    @OnMessage("hold")
                    public static void onHold(@NotNull Holder msg) {
                    }
                }
                """);

        assertSocketRefused(dir, sources, "Shape", "Circle");
    }

    // Pins WEB-HANDLER-VARIANTS-1, WEB-HANDLER-VARIANTS-3.
    @Test
    @DisplayName(
            "ERROR: a malformed union reached only through the return type of an @OnMessage callback fails the "
                    + "build, naming the union and the offending record")
    void malformedUnionInSocketReplyFailsTheBuild(@TempDir Path dir) throws Exception {
        Map<String, String> sources = malformedShapeSources();
        sources.put(
                SOCKET,
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.OnMessage;
                import org.kekrop.web.Socket;
                import org.kekrop.web.ToSender;
                @Socket("/hero")
                public class HeroSocket {
                    @OnMessage("ping")
                    @ToSender
                    public static @NotNull Shape onPing(@NotNull String msg) {
                        throw new IllegalStateException();
                    }
                }
                """);

        assertSocketRefused(dir, sources, "Shape", "Circle");
    }

    private static final String SOCKET = "com.example.HeroSocket";

    /** A sealed union {@code Shape} whose one permitted record {@code Circle} has no {@code @Variant}. */
    @NotNull
    private static Map<String, String> malformedShapeSources() {
        Map<String, String> sources = sealedShapeSources();
        sources.put("com.example.Shape", sealedShape("Circle"));
        sources.put(
                "com.example.Circle",
                """
                package com.example;
                public record Circle(double radius) implements Shape {
                }
                """);
        return sources;
    }

    /** An enum {@code Kind} carrying {@code @Variants}. */
    @NotNull
    private static Map<String, String> enumSources() {
        Map<String, String> sources = sealedShapeSources();
        sources.put(
                "com.example.Kind",
                """
                package com.example;
                import org.kekrop.web.Variants;
                @Variants(by = "type")
                public enum Kind {
                    A, B
                }
                """);
        return sources;
    }

    private static void assertSocketRefused(
            @NotNull Path dir, @NotNull Map<String, String> sources, @NotNull String... mentioned)
            throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        VariantsFixtures.FragmentContext ctx =
                new VariantsFixtures.FragmentContext(
                        VariantsFixtures.plainClassOf(compiled, SOCKET),
                        VariantsFixtures.neighborsOf(compiled, SOCKET));

        var thrown = assertThatThrownBy(() -> SocketAsyncApiGenerator.generate(ctx));

        thrown.isInstanceOf(RouteTableException.class);
        for (String name : mentioned) {
            thrown.hasMessageContaining(name);
        }
    }

    @NotNull
    private static Map<String, String> sealedShapeSources() {
        return new LinkedHashMap<>();
    }

    /** {@code Shape} as the one union of the case, plus a controller whose POST body is {@code Shape}. */
    @NotNull
    private static Map<String, String> shapeSources(@NotNull String shapeSource) {
        Map<String, String> sources = sealedShapeSources();
        sources.put("com.example.Shape", shapeSource);
        sources.put(
                BAD_CONTROLLER,
                VariantsFixtures.controller(
                        "BadController", VariantsFixtures.postRoute("one", "/one", "Shape")));
        return sources;
    }

    @NotNull
    private static String sealedShape(@NotNull String permits) {
        return """
        package com.example;
        import org.kekrop.web.Variants;
        @Variants(by = "type")
        public sealed interface Shape permits %s {
        }
        """
                .formatted(permits);
    }

    /** A non-sealed {@code @Variants} interface and one variant record, with no controller. */
    @NotNull
    private static Map<String, String> nonSealedShape() {
        Map<String, String> sources = sealedShapeSources();
        sources.put(
                "com.example.Shape",
                """
                package com.example;
                import org.kekrop.web.Variants;
                @Variants(by = "type")
                public interface Shape {
                }
                """);
        sources.put(
                "com.example.Circle", variantRecord("Circle", "circle", "Shape", "double radius"));
        return sources;
    }

    @NotNull
    private static String variantRecord(
            @NotNull String name,
            @NotNull String tag,
            @NotNull String union,
            @NotNull String components) {
        return """
        package com.example;
        import org.jetbrains.annotations.NotNull;
        import org.kekrop.web.Variant;
        @Variant("%s")
        public record %s(%s) implements %s {
        }
        """
                .formatted(tag, name, components, union);
    }

    private static void assertRefused(
            @NotNull Path dir, @NotNull Map<String, String> sources, @NotNull String... mentioned)
            throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        List<KekropClass<?>> classes = new ArrayList<>(compiled.values());

        var thrown =
                assertThatThrownBy(() -> RouteTableBuilder.build(classes, EngineLog.console()));

        thrown.isInstanceOf(RouteTableException.class);
        for (String name : mentioned) {
            thrown.hasMessageContaining(name);
        }
    }

    @NotNull
    private static RouteTable build(@NotNull Path dir, @NotNull Map<String, String> sources)
            throws Exception {
        Map<String, KekropClass<?>> compiled = VariantsFixtures.compile(dir, sources);
        return RouteTableBuilder.build(new ArrayList<>(compiled.values()), EngineLog.console());
    }
}
