package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * Shared fixtures of the {@code @Variants} union tests (Task #952): the union {@code Change} and its sources,
 * a compile helper over the real {@code javac}, a {@link Context} double that captures the one registered
 * resource, and JSON navigation helpers. Package-private; used by {@code VariantsBuildRefusalTest},
 * {@code VariantsBodyValidationTest}, {@code VariantsOpenApiTest} and {@code VariantsAsyncApiTest}.
 */
final class VariantsFixtures {

    static final String CHANGE = "com.example.Change";
    static final String ITEM_REF = "com.example.ItemRef";

    private VariantsFixtures() {}

    /**
     * The union {@code Change} ({@code by = "type"}): {@code "strength"} with {@code int value}, {@code "name"} with a
     * mandatory {@code String value} and {@code "inventory.add"} with a mandatory {@code item} that is the nested
     * union {@code ItemRef} ({@code by = "kind"}) of {@code "existing"} (mandatory {@code id}) and {@code "new"}
     * (mandatory {@code name}); plus {@code Wrapper} holding a {@code Change} member and a {@code List<Change>}.
     */
    @NotNull
    static Map<String, String> unionSources() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(
                CHANGE,
                """
                package com.example;
                import org.kekrop.web.Variants;
                @Variants(by = "type")
                public sealed interface Change permits Strength, Name, InventoryAdd {
                }
                """);
        sources.put(
                "com.example.Strength",
                """
                package com.example;
                import org.kekrop.web.Variant;
                @Variant("strength")
                public record Strength(int value) implements Change {
                }
                """);
        sources.put(
                "com.example.Name",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Variant;
                @Variant("name")
                public record Name(@NotNull String value) implements Change {
                }
                """);
        sources.put(
                "com.example.InventoryAdd",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Variant;
                @Variant("inventory.add")
                public record InventoryAdd(@NotNull ItemRef item) implements Change {
                }
                """);
        sources.put(
                ITEM_REF,
                """
                package com.example;
                import org.kekrop.web.Variants;
                @Variants(by = "kind")
                public sealed interface ItemRef permits ExistingItem, NewItem {
                }
                """);
        sources.put(
                "com.example.ExistingItem",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Variant;
                @Variant("existing")
                public record ExistingItem(@NotNull String id) implements ItemRef {
                }
                """);
        sources.put(
                "com.example.NewItem",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                import org.kekrop.web.Variant;
                @Variant("new")
                public record NewItem(@NotNull String name) implements ItemRef {
                }
                """);
        sources.put(
                "com.example.Wrapper",
                """
                package com.example;
                import org.jetbrains.annotations.NotNull;
                public record Wrapper(@NotNull Change change, @NotNull java.util.List<Change> history) {
                }
                """);
        return sources;
    }

    /** A copy of {@code base} with one more source. */
    @NotNull
    static Map<String, String> plus(
            @NotNull Map<String, String> base, @NotNull String qName, @NotNull String source) {
        Map<String, String> sources = new LinkedHashMap<>(base);
        sources.put(qName, source);
        return sources;
    }

    /** The source of a public controller class declaring the given method declarations verbatim. */
    @NotNull
    static String controller(@NotNull String simpleName, @NotNull String... methods) {
        return "package com.example;\n"
                + "import org.jetbrains.annotations.NotNull;\n"
                + "import org.kekrop.web.Body;\n"
                + "import org.kekrop.web.Get;\n"
                + "import org.kekrop.web.Post;\n"
                + "public class "
                + simpleName
                + " {\n"
                + String.join("\n", methods)
                + "\n}\n";
    }

    /** A POST route {@code path} whose JSON body is {@code bodyType}. */
    @NotNull
    static String postRoute(
            @NotNull String methodName, @NotNull String path, @NotNull String bodyType) {
        return "    @Post(\""
                + path
                + "\")\n"
                + "    public static @NotNull String "
                + methodName
                + "(@Body @NotNull "
                + bodyType
                + " body) {\n"
                + "        return \"ok\";\n    }\n";
    }

    /**
     * Compiles every source with the real {@code javac} into {@code dir} and reads each class back through the
     * bytecode mapper, in the order of {@code sources}.
     */
    @NotNull
    static Map<String, KekropClass<?>> compile(
            @NotNull Path dir, @NotNull Map<String, String> sources) throws Exception {
        return DispatcherGeneratorTest.compileRecordsIntoDir(dir, sources);
    }

    /** Every compiled class except the one named {@code exceptQName}. */
    @NotNull
    static KekropClass<?>[] neighborsOf(
            @NotNull Map<String, KekropClass<?>> compiled, @NotNull String exceptQName) {
        List<KekropClass<?>> neighbors = new ArrayList<>();
        compiled.forEach((qName, model) -> {
            if (!qName.equals(exceptQName)) {
                neighbors.add(model);
            }
        });
        return neighbors.toArray(new KekropClass<?>[0]);
    }

    @NotNull
    static KekropPlainClass plainClassOf(
            @NotNull Map<String, KekropClass<?>> compiled, @NotNull String qName) {
        KekropClass<?> model = compiled.get(qName);
        assertThat(model).as("compiled %s", qName).isInstanceOf(KekropPlainClass.class);
        return (KekropPlainClass) model;
    }

    @SuppressWarnings("unchecked")
    @NotNull
    static Map<String, Object> asMap(@NotNull Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    @NotNull
    static List<Object> asList(@NotNull Object value) {
        return (List<Object>) value;
    }

    @SuppressWarnings("unchecked")
    @NotNull
    static Map<String, Object> parseJson(@NotNull String json) throws Exception {
        return new ObjectMapper().readValue(json, Map.class);
    }

    /** The schema node {@code node} stands for: a {@code $ref} into {@code components.schemas} is followed. */
    @NotNull
    static Map<String, Object> resolve(
            @NotNull Map<String, Object> fragment, @NotNull Object node) {
        Map<String, Object> schema = asMap(node);
        Object ref = schema.get("$ref");
        if (ref == null) {
            return schema;
        }
        String prefix = "#/components/schemas/";
        assertThat((String) ref).startsWith(prefix);
        Map<String, Object> components = asMap(fragment.get("components"));
        Map<String, Object> schemas = asMap(components.get("schemas"));
        String name = ((String) ref).substring(prefix.length());
        assertThat(schemas).as("components.schemas holds %s", name).containsKey(name);
        return resolve(fragment, schemas.get(name));
    }

    /**
     * Asserts that {@code unionNode} is the documented union over the variants of {@code variantQNameByTag}:
     * {@code oneOf} of one {@code $ref} per variant, a {@code discriminator} with the property name {@code by} and a
     * complete {@code mapping}; and that each variant schema holds its tag property as a required one-value enum.
     */
    static void assertUnionSchema(
            @NotNull Map<String, Object> fragment,
            @NotNull Object unionNode,
            @NotNull String by,
            @NotNull Map<String, String> variantQNameByTag) {
        Map<String, Object> union = resolve(fragment, unionNode);
        List<String> expectedRefs = new ArrayList<>();
        Map<String, String> expectedMapping = new LinkedHashMap<>();
        variantQNameByTag.forEach((tag, qName) -> {
            expectedRefs.add("#/components/schemas/" + qName);
            expectedMapping.put(tag, "#/components/schemas/" + qName);
        });
        assertThat(union).as("a union schema has oneOf").containsKey("oneOf");
        List<String> oneOf = new ArrayList<>();
        for (Object entry : asList(union.get("oneOf"))) {
            oneOf.add((String) asMap(entry).get("$ref"));
        }
        assertThat(oneOf).as("oneOf of $refs").containsExactlyInAnyOrderElementsOf(expectedRefs);
        assertThat(union).as("a union schema has a discriminator").containsKey("discriminator");
        Map<String, Object> discriminator = asMap(union.get("discriminator"));
        assertThat(discriminator.get("propertyName")).isEqualTo(by);
        assertThat(asMap(discriminator.get("mapping")))
                .containsExactlyInAnyOrderEntriesOf(expectedMapping);
        variantQNameByTag.forEach((tag, qName) -> {
            Map<String, Object> variant =
                    resolve(fragment, Map.of("$ref", "#/components/schemas/" + qName));
            Map<String, Object> tagProperty = asMap(asMap(variant.get("properties")).get(by));
            assertThat(tagProperty.get("type")).as("%s.%s type", qName, by).isEqualTo("string");
            assertThat(asList(tagProperty.get("enum")))
                    .as("%s.%s enum", qName, by)
                    .containsExactly(tag);
            assertThat(asList(variant.get("required"))).as("%s required", qName).contains(by);
        });
    }

    /** The two unions of the fixture: {@code Change} and {@code ItemRef}, each variant by its tag. */
    static void assertChangeAndItemRefSchemas(
            @NotNull Map<String, Object> fragment, @NotNull Object changeNode) {
        Map<String, String> changeVariants = new LinkedHashMap<>();
        changeVariants.put("strength", "com.example.Strength");
        changeVariants.put("name", "com.example.Name");
        changeVariants.put("inventory.add", "com.example.InventoryAdd");
        assertUnionSchema(fragment, changeNode, "type", changeVariants);
        Map<String, String> itemVariants = new LinkedHashMap<>();
        itemVariants.put("existing", "com.example.ExistingItem");
        itemVariants.put("new", "com.example.NewItem");
        Map<String, Object> inventoryAdd =
                resolve(fragment, Map.of("$ref", "#/components/schemas/com.example.InventoryAdd"));
        assertUnionSchema(
                fragment, asMap(inventoryAdd.get("properties")).get("item"), "kind", itemVariants);
    }

    /** A {@link Context} double over a fixed class universe that captures the one registered resource. */
    static final class FragmentContext implements Context {

        @NotNull private final KekropPlainClass current;
        @NotNull private final Map<String, KekropClass<?>> universe = new HashMap<>();
        @NotNull private final Map<String, byte[]> registered = new HashMap<>();
        @NotNull private final Map<Class<?>, Object> runState = new HashMap<>();

        FragmentContext(@NotNull KekropPlainClass current, @NotNull KekropClass<?>... neighbors) {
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
            throw new UnsupportedOperationException("not needed by a fragment generator");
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
            throw new UnsupportedOperationException("not needed by a fragment generator");
        }

        @NotNull
        @Override
        public KekropPlainClassBuilder createClass(@NotNull String qName) {
            throw new UnsupportedOperationException("not needed by a fragment generator");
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
            throw new UnsupportedOperationException("not needed by a fragment generator");
        }

        @NotNull
        @Override
        public <T> T runState(@NotNull Class<T> key, @NotNull Supplier<? extends T> factory) {
            return key.cast(runState.computeIfAbsent(key, k -> factory.get()));
        }

        /** The text of the one registered fragment, exactly as written. */
        @NotNull
        String rawFragment() {
            assertThat(registered).as("exactly one resource registered").hasSize(1);
            return new String(registered.values().iterator().next(), StandardCharsets.UTF_8);
        }

        @NotNull
        Map<String, Object> fragment() throws Exception {
            return parseJson(rawFragment());
        }
    }
}
