package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.handler.fixture.AttributeDonorBase;
import org.kekrop.database.handler.fixture.AttributeDonorEntity;
import org.kekrop.database.handler.fixture.EnumAttributeEntity;
import org.kekrop.database.handler.fixture.EnumAttributeStatus;
import org.kekrop.database.handler.fixture.EnumDonor;
import org.kekrop.database.handler.fixture.EnumDonorEntity;
import org.kekrop.database.handler.fixture.ExternalIdSnapshotEntity;
import org.kekrop.database.handler.fixture.HandWrittenExternalIdAccessorEntity;
import org.kekrop.database.handler.fixture.MappingEntity;
import org.kekrop.database.handler.fixture.MetaOrderDonor;
import org.kekrop.database.handler.fixture.MetaOrderEntity;
import org.kekrop.database.handler.fixture.NoAttributesEntity;
import org.kekrop.database.handler.fixture.RichMappingReferencedEntity;
import org.kekrop.database.handler.fixture.SchemaModeManualEntity;
import org.kekrop.database.handler.fixture.TextAttributeEntity;
import org.kekrop.database.handler.fixture.foreign.ForeignTableAnnotatedEntity;
import org.yaml.snakeyaml.Yaml;

/**
 * Engine-integration pins of {@code docs/kekrop-database-handler} facts that no other suite in this module
 * pins whole: the shell's {@code kekropEntityType}, the version arm of {@code kekropAttributeValue}, the
 * table-name resolution, the baked {@code schemaMode} / {@code enumClass} / attribute and index order, the
 * {@code GeneratedSupport} indirection, the {@code TEXT} reader, a donor's {@code ENUM} attribute, the
 * donor member signatures, the external-id snapshot copy and accessor skip, the run-scoped model snapshot,
 * and a foreign annotation that merely shares the name {@code Table}.
 * <p>
 * Reflection runs over a fresh, isolated class loader (precedent: {@code
 * TableHandlerMappingGlueEngineIntegrationTest}) so the engine's rewritten bytes, not the fixture's
 * original ones, are what is observed.
 */
@DisplayName("TableHandler — fact pins (engine integration)")
class TableHandlerFactPinsEngineIntegrationTest {

    private static final String GENERATED_SUPPORT =
            "org/kekrop/database/core/metadata/GeneratedSupport";

    // Pins DATABASE-HANDLER-SHELL-4.
    @Test
    @DisplayName(
            "every shell declares a public static kekropEntityType() returning the entity's class literal "
                    + "— for a public, an attribute-less and a package-private entity alike — and no registrar calls it")
    void shellDeclaresAPublicStaticKekropEntityTypeAndNoRegistrarCallsIt(@TempDir Path classesDir)
            throws Exception {
        List<Class<?>> fixtures =
                List.of(
                        MappingEntity.class,
                        NoAttributesEntity.class,
                        Class.forName(
                                "org.kekrop.database.handler.fixture.PackagePrivateTableEntity"));
        for (Class<?> fixture : fixtures) {
            copyCompiledClassInto(classesDir, fixture);
        }

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            for (Class<?> fixture : fixtures) {
                Class<?> entityClass = Class.forName(fixture.getName(), true, loader);
                Class<?> shellClass = loadShell(loader, fixture);

                Method entityType = shellClass.getDeclaredMethod("kekropEntityType");

                assertThat(Modifier.isPublic(entityType.getModifiers()))
                        .as(fixture.getSimpleName())
                        .isTrue();
                assertThat(Modifier.isStatic(entityType.getModifiers()))
                        .as(fixture.getSimpleName())
                        .isTrue();
                assertThat(entityType.getReturnType()).isEqualTo(Class.class);
                assertThat(entityType.invoke(null))
                        .as(fixture.getSimpleName())
                        .isSameAs(entityClass);
                assertThat(invokedMethodNames(classesDir, registrarQName(fixture)))
                        .as(
                                "the registrar builds its own class literal and no longer calls the shell's")
                        .doesNotContain("kekropEntityType");
            }
        }
    }

    // Pins DATABASE-HANDLER-VERSION-5.
    @Test
    @DisplayName(
            "kekropAttributeValue(\"version\") returns the kekropVersion field verbatim: null before any "
                    + "write, the written value after")
    void kekropAttributeValueAnswersTheVersionNameWithTheKekropVersionField(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, MappingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(MappingEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, MappingEntity.class);
            Class<?> kekropEntity = Class.forName(KekropEntity.class.getName(), false, loader);
            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Method attributeValue =
                    shellClass.getMethod("attributeValue", kekropEntity, String.class);
            Method writeVersion = shellClass.getMethod("writeVersion", kekropEntity, long.class);

            assertThat(attributeValue.invoke(shell, entity, "version")).isNull();

            writeVersion.invoke(shell, entity, 7L);

            assertThat(attributeValue.invoke(shell, entity, "version")).isEqualTo(7L);
            assertThat(fieldValue(entityClass, entity, "kekropVersion")).isEqualTo(7L);
        }
    }

    // Pins DATABASE-HANDLER-NAMING-3, DATABASE-HANDLER-META-1.
    @Test
    @DisplayName(
            "the baked TableMeta names the table by the snake_case of the entity's simple name, and bakes "
                    + "the @Table schemaMode constant (MANAGED when absent)")
    void bakedTableMetaCarriesTheDefaultTableNameAndTheSchemaMode(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, MappingEntity.class);
        copyCompiledClassInto(classesDir, SchemaModeManualEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Object mappingMeta = registeredMeta(loader, MappingEntity.class);
            Object manualMeta = registeredMeta(loader, SchemaModeManualEntity.class);

            assertThat(reflect(mappingMeta, "name")).isEqualTo("mapping_entity");
            assertThat(enumNameOf(mappingMeta, "schemaMode")).isEqualTo("MANAGED");
            assertThat(reflect(manualMeta, "name")).isEqualTo("schema_mode_manual_entity");
            assertThat(enumNameOf(manualMeta, "schemaMode")).isEqualTo("MANUAL");
        }
    }

    // Pins DATABASE-HANDLER-META-7.
    @Test
    @DisplayName(
            "the baked attribute order is donor chain, own attributes, version, created_at, updated_at, "
                    + "external_id; the index order is donor, own, then the unique external_id index last")
    void bakedAttributeAndIndexOrderFollowTheDocumentedComposition(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, MetaOrderDonor.class);
        copyCompiledClassInto(classesDir, MetaOrderEntity.class);
        copyCompiledClassInto(classesDir, RichMappingReferencedEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Object meta = registeredMeta(loader, MetaOrderEntity.class);

            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    (List<Object>) Objects.requireNonNull(reflect(meta, "attributes"));
            @SuppressWarnings("unchecked")
            List<Object> indexes = (List<Object>) Objects.requireNonNull(reflect(meta, "indexes"));

            List<Object> attributeNames = new ArrayList<>();
            for (Object attribute : attributes) {
                attributeNames.add(reflect(attribute, "name"));
            }
            assertThat(attributeNames)
                    .containsExactly(
                            "donor_field",
                            "own_field",
                            "owner_id",
                            "version",
                            "created_at",
                            "updated_at",
                            "external_id");
            List<Object> indexColumns = new ArrayList<>();
            for (Object index : indexes) {
                indexColumns.add(reflect(index, "columns"));
            }
            assertThat(indexColumns)
                    .containsExactly(
                            List.of("donor_field"), List.of("own_field"), List.of("external_id"));
            assertThat(reflect(indexes.getLast(), "unique")).isEqualTo(true);
        }
    }

    // Pins DATABASE-HANDLER-ENUM-9.
    @Test
    @DisplayName(
            "the baked AttributeMeta carries the enum class literal for an ENUM attribute and null for "
                    + "every other type")
    void bakedAttributeMetaCarriesTheEnumClassOnlyForEnumAttributes(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, EnumAttributeEntity.class);
        copyCompiledClassInto(classesDir, MappingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Object enumMeta = registeredMeta(loader, EnumAttributeEntity.class);
            Object mappingMeta = registeredMeta(loader, MappingEntity.class);

            @SuppressWarnings("unchecked")
            List<Object> enumAttributes =
                    (List<Object>) Objects.requireNonNull(reflect(enumMeta, "attributes"));
            Object status = attributeNamed(enumAttributes, "status");
            assertThat(reflect(status, "enumClass")).isInstanceOf(Class.class);
            assertThat(((Class<?>) Objects.requireNonNull(reflect(status, "enumClass"))).getName())
                    .isEqualTo(EnumAttributeStatus.class.getName());
            assertThat(reflect(attributeNamed(enumAttributes, "version"), "enumClass")).isNull();

            @SuppressWarnings("unchecked")
            List<Object> mappingAttributes =
                    (List<Object>) Objects.requireNonNull(reflect(mappingMeta, "attributes"));
            for (Object attribute : mappingAttributes) {
                assertThat(reflect(attribute, "enumClass"))
                        .as(String.valueOf(reflect(attribute, "name")))
                        .isNull();
            }
        }
    }

    // Pins DATABASE-HANDLER-SUPPORT-1, DATABASE-HANDLER-META-6.
    @Test
    @DisplayName(
            "generated bodies call GeneratedSupport (stringEquals, listOf, mapOf) and never String.equals, "
                    + "Arrays.asList, List.of, Map.of or a HashMap; an empty index list is a sized empty array")
    void generatedBodiesCallGeneratedSupportInsteadOfTheJdkHelpers(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, MappingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        ClassModel entity = readClass(classesDir, MappingEntity.class.getName());
        ClassModel registrar = readClass(classesDir, registrarQName(MappingEntity.class));
        MethodModel attributeValue = methodNamed(entity, "kekropAttributeValue");
        MethodModel registerAll = methodNamed(registrar, "registerAll");

        List<String> entityCalls = calls(attributeValue);
        List<String> registrarCalls = calls(registerAll);
        assertThat(entityCalls)
                .contains(GENERATED_SUPPORT + ".stringEquals")
                .doesNotContain("java/lang/String.equals");
        assertThat(registrarCalls)
                .contains(GENERATED_SUPPORT + ".listOf", GENERATED_SUPPORT + ".mapOf")
                .doesNotContain(
                        "java/util/Arrays.asList",
                        "java/util/List.of",
                        "java/util/Map.of",
                        "java/util/HashMap.<init>");
        assertThat(hasEmptyArrayOf(registerAll, "org/kekrop/database/core/metadata/IndexMeta"))
                .as("an entity with no index bakes new IndexMeta[0] into GeneratedSupport.listOf")
                .isTrue();
    }

    // Pins DATABASE-HANDLER-HYDRATION-3.
    @Test
    @DisplayName("a TEXT attribute is hydrated through the string reader")
    void textAttributeIsHydratedThroughTheStringReader(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TextAttributeEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(TextAttributeEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, TextAttributeEntity.class);
            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 3L);
            columns.put("notes", "a long free text");

            Object entity =
                    shellClass
                            .getMethod("fromRow", ResultSet.class)
                            .invoke(
                                    shellClass.getDeclaredConstructor().newInstance(),
                                    FakeResultSet.create(columns));

            assertThat(fieldValue(entityClass, entity, "notes")).isEqualTo("a long free text");
        }
    }

    // Pins DATABASE-HANDLER-ENUM-7.
    @Test
    @DisplayName(
            "an ENUM attribute declared on a donor is hydrated from the stored name() through the same "
                    + "enum reader, and a NULL column assigns null")
    void enumAttributeDeclaredOnADonorIsHydratedThroughTheEnumReader(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, EnumDonor.class);
        copyCompiledClassInto(classesDir, EnumDonorEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> donorClass = Class.forName(EnumDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, EnumDonorEntity.class);
            Class<?> statusClass = Class.forName(EnumAttributeStatus.class.getName(), true, loader);
            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Method fromRow = shellClass.getMethod("fromRow", ResultSet.class);
            Map<String, Object> stored = new LinkedHashMap<>();
            stored.put("id", 1L);
            stored.put("donor_status", "ACTIVE");
            Map<String, Object> absent = new LinkedHashMap<>();
            absent.put("id", 2L);
            absent.put("donor_status", null);

            Object withStatus = fromRow.invoke(shell, FakeResultSet.create(stored));
            Object withoutStatus = fromRow.invoke(shell, FakeResultSet.create(absent));

            assertThat(fieldValue(donorClass, withStatus, "donorStatus"))
                    .isInstanceOf(statusClass)
                    .hasToString("ACTIVE");
            assertThat(fieldValue(donorClass, withoutStatus, "donorStatus")).isNull();
        }
    }

    // Pins DATABASE-HANDLER-EXTERNALID-3, DATABASE-HANDLER-TIMESTAMP-3,
    // DATABASE-HANDLER-TIMESTAMP-4,
    // DATABASE-HANDLER-HYDRATION-5.
    @Test
    @DisplayName(
            "with the flags off, kekropFromRow never reads the external_id / created_at / updated_at columns "
                    + "and kekropAttributeValue answers none of those names (it throws the addressed unknown-attribute "
                    + "exception); with external_id on, a present NULL column hydrates null")
    void flagColumnsAreReadAndAnsweredOnlyWhileTheirFlagIsOn(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, NoAttributesEntity.class);
        copyCompiledClassInto(
                classesDir, org.kekrop.database.handler.fixture.ExternalIdOnEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> offShell = loadShell(loader, NoAttributesEntity.class);
            Class<?> kekropEntity = Class.forName(KekropEntity.class.getName(), false, loader);
            Object offEntity =
                    Class.forName(NoAttributesEntity.class.getName(), true, loader)
                            .getDeclaredConstructor()
                            .newInstance();
            Object offAccess = offShell.getDeclaredConstructor().newInstance();
            List<String> readLabels = new ArrayList<>();
            ResultSet recording =
                    (ResultSet)
                            java.lang.reflect.Proxy.newProxyInstance(
                                    ResultSet.class.getClassLoader(),
                                    new Class<?>[] {ResultSet.class},
                                    (proxy, method, args) -> {
                                        if (method.getName().equals("getObject")) {
                                            readLabels.add((String) args[0]);
                                        }
                                        return switch (method.getName()) {
                                            case "hashCode" -> System.identityHashCode(proxy);
                                            case "equals" -> proxy == args[0];
                                            case "toString" -> "recording ResultSet";
                                            default ->
                                                    method.getReturnType() == boolean.class
                                                            ? Boolean.FALSE
                                                            : null;
                                        };
                                    });

            offShell.getMethod("fromRow", ResultSet.class).invoke(offAccess, recording);

            assertThat(readLabels).containsExactlyInAnyOrder("id", "version");
            Method attributeValue =
                    offShell.getMethod("attributeValue", kekropEntity, String.class);
            for (String name : List.of("external_id", "created_at", "updated_at")) {
                assertThatThrownBy(
                                () -> {
                                    try {
                                        attributeValue.invoke(offAccess, offEntity, name);
                                    } catch (InvocationTargetException failure) {
                                        throw failure.getCause();
                                    }
                                })
                        .as(name)
                        .hasMessageContaining(
                                "Unknown attribute requested from the generated kekropAttributeValue on "
                                        + NoAttributesEntity.class.getName());
            }

            Class<?> onEntityClass =
                    Class.forName(
                            org.kekrop.database.handler.fixture.ExternalIdOnEntity.class.getName(),
                            true,
                            loader);
            Class<?> onShell =
                    loadShell(loader, org.kekrop.database.handler.fixture.ExternalIdOnEntity.class);
            Map<String, Object> nullExternalId = new LinkedHashMap<>();
            nullExternalId.put("id", 4L);
            nullExternalId.put("external_id", null);
            Object hydrated =
                    onShell.getMethod("fromRow", ResultSet.class)
                            .invoke(
                                    onShell.getDeclaredConstructor().newInstance(),
                                    FakeResultSet.create(nullExternalId));
            assertThat(fieldValue(onEntityClass, hydrated, "kekropExternalId")).isNull();
        }
    }

    // Pins DATABASE-HANDLER-HOOK-8, DATABASE-HANDLER-HOOK-9.
    @Test
    @DisplayName(
            "each entity-side hook glue is a package-private method whose single statement calls the "
                    + "(private) hook on this, and the shell overrides are public with erased KekropEntity parameters")
    void hookGlueIsPackagePrivateWithOneSameClassCallAndTheShellOverridesArePublicAndErased(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, org.kekrop.database.handler.fixture.HookEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        String entityName = org.kekrop.database.handler.fixture.HookEntity.class.getName();
        ClassModel entity = readClass(classesDir, entityName);
        for (String[] glueAndHook :
                new String[][] {
                    {"kekropBeforeInsert", "onInsert"},
                    {"kekropBeforeDelete", "onDelete"},
                    {"kekropBeforeUpdate", "onUpdate"}
                }) {
            MethodModel glue = methodNamed(entity, glueAndHook[0]);
            assertThat(
                            glue.flags().flagsMask()
                                    & (ClassFile.ACC_PUBLIC
                                            | ClassFile.ACC_PROTECTED
                                            | ClassFile.ACC_PRIVATE))
                    .as("%s must be package-private", glueAndHook[0])
                    .isZero();
            List<InvokeInstruction> calls = methodInsns(glue);
            assertThat(calls).as("%s has a single call", glueAndHook[0]).hasSize(1);
            assertThat(calls.getFirst().name().stringValue()).isEqualTo(glueAndHook[1]);
            assertThat(calls.getFirst().owner().asInternalName())
                    .isEqualTo(entityName.replace('.', '/'));
            assertThat(calls.getFirst().opcode())
                    .as("a private callee is invoked with invokespecial")
                    .isEqualTo(Opcode.INVOKESPECIAL);
        }
        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> shellClass =
                    loadShell(loader, org.kekrop.database.handler.fixture.HookEntity.class);
            Class<?> kekropEntity = Class.forName(KekropEntity.class.getName(), false, loader);

            for (Method override :
                    List.of(
                            shellClass.getDeclaredMethod("beforeInsert", kekropEntity),
                            shellClass.getDeclaredMethod("beforeDelete", kekropEntity),
                            shellClass.getDeclaredMethod(
                                    "beforeUpdate", kekropEntity, kekropEntity))) {
                assertThat(Modifier.isPublic(override.getModifiers()))
                        .as(override.getName())
                        .isTrue();
            }
        }
    }

    // Pins DATABASE-HANDLER-SNAPSHOT-2.
    @Test
    @DisplayName(
            "the snapshot copy receives the entity's own attribute values and the framework-owned id")
    void theSnapshotCopyCarriesTheAttributeValuesAndTheId(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, org.kekrop.database.handler.fixture.HookEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(
                            org.kekrop.database.handler.fixture.HookEntity.class.getName(),
                            true,
                            loader);
            Class<?> shellClass =
                    loadShell(loader, org.kekrop.database.handler.fixture.HookEntity.class);
            Class<?> kekropEntity = Class.forName(KekropEntity.class.getName(), false, loader);
            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Field name = entityClass.getDeclaredField("name");
            name.setAccessible(true);
            name.set(entity, "Ada");
            shellClass.getMethod("writeId", kekropEntity, long.class).invoke(shell, entity, 9L);

            shellClass.getMethod("refreshSnapshot", kekropEntity).invoke(shell, entity);
            Object snapshot = shellClass.getMethod("snapshot", kekropEntity).invoke(shell, entity);

            assertThat(snapshot).isNotNull().isNotSameAs(entity);
            assertThat(fieldValue(entityClass, snapshot, "name")).isEqualTo("Ada");
            assertThat(fieldValue(entityClass, snapshot, "kekropId")).isEqualTo(9L);
        }
    }

    // Pins DATABASE-HANDLER-EXTERNALID-2.
    @Test
    @DisplayName("a hand-written externalId() is never overwritten, even with the flag off")
    void aHandWrittenExternalIdAccessorIsNeverOverwritten(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, HandWrittenExternalIdAccessorEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(
                            HandWrittenExternalIdAccessorEntity.class.getName(), true, loader);
            Object entity = entityClass.getDeclaredConstructor().newInstance();

            assertThat(entityClass.getMethod("externalId").invoke(entity))
                    .isEqualTo("hand-written-external-id");
        }
    }

    // Pins DATABASE-HANDLER-SNAPSHOT-5.
    @Test
    @DisplayName(
            "the typed snapshot copy carries the immutable external id of an external-id entity")
    void theSnapshotCopyCarriesTheExternalId(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ExternalIdSnapshotEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(ExternalIdSnapshotEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, ExternalIdSnapshotEntity.class);
            Class<?> kekropEntity = Class.forName(KekropEntity.class.getName(), false, loader);
            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Object entity = entityClass.getDeclaredConstructor().newInstance();
            shellClass
                    .getMethod("writeExternalId", kekropEntity, String.class)
                    .invoke(shell, entity, "0190b6b4-7a5e-7000-8000-000000000001");

            shellClass.getMethod("refreshSnapshot", kekropEntity).invoke(shell, entity);
            Object snapshot = shellClass.getMethod("snapshot", kekropEntity).invoke(shell, entity);

            assertThat(snapshot).isNotNull().isNotSameAs(entity);
            assertThat(fieldValue(entityClass, snapshot, "kekropExternalId"))
                    .isEqualTo("0190b6b4-7a5e-7000-8000-000000000001");
        }
    }

    // Pins DATABASE-HANDLER-DONOR-1, DATABASE-HANDLER-DONOR-2, DATABASE-HANDLER-SNAPSHOT-6.
    @Test
    @DisplayName(
            "a donor carries protected kekropHydrateAttributes(ResultSet) throws SQLException, "
                    + "kekropAttributeValue(String) and kekropCopySnapshotFields(<Donor>) even when no entity below "
                    + "declares @BeforeUpdate; the entity calls the chain once with a plain call and answers protected")
    void donorMembersAreProtectedAndTheEntityCallsTheChainOnce(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, AttributeDonorEntity.class);
        copyCompiledClassInto(classesDir, MappingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> donorClass = Class.forName(AttributeDonorBase.class.getName(), true, loader);
            Class<?> entityClass =
                    Class.forName(AttributeDonorEntity.class.getName(), true, loader);
            Class<?> plainEntityClass = Class.forName(MappingEntity.class.getName(), true, loader);

            Method hydrate =
                    donorClass.getDeclaredMethod("kekropHydrateAttributes", ResultSet.class);
            Method donorAttributeValue =
                    donorClass.getDeclaredMethod("kekropAttributeValue", String.class);
            Method copy = donorClass.getDeclaredMethod("kekropCopySnapshotFields", donorClass);
            assertThat(Modifier.isProtected(hydrate.getModifiers())).isTrue();
            assertThat(hydrate.getExceptionTypes()).containsExactly(SQLException.class);
            assertThat(Modifier.isProtected(donorAttributeValue.getModifiers())).isTrue();
            assertThat(Modifier.isProtected(copy.getModifiers())).isTrue();
            assertThat(copy.getReturnType()).isEqualTo(void.class);
            assertThat(
                            Modifier.isProtected(
                                    entityClass
                                            .getDeclaredMethod("kekropAttributeValue", String.class)
                                            .getModifiers()))
                    .as("an entity with a donor superclass answers PROTECTED")
                    .isTrue();
            Method plainAttributeValue =
                    plainEntityClass.getDeclaredMethod("kekropAttributeValue", String.class);
            assertThat(
                            Modifier.isPublic(plainAttributeValue.getModifiers())
                                    || Modifier.isProtected(plainAttributeValue.getModifiers())
                                    || Modifier.isPrivate(plainAttributeValue.getModifiers()))
                    .as("an entity without a donor superclass answers package-private")
                    .isFalse();
        }

        MethodModel fromRow =
                methodNamed(
                        readClass(classesDir, AttributeDonorEntity.class.getName()),
                        "kekropFromRow");
        List<InvokeInstruction> hydrateCalls =
                methodInsns(fromRow).stream()
                        .filter(insn -> insn.name().stringValue().equals("kekropHydrateAttributes"))
                        .toList();
        assertThat(hydrateCalls).hasSize(1);
        assertThat(hydrateCalls.getFirst().opcode())
                .as("a plain instance call, not super")
                .isEqualTo(Opcode.INVOKEVIRTUAL);
    }

    // Pins DATABASE-HANDLER-ORACLE-2.
    @Test
    @DisplayName(
            "every valid entity records its donor-chain and own columns, version, flag columns, merged "
                    + "indexes and foreign keys under the prefix plus its logical table name (kekrop.properties prefix "
                    + "honoured), visible in the structured current-model artifact")
    void everyValidEntityRecordsItsFullTableShapeIntoTheRunScopedModel(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, MetaOrderDonor.class);
        copyCompiledClassInto(classesDir, MetaOrderEntity.class);
        copyCompiledClassInto(classesDir, RichMappingReferencedEntity.class);
        writeResource(classesDir, "kekrop.properties", "database.table-name-prefix=app_\n");
        writeResource(classesDir, "kekrop/schema-changes/modelrecord/current.yaml", "[]\n");

        EngineTestClassLoaders.runEngine(classesDir);

        Path artifact =
                classesDir
                        .resolveSibling("kekrop")
                        .resolve("schema-changes/modelrecord/current-model.yaml");
        assertThat(artifact).exists();
        Map<?, ?> model = new Yaml().load(Files.readString(artifact));
        assertThat(new ArrayList<Object>(model.keySet()))
                .containsExactlyInAnyOrder("app_meta_order_entity", "app_rich_owner");
        Map<?, ?> table = (Map<?, ?>) model.get("app_meta_order_entity");
        List<String> columnNames = new ArrayList<>();
        for (Object column : (List<?>) table.get("columns")) {
            columnNames.add(String.valueOf(((Map<?, ?>) column).get("name")));
        }
        assertThat(columnNames)
                .containsExactlyInAnyOrder(
                        "donor_field",
                        "own_field",
                        "owner_id",
                        "version",
                        "created_at",
                        "updated_at",
                        "external_id");
        List<Object> indexColumns = new ArrayList<>();
        for (Object index : (List<?>) table.get("indexes")) {
            indexColumns.add(((Map<?, ?>) index).get("columns"));
        }
        assertThat(indexColumns)
                .containsExactlyInAnyOrder(
                        List.of("donor_field"), List.of("own_field"), List.of("external_id"));
        List<?> foreignKeys = (List<?>) table.get("foreignKeys");
        assertThat(foreignKeys).hasSize(1);
        assertThat(((Map<?, ?>) foreignKeys.getFirst()).get("column")).isEqualTo("owner_id");
        assertThat(((Map<?, ?>) foreignKeys.getFirst()).get("referencedTable"))
                .isEqualTo("rich_owner");
    }

    // Pins DATABASE-HANDLER-VALIDATION-16.
    @Test
    @DisplayName(
            "a class carrying an annotation merely NAMED Table, from another package, is not handled: "
                    + "an otherwise invalid class passes the run untouched")
    void anAnnotationNamedTableFromAnotherPackageIsNotHandled(@TempDir Path classesDir)
            throws Exception {
        Path classFile = copyCompiledClassInto(classesDir, ForeignTableAnnotatedEntity.class);
        byte[] before = Files.readAllBytes(classFile);

        assertThatCode(() -> EngineTestClassLoaders.runEngine(classesDir))
                .doesNotThrowAnyException();

        assertThat(Files.readAllBytes(classFile))
                .as("the class was neither validated nor woven")
                .isEqualTo(before);
        assertThat(
                        Files.exists(
                                classesDir.resolve(
                                        ForeignTableAnnotatedEntity.class
                                                        .getName()
                                                        .replace('.', '/')
                                                + "KekropAccess.class")))
                .isFalse();
    }

    // ------------------------------------------------------------------------------------------------

    @NotNull
    private static String registrarQName(@NotNull Class<?> entityType) {
        return entityType.getPackageName() + "." + entityType.getSimpleName() + "KekropRegistrar";
    }

    @NotNull
    private static Class<?> loadShell(@NotNull URLClassLoader loader, @NotNull Class<?> entityType)
            throws Exception {
        return Class.forName(
                entityType.getPackageName() + "." + entityType.getSimpleName() + "KekropAccess",
                true,
                loader);
    }

    /** Runs the entity's generated registrar and returns the {@code TableMeta} it registered. */
    @NotNull
    private static Object registeredMeta(
            @NotNull URLClassLoader loader, @NotNull Class<?> entityType) throws Exception {
        Class<?> registrarClass = Class.forName(registrarQName(entityType), true, loader);
        Class<?> entityClass = Class.forName(entityType.getName(), true, loader);
        Class<?> registryClass = Class.forName(EntityRegistry.class.getName(), true, loader);
        Object registrar = registrarClass.getDeclaredConstructor().newInstance();
        registrarClass.getMethod("registerAll").invoke(registrar);
        return Objects.requireNonNull(
                registryClass.getMethod("metaOf", Class.class).invoke(null, entityClass));
    }

    @NotNull
    private static ClassModel readClass(@NotNull Path classesDir, @NotNull String qualifiedName)
            throws Exception {
        byte[] bytes =
                Files.readAllBytes(classesDir.resolve(qualifiedName.replace('.', '/') + ".class"));
        return ClassFile.of().parse(bytes);
    }

    @NotNull
    private static MethodModel methodNamed(@NotNull ClassModel model, @NotNull String name) {
        return model.methods().stream()
                .filter(method -> method.methodName().stringValue().equals(name))
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError(
                                "no method " + name + " in " + model.thisClass().asInternalName()));
    }

    @NotNull
    private static List<InvokeInstruction> methodInsns(@NotNull MethodModel method) {
        List<InvokeInstruction> result = new ArrayList<>();
        method.code()
                .ifPresent(code -> {
                    for (CodeElement element : code) {
                        if (element instanceof InvokeInstruction invoke) {
                            result.add(invoke);
                        }
                    }
                });
        return result;
    }

    /** {@code owner.name} of every method call in {@code method}. */
    @NotNull
    private static List<String> calls(@NotNull MethodModel method) {
        return methodInsns(method).stream()
                .map(insn -> insn.owner().asInternalName() + "." + insn.name().stringValue())
                .toList();
    }

    /** The bare names of every method invoked anywhere in the generated class {@code qualifiedName}. */
    @NotNull
    private static List<String> invokedMethodNames(
            @NotNull Path classesDir, @NotNull String qualifiedName) throws Exception {
        List<String> names = new ArrayList<>();
        for (MethodModel method : readClass(classesDir, qualifiedName).methods()) {
            methodInsns(method).forEach(insn -> names.add(insn.name().stringValue()));
        }
        return names;
    }

    /** Whether {@code method} creates an {@code owner[]} with the constant length 0 ({@code ICONST_0; ANEWARRAY}). */
    private static boolean hasEmptyArrayOf(
            @NotNull MethodModel method, @NotNull String elementOwner) {
        CodeModel code = method.code().orElseThrow();
        Instruction previous = null;
        for (CodeElement element : code) {
            if (!(element instanceof Instruction insn)) {
                continue; // labels and line numbers
            }
            if (insn instanceof NewReferenceArrayInstruction array
                    && array.componentType().asInternalName().equals(elementOwner)
                    && previous instanceof ConstantInstruction constant
                    && constant.opcode() == Opcode.ICONST_0) {
                return true;
            }
            previous = insn;
        }
        return false;
    }

    private static Object fieldValue(
            @NotNull Class<?> owner, @NotNull Object instance, @NotNull String fieldName)
            throws Exception {
        Field field = owner.getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(instance);
    }

    @Nullable
    private static Object reflect(@NotNull Object target, @NotNull String accessor)
            throws Exception {
        try {
            return target.getClass().getMethod(accessor).invoke(target);
        } catch (InvocationTargetException failure) {
            throw new AssertionError(failure.getCause());
        }
    }

    @NotNull
    private static String enumNameOf(@NotNull Object target, @NotNull String accessor)
            throws Exception {
        return ((Enum<?>) Objects.requireNonNull(reflect(target, accessor), accessor)).name();
    }

    @NotNull
    private static Object attributeNamed(
            @NotNull List<Object> attributes, @NotNull String logicalName) throws Exception {
        for (Object attribute : attributes) {
            if (logicalName.equals(reflect(attribute, "name"))) {
                return attribute;
            }
        }
        throw new AssertionError("no AttributeMeta named '" + logicalName + "'");
    }

    @NotNull
    private static URLClassLoader freshLoaderFor(@NotNull Path classesDir) throws Exception {
        URL[] urls = {
            classesDir.toUri().toURL(),
            codeSourceUrl(KekropEntity.class),
            codeSourceUrl(EntityAccess.class),
            codeSourceUrl(EnumAttributeStatus.class),
        };
        return new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
    }

    @NotNull
    private static URL codeSourceUrl(@NotNull Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    private static void writeResource(
            @NotNull Path classesDir, @NotNull String relativePath, @NotNull String content)
            throws Exception {
        Path target = classesDir.resolve(relativePath);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content);
    }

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
