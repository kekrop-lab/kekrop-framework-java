package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Pins DATABASE-ANNOTATION-1, DATABASE-ANNOTATION-3, DATABASE-INHERITANCE-7.
/**
 * Bucket-A contract oracle for {@code @TableSuperclass} (with its {@code indexes}
 * member): target, retention and member set — matching {@code @Table}'s own shape (see {@link
 * TableContractTest}).
 */
@DisplayName("@TableSuperclass annotation contract")
class TableSuperclassContractTest {

    /**
     * The {@code @KekropTrigger} marker's JVM type descriptor, as it appears verbatim among the UTF8
     * constant-pool entries a compiler emits for a {@code RetentionPolicy.CLASS}-retained annotation
     * attached to a class. It is matched against the raw {@code .class} bytes rather than read via
     * reflection, because {@link RetentionPolicy#CLASS} is by definition invisible to
     * {@code getAnnotation}/{@code isAnnotationPresent} — the same reason {@link
     * #isInvisibleAtRuntimeOnARealAnnotatedClass()} exists below. Like the engine's own forgotten-handler
     * diagnostic ({@code UnhandledTriggerDiagnostic}, {@code kekrop-engine}), this reads bytecode rather
     * than reflection — but not the same way: the diagnostic parses the annotation attribute
     * structurally, through {@code org.kekrop.bytecode.AnnotationProbe}, while this test does a plain
     * substring search over the whole {@code .class} file. That cheap technique carries no real
     * false-positive risk here, specifically because the class searched is {@code TableSuperclass}
     * itself — an annotation whose members are exercised by {@link #declaresExactlyTheContractMembers()}
     * elsewhere in this file, applied to no
     * other annotated element in this file: its constant pool has no other reason to contain this
     * descriptor string.
     */
    private static final String KEKROP_TRIGGER_DESCRIPTOR = "Lorg/kekrop/api/KekropTrigger;";

    /** A real, genuinely-annotated fixture for {@link #isInvisibleAtRuntimeOnARealAnnotatedClass()}. */
    @TableSuperclass
    private static class ProbeDonor {}

    @Test
    @DisplayName(
            "is genuinely invisible via runtime reflection on a real @TableSuperclass-annotated "
                    + "class (end-to-end proof, not just the meta-annotation reading)")
    @SuppressWarnings(
            "ReflectionForUnavailableAnnotation") // intentional: probing that a CLASS-retained
    // annotation is unreachable via runtime reflection is the point of this test
    void isInvisibleAtRuntimeOnARealAnnotatedClass() {
        assertThat(ProbeDonor.class.isAnnotationPresent(TableSuperclass.class))
                .as("CLASS retention must make @TableSuperclass invisible to isAnnotationPresent")
                .isFalse();
        assertThat(ProbeDonor.class.getAnnotation(TableSuperclass.class))
                .as("CLASS retention must make @TableSuperclass invisible to getAnnotation")
                .isNull();
        assertThat(ProbeDonor.class.getAnnotations())
                .as(
                        "@TableSuperclass must not appear among the class's runtime-visible annotations at all")
                .extracting(java.lang.annotation.Annotation::annotationType)
                .doesNotContain(TableSuperclass.class);
    }

    @Test
    @DisplayName("is targeted only at TYPE")
    void isTargetedOnlyAtType() {
        Target target = TableSuperclass.class.getAnnotation(Target.class);

        assertThat(target).as("@TableSuperclass must declare an explicit @Target").isNotNull();
        assertThat(target.value())
                .as(
                        "@TableSuperclass must be placeable only on a class/interface/enum/record declaration")
                .containsExactly(ElementType.TYPE);
    }

    @Test
    @DisplayName("has CLASS retention (bytecode-visible, no runtime footprint)")
    void hasClassRetention() {
        Retention retention = TableSuperclass.class.getAnnotation(Retention.class);

        assertThat(retention)
                .as("@TableSuperclass must declare an explicit @Retention")
                .isNotNull();
        assertThat(retention.value())
                .as("@TableSuperclass must be retained in bytecode but invisible at runtime")
                .isEqualTo(RetentionPolicy.CLASS);
    }

    @Test
    @DisplayName("declares exactly the members indexes/createdAt/updatedAt/externalId")
    void declaresExactlyTheContractMembers() {
        assertThat(TableSuperclass.class.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder("indexes", "createdAt", "updatedAt", "externalId");
    }

    @Test
    @DisplayName("indexes() is an Index[] defaulting to an empty array (matching @Table's own)")
    void indexesDefaultsToEmptyArray() throws NoSuchMethodException {
        Method indexes = TableSuperclass.class.getDeclaredMethod("indexes");

        assertThat(indexes.getReturnType()).isEqualTo(Index[].class);
        assertThat((Index[]) indexes.getDefaultValue()).isEmpty();
    }

    @Test
    @DisplayName("createdAt() is a boolean defaulting to false (matching @Table's own)")
    void createdAtDefaultsToFalse() throws NoSuchMethodException {
        Method createdAt = TableSuperclass.class.getDeclaredMethod("createdAt");

        assertThat(createdAt.getReturnType()).isEqualTo(boolean.class);
        assertThat(createdAt.getDefaultValue()).isEqualTo(false);
    }

    @Test
    @DisplayName("updatedAt() is a boolean defaulting to false (matching @Table's own)")
    void updatedAtDefaultsToFalse() throws NoSuchMethodException {
        Method updatedAt = TableSuperclass.class.getDeclaredMethod("updatedAt");

        assertThat(updatedAt.getReturnType()).isEqualTo(boolean.class);
        assertThat(updatedAt.getDefaultValue()).isEqualTo(false);
    }

    @Test
    @DisplayName("externalId() is a boolean defaulting to false (matching @Table's own)")
    void externalIdDefaultsToFalse() throws NoSuchMethodException {
        Method externalId = TableSuperclass.class.getDeclaredMethod("externalId");

        assertThat(externalId.getReturnType()).isEqualTo(boolean.class);
        assertThat(externalId.getDefaultValue()).isEqualTo(false);
    }

    /**
     * A real fixture combining both timestamp flags — proves at compile time that {@code createdAt} and
     * {@code updatedAt} are independent members, each settable on its own or together, mirroring {@link
     * TableContractTest}'s own combined fixture.
     */
    // Compile-time proof only: exists to satisfy compiler type checking of annotation members;
    // never used at runtime.
    @SuppressWarnings("unused")
    @TableSuperclass(createdAt = true, updatedAt = true)
    private static class BothTimestampsDonor {}

    /**
     * A real fixture combining {@code externalId} with the timestamp flags — proves at compile time
     * that {@code externalId} is an independent member, mirroring {@link TableContractTest}'s own
     * combined fixture.
     */
    // Compile-time proof only: exists to satisfy compiler type checking of annotation members;
    // never used at runtime.
    @SuppressWarnings("unused")
    @TableSuperclass(createdAt = true, updatedAt = true, externalId = true)
    private static class EveryFlagDonor {}

    @Test
    @DisplayName(
            "carries @KekropTrigger: a donor is itself a build-time codegen trigger, "
                    + "woven when its own module is compiled — matching @Table (see TableContractTest)")
    void carriesKekropTrigger() {
        assertThat(readRawClassBytes(TableSuperclass.class))
                .as(
                        "@TableSuperclass must carry the @KekropTrigger meta-annotation so the engine's "
                                + "forgotten-handler-dependency diagnostic recognizes it as a build-time trigger; "
                                + "without it, a donor compiled without kekrop-database-handler on the plugin "
                                + "classpath would lose its fields/hooks with no diagnostic")
                .contains(KEKROP_TRIGGER_DESCRIPTOR);
    }

    /**
     * Reads a class's own compiled {@code .class} bytes off the test classpath, decoded as ISO-8859-1
     * (a lossless byte-to-char mapping, since the search target below is pure ASCII) so the result can
     * be searched with a plain {@code String} substring check. Used only to probe for a
     * {@link RetentionPolicy#CLASS}-retained annotation's presence, which reflection cannot see.
     */
    private static String readRawClassBytes(Class<?> type) {
        String resourceName = type.getSimpleName() + ".class";
        try (InputStream in = type.getResourceAsStream(resourceName)) {
            if (in == null) {
                throw new IllegalStateException(
                        "Could not locate class-file resource: " + resourceName);
            }
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "Failed to read class-file resource: " + resourceName, e);
        }
    }
}
