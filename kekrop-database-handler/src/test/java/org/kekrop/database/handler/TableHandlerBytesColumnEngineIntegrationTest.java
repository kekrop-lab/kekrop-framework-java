package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.KekropEntities;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.handler.fixture.BytesAllViolationsEntity;
import org.kekrop.database.handler.fixture.BytesColumnDonor;
import org.kekrop.database.handler.fixture.BytesColumnDonorEntity;
import org.kekrop.database.handler.fixture.BytesColumnEntity;
import org.kekrop.database.handler.fixture.BytesCompositeIndexEntity;
import org.kekrop.database.handler.fixture.BytesFieldWithStringTypeDonor;
import org.kekrop.database.handler.fixture.BytesFieldWithStringTypeEntity;
import org.kekrop.database.handler.fixture.BytesGinIndexEntity;
import org.kekrop.database.handler.fixture.BytesIndexDonor;
import org.kekrop.database.handler.fixture.BytesLengthBelowMinusOneEntity;
import org.kekrop.database.handler.fixture.BytesLengthZeroDonor;
import org.kekrop.database.handler.fixture.BytesLengthZeroEntity;
import org.kekrop.database.handler.fixture.BytesOnStringFieldDonor;
import org.kekrop.database.handler.fixture.BytesOnStringFieldEntity;
import org.kekrop.database.handler.fixture.BytesPlainIndexEntity;
import org.kekrop.database.handler.fixture.BytesPrecisionEntity;
import org.kekrop.database.handler.fixture.BytesReferencesEntity;
import org.kekrop.database.handler.fixture.BytesReferencesParameterDonor;
import org.kekrop.database.handler.fixture.BytesSnapshotDonor;
import org.kekrop.database.handler.fixture.BytesSnapshotDonorEntity;
import org.kekrop.database.handler.fixture.BytesSnapshotEntity;
import org.kekrop.database.handler.fixture.BytesUniqueIndexEntity;
import org.kekrop.database.handler.fixture.OwnerEntity;

// Pins DATABASE-TYPE-21, DATABASE-TYPE-22, DATABASE-TYPE-23, DATABASE-TYPE-24, DATABASE-TYPE-3,
// DATABASE-TYPE-4, DATABASE-TYPE-6, DATABASE-HANDLER-VALIDATION-22, DATABASE-HANDLER-INDEXES-19,
// DATABASE-HANDLER-HYDRATION-3, DATABASE-CORE-VALUES-10, DATABASE-HANDLER-SNAPSHOT-11,
// DATABASE-HANDLER-REPORTING-2.
/**
 * The end-to-end oracle for {@code ColumnType.BYTES} at build time: a {@code byte[]} field of logical type
 * {@code BYTES} builds on a {@code @Table} entity and on a {@code @TableSuperclass} donor and bakes the
 * declared size limit ({@code -1} when there is none); a limit of {@code 0} or below {@code -1}, a
 * {@code references} or {@code referencesParameter}, a {@code precision}, and an index over a {@code BYTES}
 * column (plain, unique, composite, GIN, on an entity and on a donor) each fail the build with an addressed,
 * complete report; the generated hydration assigns the array it read straight into the field, the
 * generated attribute read hands it out as it is, and the generated snapshot copy clones it into a new
 * array in an entity and in a donor while the entity keeps the caller's array.
 * <p>
 * Driven through a real {@link org.kekrop.engine.KekropEngine} run over compiled {@code .class} fixtures,
 * the style of {@link TableHandlerUuidColumnEngineIntegrationTest}. Every woven {@code .class} is verified
 * with {@code BytecodeAssertions} before it is loaded.
 */
@DisplayName("ColumnType.BYTES at build time")
class TableHandlerBytesColumnEngineIntegrationTest {

    // --- builds and bakes -------------------------------------------------------------------

    // Pins DATABASE-TYPE-21, DATABASE-TYPE-22, DATABASE-TYPE-4, DATABASE-TYPE-3,
    // DATABASE-TYPE-6.
    @Test
    @DisplayName(
            "a byte[] field with type = BYTES builds on an entity and bakes BYTES attributes: no limit "
                    + "by default, the declared limit when there is one, and no precision or scale")
    void bytesFieldBuildsOnAnEntityAndBakesTheLimit(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesColumnEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, BytesColumnEntity.class);

        List<Object> attributes = tableMetaList(classesDir, BytesColumnEntity.class, "attributes");
        Object data = attributeNamed(attributes, "data");
        Object limited = attributeNamed(attributes, "limited");
        Object unbounded = attributeNamed(attributes, "unbounded");
        assertThat(String.valueOf(reflect(data, "type"))).isEqualTo("BYTES");
        assertThat(reflect(data, "length")).as("an undeclared limit bakes -1").isEqualTo(-1);
        assertThat(reflect(data, "precision")).isEqualTo(-1);
        assertThat(reflect(data, "scale")).isEqualTo(-1);
        assertThat(reflect(data, "notNull")).isEqualTo(false);
        assertThat(String.valueOf(reflect(limited, "type"))).isEqualTo("BYTES");
        assertThat(reflect(limited, "length")).isEqualTo(1024);
        assertThat(reflect(limited, "notNull")).isEqualTo(true);
        assertThat(reflect(unbounded, "length")).as("an explicit -1 is no limit").isEqualTo(-1);
    }

    // Pins DATABASE-TYPE-21, DATABASE-TYPE-22, DATABASE-HANDLER-DONOR-1.
    @Test
    @DisplayName(
            "a byte[] field with type = BYTES builds on a donor, and the donated column and its limit "
                    + "land on the subclass's table")
    void bytesFieldBuildsOnADonor(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesColumnDonor.class);
        copyCompiledClassInto(classesDir, BytesColumnDonorEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, BytesColumnDonor.class);
        assertJvmValid(classesDir, BytesColumnDonorEntity.class);

        List<Object> attributes =
                tableMetaList(classesDir, BytesColumnDonorEntity.class, "attributes");
        Object donated = attributeNamed(attributes, "donated");
        assertThat(String.valueOf(reflect(donated, "type"))).isEqualTo("BYTES");
        assertThat(reflect(donated, "length")).isEqualTo(16);
    }

    // --- build-time refusals: DATABASE-HANDLER-VALIDATION-22 ---------------------------------

    // Pins DATABASE-HANDLER-VALIDATION-22, DATABASE-TYPE-22.
    @Test
    @DisplayName("a BYTES length of 0 fails the build, addressed by entity class and attribute")
    void lengthZeroFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesLengthZeroEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesLengthZeroEntity.class.getName())
                .hasMessageContaining("data")
                .hasMessageContaining("length")
                .hasMessageContaining("0");
    }

    // Pins DATABASE-HANDLER-VALIDATION-22, DATABASE-TYPE-22.
    @Test
    @DisplayName("a BYTES length below -1 fails the build, naming the declared value")
    void lengthBelowMinusOneFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesLengthBelowMinusOneEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesLengthBelowMinusOneEntity.class.getName())
                .hasMessageContaining("data")
                .hasMessageContaining("length")
                .hasMessageContaining("-2");
    }

    // Pins DATABASE-HANDLER-VALIDATION-22, DATABASE-TYPE-22.
    @Test
    @DisplayName("a BYTES length of 0 on a donor fails the build at the donor")
    void lengthZeroOnADonorFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesLengthZeroDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesLengthZeroDonor.class.getName())
                .hasMessageContaining("data")
                .hasMessageContaining("length");
    }

    // Pins DATABASE-HANDLER-VALIDATION-22, DATABASE-HANDLER-VALIDATION-7, DATABASE-TYPE-24.
    @Test
    @DisplayName(
            "a references on a BYTES attribute fails the build, addressed by entity class and attribute")
    void referencesOnABytesAttributeFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, OwnerEntity.class);
        copyCompiledClassInto(classesDir, BytesReferencesEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesReferencesEntity.class.getName())
                .hasMessageContaining("ownerRef");
    }

    // Pins DATABASE-HANDLER-VALIDATION-22, DATABASE-HANDLER-VALIDATION-19, DATABASE-TYPE-24.
    @Test
    @DisplayName("a referencesParameter on a BYTES attribute fails the donor's build")
    void referencesParameterOnABytesAttributeFailsTheDonorBuild(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, BytesReferencesParameterDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesReferencesParameterDonor.class.getName())
                .hasMessageContaining("ownerRef");
    }

    // Pins DATABASE-HANDLER-VALIDATION-5, DATABASE-HANDLER-VALIDATION-22, DATABASE-TYPE-3.
    @Test
    @DisplayName("a precision on a BYTES attribute stays a violation: BYTES takes a length only")
    void precisionOnABytesAttributeFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesPrecisionEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesPrecisionEntity.class.getName())
                .hasMessageContaining("data")
                .hasMessageContaining("precision");
    }

    // Pins DATABASE-HANDLER-VALIDATION-22, DATABASE-HANDLER-INDEXES-19,
    // DATABASE-HANDLER-REPORTING-2.
    @Test
    @DisplayName(
            "a bad limit, a references and an index over BYTES attributes of one entity are reported "
                    + "together in one complete pass")
    void allBytesViolationsAreReportedInOnePass(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, OwnerEntity.class);
        copyCompiledClassInto(classesDir, BytesAllViolationsEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesAllViolationsEntity.class.getName())
                .hasMessageContaining("badLimit")
                .hasMessageContaining("badReference")
                .hasMessageContaining("indexed");
    }

    // Pins DATABASE-HANDLER-VALIDATION-24.
    @Test
    @DisplayName(
            "a BYTES attribute on a String field fails the build, naming entity, field, type and byte[]")
    void bytesOnAStringFieldFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesOnStringFieldEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesOnStringFieldEntity.class.getName())
                .hasMessageContaining("data")
                .hasMessageContaining("BYTES")
                .hasMessageContaining("byte[]");
    }

    // Pins DATABASE-HANDLER-VALIDATION-24.
    @Test
    @DisplayName("a byte[] field whose attribute names another type fails the build")
    void byteArrayFieldWithAnotherTypeFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesFieldWithStringTypeEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesFieldWithStringTypeEntity.class.getName())
                .hasMessageContaining("data")
                .hasMessageContaining("STRING")
                .hasMessageContaining("byte[]");
    }

    // Pins DATABASE-HANDLER-VALIDATION-24.
    @Test
    @DisplayName("a BYTES attribute on a String field of a donor fails the build at the donor")
    void bytesOnAStringFieldOfADonorFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesOnStringFieldDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesOnStringFieldDonor.class.getName())
                .hasMessageContaining("data")
                .hasMessageContaining("BYTES")
                .hasMessageContaining("byte[]");
    }

    // Pins DATABASE-HANDLER-VALIDATION-24.
    @Test
    @DisplayName("a byte[] field of a donor whose attribute names another type fails the build")
    void byteArrayFieldOfADonorWithAnotherTypeFailsTheBuild(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, BytesFieldWithStringTypeDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesFieldWithStringTypeDonor.class.getName())
                .hasMessageContaining("data")
                .hasMessageContaining("STRING")
                .hasMessageContaining("byte[]");
    }

    // --- build-time refusals: DATABASE-HANDLER-INDEXES-19 ------------------------------------

    // Pins DATABASE-HANDLER-INDEXES-19, DATABASE-TYPE-24.
    @Test
    @DisplayName(
            "a plain index over a BYTES column fails the build, naming the entity and the attribute")
    void plainIndexOverBytesFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesPlainIndexEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesPlainIndexEntity.class.getName())
                .hasMessageContaining("data")
                .hasMessageContaining("BYTES");
    }

    // Pins DATABASE-HANDLER-INDEXES-19, DATABASE-TYPE-24.
    @Test
    @DisplayName(
            "a unique index over a BYTES column fails the build: a BYTES attribute has no uniqueness, "
                    + "and an upsert key can only be a unique index")
    void uniqueIndexOverBytesFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesUniqueIndexEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesUniqueIndexEntity.class.getName())
                .hasMessageContaining("data")
                .hasMessageContaining("BYTES");
    }

    // Pins DATABASE-HANDLER-INDEXES-19.
    @Test
    @DisplayName(
            "a composite index one of whose columns is BYTES fails the build, naming that attribute")
    void compositeIndexOverBytesFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesCompositeIndexEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesCompositeIndexEntity.class.getName())
                .hasMessageContaining("data")
                .hasMessageContaining("BYTES");
    }

    // Pins DATABASE-HANDLER-INDEXES-19.
    @Test
    @DisplayName("a GIN index over a BYTES column fails the build whatever the method")
    void ginIndexOverBytesFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesGinIndexEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesGinIndexEntity.class.getName())
                .hasMessageContaining("data");
    }

    // Pins DATABASE-HANDLER-INDEXES-19, DATABASE-HANDLER-INDEXES-2.
    @Test
    @DisplayName("an index over a BYTES column on a donor fails the build at the donor")
    void indexOverBytesOnADonorFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesIndexDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(BytesIndexDonor.class.getName())
                .hasMessageContaining("data")
                .hasMessageContaining("BYTES");
    }

    // --- generated hydration, attribute read and snapshot copy -------------------------------

    // Pins DATABASE-HANDLER-HYDRATION-3, DATABASE-CORE-VALUES-10, DATABASE-TYPE-23.
    @Test
    @DisplayName(
            "hydration reads a BYTES column through the bytes reader and assigns the very array into "
                    + "the field, a present NULL as null and an empty value as an empty array")
    void hydrationAssignsTheArrayItReadWithoutACopy(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesColumnEntity.class);
        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(BytesColumnEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, BytesColumnEntity.class);
            byte[] stored = {1, 2, 3, 4};
            Map<String, Object> columns = new HashMap<>();
            columns.put("id", 9L);
            columns.put("data", stored);
            columns.put("limited", new byte[0]);
            columns.put("unbounded", null);

            Object entity =
                    shellClass
                            .getMethod("fromRow", ResultSet.class)
                            .invoke(
                                    shellClass.getDeclaredConstructor().newInstance(),
                                    FakeResultSet.create(columns));

            assertThat(fieldValue(entityClass, entity, "data"))
                    .as("the array the reader returned goes straight into the field")
                    .isSameAs(stored);
            assertThat((byte[]) fieldValue(entityClass, entity, "limited")).isEmpty();
            assertThat(nullableFieldValue(entityClass, entity, "unbounded")).isNull();
        }
    }

    // Pins DATABASE-TYPE-23, DATABASE-TYPE-21.
    @Test
    @DisplayName("the generated attribute read hands out the entity's own array, never a copy")
    void attributeReadReturnsTheEntitysOwnArray(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesSnapshotEntity.class);
        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(BytesSnapshotEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, BytesSnapshotEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            Object entity = entityClass.getDeclaredConstructor().newInstance();
            byte[] held = {7, 8, 9};
            setField(entityClass, entity, "data", held);
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            Object read =
                    shellClass
                            .getMethod("attributeValue", kekropEntityInterface, String.class)
                            .invoke(shell, entity, "data");

            assertThat(read).isSameAs(held);
        }
    }

    // Pins DATABASE-HANDLER-SNAPSHOT-11, DATABASE-TYPE-23, DATABASE-CORE-HOOKS-9.
    @Test
    @DisplayName(
            "the snapshot copy clones a BYTES value into a new array of equal content while the entity "
                    + "keeps the caller's array, so an in-place change is reported by changedAttributes and "
                    + "an equal-content new array is not")
    void snapshotCopyClonesTheArrayAndChangeDetectionIsByContent(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, BytesSnapshotEntity.class);
        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, BytesSnapshotEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(BytesSnapshotEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, BytesSnapshotEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            invokeRegistrar(loadRegistrar(loader, BytesSnapshotEntity.class));
            Object entity = entityClass.getDeclaredConstructor().newInstance();
            byte[] held = {1, 2, 3, 4};
            setField(entityClass, entity, "label", "L");
            setField(entityClass, entity, "data", held);
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);

            byte[] copied = (byte[]) fieldValue(entityClass, snapshot, "data");
            assertThat(copied).as("equal content").containsExactly(1, 2, 3, 4);
            assertThat(copied).as("a new array, not the entity's").isNotSameAs(held);
            assertThat(fieldValue(entityClass, entity, "data"))
                    .as("the entity keeps the caller's array")
                    .isSameAs(held);
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as("nothing changed yet")
                    .isEmpty();

            held[0] = 99;
            assertThat(copied)
                    .as("a later in-place change never reaches the snapshot")
                    .containsExactly(1, 2, 3, 4);
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as("an in-place change of the entity's array is reported")
                    .containsExactly("data");

            setField(entityClass, entity, "data", new byte[] {1, 2, 3, 4});
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as("a new array of equal content is not reported")
                    .isEmpty();
        }
    }

    // Pins DATABASE-HANDLER-SNAPSHOT-11.
    @Test
    @DisplayName("a null BYTES value stays null in the snapshot copy and a later array is a change")
    void snapshotCopyKeepsANullNull(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesSnapshotEntity.class);
        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(BytesSnapshotEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, BytesSnapshotEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            invokeRegistrar(loadRegistrar(loader, BytesSnapshotEntity.class));
            Object entity = entityClass.getDeclaredConstructor().newInstance();
            setField(entityClass, entity, "label", "L");
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);

            assertThat(nullableFieldValue(entityClass, snapshot, "data")).isNull();
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .isEmpty();

            setField(entityClass, entity, "data", new byte[0]);
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as("null and an empty array are distinct values")
                    .containsExactly("data");
        }
    }

    // Pins DATABASE-HANDLER-SNAPSHOT-11, DATABASE-HANDLER-SNAPSHOT-6, DATABASE-TYPE-23.
    @Test
    @DisplayName(
            "a donor's BYTES attribute is cloned into the snapshot too, next to the entity's own, "
                    + "and an in-place change of each is reported under its own column name")
    void snapshotCopyClonesADonorsBytesAttributeToo(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, BytesSnapshotDonor.class);
        copyCompiledClassInto(classesDir, BytesSnapshotDonorEntity.class);
        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, BytesSnapshotDonor.class);
        assertJvmValid(classesDir, BytesSnapshotDonorEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(BytesSnapshotDonorEntity.class.getName(), true, loader);
            Class<?> donorClass = Class.forName(BytesSnapshotDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, BytesSnapshotDonorEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            invokeRegistrar(loadRegistrar(loader, BytesSnapshotDonorEntity.class));
            Object entity = entityClass.getDeclaredConstructor().newInstance();
            byte[] donated = {1, 1};
            byte[] own = {2, 2};
            setField(donorClass, entity, "donatedData", donated);
            setField(entityClass, entity, "ownData", own);
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);

            byte[] donatedCopy = (byte[]) fieldValue(donorClass, snapshot, "donatedData");
            byte[] ownCopy = (byte[]) fieldValue(entityClass, snapshot, "ownData");
            assertThat(donatedCopy).containsExactly(1, 1).isNotSameAs(donated);
            assertThat(ownCopy).containsExactly(2, 2).isNotSameAs(own);
            assertThat(fieldValue(donorClass, entity, "donatedData")).isSameAs(donated);
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .isEmpty();

            donated[1] = 5;
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .containsExactly("donated_data");
            own[0] = 6;
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .containsExactlyInAnyOrder("donated_data", "own_data");
        }
    }

    // --- Fixture / reflection / verification helpers
    // -----------------------------------------------------

    @NotNull
    private List<Object> tableMetaList(
            @NotNull Path classesDir, @NotNull Class<?> entityType, @NotNull String accessor)
            throws Exception {
        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(entityType.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, entityType);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> elements =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, accessor));
            return elements;
        }
    }

    @NotNull
    private static Object attributeNamed(@NotNull List<Object> attributes, @NotNull String name) {
        return attributes.stream()
                .filter(attribute -> name.equals(reflect(attribute, "name")))
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError(
                                "no baked attribute named '" + name + "' in " + attributes));
    }

    @NotNull
    private static Object reflect(@NotNull Object target, @NotNull String accessor) {
        try {
            return Objects.requireNonNull(target.getClass().getMethod(accessor).invoke(target));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(
                    "cannot read '" + accessor + "' of " + target.getClass().getName(), e);
        }
    }

    @SuppressWarnings("unchecked")
    @NotNull
    private static Set<String> changedAttributes(
            @NotNull URLClassLoader loader,
            @NotNull Class<?> kekropEntityInterface,
            @NotNull Object old,
            @NotNull Object current)
            throws Exception {
        Class<?> kekropEntitiesClass = Class.forName(KekropEntities.class.getName(), true, loader);
        Method changedAttributesMethod =
                kekropEntitiesClass.getMethod(
                        "changedAttributes", kekropEntityInterface, kekropEntityInterface);
        return (Set<String>) changedAttributesMethod.invoke(null, old, current);
    }

    @NotNull
    private static Class<?> loadShell(@NotNull URLClassLoader loader, @NotNull Class<?> entityType)
            throws Exception {
        return Class.forName(
                entityType.getPackageName() + "." + entityType.getSimpleName() + "KekropAccess",
                true,
                loader);
    }

    @NotNull
    private static Class<?> loadRegistrar(
            @NotNull URLClassLoader loader, @NotNull Class<?> entityType) throws Exception {
        return Class.forName(
                entityType.getPackageName() + "." + entityType.getSimpleName() + "KekropRegistrar",
                true,
                loader);
    }

    private static void invokeRegistrar(@NotNull Class<?> registrarClass) throws Exception {
        Object registrar = registrarClass.getDeclaredConstructor().newInstance();
        registrarClass.getMethod("registerAll").invoke(registrar);
    }

    private static void setField(
            @NotNull Class<?> owner,
            @NotNull Object instance,
            @NotNull String fieldName,
            @Nullable Object value)
            throws Exception {
        Field field = owner.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(instance, value);
    }

    @NotNull
    private static Object fieldValue(
            @NotNull Class<?> owner, @NotNull Object instance, @NotNull String fieldName)
            throws Exception {
        Object value = nullableFieldValue(owner, instance, fieldName);
        assertThat(value).as("field '" + fieldName + "' on " + owner).isNotNull();
        return Objects.requireNonNull(value);
    }

    @Nullable
    private static Object nullableFieldValue(
            @NotNull Class<?> owner, @NotNull Object instance, @NotNull String fieldName)
            throws Exception {
        Field field = owner.getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(instance);
    }

    @NotNull
    private static URLClassLoader freshLoaderFor(@NotNull Path classesDir) throws Exception {
        URL[] urls = {
            classesDir.toUri().toURL(),
            codeSourceUrl(KekropEntity.class),
            codeSourceUrl(EntityAccess.class),
            codeSourceUrl(KekropEntities.class),
        };
        return new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
    }

    @NotNull
    private static URL codeSourceUrl(@NotNull Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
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

    /**
     * Verifies {@code type}'s engine-rewritten {@code .class} bytes with {@code BytecodeAssertions} before any
     * reflective load; must run after the engine pass.
     */
    private static void assertJvmValid(@NotNull Path classesDir, @NotNull Class<?> type)
            throws Exception {
        BytecodeAssertions.assertValid(
                Files.readAllBytes(classesDir.resolve(type.getName().replace('.', '/') + ".class")),
                classesDir);
    }
}
