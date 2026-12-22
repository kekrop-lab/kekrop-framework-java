package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-ANNOTATION-1, DATABASE-ANNOTATION-3, DATABASE-ANNOTATION-4.
/**
 * Bucket-A contract oracle for {@code @Table}, pinning the contract: target,
 * retention, member set, member types and defaults.
 *
 * <p>Note on the {@code CLASS} retention assertion: {@link RetentionPolicy#CLASS} is, by definition,
 * NOT visible via runtime reflection. The assertions therefore read the {@code @Retention} and
 * {@code @Target} meta-annotations declared on {@code Table.class} itself (both are
 * {@code @Retention(RUNTIME)} JDK meta-annotations, hence reflectively readable) rather than asking
 * for {@code @Table} via {@code getAnnotation} on a runtime-annotated class.
 */
@DisplayName("@Table annotation contract")
class TableContractTest {

    /** A real, genuinely-annotated fixture for {@link #isInvisibleAtRuntimeOnARealAnnotatedClass()}. */
    @Table(name = "probe_table", schemaMode = SchemaMode.MANUAL)
    private static final class ProbeEntity {}

    @Test
    @DisplayName(
            "is genuinely invisible via runtime reflection on a real @Table-annotated class "
                    + "(end-to-end proof, not just the meta-annotation reading)")
    @SuppressWarnings(
            "ReflectionForUnavailableAnnotation") // intentional: probing that a CLASS-retained
    // annotation is unreachable via runtime reflection is the point of this test (adversarial pass)
    void isInvisibleAtRuntimeOnARealAnnotatedClass() {
        assertThat(ProbeEntity.class.isAnnotationPresent(Table.class))
                .as("CLASS retention must make @Table invisible to isAnnotationPresent")
                .isFalse();
        assertThat(ProbeEntity.class.getAnnotation(Table.class))
                .as("CLASS retention must make @Table invisible to getAnnotation")
                .isNull();
        assertThat(ProbeEntity.class.getAnnotations())
                .as("@Table must not appear among the class's runtime-visible annotations at all")
                .extracting(java.lang.annotation.Annotation::annotationType)
                .doesNotContain(Table.class);
    }

    @Test
    @DisplayName("is targeted only at TYPE")
    void isTargetedOnlyAtType() {
        Target target = Table.class.getAnnotation(Target.class);

        assertThat(target).as("@Table must declare an explicit @Target").isNotNull();
        assertThat(target.value())
                .as("@Table must be placeable only on a class/interface/enum/record declaration")
                .containsExactly(ElementType.TYPE);
    }

    @Test
    @DisplayName("has CLASS retention (bytecode-visible, no runtime footprint)")
    void hasClassRetention() {
        Retention retention = Table.class.getAnnotation(Retention.class);

        assertThat(retention).as("@Table must declare an explicit @Retention").isNotNull();
        assertThat(retention.value())
                .as("@Table must be retained in bytecode but invisible at runtime")
                .isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName(
            "declares exactly the members name/schemaMode/indexes/createdAt/updatedAt/externalId")
    void declaresExactlyTheContractMembers() {
        assertThat(Table.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder(
                        "name", "schemaMode", "indexes", "createdAt", "updatedAt", "externalId");
    }

    @Test
    @DisplayName("name() is a String defaulting to \"\" (derive from the simple class name)")
    void nameDefaultsToEmptyString() throws NoSuchMethodException {
        Method name = Table.class.getDeclaredMethod("name");

        assertThat(name.getReturnType()).isEqualTo(String.class);
        assertThat(name.getDefaultValue()).isEqualTo("");
    }

    @Test
    @DisplayName("schemaMode() is a SchemaMode defaulting to MANAGED")
    void schemaModeDefaultsToManaged() throws NoSuchMethodException {
        Method schemaMode = Table.class.getDeclaredMethod("schemaMode");

        assertThat(schemaMode.getReturnType()).isEqualTo(SchemaMode.class);
        assertThat(schemaMode.getDefaultValue()).isEqualTo(SchemaMode.MANAGED);
    }

    @Test
    @DisplayName("indexes() is an Index[] defaulting to an empty array")
    void indexesDefaultsToEmptyArray() throws NoSuchMethodException {
        Method indexes = Table.class.getDeclaredMethod("indexes");

        assertThat(indexes.getReturnType()).isEqualTo(Index[].class);
        assertThat((Index[]) indexes.getDefaultValue()).isEmpty();
    }

    @Test
    @DisplayName("createdAt() is a boolean defaulting to false")
    void createdAtDefaultsToFalse() throws NoSuchMethodException {
        Method createdAt = Table.class.getDeclaredMethod("createdAt");

        assertThat(createdAt.getReturnType()).isEqualTo(boolean.class);
        assertThat(createdAt.getDefaultValue()).isEqualTo(false);
    }

    @Test
    @DisplayName("updatedAt() is a boolean defaulting to false")
    void updatedAtDefaultsToFalse() throws NoSuchMethodException {
        Method updatedAt = Table.class.getDeclaredMethod("updatedAt");

        assertThat(updatedAt.getReturnType()).isEqualTo(boolean.class);
        assertThat(updatedAt.getDefaultValue()).isEqualTo(false);
    }

    @Test
    @DisplayName("externalId() is a boolean defaulting to false")
    void externalIdDefaultsToFalse() throws NoSuchMethodException {
        Method externalId = Table.class.getDeclaredMethod("externalId");

        assertThat(externalId.getReturnType()).isEqualTo(boolean.class);
        assertThat(externalId.getDefaultValue()).isEqualTo(false);
    }

    /**
     * A real fixture combining both timestamp flags — proves at compile time that {@code createdAt}
     * and {@code updatedAt} are independent members, each settable on its own or together.
     */
    // Compile-time proof only: exists to satisfy compiler type checking of annotation members;
    // never used at runtime.
    @SuppressWarnings("unused")
    @Table(createdAt = true)
    private static final class CreatedOnlyEntity {}

    // Compile-time proof only: exists to satisfy compiler type checking of annotation members;
    // never used at runtime.
    @SuppressWarnings("unused")
    @Table(updatedAt = true)
    private static final class UpdatedOnlyEntity {}

    // Compile-time proof only: exists to satisfy compiler type checking of annotation members;
    // never used at runtime.
    @SuppressWarnings("unused")
    @Table(createdAt = true, updatedAt = true)
    private static final class BothTimestampsEntity {}

    /**
     * A real fixture combining {@code externalId} with the timestamp flags — proves at compile time
     * that {@code externalId} is an independent member, settable on its own or together with the others.
     */
    // Compile-time proof only: exists to satisfy compiler type checking of annotation members;
    // never used at runtime.
    @SuppressWarnings("unused")
    @Table(externalId = true)
    private static final class ExternalIdOnlyEntity {}

    // Compile-time proof only: exists to satisfy compiler type checking of annotation members;
    // never used at runtime.
    @SuppressWarnings("unused")
    @Table(createdAt = true, updatedAt = true, externalId = true)
    private static final class EveryFlagEntity {}
}
