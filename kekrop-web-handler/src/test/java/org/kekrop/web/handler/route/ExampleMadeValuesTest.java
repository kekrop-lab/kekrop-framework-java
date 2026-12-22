package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.CONTROLLER;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.DTO;
import static org.kekrop.web.handler.route.ConstructorShapeFixtures.read;
import static org.kekrop.web.handler.route.VariantsFixtures.asMap;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.handler.route.VariantsFixtures.FragmentContext;

/** Task #1081: the values an example makes from the types of the required members without an @Example. */
class ExampleMadeValuesTest {

    private static final String EXAMPLE = "@org.kekrop.web.Example(\"a\") ";

    // Pins WEB-HANDLER-OPENAPI-3, WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName("a made value of each type is one the real mapper reads")
    void madeValuesAreReadByTheMapper(@TempDir Path dir) throws Exception {
        String source =
                ConstructorShapeFixtures.dto(
                        "",
                        EXAMPLE
                                + "public String name; public short s; public byte y; public char c; "
                                + "public byte[] bytes; public char[] chars; public int[] ints; "
                                + "public java.math.BigInteger big; public java.net.URI uri; "
                                + "public java.util.Locale locale; public java.util.Currency currency; "
                                + "public java.util.Date date; "
                                + "@SuppressWarnings(\"rawtypes\") public java.util.List raw;",
                        "name");

        Object example = requestExample(dir, Map.of(DTO, source));

        String json = KekropJson.writeValueAsString(Objects.requireNonNull(example));
        assertThat(read(dir, json)).as(json).isEqualTo("a");
        assertThat(asMap(example)).containsEntry("raw", List.of()).hasSize(13);
    }

    // Pins WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName("a type argument gives the made value of a generic member")
    void typeArgumentGivesTheValue(@TempDir Path dir) throws Exception {
        Object example =
                requestExample(
                        dir,
                        Map.of(
                                DTO,
                                "package com.example; public class Dto { "
                                        + EXAMPLE
                                        + "public String name; public Box<Box<Integer>> box; }",
                                "com.example.Box",
                                "package com.example; public class Box<T> { public T value; }"));

        assertThat(asMap(Objects.requireNonNull(example)))
                .containsEntry("box", Map.of("value", Map.of("value", 0)));
    }

    // Pins WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName("a required member of a time type the mapper cannot read leaves the example out")
    void unreadableTimeTypeHasNoExample(@TempDir Path dir) throws Exception {
        Object example =
                requestExample(
                        dir,
                        Map.of(
                                DTO,
                                "package com.example; public class Dto { "
                                        + EXAMPLE
                                        + "public String name; public java.time.LocalTime at; }"));

        assertThat(example).isNull();
    }

    // Pins WEB-HANDLER-OPENAPI-3, WEB-HANDLER-OPENAPI-12.
    @Test
    @DisplayName("a multipart file part is left out and the example stays")
    void filePartIsLeftOut(@TempDir Path dir) throws Exception {
        Object example =
                requestExample(
                        dir,
                        Map.of(
                                DTO,
                                "package com.example; public class Dto { "
                                        + EXAMPLE
                                        + "public String name; public String note; "
                                        + "public org.kekrop.web.UploadedFile file; }"));

        assertThat(asMap(Objects.requireNonNull(example)))
                .containsOnly(Map.entry("name", "a"), Map.entry("note", "string"));
    }

    @Nullable
    private static Object requestExample(@NotNull Path dir, @NotNull Map<String, String> types)
            throws Exception {
        Map<String, String> sources = new LinkedHashMap<>(types);
        sources.put(
                CONTROLLER,
                VariantsFixtures.controller(
                        "ProbeController", VariantsFixtures.postRoute("probe", "/probe", "Dto")));
        FragmentContext ctx =
                BodyTypeFixtures.context(VariantsFixtures.compile(dir, sources), CONTROLLER);
        OpenApiFragmentGenerator.generate(ctx, HttpVerb.POST);
        Map<String, Object> operation =
                asMap(asMap(asMap(ctx.fragment().get("paths")).get("/probe")).get("post"));
        Map<String, Object> content = asMap(asMap(operation.get("requestBody")).get("content"));
        return asMap(content.values().iterator().next()).get("example");
    }
}
