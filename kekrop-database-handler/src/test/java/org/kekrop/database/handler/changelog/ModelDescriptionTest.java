package org.kekrop.database.handler.changelog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;

/**
 * The unit oracle for {@link ModelDescription}: the packaged table-shape description and the build-time merge
 * of the dependency modules' descriptions into the module's own model, driven by a {@link FakeContext}.
 */
@DisplayName(
        "ModelDescription: render and merge the table-shape descriptions of dependency modules")
class ModelDescriptionTest {

    private static final String REGISTRAR_SERVICE_FILE =
            "META-INF/services/org.kekrop.database.core.metadata.KekropEntityRegistrar";

    @NotNull
    private static SnapshotTable table(@NotNull String... columnNames) {
        List<ColumnShape> columns = new ArrayList<>();
        for (String name : columnNames) {
            columns.add(new ColumnShape(name, ColumnType.STRING, 40, -1, -1, true));
        }
        return new SnapshotTable(columns, List.of(), List.of());
    }

    @NotNull
    private static String description(
            @NotNull String logicalTable, @NotNull String... columnNames) {
        return new String(
                ModelDescription.render(Map.of(logicalTable, table(columnNames))),
                StandardCharsets.UTF_8);
    }

    // Pins DATABASE-HANDLER-MODEL-2.
    @Test
    @DisplayName(
            "render is byte-identical whatever the insertion order and keeps the logical names")
    void renderIsDeterministicAndPrefixFree() {
        // Arrange.
        Map<String, SnapshotTable> forward = new LinkedHashMap<>();
        forward.put("alpha", table("b", "a"));
        forward.put("beta", table("c"));
        Map<String, SnapshotTable> backward = new LinkedHashMap<>();
        backward.put("beta", table("c"));
        backward.put("alpha", table("a", "b"));

        // Act.
        byte[] first = ModelDescription.render(forward);
        byte[] second = ModelDescription.render(backward);

        // Assert.
        assertThat(first).isEqualTo(second);
        String text = new String(first, StandardCharsets.UTF_8);
        assertThat(text).contains("alpha:").contains("beta:").doesNotContain("kekrop_");
    }

    // Pins DATABASE-HANDLER-MODEL-4, DATABASE-HANDLER-MODEL-7.
    @Test
    @DisplayName(
            "a module with no dependency description builds exactly the model of its own entities")
    void noDependencyDescriptionLeavesTheOwnModelUnchanged() {
        // Arrange.
        FakeContext ctx = new FakeContext();
        Map<String, SnapshotTable> own = Map.of("kekrop_own", table("x"));

        // Act.
        Map<String, SnapshotTable> merged =
                ModelDescription.merge(ctx, own, Map.of("kekrop_own", "a.Own"));

        // Assert.
        assertThat(merged).isEqualTo(own);
    }

    // Pins DATABASE-HANDLER-MODEL-4.
    @Test
    @DisplayName(
            "a dependency's logical tables get this module's default prefix and join the own model")
    void dependencyTablesGetTheDefaultPrefix() {
        // Arrange.
        FakeContext ctx = new FakeContext();
        ctx.putClasspathResource(
                ModelDescription.RESOURCE_PATH, "/m2/dep-1.0.jar", description("gadget", "status"));
        ctx.putClasspathResource(REGISTRAR_SERVICE_FILE, "/m2/dep-1.0.jar", "dep.Registrar\n");

        // Act.
        Map<String, SnapshotTable> merged = ModelDescription.merge(ctx, Map.of(), Map.of());

        // Assert.
        assertThat(merged).containsOnlyKeys("kekrop_gadget");
        assertThat(merged.get("kekrop_gadget").columns())
                .extracting(ColumnShape::name)
                .containsExactly("status");
    }

    // Pins DATABASE-HANDLER-MODEL-4, DATABASE-HANDLER-ORACLE-9.
    @Test
    @DisplayName("a dependency's logical tables get the prefix of this module's kekrop.properties")
    void dependencyTablesGetTheConfiguredPrefix() {
        // Arrange.
        FakeContext ctx = new FakeContext();
        ctx.putResource("kekrop.properties", "database.table-name-prefix=app_\n");
        ctx.putClasspathResource(
                ModelDescription.RESOURCE_PATH, "/m2/dep-1.0.jar", description("gadget", "status"));

        // Act.
        Map<String, SnapshotTable> merged = ModelDescription.merge(ctx, Map.of(), Map.of());

        // Assert.
        assertThat(merged).containsOnlyKeys("app_gadget");
    }

    // Pins DATABASE-HANDLER-MODEL-5.
    @Test
    @DisplayName(
            "the same physical table in two dependencies fails the build naming the table and both origins")
    void sameTableInTwoDependenciesFails() {
        // Arrange.
        FakeContext ctx = new FakeContext();
        ctx.putClasspathResource(
                ModelDescription.RESOURCE_PATH,
                "/m2/entity-a-1.0.jar",
                description("dep_gadget", "a"));
        ctx.putClasspathResource(
                ModelDescription.RESOURCE_PATH,
                "/m2/entity-b-1.0.jar",
                description("dep_gadget", "b"));

        // Act + Assert.
        assertThatThrownBy(() -> ModelDescription.merge(ctx, Map.of(), Map.of()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("kekrop_dep_gadget")
                .hasMessageContaining("entity-a-1.0.jar")
                .hasMessageContaining("entity-b-1.0.jar");
    }

    // Pins DATABASE-HANDLER-MODEL-5.
    @Test
    @DisplayName(
            "a dependency table equal to the module's own entity table fails naming both origins")
    void sameTableInOwnEntityAndDependencyFails() {
        // Arrange.
        FakeContext ctx = new FakeContext();
        ctx.putClasspathResource(
                ModelDescription.RESOURCE_PATH,
                "/m2/entity-a-1.0.jar",
                description("dep_gadget", "a"));

        // Act + Assert.
        assertThatThrownBy(() ->
                        ModelDescription.merge(
                                ctx,
                                Map.of("kekrop_dep_gadget", table("x")),
                                Map.of("kekrop_dep_gadget", "org.app.OwnGadget")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("kekrop_dep_gadget")
                .hasMessageContaining("org.app.OwnGadget")
                .hasMessageContaining("entity-a-1.0.jar");
    }

    // Pins DATABASE-HANDLER-MODEL-6.
    @Test
    @DisplayName(
            "a dependency with an entity registrar and no description fails naming the artifact and the fix")
    void registrarWithoutDescriptionFails() {
        // Arrange.
        FakeContext ctx = new FakeContext();
        ctx.putClasspathResource(
                REGISTRAR_SERVICE_FILE, "/m2/legacy-module-0.26.0.jar", "legacy.Registrar\n");
        ctx.putClasspathResource(
                ModelDescription.RESOURCE_PATH, "/m2/other-1.0.jar", description("other", "x"));

        // Act + Assert.
        assertThatThrownBy(() -> ModelDescription.merge(ctx, Map.of(), Map.of()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("legacy-module-0.26.0.jar")
                .hasMessageContaining("Rebuild");
    }

    // Pins DATABASE-HANDLER-MODEL-6.
    @Test
    @DisplayName(
            "a malformed description fails the build naming the dependency, never a silent skip")
    void malformedDescriptionFails() {
        // Arrange.
        FakeContext ctx = new FakeContext();
        ctx.putClasspathResource(
                ModelDescription.RESOURCE_PATH, "/m2/broken-1.0.jar", "gadget: [a, b]\n");

        // Act + Assert.
        assertThatThrownBy(() -> ModelDescription.merge(ctx, Map.of(), Map.of()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("broken-1.0.jar");
    }
}
