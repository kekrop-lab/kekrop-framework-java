package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.handler.fixture.DonorOnlyHookEntity;
import org.kekrop.database.handler.fixture.HookEntity;
import org.kekrop.database.handler.fixture.InsertOnlyHookEntity;
import org.kekrop.database.handler.fixture.MappingEntity;
import org.kekrop.database.handler.fixture.PublicHookDonor;
import org.kekrop.engine.KekropEngine;

/**
 * The generated {@code EntityAccess} shell reports which hook kinds its entity declares
 * ({@code DATABASE-HANDLER-HOOK-11}): driven through a real {@link KekropEngine} run over compiled
 * fixtures, with the emitted entity and shell bytes verified by {@code BytecodeAssertions} before loading.
 */
@DisplayName("TableHandler hook-declaration signal")
class TableHandlerHookDeclarationEngineIntegrationTest {

    // Pins DATABASE-HANDLER-HOOK-11, DATABASE-CORE-ACCESS-6.
    @Test
    @DisplayName(
            "an entity with no hook gets a generated access answering false for all three kinds")
    void noHookEntityDeclaresNothing(@TempDir Path classesDir) throws Exception {
        assertThat(declared(classesDir, MappingEntity.class)).containsExactly(false, false, false);
    }

    // Pins DATABASE-HANDLER-HOOK-11, DATABASE-CORE-ACCESS-6.
    @Test
    @DisplayName("an entity declaring all three hooks answers true for all three kinds")
    void allHooksEntityDeclaresEverything(@TempDir Path classesDir) throws Exception {
        assertThat(declared(classesDir, HookEntity.class)).containsExactly(true, true, true);
    }

    // Pins DATABASE-HANDLER-HOOK-11.
    @Test
    @DisplayName("each kind is answered on its own: an insert-only entity is true only for insert")
    void insertOnlyEntityDeclaresOnlyInsert(@TempDir Path classesDir) throws Exception {
        assertThat(declared(classesDir, InsertOnlyHookEntity.class))
                .containsExactly(true, false, false);
    }

    // Pins DATABASE-HANDLER-HOOK-11, DATABASE-HANDLER-HOOK-7.
    @Test
    @DisplayName("a hook declared only by a donor above the entity counts as declared")
    void donorChainHookCountsAsDeclared(@TempDir Path classesDir) throws Exception {
        assertThat(declared(classesDir, DonorOnlyHookEntity.class, PublicHookDonor.class))
                .containsExactly(true, false, false);
    }

    /** Runs the engine over {@code entity} (plus donors) and returns the shell's three answers. */
    private boolean[] declared(
            @NotNull Path classesDir, @NotNull Class<?> entity, Class<?> @NotNull ... donors)
            throws Exception {
        for (Class<?> donor : donors) {
            copyCompiledClassInto(classesDir, donor);
        }
        copyCompiledClassInto(classesDir, entity);

        EngineTestClassLoaders.runEngine(classesDir);

        String shellName = entity.getPackageName() + "." + entity.getSimpleName() + "KekropAccess";
        assertJvmValid(classesDir, entity.getName());
        assertJvmValid(classesDir, shellName);
        try (URLClassLoader loader =
                new URLClassLoader(
                        new URL[] {
                            classesDir.toUri().toURL(),
                            KekropEntity.class.getProtectionDomain().getCodeSource().getLocation(),
                            EntityAccess.class.getProtectionDomain().getCodeSource().getLocation(),
                        },
                        ClassLoader.getPlatformClassLoader())) {
            Class<?> shellClass = Class.forName(shellName, true, loader);
            Object shell = shellClass.getDeclaredConstructor().newInstance();
            return new boolean[] {
                (boolean) shellClass.getMethod("declaresBeforeInsert").invoke(shell),
                (boolean) shellClass.getMethod("declaresBeforeUpdate").invoke(shell),
                (boolean) shellClass.getMethod("declaresBeforeDelete").invoke(shell),
            };
        }
    }

    private void copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws Exception {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
    }

    private static void assertJvmValid(@NotNull Path classesDir, @NotNull String className)
            throws Exception {
        BytecodeAssertions.assertValid(
                Files.readAllBytes(classesDir.resolve(className.replace('.', '/') + ".class")),
                classesDir);
    }
}
