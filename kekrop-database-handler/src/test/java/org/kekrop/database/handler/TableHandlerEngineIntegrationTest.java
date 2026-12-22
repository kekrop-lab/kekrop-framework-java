package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.Table;
import org.kekrop.database.TableSuperclass;
import org.kekrop.database.handler.fixture.ChildEntity;
import org.kekrop.database.handler.fixture.NoAttributesEntity;
import org.kekrop.database.handler.fixture.OwnerEntity;
import org.kekrop.database.handler.fixture.PrimitiveAttributeEntity;
import org.kekrop.database.handler.fixture.SelfReferencingEntity;
import org.kekrop.database.handler.fixture.TransitiveBaseEntity;
import org.kekrop.database.handler.fixture.TransitiveEntity;
import org.kekrop.database.handler.fixture.ValidEntity;
import org.kekrop.engine.Handler;
import org.kekrop.engine.HandlerLoader;
import org.kekrop.engine.KekropEngine;

/**
 * The end-to-end oracle for {@link TableHandler} discovery, engine dispatch and the build-time
 * validation sweep: {@code ServiceLoader} discovery through a real {@link KekropEngine} run
 * over compiled {@code .class} fixtures — mirrors {@code KekropEngineNailTest}'s style (staged compiled
 * classes, no Maven build, no maven-invoker harness).
 * <p>
 * <b>"Byte-for-byte unchanged" superseded.</b> Every "valid entity" case below used to
 * assert the fixture's {@code .class} bytes were untouched — true only while {@link TableHandler} was a
 * validation-only skeleton. Since a violation-free entity now DOES get real mapping-glue
 * codegen (hydration members, the {@code EntityAccess} shell, the registrar entry), so these cases now
 * assert only "the build succeeds without error" — the guarantee they were originally written to
 * protect. The full mapping-glue codegen CONTRACT (exact generated members, the shell, the registrar) is
 * pinned separately, by {@code TableHandlerMappingGlueEngineIntegrationTest}; the contract-method
 * overrides ({@code save}/{@code delete}/{@code id}/{@code deleteIfExists}) are pinned separately
 * again, by {@code TableHandlerContractMethodEngineIntegrationTest}; and the {@code createdAt}/{@code
 * updatedAt} accessor overrides — generated unconditionally for EVERY {@code @Table} entity, {@link
 * org.kekrop.database.handler.fixture.ValidEntity}'s own off/off shape included — are pinned separately
 * yet again, by {@code TableHandlerTimestampEngineIntegrationTest#bothAccessorsThrowWhenBothFlagsAreOff}.
 * See {@link #engineRunAcceptsAFullyValidEntity}'s own javadoc for why this
 * smoke test deliberately checks none of the three.
 */
@DisplayName("TableHandler discovery and engine dispatch")
class TableHandlerEngineIntegrationTest {

    // Pins DATABASE-HANDLER-STRUCTURE-2.
    @Test
    @DisplayName(
            "TableHandler is discoverable via ServiceLoader (the @AutoService-generated registration)")
    void tableHandlerIsServiceLoaderDiscoverable() {
        List<Handler> handlers = HandlerLoader.load(getClass().getClassLoader());

        assertThat(handlers)
                .as("handlers discovered on the test classpath")
                .anyMatch(handler -> handler instanceof TableHandler);
    }

    // Pins DATABASE-HANDLER-STRUCTURE-2.
    @Test
    @DisplayName(
            "TableHandler handles @Table and TableSuperclassHandler handles @TableSuperclass, each alone "
                    + "for its annotation, both declare no ordering, and both are registered in the generated "
                    + "META-INF/services file and found by the HandlerLoader")
    void bothHandlersOwnOneAnnotationEachDeclareNoOrderingAndAreServiceLoaderDiscoverable()
            throws Exception {
        List<Handler> handlers = HandlerLoader.load(getClass().getClassLoader());

        assertThat(new TableHandler().handles()).isEqualTo(Table.class);
        assertThat(new TableHandler().after()).isEmpty();
        assertThat(new TableSuperclassHandler().handles()).isEqualTo(TableSuperclass.class);
        assertThat(new TableSuperclassHandler().after()).isEmpty();
        assertThat(handlers)
                .filteredOn(handler -> handler.handles() == Table.class)
                .hasSize(1)
                .first()
                .isInstanceOf(TableHandler.class);
        assertThat(handlers)
                .filteredOn(handler -> handler.handles() == TableSuperclass.class)
                .hasSize(1)
                .first()
                .isInstanceOf(TableSuperclassHandler.class);
        List<String> registered = new ArrayList<>();
        for (URL url :
                Collections.list(
                        getClass()
                                .getClassLoader()
                                .getResources("META-INF/services/org.kekrop.engine.Handler"))) {
            try (InputStream in = url.openStream()) {
                registered.addAll(
                        List.of(
                                new String(in.readAllBytes(), StandardCharsets.UTF_8)
                                        .split("\\R")));
            }
        }
        assertThat(registered)
                .contains(TableHandler.class.getName(), TableSuperclassHandler.class.getName());
    }

    // Pins DATABASE-HANDLER-VALIDATION-1, DATABASE-HANDLER-REPORTING-1.
    @Test
    @DisplayName(
            "a real engine run on an entity with one violation fails the build with an addressed message")
    void engineRunFailsBuildOnInvalidEntity(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, PrimitiveAttributeEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(PrimitiveAttributeEntity.class.getName())
                .hasMessageContaining("field 'count'")
                .hasMessageContaining("primitive Java type 'int'");
    }

    /**
     * <b>Deliberately a smoke assertion only — verified, not merely assumed.</b> This test
     * checks nothing beyond "the engine run over {@link ValidEntity}'s minimal shape completes without
     * throwing". established, by reading each suite's assertions directly against {@link
     * TableHandler}'s own generated-member set (never by trusting a suite's name or
     * {@code @DisplayName}), that the full mapping-glue property this test's name implies is genuinely
     * oracled elsewhere, across THREE suites, not two:
     * <ul>
     * <li>the hydration members, the {@code EntityAccess} shell and the per-entity registrar (including
     * the full baked {@code TableMeta} content and the {@code registerFieldNames} map) are pinned by
     * reflection in {@code TableHandlerMappingGlueEngineIntegrationTest}, against {@code
     * MappingEntity}/{@code RichMappingEntity}/{@code SecondMappingEntity};</li>
     * <li>the contract-method overrides ({@code save}/{@code delete}/{@code id}/{@code
     * deleteIfExists}) are pinned separately in {@code TableHandlerContractMethodEngineIntegrationTest},
     * against {@code ContractMethodEntity} and its siblings;</li>
     * <li>the {@code createdAt}/{@code updatedAt} accessor overrides — generated unconditionally for
     * EVERY {@code @Table} entity ({@code TableHandler.generateContractMethodOverrides}, reached from
     * {@code generateHydrationMembers}/{@code generateMappingGlue}), {@link ValidEntity}'s own off/off
     * shape included — are pinned in {@code
     * TableHandlerTimestampEngineIntegrationTest#bothAccessorsThrowWhenBothFlagsAreOff}, which uses the
     * SAME off/off configuration as {@link ValidEntity} (via {@code NoAttributesEntity}) and asserts both
     * accessors throw the addressed, flag-naming {@code KekropDatabaseException} — proof they are
     * genuinely generated, not merely inherited from {@code KekropEntity}'s own default.</li>
     * </ul>
     * Together those three suites cover every category this smoke test's own name could be mistaken for
     * asserting; this test correctly stays a cheap "the run completes" check beside them, and no oracle
     * gap survives here. A future reader who suspects otherwise: re-verify against the three suites named
     * above, not against this test's own name.
     */
    @Test
    @DisplayName(
            "a real engine run on a fully valid entity succeeds (now "
                    + "generates mapping glue rather than leaving the class untouched — see "
                    + "TableHandlerMappingGlueEngineIntegrationTest, TableHandlerContractMethodEngineIntegrationTest "
                    + "and TableHandlerTimestampEngineIntegrationTest for the exact generated shape)")
    void engineRunAcceptsAFullyValidEntity(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ValidEntity.class);

        assertThatCode(() -> EngineTestClassLoaders.runEngine(classesDir))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "a real engine run over a valid 'references' chain (two independently compiled entities, "
                    + "one referencing the other) succeeds for both")
    void engineRunAcceptsAValidCrossEntityReferenceChain(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, OwnerEntity.class);
        copyCompiledClassInto(classesDir, ChildEntity.class);

        assertThatCode(() -> EngineTestClassLoaders.runEngine(classesDir))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-VALIDATION-7.
    @Test
    @DisplayName("a real engine run accepts a self-referencing entity (references its own class)")
    void engineRunAcceptsASelfReferencingEntity(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, SelfReferencingEntity.class);

        assertThatCode(() -> EngineTestClassLoaders.runEngine(classesDir))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a real engine run accepts an entity with zero @Attribute fields")
    void engineRunAcceptsAnEntityWithNoAttributeFields(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, NoAttributesEntity.class);

        assertThatCode(() -> EngineTestClassLoaders.runEngine(classesDir))
                .doesNotThrowAnyException();
    }

    // Pins DATABASE-HANDLER-HIERARCHY-2.
    @Test
    @DisplayName(
            "a real engine run accepts an entity that satisfies KekropEntity only TRANSITIVELY, via "
                    + "an in-build superclass read from real compiled bytecode (transitive walk, "
                    + "engine-level data point beyond the hand-built-model TableHandlerTest coverage)")
    void engineRunAcceptsAnEntityImplementingKekropEntityTransitivelyViaARealCompiledSuperclass(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TransitiveBaseEntity.class);
        copyCompiledClassInto(classesDir, TransitiveEntity.class);

        assertThatCode(() -> EngineTestClassLoaders.runEngine(classesDir))
                .as(
                        "TransitiveEntity itself declares no 'implements KekropEntity' — only its superclass "
                                + "TransitiveBaseEntity does, resolved via a real Context.neighbor() read of a "
                                + "second compiled .class file staged in the same run")
                .doesNotThrowAnyException();
    }

    /**
     * Copies the already-compiled {@code .class} of {@code type} from the test classpath into
     * {@code classesDir}, preserving its package path, and returns the written file (precedent:
     * {@code KekropEngineNailTest}).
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
