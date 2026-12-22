package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.handler.fixture.refparam.RpAUnknownParameterEntity;
import org.kekrop.database.handler.fixture.refparam.RpBothMembersDonor;
import org.kekrop.database.handler.fixture.refparam.RpClassEntry;
import org.kekrop.database.handler.fixture.refparam.RpClassName;
import org.kekrop.database.handler.fixture.refparam.RpDeepName;
import org.kekrop.database.handler.fixture.refparam.RpEmptyParameterDonor;
import org.kekrop.database.handler.fixture.refparam.RpEmptyParameterEntity;
import org.kekrop.database.handler.fixture.refparam.RpEntryBase;
import org.kekrop.database.handler.fixture.refparam.RpGenericEntity;
import org.kekrop.database.handler.fixture.refparam.RpNameBase;
import org.kekrop.database.handler.fixture.refparam.RpNameMid;
import org.kekrop.database.handler.fixture.refparam.RpNonLongDonor;
import org.kekrop.database.handler.fixture.refparam.RpNotTableEntity;
import org.kekrop.database.handler.fixture.refparam.RpOwnFieldEntity;
import org.kekrop.database.handler.fixture.refparam.RpPlainTarget;
import org.kekrop.database.handler.fixture.refparam.RpRaceEntry;
import org.kekrop.database.handler.fixture.refparam.RpRaceName;
import org.kekrop.database.handler.fixture.refparam.RpRawEntity;
import org.kekrop.database.handler.fixture.refparam.RpSuperParameterDonor;
import org.kekrop.database.handler.fixture.refparam.RpUnknownParameterDonor;
import org.kekrop.engine.KekropEngine;

/**
 * The engine-integration oracle of {@code @Attribute.referencesParameter}: a generic
 * {@code @TableSuperclass} donor attribute is resolved against each {@code @Table} subclass's own
 * {@code extends} clause at that subclass's own build, and the baked {@code AttributeMeta.referenceTable}
 * is the bound class's table. Driven through a real {@link KekropEngine} run over compiled fixtures
 * ({@code fixture.refparam}); baked metadata is read by reflection over a fresh class loader, the style of
 * {@code TableHandlerMappingGlueAdversarialTest}. Every error case must fail the build with a
 * {@link KekropDatabaseException} addressed to the right class and attribute.
 */
@DisplayName("TableHandler/TableSuperclassHandler referencesParameter")
class TableHandlerReferencesParameterEngineIntegrationTest {

    // --- Resolution: what each entity bakes
    // ------------------------------------------------------------

    // Pins DATABASE-HANDLER-DONOR-9, DATABASE-HANDLER-META-4, DATABASE-INHERITANCE-13,
    // DATABASE-ANNOTATION-5.
    @Test
    @DisplayName(
            "a direct binding (RaceName extends NameBase<RaceEntry>) bakes both donor references with "
                    + "the bound entity's table name")
    void directBindingBakesTheBoundTable(@TempDir Path classesDir) throws Exception {
        copy(classesDir, RpNameBase.class, RpRaceName.class, RpRaceEntry.class, RpEntryBase.class);

        EngineTestClassLoaders.runEngine(classesDir);
        verifyWoven(classesDir, RpRaceName.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            assertThat(referenceTable(loader, RpRaceName.class, "entry_id"))
                    .isEqualTo("rp_race_entry");
            assertThat(referenceTable(loader, RpRaceName.class, "parent_id"))
                    .isEqualTo("rp_race_entry");
        }
    }

    // Pins DATABASE-HANDLER-DONOR-9, DATABASE-HANDLER-META-4.
    @Test
    @DisplayName(
            "a three-level chain where an intermediate donor passes its parameter on "
                    + "(DeepName extends Mid<RaceEntry>, Mid<X> extends NameBase<X>) bakes the bound table")
    void passThroughChainBakesTheBoundTable(@TempDir Path classesDir) throws Exception {
        copy(
                classesDir,
                RpNameBase.class,
                RpNameMid.class,
                RpDeepName.class,
                RpRaceEntry.class,
                RpEntryBase.class);

        EngineTestClassLoaders.runEngine(classesDir);
        verifyWoven(classesDir, RpDeepName.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            assertThat(referenceTable(loader, RpDeepName.class, "entry_id"))
                    .isEqualTo("rp_race_entry");
            assertThat(referenceTable(loader, RpDeepName.class, "parent_id"))
                    .isEqualTo("rp_race_entry");
        }
    }

    // Pins DATABASE-HANDLER-META-4, DATABASE-HANDLER-DONOR-9, DATABASE-ANNOTATION-20.
    @Test
    @DisplayName(
            "the self-reference shape (RaceEntry extends EntryBase<RaceEntry>) bakes the entity's OWN "
                    + "table name")
    void selfReferenceBakesTheEntitysOwnTable(@TempDir Path classesDir) throws Exception {
        copy(classesDir, RpEntryBase.class, RpRaceEntry.class);

        EngineTestClassLoaders.runEngine(classesDir);
        verifyWoven(classesDir, RpRaceEntry.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            assertThat(referenceTable(loader, RpRaceEntry.class, "parent_id"))
                    .isEqualTo("rp_race_entry");
        }
    }

    // Pins DATABASE-INHERITANCE-13, DATABASE-HANDLER-DONOR-9.
    @Test
    @DisplayName(
            "two entities sharing one donor with different bindings each bake their OWN bound table")
    void twoEntitiesSharingADonorBakeTheirOwnBindings(@TempDir Path classesDir) throws Exception {
        copy(
                classesDir,
                RpNameBase.class,
                RpRaceName.class,
                RpClassName.class,
                RpRaceEntry.class,
                RpClassEntry.class,
                RpEntryBase.class);

        EngineTestClassLoaders.runEngine(classesDir);
        verifyWoven(classesDir, RpRaceName.class, RpClassName.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            assertThat(referenceTable(loader, RpRaceName.class, "entry_id"))
                    .isEqualTo("rp_race_entry");
            assertThat(referenceTable(loader, RpClassName.class, "entry_id"))
                    .isEqualTo("rp_class_entry");
            assertThat(referenceTable(loader, RpClassName.class, "parent_id"))
                    .isEqualTo("rp_class_entry");
        }
    }

    // --- Donor-build validation (DATABASE-HANDLER-VALIDATION-19)
    // ---------------------------------------

    // Pins DATABASE-HANDLER-VALIDATION-19, DATABASE-HANDLER-DONOR-6.
    @Test
    @DisplayName(
            "referencesParameter together with references fails the donor's build, naming the donor and "
                    + "the attribute")
    void bothReferenceMembersFailTheDonorBuild(@TempDir Path classesDir) throws Exception {
        copy(classesDir, RpBothMembersDonor.class, RpRaceEntry.class, RpEntryBase.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(RpBothMembersDonor.class.getName())
                .hasMessageContaining("bothId")
                .hasMessageContaining("referencesParameter");
    }

    // Pins DATABASE-HANDLER-VALIDATION-19.
    @Test
    @DisplayName(
            "a referencesParameter naming no type parameter of the donor (a misspelt name) fails the "
                    + "donor's build, naming the donor and the attribute")
    void unknownParameterNameFailsTheDonorBuild(@TempDir Path classesDir) throws Exception {
        copy(classesDir, RpUnknownParameterDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(RpUnknownParameterDonor.class.getName())
                .hasMessageContaining("ghostId")
                .hasMessageContaining("Missing");
    }

    // Pins DATABASE-HANDLER-DONOR-6, DATABASE-HANDLER-VALIDATION-19,
    // DATABASE-HANDLER-VALIDATION-21.
    @Test
    @DisplayName(
            "a donor's unknown parameter name is reported against the donor only: a correctly "
                    + "parameterized @Table subclass gets no raw-supertype violation")
    void donorViolationIsNeverReReportedAsARawSupertypeAgainstItsEntity(@TempDir Path classesDir)
            throws Exception {
        copy(
                classesDir,
                RpUnknownParameterDonor.class,
                RpAUnknownParameterEntity.class,
                RpRaceEntry.class,
                RpEntryBase.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(RpUnknownParameterDonor.class.getName())
                .hasMessageContaining("ghostId")
                .hasMessageNotContaining("raw supertype")
                .hasMessageNotContaining(RpAUnknownParameterEntity.class.getName());
    }

    // Pins DATABASE-HANDLER-VALIDATION-8.
    @Test
    @DisplayName(
            "an explicit referencesParameter = \"\" is redundant with the default: the build passes and "
                    + "the attribute bakes no reference")
    void explicitEmptyParameterIsAnOrdinaryAttribute(@TempDir Path classesDir) throws Exception {
        copy(classesDir, RpEmptyParameterDonor.class, RpEmptyParameterEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        verifyWoven(classesDir, RpEmptyParameterEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            assertThat(referenceTable(loader, RpEmptyParameterEntity.class, "plain_id")).isNull();
        }
    }

    // Pins DATABASE-HANDLER-VALIDATION-19.
    @Test
    @DisplayName(
            "a referencesParameter naming a parameter declared by the donor's SUPERCLASS, not by the "
                    + "donor itself, fails the donor's build")
    void parameterOfAnotherClassFailsTheDonorBuild(@TempDir Path classesDir) throws Exception {
        copy(classesDir, RpSuperParameterDonor.class, RpNameBase.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(RpSuperParameterDonor.class.getName())
                .hasMessageContaining("inheritedId");
    }

    // Pins DATABASE-HANDLER-VALIDATION-19.
    @Test
    @DisplayName(
            "a referencesParameter on a non-LONG attribute fails the donor's build, naming the donor and "
                    + "the attribute")
    void nonLongAttributeFailsTheDonorBuild(@TempDir Path classesDir) throws Exception {
        copy(classesDir, RpNonLongDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(RpNonLongDonor.class.getName())
                .hasMessageContaining("label")
                .hasMessageContaining("LONG");
    }

    // --- Own field of a @Table class (DATABASE-HANDLER-VALIDATION-20)
    // ----------------------------------

    // Pins DATABASE-HANDLER-VALIDATION-20.
    @Test
    @DisplayName(
            "a referencesParameter on a field of the @Table class itself fails the build, naming the "
                    + "entity and the attribute")
    void ownFieldOfATableClassFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copy(classesDir, RpOwnFieldEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(RpOwnFieldEntity.class.getName())
                .hasMessageContaining("ownId")
                .hasMessageContaining("referencesParameter");
    }

    // --- Entity-build binding errors (DATABASE-HANDLER-VALIDATION-21)
    // ----------------------------------

    // Pins DATABASE-HANDLER-VALIDATION-21.
    @Test
    @DisplayName(
            "an entity reaching the donor through a raw supertype fails the ENTITY's build, naming the "
                    + "entity and the attribute")
    void rawSupertypeFailsTheEntityBuild(@TempDir Path classesDir) throws Exception {
        copy(classesDir, RpNameBase.class, RpRawEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(RpRawEntity.class.getName())
                .hasMessageContaining("entryId")
                .hasMessageContaining("raw");
    }

    // Pins DATABASE-HANDLER-VALIDATION-21.
    @Test
    @DisplayName(
            "a generic @Table entity leaving the parameter a type variable fails the ENTITY's build, "
                    + "naming the entity and the attribute")
    void typeVariableBindingFailsTheEntityBuild(@TempDir Path classesDir) throws Exception {
        copy(classesDir, RpNameBase.class, RpGenericEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(RpGenericEntity.class.getName())
                .hasMessageContaining("entryId")
                .hasMessageContaining("type variable");
    }

    // Pins DATABASE-HANDLER-VALIDATION-21, DATABASE-HANDLER-VALIDATION-7.
    @Test
    @DisplayName(
            "a binding to a class that is not @Table fails the ENTITY's build, naming the entity, the "
                    + "attribute and the bound class, never the donor")
    void bindingToANonTableClassFailsTheEntityBuild(@TempDir Path classesDir) throws Exception {
        copy(classesDir, RpNameBase.class, RpNotTableEntity.class, RpPlainTarget.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(RpNotTableEntity.class.getName())
                .hasMessageContaining("entryId")
                .hasMessageContaining(RpPlainTarget.class.getName());
    }

    // --- Helpers
    // ---------------------------------------------------------------------------------------

    /**
     * Runs the generated registrar of {@code entityType} inside {@code loader} and returns the baked
     * {@code referenceTable} of the attribute with the given logical column name.
     */
    @Nullable
    private static Object referenceTable(
            @NotNull URLClassLoader loader, @NotNull Class<?> entityType, @NotNull String column)
            throws Exception {
        Class<?> entityClass = Class.forName(entityType.getName(), true, loader);
        Class<?> registrarClass =
                Class.forName(
                        entityType.getPackageName()
                                + "."
                                + entityType.getSimpleName()
                                + "KekropRegistrar",
                        true,
                        loader);
        Class<?> entityRegistryClass = Class.forName(EntityRegistry.class.getName(), true, loader);
        Method metaOf = entityRegistryClass.getMethod("metaOf", Class.class);
        Object tableMeta;
        try {
            // Already registered by an earlier read of this entity in the same loader.
            tableMeta = metaOf.invoke(null, entityClass);
        } catch (InvocationTargetException notRegisteredYet) {
            Object registrar = registrarClass.getDeclaredConstructor().newInstance();
            registrarClass.getMethod("registerAll").invoke(registrar);
            tableMeta = metaOf.invoke(null, entityClass);
        }
        @SuppressWarnings("unchecked")
        List<Object> attributes =
                Objects.requireNonNull((List<Object>) reflect(tableMeta, "attributes"));
        for (Object attribute : attributes) {
            if (column.equals(reflect(attribute, "name"))) {
                return reflect(attribute, "referenceTable");
            }
        }
        throw new AssertionError("no baked attribute '" + column + "' on " + entityType.getName());
    }

    /** Verifies the woven bytes of every type against the JVM specification before anything is loaded. */
    private static void verifyWoven(@NotNull Path classesDir, @NotNull Class<?>... types)
            throws Exception {
        for (Class<?> type : types) {
            byte[] bytes =
                    Files.readAllBytes(
                            classesDir.resolve(type.getName().replace('.', '/') + ".class"));
            BytecodeAssertions.assertValid(bytes, classesDir);
        }
    }

    @Nullable
    private static Object reflect(@NotNull Object target, @NotNull String accessor)
            throws Exception {
        return target.getClass().getMethod(accessor).invoke(target);
    }

    @NotNull
    private static URLClassLoader freshLoaderFor(@NotNull Path classesDir) throws Exception {
        URL[] urls = {
            classesDir.toUri().toURL(),
            codeSourceUrl(KekropEntity.class),
            codeSourceUrl(EntityAccess.class),
        };
        return new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
    }

    @NotNull
    private static URL codeSourceUrl(@NotNull Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    /** Copies the compiled {@code .class} of every type from the test classpath into {@code classesDir}. */
    private void copy(@NotNull Path classesDir, @NotNull Class<?>... types) throws Exception {
        for (Class<?> type : types) {
            String resource = type.getName().replace('.', '/') + ".class";
            Path target = classesDir.resolve(resource);
            Files.createDirectories(target.getParent());
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
                assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
                Files.copy(in, target);
            }
        }
    }
}
