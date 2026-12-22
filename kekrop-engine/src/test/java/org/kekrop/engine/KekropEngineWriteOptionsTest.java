package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.constant.ClassDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.WriteOptions;
import org.kekrop.bytecode.write.ConstructorResolver;
import org.kekrop.bytecode.write.ExternalCallResolver;
import org.kekrop.model.ast.modifier.AccessLevel;

/**
 * The {@link WriteOptions} the engine builds for every class write: the class-hierarchy resolver of the run
 * rides on each one (ENGINE-HIERARCHY-5).
 */
@DisplayName("KekropEngine passes the class-hierarchy resolver in WriteOptions on every write")
class KekropEngineWriteOptionsTest {

    static class Neighbor {}

    // Pins ENGINE-HIERARCHY-5.
    @Test
    @DisplayName(
            "a created class and a re-emitted class both carry a hierarchy resolver naming the written class")
    void everyWriteCarriesTheResolver(@TempDir Path classesDir) throws IOException {
        copyCompiledClassInto(classesDir, Neighbor.class);
        ClassWorld world = new ClassWorld(classesDir);
        world.createClass("com.example.Created");
        world.editNeighbor(Neighbor.class.getName()).withAccessLevel(AccessLevel.PUBLIC);
        ClasspathBytesCache cache = new ClasspathBytesCache(getClass().getClassLoader());

        assertThat(world.changedEntries()).hasSize(2);
        for (ClassWorld.Entry entry : world.changedEntries()) {
            WriteOptions options =
                    KekropEngine.writeOptions(
                            world,
                            entry,
                            entry.result(),
                            ExternalCallResolver.FAIL_FAST,
                            ConstructorResolver.PERMISSIVE,
                            cache);

            assertThat(options.hierarchyResolver())
                    .as("hierarchy resolver of " + entry.result().getQName())
                    .isNotNull();
            assertThatThrownBy(() ->
                            options.hierarchyResolver()
                                    .getClassInfo(ClassDesc.of("com.nowhere.Missing")))
                    .isInstanceOf(BytecodeException.class)
                    .hasMessageContaining("com.nowhere.Missing")
                    .hasMessageContaining(entry.result().getQName());
        }
    }

    private void copyCompiledClassInto(Path classesDir, Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
    }
}
