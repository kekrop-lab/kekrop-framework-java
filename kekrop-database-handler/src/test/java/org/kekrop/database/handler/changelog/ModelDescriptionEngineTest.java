package org.kekrop.database.handler.changelog;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.CopyOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.database.ColumnType;
import org.kekrop.database.handler.EngineTestClassLoaders;
import org.kekrop.database.handler.fixture.ValidEntity;
import org.kekrop.engine.EngineInput;
import org.kekrop.engine.KekropEngine;

/**
 * The real-engine oracle for the table-model description: the {@code TableHandler} publishes it for a module
 * with an entity, publishes none for a module without one, and merges a dependency's description into the
 * model its snapshot artifacts describe.
 */
@DisplayName("TableHandler publishes and merges the table model description in a real engine run")
class ModelDescriptionEngineTest {

    // Pins DATABASE-HANDLER-MODEL-1, DATABASE-HANDLER-MODEL-2.
    @Test
    @DisplayName(
            "a module with an entity publishes a prefix-free description, byte-identical on an unclean rerun")
    void entityModulePublishesAStableDescription(@TempDir Path root) throws Exception {
        // Arrange.
        Path classesDir = root.resolve("classes");
        copyCompiledClassInto(classesDir, ValidEntity.class);

        // Act.
        EngineTestClassLoaders.runEngine(classesDir);
        Path description = classesDir.resolve(ModelDescription.RESOURCE_PATH);
        assertThat(description).exists();
        byte[] first = Files.readAllBytes(description);
        // The engine rewrote the entity class: restore its compiled bytes, as an unclean `mvn`
        // rerun would.
        copyCompiledClassInto(classesDir, ValidEntity.class, StandardCopyOption.REPLACE_EXISTING);
        EngineTestClassLoaders.runEngine(classesDir);

        // Assert.
        String text = new String(first, StandardCharsets.UTF_8);
        assertThat(text).contains("valid_entity:").doesNotContain("kekrop_valid_entity");
        assertThat(Files.readAllBytes(description)).isEqualTo(first);
    }

    // Pins DATABASE-HANDLER-MODEL-1.
    @Test
    @DisplayName("a module without an entity publishes no description")
    void moduleWithoutEntityPublishesNothing(@TempDir Path root) throws Exception {
        // Arrange.
        Path classesDir = Files.createDirectories(root.resolve("classes"));

        // Act.
        EngineTestClassLoaders.runEngine(classesDir);

        // Assert.
        assertThat(classesDir.resolve(ModelDescription.RESOURCE_PATH)).doesNotExist();
    }

    // Pins DATABASE-HANDLER-MODEL-4, DATABASE-HANDLER-ORACLE-11.
    @Test
    @DisplayName(
            "a module with a change log and no entity writes a snapshot holding the dependency's table")
    void snapshotHoldsTheDependencyTable(@TempDir Path root) throws Exception {
        // Arrange: a dependency output directory that carries a description of one logical table.
        Path dependency = root.resolve("entity-module").resolve("classes");
        Path dependencyDescription = dependency.resolve(ModelDescription.RESOURCE_PATH);
        Files.createDirectories(dependencyDescription.getParent());
        SnapshotTable gadget =
                new SnapshotTable(
                        List.of(new ColumnShape("status", ColumnType.STRING, 40, -1, -1, true)),
                        List.of(),
                        List.of());
        Files.write(dependencyDescription, ModelDescription.render(Map.of("dep_gadget", gadget)));

        Path classesDir = Files.createDirectories(root.resolve("classes"));
        Path current = classesDir.resolve("kekrop/schema-changes/dep_db/current.yaml");
        Files.createDirectories(current.getParent());
        Files.writeString(current, "[]\n");

        // Act.
        try (URLClassLoader loader =
                new URLClassLoader(
                        new URL[] {dependency.toUri().toURL()}, getClass().getClassLoader())) {
            runEngine(classesDir, loader);
        }

        // Assert.
        Path snapshot = root.resolve("kekrop/schema-changes/dep_db/snapshot");
        assertThat(snapshot).exists();
        assertThat(Files.readString(snapshot))
                .contains("table kekrop_dep_gadget")
                .contains("column status");
    }

    private static void runEngine(@NotNull Path classesDir, @NotNull ClassLoader loader) {
        new KekropEngine().run(new EngineInput(classesDir, loader));
    }

    private void copyCompiledClassInto(
            @NotNull Path classesDir, @NotNull Class<?> type, @NotNull CopyOption... copyOptions)
            throws Exception {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target, copyOptions);
        }
    }
}
