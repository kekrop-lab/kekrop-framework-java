package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.handler.fixture.TableExtendingTableEntity;
import org.kekrop.database.handler.fixture.TableSuperclassEntity;
import org.kekrop.database.handler.fixture.TransitiveBaseEntity;
import org.kekrop.database.handler.fixture.TransitiveEntity;
import org.kekrop.engine.KekropEngine;

/**
 * The engine-integration oracle for the "@Table extending @Table" build-time ban
 * ({@code TableHandler#validateSuperclassIsNotAlsoTable}, private, inaccessible from here): a
 * {@code @Table} class whose IMMEDIATE
 * superclass is itself {@code @Table}-annotated is inheritance MAPPING (single-table / joined strategy
 * with a discriminator), deliberately out of scope for this framework, and must fail the build with an
 * addressed message naming both classes — while the legal shape (a {@code @Table} class extending a
 * PLAIN, non-{@code @Table} superclass) still passes. Driven through a real {@link KekropEngine} run over
 * compiled {@code .class} fixtures (precedent: {@code TableHandlerEngineIntegrationTest}).
 */
@DisplayName("@Table extending @Table is a build-time ban")
class TableHandlerTableInheritanceBanEngineIntegrationTest {

    // Pins DATABASE-HANDLER-BAN-1.
    @Test
    @DisplayName(
            "a @Table class whose immediate superclass is itself @Table fails the build, addressed "
                    + "and naming both classes")
    void engineRunFailsBuildWhenAtTableEntityExtendsAnotherTableEntity(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TableSuperclassEntity.class);
        copyCompiledClassInto(classesDir, TableExtendingTableEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(TableExtendingTableEntity.class.getName())
                .hasMessageContaining(TableSuperclassEntity.class.getName())
                .as(
                        "the message names the wrong shape (inheritance mapping) and what to do instead")
                .hasMessageContaining("itself a @Table entity")
                .hasMessageContaining("plain (non-@Table) superclass");
    }

    // Pins DATABASE-HANDLER-BAN-2.
    @Test
    @DisplayName(
            "a @Table class extending a PLAIN, non-@Table superclass is legal and still passes "
                    + "(reusing the transitive-implementation fixture pair, whose superclass is deliberately "
                    + "NOT @Table-annotated)")
    void engineRunAcceptsATableEntityExtendingAPlainNonTableSuperclass(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TransitiveBaseEntity.class);
        copyCompiledClassInto(classesDir, TransitiveEntity.class);

        assertThatCode(() -> EngineTestClassLoaders.runEngine(classesDir))
                .as(
                        "TransitiveBaseEntity carries no @Table — extending it is exactly the legal shape this "
                                + "ban must not reject")
                .doesNotThrowAnyException();
    }

    /**
     * Copies the already-compiled {@code .class} of {@code type} from the test classpath into
     * {@code classesDir}, preserving its package path, and returns the written file (precedent:
     * {@code TableHandlerEngineIntegrationTest}).
     */
    @NotNull
    private Path copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws Exception {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
        return target;
    }
}
